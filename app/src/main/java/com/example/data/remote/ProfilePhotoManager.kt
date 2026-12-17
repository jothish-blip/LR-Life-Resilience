package com.example.data.remote

import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.example.core.firebase.FirebaseProvider
import com.example.core.firebase.awaitResult
import com.google.firebase.storage.StorageException
import com.google.firebase.storage.StorageMetadata
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import kotlin.math.min

sealed interface AvatarUploadState {
    data object Idle : AvatarUploadState
    data class Uploading(val progress: Float) : AvatarUploadState
    data class Uploaded(val storagePath: String, val downloadUrl: String) : AvatarUploadState
    data class Error(val message: String, val requiresConsoleStorage: Boolean = false) : AvatarUploadState
}

/**
 * Handles privacy-safe profile image preparation & Firebase Storage avatar persistence.
 *
 * Security invariants:
 * - Zero persistent disk image caching: rendered avatar lives strictly in volatile memory and is
 *   wiped immediately on sign-out or account switch.
 * - EXIF metadata stripped: bitmaps are decoded, cropped square, resized to <= 512px, and
 *   re-encoded into a fresh JPEG stream in memory.
 */
class ProfilePhotoManager(private val appContext: Context) {

    companion object {
        private const val TARGET_AVATAR_PX = 512
        private const val MAX_AVATAR_BYTES = 512 * 1024
        private const val MAX_DOWNLOAD_BYTES = 2L * 1024L * 1024L
    }

    private val _memoryAvatar = MutableStateFlow<ImageBitmap?>(null)
    val memoryAvatar: StateFlow<ImageBitmap?> = _memoryAvatar.asStateFlow()

    private val _uploadState = MutableStateFlow<AvatarUploadState>(AvatarUploadState.Idle)
    val uploadState: StateFlow<AvatarUploadState> = _uploadState.asStateFlow()

    @Volatile
    private var activeOwnerUid: String? = null

    fun clearInMemoryCache() {
        activeOwnerUid = null
        _memoryAvatar.value = null
        _uploadState.value = AvatarUploadState.Idle
    }

    fun prepareSquareExifStrippedJpeg(bitmap: Bitmap): ByteArray {
        val side = min(bitmap.width, bitmap.height).coerceAtLeast(1)
        val xOffset = (bitmap.width - side) / 2
        val yOffset = (bitmap.height - side) / 2
        val cropped = Bitmap.createBitmap(bitmap, xOffset, yOffset, side, side)
        val scaled = if (side > TARGET_AVATAR_PX) {
            Bitmap.createScaledBitmap(cropped, TARGET_AVATAR_PX, TARGET_AVATAR_PX, true)
        } else {
            cropped
        }

        val stream = ByteArrayOutputStream()
        var quality = 88
        scaled.compress(Bitmap.CompressFormat.JPEG, quality, stream)
        while (stream.size() > MAX_AVATAR_BYTES && quality > 40) {
            stream.reset()
            quality -= 12
            scaled.compress(Bitmap.CompressFormat.JPEG, quality, stream)
        }
        if (scaled !== cropped) scaled.recycle()
        if (cropped !== bitmap) cropped.recycle()
        return stream.toByteArray()
    }

    suspend fun decodeAndCompressFromUri(uri: Uri): Result<ByteArray> = withContext(Dispatchers.IO) {
        if (uri.scheme != ContentResolver.SCHEME_CONTENT) {
            return@withContext Result.failure(SecurityException("Only Android Photo Picker content:// URIs are accepted."))
        }
        return@withContext try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            appContext.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, bounds)
            }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                return@withContext Result.failure(IllegalArgumentException("Unsupported or corrupted image file."))
            }
            var sampleSize = 1
            while (bounds.outWidth / sampleSize > TARGET_AVATAR_PX * 2 &&
                bounds.outHeight / sampleSize > TARGET_AVATAR_PX * 2
            ) {
                sampleSize *= 2
            }
            val decodeOpts = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val decoded = appContext.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, decodeOpts)
            } ?: return@withContext Result.failure(IllegalStateException("Could not open selected photo."))
            val bytes = prepareSquareExifStrippedJpeg(decoded)
            decoded.recycle()
            Result.success(bytes)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun uploadAvatarBytes(uid: String, jpegBytes: ByteArray): Result<Pair<String, String>> {
        if (uid.isBlank()) return Result.failure(IllegalStateException("Sign in required."))
        // LR-SEC-007: Enforce zero-cost Spark restriction inside the service itself
        if (!com.example.core.firebase.RemoteConfigHelper.snapshot.value.profilePhotoUploadEnabled) {
            val msg = "Cloud profile photo uploads are disabled under LR's zero-cost Spark configuration; using initials avatar."
            _uploadState.value = AvatarUploadState.Error(msg, requiresConsoleStorage = true)
            return Result.failure(UnsupportedOperationException(msg))
        }
        activeOwnerUid = uid
        _uploadState.value = AvatarUploadState.Uploading(0.05f)

        return try {
            // Update in-memory preview immediately
            BitmapFactory.decodeByteArray(jpegBytes, 0, jpegBytes.size)?.let { bmp ->
                if (activeOwnerUid == uid) {
                    _memoryAvatar.value = bmp.asImageBitmap()
                }
            }

            val storagePath = "users/$uid/profile/avatar.jpg"
            val ref = FirebaseProvider.storage(appContext).reference.child(storagePath)
            val metadata = StorageMetadata.Builder()
                .setContentType("image/jpeg")
                .build()

            val task = ref.putBytes(jpegBytes, metadata)
            task.addOnProgressListener { snap ->
                val total = snap.totalByteCount.coerceAtLeast(1L)
                val fraction = (snap.bytesTransferred.toFloat() / total.toFloat()).coerceIn(0.05f, 0.95f)
                if (activeOwnerUid == uid) {
                    _uploadState.value = AvatarUploadState.Uploading(fraction)
                }
            }
            task.awaitResult()
            val url = ref.downloadUrl.awaitResult().toString()
            if (activeOwnerUid != uid) {
                return Result.failure(CancellationException("Account session changed during upload."))
            }
            _uploadState.value = AvatarUploadState.Uploaded(storagePath, url)
            Result.success(storagePath to url)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val storageEx = generateSequence(e as Throwable) { it.cause }.filterIsInstance<StorageException>().firstOrNull()
            val needsConsole = storageEx?.errorCode == StorageException.ERROR_BUCKET_NOT_FOUND ||
                storageEx?.errorCode == StorageException.ERROR_NOT_AUTHORIZED
            val msg = if (needsConsole) {
                "Cloud Storage bucket or storage.rules is not yet enabled in Firebase Console."
            } else {
                e.localizedMessage ?: "Failed to upload profile photo."
            }
            _uploadState.value = AvatarUploadState.Error(msg, requiresConsoleStorage = needsConsole)
            Result.failure(e)
        }
    }

    suspend fun loadAvatarIntoMemory(uid: String, storagePath: String?) {
        if (uid.isBlank() || storagePath.isNullOrBlank()) {
            if (activeOwnerUid == uid) _memoryAvatar.value = null
            return
        }
        activeOwnerUid = uid
        try {
            val ref = FirebaseProvider.storage(appContext).reference.child(storagePath)
            val bytes = ref.getBytes(MAX_DOWNLOAD_BYTES).awaitResult()
            if (activeOwnerUid != uid) return
            val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            if (bmp != null && activeOwnerUid == uid) {
                _memoryAvatar.value = bmp.asImageBitmap()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Keep clean initials fallback if Storage bucket or network is unavailable
            if (activeOwnerUid == uid) _memoryAvatar.value = null
        }
    }

    suspend fun deleteAvatar(uid: String, storagePath: String? = "users/$uid/profile/avatar.jpg"): Result<Unit> {
        val targetPath = storagePath?.takeIf { it.isNotBlank() } ?: "users/$uid/profile/avatar.jpg"
        return try {
            FirebaseProvider.storage(appContext).reference.child(targetPath).delete().awaitResult()
            if (activeOwnerUid == uid) {
                _memoryAvatar.value = null
                _uploadState.value = AvatarUploadState.Idle
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val storageEx = generateSequence(e as Throwable) { it.cause }.filterIsInstance<StorageException>().firstOrNull()
            if (storageEx?.errorCode == StorageException.ERROR_OBJECT_NOT_FOUND ||
                storageEx?.errorCode == StorageException.ERROR_BUCKET_NOT_FOUND
            ) {
                if (activeOwnerUid == uid) {
                    _memoryAvatar.value = null
                    _uploadState.value = AvatarUploadState.Idle
                }
                Result.success(Unit)
            } else {
                Result.failure(e)
            }
        }
    }
}
