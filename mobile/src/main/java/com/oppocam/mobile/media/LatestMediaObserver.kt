package com.oppocam.mobile.media

import android.content.ContentUris
import android.content.Context
import android.database.ContentObserver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream

/**
 * Watches MediaStore for newly captured photos (especially from Stock Oppo Camera)
 * and sends a crisp square thumbnail back to the Pixel Watch for instant review.
 */
class LatestMediaObserver(
    private val context: Context,
    private val scope: CoroutineScope,
    private val onNewPhotoThumbnail: (ByteArray) -> Unit
) {
    private var lastSentId: Long = -1L
    private var registered = false

    private val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean, uri: Uri?) {
            scope.launch(Dispatchers.IO) {
                fetchAndDispatchLatest(force = false)
            }
        }
    }

    fun start() {
        if (registered) return
        registered = true
        runCatching {
            context.contentResolver.registerContentObserver(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                true,
                observer
            )
        }
    }

    fun stop() {
        if (!registered) return
        registered = false
        runCatching { context.contentResolver.unregisterContentObserver(observer) }
    }

    fun sendLatestNow() {
        scope.launch(Dispatchers.IO) {
            fetchAndDispatchLatest(force = true)
        }
    }

    private fun fetchAndDispatchLatest(force: Boolean) {
        val projection = arrayOf(
            MediaStore.Images.Media._ID,
            MediaStore.Images.Media.DATE_ADDED
        )
        runCatching {
            context.contentResolver.query(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                projection,
                null,
                null,
                "${MediaStore.Images.Media.DATE_ADDED} DESC"
            )?.use { cursor ->
                if (!cursor.moveToFirst()) return
                val id = cursor.getLong(0)
                if (!force && id == lastSentId) return
                lastSentId = id

                val contentUri = ContentUris.withAppendedId(
                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                    id
                )
                val jpeg = loadSquareThumbnail(contentUri, 360) ?: return
                onNewPhotoThumbnail(jpeg)
            }
        }.onFailure {
            Log.w(TAG, "Unable to read latest photo (missing READ_MEDIA_IMAGES?)", it)
        }
    }

    private fun loadSquareThumbnail(uri: Uri, targetSize: Int): ByteArray? {
        val resolver = context.contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        var sample = 1
        while (bounds.outWidth / (sample * 2) >= targetSize && bounds.outHeight / (sample * 2) >= targetSize) {
            sample *= 2
        }

        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
        val bmp = resolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, decodeOpts)
        } ?: return null

        return try {
            val side = minOf(bmp.width, bmp.height)
            val left = (bmp.width - side) / 2
            val top = (bmp.height - side) / 2
            val cropped = Bitmap.createBitmap(bmp, left, top, side, side)
            val scaled = Bitmap.createScaledBitmap(cropped, targetSize, targetSize, true)
            if (cropped !== bmp) cropped.recycle()
            try {
                val out = ByteArrayOutputStream(24 * 1024)
                scaled.compress(Bitmap.CompressFormat.JPEG, 78, out)
                out.toByteArray()
            } finally {
                scaled.recycle()
            }
        } finally {
            bmp.recycle()
        }
    }

    companion object {
        private const val TAG = "LatestMediaObserver"
    }
}
