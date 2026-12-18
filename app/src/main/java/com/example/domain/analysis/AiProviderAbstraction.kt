package com.example.domain.analysis

import com.example.core.localization.AppLanguage
import com.example.domain.model.AnalysisStageTimings
import com.example.domain.model.AnalysisType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import java.util.ArrayDeque
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

data class AnalysisProviderCapabilities(
    val supportsContextualNarrative: Boolean = true,
    val supportsStructuredJson: Boolean = true,
    val maxInputChars: Int = 4000,
    val recommendedTimeoutMs: Long = 6_000L,
    val requiresNetwork: Boolean = true
)

enum class ProviderHealthState {
    HEALTHY,
    DEGRADED,
    CIRCUIT_OPEN
}

data class ProviderHealthStatus(
    val providerId: String,
    val state: ProviderHealthState,
    val consecutiveFailures: Int,
    val successCount: Int,
    val failureCount: Int,
    val lastLatencyMs: Long?,
    val circuitOpenUntilMs: Long = 0L
)

data class AiProviderRequest(
    val requestKey: String,
    val promptText: String,
    val contentType: AnalysisType,
    val language: AppLanguage,
    val timeoutMs: Long = 6_000L
)

sealed interface AIProviderOutcome {
    val providerId: String
    val latencyMs: Long

    data class Success(
        val rawJson: String,
        override val providerId: String,
        override val latencyMs: Long
    ) : AIProviderOutcome

    data class TransientFailure(
        val reason: String,
        override val providerId: String,
        val retryable: Boolean = true,
        override val latencyMs: Long = 0L
    ) : AIProviderOutcome

    data class NonTransientFailure(
        val reason: String,
        override val providerId: String,
        override val latencyMs: Long = 0L
    ) : AIProviderOutcome
}

data class ParsedAiSafetyPayload(
    val assessment: String = "",
    val threatCategories: List<String> = emptyList(),
    val summary: String = "",
    val whyItMatters: String = "",
    val inferredIndicators: List<String> = emptyList(),
    val recommendedActions: List<String> = emptyList(),
    val verificationSteps: List<String> = emptyList(),
    val limitations: List<String> = emptyList()
)

/**
 * Provider-independent AI analysis contract supporting structured validation,
 * capability discovery, health reporting, and seamless provider replacement.
 */
interface AIAnalysisProvider {
    val providerId: String
    fun getCapabilities(): AnalysisProviderCapabilities
    fun getHealthStatus(): ProviderHealthStatus
    fun validateResponse(rawJson: String): ParsedAiSafetyPayload?
    suspend fun analyze(request: AiProviderRequest): AIProviderOutcome
}

data class LatencyPercentiles(
    val sampleCount: Int,
    val p50TotalMs: Long,
    val p95TotalMs: Long,
    val p50DeterministicMs: Long,
    val p95DeterministicMs: Long,
    val p50AiMs: Long,
    val p95AiMs: Long
)

/**
 * Stores strictly numeric non-PII execution timings for P50/P95 performance telemetry.
 */
object AnalysisLatencyRecorder {
    private const val MAX_SAMPLES = 120
    private val samples = ArrayDeque<AnalysisStageTimings>(MAX_SAMPLES)

    @Synchronized
    fun record(timings: AnalysisStageTimings) {
        if (samples.size >= MAX_SAMPLES) {
            samples.removeFirst()
        }
        samples.addLast(timings)
    }

    @Synchronized
    fun snapshotPercentiles(): LatencyPercentiles {
        if (samples.isEmpty()) {
            return LatencyPercentiles(0, 0L, 0L, 0L, 0L, 0L, 0L)
        }
        val totals = samples.map { it.totalMs }.sorted()
        val dets = samples.map { it.deterministicMs }.sorted()
        val ais = samples.filter { it.aiMs > 0L }.map { it.aiMs }.sorted()
        return LatencyPercentiles(
            sampleCount = totals.size,
            p50TotalMs = percentile(totals, 0.50),
            p95TotalMs = percentile(totals, 0.95),
            p50DeterministicMs = percentile(dets, 0.50),
            p95DeterministicMs = percentile(dets, 0.95),
            p50AiMs = if (ais.isEmpty()) 0L else percentile(ais, 0.50),
            p95AiMs = if (ais.isEmpty()) 0L else percentile(ais, 0.95)
        )
    }

    @Synchronized
    fun clearForTest() {
        samples.clear()
    }

    private fun percentile(sorted: List<Long>, p: Double): Long {
        if (sorted.isEmpty()) return 0L
        val idx = kotlin.math.ceil(p * sorted.size).toInt().coerceIn(1, sorted.size) - 1
        return sorted[idx]
    }
}

/**
 * Orchestrates multiple [AIAnalysisProvider] instances with:
 * - Duplicate in-flight request suppression
 * - Sliding-window rate limiting
 * - Circuit breaking & health tracking
 * - Bounded exponential backoff retry on transient errors
 * - Automatic failover across providers
 */
class ResilientAiOrchestrator(
    private val providers: List<AIAnalysisProvider>,
    private val maxRequestsPerMinute: Int = 20,
    private val maxRetriesPerProvider: Int = 1,
    private val initialBackoffMs: Long = 150L,
    private val circuitOpenDurationMs: Long = 20_000L,
    private val nowMsProvider: () -> Long = { System.currentTimeMillis() },
    private val canDispatchExternalAi: () -> Boolean = { true }
) {
    private val inFlightRequests = ConcurrentHashMap<String, InFlightEntry>()
    private val rateWindowTimestamps = ArrayDeque<Long>()
    private val rateLock = Any()
    private val providerStates = ConcurrentHashMap<String, MutableHealthState>()

    private class InFlightEntry(
        val deferred: CompletableDeferred<AIProviderOutcome> = CompletableDeferred(),
        val waiters: AtomicInteger = AtomicInteger(1)
    )

    private data class MutableHealthState(
        var consecutiveFailures: Int = 0,
        var successCount: Int = 0,
        var failureCount: Int = 0,
        var lastLatencyMs: Long? = null,
        var circuitOpenUntilMs: Long = 0L
    )

    fun getProviderHealthSnapshots(): List<ProviderHealthStatus> {
        val now = nowMsProvider()
        return providers.map { provider ->
            val st = providerStates[provider.providerId]
            if (st == null) {
                provider.getHealthStatus()
            } else {
                val health = when {
                    st.circuitOpenUntilMs > now -> ProviderHealthState.CIRCUIT_OPEN
                    st.consecutiveFailures > 0 -> ProviderHealthState.DEGRADED
                    else -> ProviderHealthState.HEALTHY
                }
                ProviderHealthStatus(
                    providerId = provider.providerId,
                    state = health,
                    consecutiveFailures = st.consecutiveFailures,
                    successCount = st.successCount,
                    failureCount = st.failureCount,
                    lastLatencyMs = st.lastLatencyMs,
                    circuitOpenUntilMs = st.circuitOpenUntilMs
                )
            }
        }
    }

    suspend fun analyzeWithResilience(request: AiProviderRequest): AIProviderOutcome {
        if (providers.isEmpty()) {
            return AIProviderOutcome.NonTransientFailure("No contextual AI provider configured.", "none")
        }

        // Duplicate in-flight suppression
        val newEntry = InFlightEntry()
        val existing = inFlightRequests.putIfAbsent(request.requestKey, newEntry)
        if (existing != null) {
            existing.waiters.incrementAndGet()
            return try {
                existing.deferred.await()
            } finally {
                existing.waiters.decrementAndGet()
            }
        }

        return try {
            val outcome = executeWithRateLimitAndFailover(request)
            newEntry.deferred.complete(outcome)
            outcome
        } catch (ce: CancellationException) {
            newEntry.deferred.cancel(ce)
            throw ce
        } catch (t: Throwable) {
            val fail = AIProviderOutcome.TransientFailure(
                reason = "Contextual review could not complete (${t.javaClass.simpleName}).",
                providerId = providers.first().providerId,
                retryable = false
            )
            newEntry.deferred.complete(fail)
            fail
        } finally {
            inFlightRequests.remove(request.requestKey, newEntry)
        }
    }

    private fun tryAcquireRateSlot(): Boolean {
        val now = nowMsProvider()
        val cutoff = now - 60_000L
        synchronized(rateLock) {
            while (rateWindowTimestamps.isNotEmpty() && rateWindowTimestamps.first() < cutoff) {
                rateWindowTimestamps.removeFirst()
            }
            if (rateWindowTimestamps.size >= maxRequestsPerMinute) {
                return false
            }
            rateWindowTimestamps.addLast(now)
            return true
        }
    }

    private suspend fun executeWithRateLimitAndFailover(request: AiProviderRequest): AIProviderOutcome {
        if (!canDispatchExternalAi()) {
            return AIProviderOutcome.NonTransientFailure(
                reason = "External AI consent was revoked or account session changed. Showing local assessment.",
                providerId = "consent_guard"
            )
        }
        if (!tryAcquireRateSlot()) {
            return AIProviderOutcome.NonTransientFailure(
                reason = "Too many contextual analysis requests in a short window. Showing local assessment.",
                providerId = "rate_limiter"
            )
        }

        val now = nowMsProvider()
        val candidates = providers.filter { provider ->
            val st = providerStates[provider.providerId]
            st == null || st.circuitOpenUntilMs <= now
        }.ifEmpty {
            // If all circuits are temporarily open, probe the primary candidate once cleanly
            listOf(providers.first())
        }

        var lastFailure: AIProviderOutcome = AIProviderOutcome.TransientFailure(
            reason = "Contextual analysis timed out or is temporarily unavailable.",
            providerId = candidates.first().providerId
        )

        for (provider in candidates) {
            if (!canDispatchExternalAi()) {
                return AIProviderOutcome.NonTransientFailure(
                    reason = "External AI consent was revoked or account session changed before failover.",
                    providerId = "consent_guard"
                )
            }
            var attempt = 0
            var backoff = initialBackoffMs
            while (true) {
                if (!canDispatchExternalAi()) {
                    return AIProviderOutcome.NonTransientFailure(
                        reason = "External AI consent was revoked or account session changed before dispatch.",
                        providerId = "consent_guard"
                    )
                }
                val started = nowMsProvider()
                val outcome = try {
                    provider.analyze(request)
                } catch (ce: CancellationException) {
                    throw ce
                } catch (e: Exception) {
                    AIProviderOutcome.TransientFailure(
                        reason = "Contextual review interrupted (${e.javaClass.simpleName}).",
                        providerId = provider.providerId,
                        retryable = true,
                        latencyMs = (nowMsProvider() - started).coerceAtLeast(0L)
                    )
                }

                when (outcome) {
                    is AIProviderOutcome.Success -> {
                        if (provider.validateResponse(outcome.rawJson) != null) {
                            recordSuccess(provider.providerId, outcome.latencyMs)
                            return outcome
                        } else {
                            recordFailure(provider.providerId, outcome.latencyMs, openCircuitAfter = 2)
                            lastFailure = AIProviderOutcome.TransientFailure(
                                reason = "AI response did not match safety schema.",
                                providerId = provider.providerId,
                                retryable = false,
                                latencyMs = outcome.latencyMs
                            )
                            break
                        }
                    }

                    is AIProviderOutcome.NonTransientFailure -> {
                        recordFailure(provider.providerId, outcome.latencyMs, openCircuitAfter = 3)
                        // Non-transient errors (e.g., App Check 403 / quota / invalid config) do not retry or failover blindly
                        return outcome
                    }

                    is AIProviderOutcome.TransientFailure -> {
                        recordFailure(provider.providerId, outcome.latencyMs, openCircuitAfter = 2)
                        lastFailure = outcome
                        if (!outcome.retryable || attempt >= maxRetriesPerProvider) {
                            break
                        }
                        attempt++
                        delay(backoff)
                        backoff = (backoff * 2).coerceAtMost(1_000L)
                    }
                }
            }
        }

        return lastFailure
    }

    private fun recordSuccess(providerId: String, latencyMs: Long) {
        val st = providerStates.getOrPut(providerId) { MutableHealthState() }
        synchronized(st) {
            st.consecutiveFailures = 0
            st.successCount++
            st.lastLatencyMs = latencyMs
            st.circuitOpenUntilMs = 0L
        }
    }

    private fun recordFailure(providerId: String, latencyMs: Long, openCircuitAfter: Int) {
        val st = providerStates.getOrPut(providerId) { MutableHealthState() }
        val now = nowMsProvider()
        synchronized(st) {
            st.consecutiveFailures++
            st.failureCount++
            if (latencyMs > 0L) st.lastLatencyMs = latencyMs
            if (st.consecutiveFailures >= openCircuitAfter) {
                st.circuitOpenUntilMs = now + circuitOpenDurationMs
            }
        }
    }
}
