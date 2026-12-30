package com.zlo.mobile.blood

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Shader
import android.net.Uri
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * A picture as an agent can read it: upright, in a format every one of them takes, and no larger than they look
 * at. A camera's 12 megapixels or its HEIC become a JPEG of about 3, without the place it was taken at.
 */
class Photo(val name: String, val mime: String, val bytes: ByteArray, val tile: ByteArray) {
    companion object {
        private const val PIXELS = 3_200_000.0
        private const val LONGEST = 7_600.0
        /** Up to this size a screenshot or a drawing goes as it is. */
        private const val AS_IT_IS = 2_000_000
        /** The side of a tile in pixels: `LOOK` in `phone/model.blood`. */
        private const val TILE = 192
        private val PLAIN = mapOf("image/png" to "png", "image/webp" to "webp", "image/gif" to "gif")

        /** None when Android cannot draw it (an SVG): then it goes as the file it is. */
        fun of(from: ContentResolver, uri: Uri, name: String, mime: String): Photo? {
            var shrunk = false
            val all = try {
                ImageDecoder.decodeBitmap(ImageDecoder.createSource(from, uri)) { d, info, _ ->
                    val (w, h) = info.size.width.toDouble() to info.size.height.toDouble()
                    val k = min(1.0, min(sqrt(PIXELS / (w * h)), LONGEST / maxOf(w, h)))
                    shrunk = k < 1.0
                    if (shrunk) d.setTargetSize(maxOf(1, (w * k).roundToInt()), maxOf(1, (h * k).roundToInt()))
                    d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                }
            } catch (e: ImageDecoder.DecodeException) {
                // A broken one would only stop the agent that is shown it.
                if (mime == "image/jpeg" || mime in PLAIN) throw e
                return null
            }
            try {
                val stem = name.substringBeforeLast('.').ifEmpty { "photo" }
                val tile = tile(all)
                val ext = PLAIN[mime]
                if (ext != null && !shrunk) {
                    val own = from.openInputStream(uri)?.use { s ->
                        val out = ByteArrayOutputStream()
                        val part = ByteArray(65_536)
                        while (out.size() <= AS_IT_IS) { val n = s.read(part); if (n < 0) break; out.write(part, 0, n) }
                        out.toByteArray()
                    }
                    if (own != null && own.size <= AS_IT_IS) return Photo("$stem.$ext", mime, own, tile)
                }
                val flat = if (all.hasAlpha()) Bitmap.createBitmap(all.width, all.height, Bitmap.Config.ARGB_8888).also { Canvas(it).apply { drawColor(Color.WHITE); drawBitmap(all, 0f, 0f, null) } } else all
                val out = ByteArrayOutputStream()
                flat.compress(Bitmap.CompressFormat.JPEG, 85, out)
                if (flat !== all) flat.recycle()
                return Photo("$stem.jpg", "image/jpeg", out.toByteArray(), tile)
            } finally { all.recycle() }
        }

        /** Its middle, square with round corners, as the pixels Blood hands to the screen. */
        private fun tile(all: Bitmap): ByteArray {
            val out = Bitmap.createBitmap(TILE, TILE, Bitmap.Config.ARGB_8888)
            val k = TILE.toFloat() / min(all.width, all.height)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            paint.shader = BitmapShader(all, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
                setLocalMatrix(Matrix().apply { setScale(k, k); postTranslate((TILE - all.width * k) / 2, (TILE - all.height * k) / 2) })
            }
            val round = TILE * 0.2f
            Canvas(out).drawRoundRect(0f, 0f, TILE.toFloat(), TILE.toFloat(), round, round, paint)
            val px = ByteBuffer.allocate(TILE * TILE * 4)
            out.copyPixelsToBuffer(px)
            out.recycle()
            return px.array()
        }
    }
}
