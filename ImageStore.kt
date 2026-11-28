package com.eazaz.smartnotes.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.net.Uri
import android.os.Build
import android.util.LruCache
import androidx.exifinterface.media.ExifInterface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

/**
 * Pictures live in app-private storage as WebP files: files/images/<name>.webp
 * Drawings also keep their strokes in files/images/<name>.draw.json so they can be edited again.
 */
class ImageStore(context: Context) {
    private val appContext = context.applicationContext
    val dir: File = File(appContext.filesDir, "images").apply { mkdirs() }

    fun file(name: String): File = File(dir, File(name).name)

    /** Copies a picture from the gallery/camera, resized to at most [MAX_SIDE] px and saved as WebP. */
    suspend fun importImage(uri: Uri, id: Long): NoteImage? = withContext(Dispatchers.IO) {
        runCatching {
            val bmp = decodeScaled(uri, MAX_SIDE) ?: return@runCatching null
            val name = "img_$id.webp"
            saveBitmap(bmp, name)
            bmp.recycle()
            NoteImage(id, name)
        }.getOrNull()
    }

    fun saveBitmap(bmp: Bitmap, name: String, quality: Int = 82) {
        val format = if (Build.VERSION.SDK_INT >= 30) Bitmap.CompressFormat.WEBP_LOSSY
        else @Suppress("DEPRECATION") Bitmap.CompressFormat.WEBP
        FileOutputStream(file(name)).use { bmp.compress(format, quality, it) }
        evict(name)
    }

    fun delete(img: NoteImage) {
        file(img.file).delete()
        img.drawing?.let { file(it).delete() }
        img.source?.let { file(it).delete() }
        evict(img.file)
    }

    /** Deletes single files by name (used when a picture is replaced). */
    fun deleteFiles(vararg names: String?) {
        names.filterNotNull().forEach { file(it).delete(); evict(it) }
    }

    /** Full picture for drawing on (at most [MAX_SIDE] px). */
    suspend fun loadFull(name: String): Bitmap? = withContext(Dispatchers.IO) {
        val f = file(name)
        if (!f.exists()) return@withContext null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f.path, bounds)
        var sample = 1
        while (bounds.outWidth / sample > MAX_SIDE || bounds.outHeight / sample > MAX_SIDE) sample *= 2
        BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = sample })
    }

    private fun evict(name: String) {
        cache.snapshot().keys.filter { it.startsWith("$name@") }.forEach { cache.remove(it) }
    }

    /** Deletes files no note uses any more. */
    fun cleanup(used: Collection<NoteImage>) {
        val keep = used.flatMap { listOfNotNull(it.file, it.drawing, it.source) }.map { File(it).name }.toSet()
        dir.listFiles()?.forEach { if (it.name !in keep) it.delete() }
    }

    /** Loads a picture for display, scaled to about [maxSide] px, with a small memory cache. */
    suspend fun load(name: String, maxSide: Int): Bitmap? = withContext(Dispatchers.IO) {
        val key = "$name@$maxSide"
        cache.get(key)?.let { return@withContext it }
        val f = file(name)
        if (!f.exists()) return@withContext null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f.path, bounds)
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= maxSide || bounds.outHeight / (sample * 2) >= maxSide) sample *= 2
        val bmp = BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = sample })
        if (bmp != null) cache.put(key, bmp)
        bmp
    }

    private fun decodeScaled(uri: Uri, maxSide: Int): Bitmap? {
        val resolver = appContext.contentResolver
        if (Build.VERSION.SDK_INT >= 28) {
            val src = ImageDecoder.createSource(resolver, uri)
            return ImageDecoder.decodeBitmap(src) { decoder, info, _ ->
                val w = info.size.width
                val h = info.size.height
                val scale = minOf(1f, maxSide.toFloat() / maxOf(w, h))
                decoder.setTargetSize((w * scale).toInt().coerceAtLeast(1), (h * scale).toInt().coerceAtLeast(1))
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
        }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= maxSide || bounds.outHeight / (sample * 2) >= maxSide) sample *= 2
        val raw = resolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
        } ?: return null
        // Older phones: turn the photo the right way up.
        val rotation = runCatching {
            resolver.openInputStream(uri)?.use { ExifInterface(it).rotationDegrees } ?: 0
        }.getOrDefault(0)
        if (rotation == 0) return raw
        val m = Matrix().apply { postRotate(rotation.toFloat()) }
        return Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, m, true).also { if (it != raw) raw.recycle() }
    }

    companion object {
        const val MAX_SIDE = 2048
        private val cache = object : LruCache<String, Bitmap>(32 * 1024 * 1024) {
            override fun sizeOf(key: String, value: Bitmap) = value.byteCount
        }
    }
}
