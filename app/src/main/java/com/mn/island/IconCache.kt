package com.mn.island

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache

/**
 * Tiny memory-bounded bitmap helper using inSampleSize and strict LRU eviction.
 * Dropped immediately on ComponentCallbacks2.onTrimMemory().
 */
object IconCache {
    private const val MAX_CACHE_BYTES = 1024 * 1024 // Hard cap: 1 MB

    private val cache = object : LruCache<String, Bitmap>(MAX_CACHE_BYTES) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.allocationByteCount
    }

    fun get(key: String): Bitmap? = cache.get(key)

    fun put(key: String, bitmap: Bitmap) {
        if (bitmap.allocationByteCount <= MAX_CACHE_BYTES / 4) {
            cache.put(key, bitmap)
        }
    }

    fun decodeSampledBytes(data: ByteArray, reqWidthPx: Int, reqHeightPx: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(data, 0, data.size, bounds)
        val options = BitmapFactory.Options().apply {
            inSampleSize = calculateInSampleSize(bounds, reqWidthPx, reqHeightPx)
            inPreferredConfig = Bitmap.Config.RGB_565
        }
        return runCatching { BitmapFactory.decodeByteArray(data, 0, data.size, options) }.getOrNull()
    }

    fun calculateInSampleSize(
        options: BitmapFactory.Options,
        reqWidth: Int,
        reqHeight: Int
    ): Int {
        val height = options.outHeight
        val width = options.outWidth
        var inSampleSize = 1
        if (height > reqHeight || width > reqWidth) {
            val halfHeight = height / 2
            val halfWidth = width / 2
            while (halfHeight / inSampleSize >= reqHeight && halfWidth / inSampleSize >= reqWidth) {
                inSampleSize *= 2
            }
        }
        return inSampleSize
    }

    fun clear() {
        cache.evictAll()
    }
}
