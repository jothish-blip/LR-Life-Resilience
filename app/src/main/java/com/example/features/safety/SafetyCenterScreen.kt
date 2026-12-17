package com.example.features.safety

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ReportProblem
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.VolumeUp
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.example.core.common.LrTtsHelper
import com.example.core.design.LrExpandableSection
import com.example.core.design.LrSecondaryButton
import com.example.core.design.LrToolListItem
import com.example.core.design.LrTopBar
import com.example.core.localization.AppLanguage
import com.example.core.localization.LrStrings
import com.example.ui.theme.LocalLrColors

private data class SafetyTopic(
    val title: String,
    val summary: String,
    val points: List<String>
)

@Composable
fun SafetyCenterScreen(
    strings: LrStrings,
    language: AppLanguage,
    initialSection: String?,
    onOpenIdentityChecklists: () -> Unit,
    onOpenReporting: () -> Unit
) {
    val colors = LocalLrColors.current
    val context = LocalContext.current
    val ttsHelper = remember { LrTtsHelper(context) }

    DisposableEffect(Unit) {
        onDispose { ttsHelper.shutdown() }
    }

    val personalTopics = remember {
        listOf(
            SafetyTopic("Account protection", "Use 2-Step Verification and check active devices monthly.", listOf("Enable 2FA on WhatsApp, Google, and banking logins.", "Never share backup codes.")),
            SafetyTopic("Password and passkey safety", "Avoid reusing passwords across services.", listOf("Use unique passwords for bank and email accounts.", "Turn on Passkeys where offered.")),
            SafetyTopic("Device safety", "Keep Android security updates enabled.", listOf("Enable screen lock PIN or biometrics.", "Keep Google Play Protect active.")),
            SafetyTopic("Application permissions", "Review sensitive permissions regularly.", listOf("Only trusted apps should have SMS, Accessibility, or Overlay access.", "Uninstall unused apps.")),
            SafetyTopic("Browser safety", "Verify website addresses carefully.", listOf("Type your bank's official domain directly.", "Avoid downloading APKs from pop-ups.")),
            SafetyTopic("Payment safety", "Understand UPI sending vs receiving.", listOf("Never enter a UPI PIN to receive money or a refund.", "Verify payee name inside your UPI app.")),
            SafetyTopic("Privacy protection", "Minimize personal data exposure.", listOf("Use Masked Aadhaar when sharing ID copies.", "Do not share OTPs or KYC documents on unverified chats."))
        )
    }

    val scamTopics = remember {
        listOf(
            SafetyTopic("Bank impersonation", "Fake messages claiming your account or KYC will be blocked today.", listOf("Banks never ask for OTPs or KYC updates through random links or personal mobile numbers.")),
            SafetyTopic("Phishing", "Lookalike websites copying bank, courier, or government pages.", listOf("Check the exact domain name before typing any password or card number.")),
            SafetyTopic("Fake APKs", "Files like 'Bank-KYC.apk' or 'RTO-Challan.apk' sent on WhatsApp.", listOf("Installing these APKs lets attackers read your SMS OTPs.")),
            SafetyTopic("UPI fraud", "Tricking sellers or refund seekers into scanning a QR or approving a collect request.", listOf("Scanning a QR and entering a UPI PIN always sends money out.")),
            SafetyTopic("Account takeover", "Hijacking WhatsApp or email using forwarded OTPs or linked devices.", listOf("Never read out a 6-digit registration code received via SMS.")),
            SafetyTopic("Digital arrest scams", "Video calls pretending to be Police, CBI, TRAI, or Customs claiming a parcel or arrest warrant.", listOf("Indian law enforcement never conducts 'digital arrests' over video calls or demands money to clear charges.")),
            SafetyTopic("Investment fraud", "Telegram/WhatsApp VIP groups promising guaranteed stock or crypto profits.", listOf("Withdrawals are blocked once large deposits are made.")),
            SafetyTopic("Job scams", "Work-from-home tasks or fake offer letters asking for a registration fee.", listOf("Legitimate employers do not charge fees to offer a job.")),
            SafetyTopic("AI voice and deepfake scams", "Cloned voices of relatives or officials asking for emergency transfers.", listOf("Hang up and call your relative directly on their saved number to verify."))
        )
    }

    val emergencyTopics = remember {
        listOf(
            SafetyTopic("I shared an OTP", "Immediate steps to protect your bank account.", listOf("1. Call your bank's official helpline immediately to freeze cards/netbanking.", "2. Call 1930 if any money was debited.", "3. Change your banking password.")),
            SafetyTopic("I clicked a suspicious link", "Limit exposure if you tapped a phishing link.", listOf("1. Close the page immediately and do not enter details.", "2. If you entered a password, change it right away from the official app.", "3. If you entered card details, block the card immediately.")),
            SafetyTopic("I installed a suspicious application", "Stop SMS/screen abuse quickly.", listOf("1. Turn off mobile data and Wi-Fi temporarily if active fraud is happening.", "2. Go to Android Settings > Apps, revoke Accessibility/Admin access, and uninstall the app.", "3. Alert your bank and check recent transactions.")),
            SafetyTopic("I transferred money to a scammer", "Fast action improves chances of freezing funds.", listOf("1. Call 1930 (India Cyber Fraud Helpline) right away.", "2. Report on cybercrime.gov.in with transaction ID, date, amount, and screenshots.", "3. Inform your bank immediately to raise a dispute.")),
            SafetyTopic("My WhatsApp account was taken over", "Reclaim your messaging account.", listOf("1. Re-register your phone number in WhatsApp and enter the new SMS code.", "2. Check Settings > Linked Devices and log out all sessions.", "3. Enable Two-Step Verification PIN and warn your contacts.")),
            SafetyTopic("My email account was compromised", "Secure recovery paths first.", listOf("1. Change your email password immediately.", "2. Sign out all unknown devices and verify forwarding rules.", "3. Enable 2-Step Verification.")),
            SafetyTopic("I suspect a SIM swap", "Sudden 'No Service' without network outage.", listOf("1. Call your telecom operator from another phone immediately to block SIM changes.", "2. Freeze mobile banking and UPI via your bank helpline.", "3. Visit an official telecom store with ID.")),
            SafetyTopic("Someone is impersonating me", "Fake profile asking contacts for money.", listOf("1. Post a warning to friends and family via an independent channel.", "2. Report the impersonating profile inside the platform.", "3. File a report on cybercrime.gov.in."))
        )
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.primaryBackground),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 640.dp)
        ) {
            LrTopBar(title = strings.safetyTitle)

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                LrToolListItem(
                    icon = Icons.Outlined.Shield,
                    title = "Identity & account checklists",
                    description = "Interactive checklists for WhatsApp, Google, SIM swap, and Aadhaar",
                    onClick = onOpenIdentityChecklists
                )
                LrToolListItem(
                    icon = Icons.Outlined.ReportProblem,
                    title = strings.reportCybercrimeTitle,
                    description = "1930 helpline, cybercrime.gov.in, Chakshu & incident summary",
                    onClick = onOpenReporting,
                    showDivider = false
                )

                HorizontalDivider(thickness = 1.dp, color = colors.border)

                // Emergency Assistance
                Column(
                    modifier = Modifier.padding(horizontal = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = strings.emergencyAssistanceTitle,
                        style = MaterialTheme.typography.titleLarge,
                        color = colors.primaryText
                    )
                    emergencyTopics.forEachIndexed { idx, topic ->
                        LrExpandableSection(
                            title = topic.title,
                            subtitle = topic.summary,
                            initiallyExpanded = initialSection == "emergency" && idx == 0
                        ) {
                            topic.points.forEach { pt ->
                                Text(
                                    text = pt,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colors.primaryText
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                            }
                            LrSecondaryButton(
                                text = strings.actionListenGuidance,
                                icon = Icons.Outlined.VolumeUp,
                                onClick = {
                                    ttsHelper.speak("${topic.title}. ${topic.points.joinToString(" ")}", language)
                                }
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(4.dp))
                HorizontalDivider(thickness = 1.dp, color = colors.border)

                // Scam Awareness
                Column(
                    modifier = Modifier.padding(horizontal = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Scam awareness",
                        style = MaterialTheme.typography.titleLarge,
                        color = colors.primaryText
                    )
                    scamTopics.forEach { topic ->
                        LrExpandableSection(
                            title = topic.title,
                            subtitle = topic.summary
                        ) {
                            topic.points.forEach { pt ->
                                Text(
                                    text = pt,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colors.primaryText
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(4.dp))
                HorizontalDivider(thickness = 1.dp, color = colors.border)

                // Personal Digital Safety
                Column(
                    modifier = Modifier.padding(horizontal = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Personal digital safety",
                        style = MaterialTheme.typography.titleLarge,
                        color = colors.primaryText
                    )
                    personalTopics.forEachIndexed { idx, topic ->
                        LrExpandableSection(
                            title = topic.title,
                            subtitle = topic.summary,
                            initiallyExpanded = initialSection == "personal" && idx == 0
                        ) {
                            topic.points.forEach { pt ->
                                Text(
                                    text = "• $pt",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colors.primaryText
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(24.dp))
            }
        }
    }
}
