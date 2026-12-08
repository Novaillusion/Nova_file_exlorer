package com.example.fileexplorer

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.DataInputStream
import java.io.EOFException
import java.io.File
import java.util.zip.ZipFile
import kotlin.math.max
import kotlin.math.min

/**
 * Thumbnails for artwork files that Android can't preview by itself:
 *  - Krita (.kra) and OpenRaster (.ora): zip files that carry a PNG preview and a full merged image.
 *  - Photoshop (.psd / .psb): uses the merged composite image when it can be read
 *    (8-bit RGB or grayscale), otherwise the small JPEG thumbnail Photoshop embeds.
 * All blocking: call from Dispatchers.IO.
 */
object DocThumbnails {

    private val zipArt = setOf("kra", "ora")
    private val photoshop = setOf("psd", "psb")

    fun supports(file: File): Boolean = file.extension.lowercase().let { it in zipArt || it in photoshop }

    fun load(file: File, px: Int): Bitmap? = when (file.extension.lowercase()) {
        in zipArt -> zipArtThumb(file, px)
        in photoshop -> psdThumb(file, px)
        else -> null
    }

    // ------------------------------------------------------------------ Krita / OpenRaster

    private const val SMALL_PREVIEW = 256
    private const val MAX_MERGED_BYTES = 40L * 1024 * 1024

    private fun zipArtThumb(file: File, px: Int): Bitmap? = ZipFile(file).use { zip ->
        val preview = zip.getEntry("preview.png") ?: zip.getEntry("Thumbnails/thumbnail.png")
        val merged = zip.getEntry("mergedimage.png")?.takeIf { it.size in 1..MAX_MERGED_BYTES }
        // The embedded preview is ~256px: fine for small icons, blurry for big ones.
        val entry = when {
            px > SMALL_PREVIEW && merged != null -> merged
            preview != null -> preview
            else -> merged
        } ?: return null
        val bytes = zip.getInputStream(entry).use { it.readBytes() }
        decodeSampled(bytes, px)
    }

    // ------------------------------------------------------------------ Photoshop

    private const val SIG_8BPS = 0x38425053
    private const val RES_THUMBNAIL = 1036      // JPEG thumbnail (Photoshop 5+)
    private const val RES_THUMBNAIL_OLD = 1033  // same, but stored as BGR (Photoshop 4)
    private const val EMBEDDED_THUMB = 160      // Photoshop's thumbnails are at most 160px
    private const val MAX_COMPOSITE_FILE = 600L * 1024 * 1024

    private fun psdThumb(file: File, px: Int): Bitmap? =
        DataInputStream(file.inputStream().buffered(64 * 1024)).use { input ->
            // --- File header (26 bytes)
            if (input.readInt() != SIG_8BPS) return null
            val version = input.readUnsignedShort() // 1 = PSD, 2 = PSB
            input.skipFully(6)
            val channels = input.readUnsignedShort()
            val height = input.readInt()
            val width = input.readInt()
            val depth = input.readUnsignedShort()
            val mode = input.readUnsignedShort()

            // --- Color mode data
            input.skipFully(input.readInt().toLong() and 0xFFFFFFFFL)

            // --- Image resources: look for the embedded JPEG thumbnail
            var thumb: Bitmap? = null
            var remaining = input.readInt().toLong() and 0xFFFFFFFFL
            while (remaining >= 12) {
                input.readInt() // signature ("8BIM", sometimes others)
                val id = input.readUnsignedShort()
                val nameLen = input.readUnsignedByte()
                val nameBlock = if ((nameLen + 1) % 2 == 0) nameLen + 1 else nameLen + 2 // padded to even
                input.skipFully((nameBlock - 1).toLong())
                val size = input.readInt().toLong() and 0xFFFFFFFFL
                val padded = size + (size and 1L)
                remaining -= 4 + 2 + nameBlock + 4 + padded
                if ((id == RES_THUMBNAIL || id == RES_THUMBNAIL_OLD) && size > 28 && thumb == null) {
                    input.skipFully(28) // format, width, height, widthbytes, total, compressed, bpp, planes
                    val jpeg = ByteArray((size - 28).toInt())
                    input.readFully(jpeg)
                    input.skipFully(padded - size)
                    thumb = decodeSampled(jpeg, px)?.let { if (id == RES_THUMBNAIL_OLD) swapRedBlue(it) else it }
                } else {
                    input.skipFully(padded)
                }
            }
            if (remaining > 0) input.skipFully(remaining)

            // Small icons: the embedded thumbnail is enough (and instant).
            val canComposite = depth == 8 && (mode == 3 && channels >= 3 || mode == 1) &&
                file.length() <= MAX_COMPOSITE_FILE && width > 0 && height > 0
            if (!canComposite || (thumb != null && px <= EMBEDDED_THUMB)) return thumb

            // --- Layer and mask info: skip
            val layerLen = if (version == 2) input.readLong() else input.readInt().toLong() and 0xFFFFFFFFL
            input.skipFully(layerLen)

            // --- Merged image data
            runCatching { readComposite(input, version, channels, width, height, mode, px) }.getOrNull() ?: thumb
        }

    /** Decodes the flattened image, keeping only every Nth row/column so memory stays small. */
    private fun readComposite(
        input: DataInputStream, version: Int, channels: Int,
        width: Int, height: Int, mode: Int, px: Int,
    ): Bitmap? {
        val compression = input.readUnsignedShort() // 0 = raw, 1 = RLE (PackBits)
        if (compression != 0 && compression != 1) return null

        val step = max(1, min(width, height) / px)
        val outW = (width + step - 1) / step
        val outH = (height + step - 1) / step
        val pixels = IntArray(outW * outH) { 0xFF000000.toInt() }
        val used = if (mode == 3) 3 else 1 // R, G, B  or  gray

        val rowCounts: IntArray? = if (compression == 1) {
            IntArray(channels * height) { if (version == 2) input.readInt() else input.readUnsignedShort() }
        } else null

        val row = ByteArray(width)
        var packed = ByteArray(width * 2)
        for (ch in 0 until used) {
            val shift = if (mode == 3) 16 - ch * 8 else -1
            for (y in 0 until height) {
                val keep = y % step == 0
                if (rowCounts == null) {
                    if (keep) input.readFully(row) else { input.skipFully(width.toLong()); continue }
                } else {
                    val len = rowCounts[ch * height + y]
                    if (!keep) { input.skipFully(len.toLong()); continue }
                    if (packed.size < len) packed = ByteArray(len)
                    input.readFully(packed, 0, len)
                    unpackBits(packed, len, row)
                }
                val outRow = (y / step) * outW
                var x = 0
                var ox = 0
                while (x < width) {
                    val v = row[x].toInt() and 0xFF
                    val i = outRow + ox
                    pixels[i] = if (shift < 0) {
                        0xFF000000.toInt() or (v shl 16) or (v shl 8) or v
                    } else {
                        pixels[i] or (v shl shift)
                    }
                    x += step
                    ox++
                }
            }
        }
        val bmp = Bitmap.createBitmap(pixels, outW, outH, Bitmap.Config.ARGB_8888)
        return scaleDown(bmp, px)
    }

    /** PackBits RLE as used by Photoshop. */
    private fun unpackBits(src: ByteArray, srcLen: Int, dst: ByteArray) {
        var i = 0
        var o = 0
        while (i < srcLen && o < dst.size) {
            val n = src[i++].toInt()
            when {
                n >= 0 -> {
                    val count = min(n + 1, min(dst.size - o, srcLen - i))
                    System.arraycopy(src, i, dst, o, count)
                    i += n + 1
                    o += count
                }
                n != -128 -> {
                    if (i >= srcLen) break
                    val v = src[i++]
                    val count = min(1 - n, dst.size - o)
                    dst.fill(v, o, o + count)
                    o += count
                }
            }
        }
    }

    // ------------------------------------------------------------------ helpers

    private fun decodeSampled(bytes: ByteArray, px: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= px && bounds.outHeight / (sample * 2) >= px) sample *= 2
        val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
        return bmp?.let { scaleDown(it, px) }
    }

    /** Keeps the shorter side at about [px] so cached thumbnails stay small. */
    private fun scaleDown(bmp: Bitmap, px: Int): Bitmap {
        val short = min(bmp.width, bmp.height)
        if (short <= px * 3 / 2) return bmp
        val f = px.toFloat() / short
        return Bitmap.createScaledBitmap(bmp, max(1, (bmp.width * f).toInt()), max(1, (bmp.height * f).toInt()), true)
    }

    private fun swapRedBlue(bmp: Bitmap): Bitmap {
        val w = bmp.width
        val h = bmp.height
        val p = IntArray(w * h)
        bmp.getPixels(p, 0, w, 0, 0, w, h)
        for (i in p.indices) {
            val c = p[i]
            p[i] = (c and 0xFF00FF00.toInt()) or ((c shr 16) and 0xFF) or ((c and 0xFF) shl 16)
        }
        return Bitmap.createBitmap(p, w, h, Bitmap.Config.ARGB_8888)
    }

    private fun DataInputStream.skipFully(n: Long) {
        var left = n
        while (left > 0) {
            val skipped = skip(left)
            if (skipped > 0) {
                left -= skipped
            } else {
                if (read() < 0) throw EOFException()
                left--
            }
        }
    }
}
