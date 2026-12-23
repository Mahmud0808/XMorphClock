package com.drdisagree.xmorphclock.data.source.depth

import android.graphics.Bitmap
import android.graphics.Rect
import androidx.core.graphics.createBitmap
import com.drdisagree.xmorphclock.domain.model.DepthSubject
import com.drdisagree.xmorphclock.domain.model.FrameArea
import kotlin.math.max
import kotlin.math.min

object SubjectCutter {

    fun cut(frame: Bitmap, foreground: Bitmap): DepthSubject? {
        val width = frame.width
        val height = frame.height
        if (foreground.width != width || foreground.height != height) return null
        val mask = maskOf(foreground)
        foreground.recycle()
        EdgeSmoother(width, height).smooth(mask)
        val bounds = boundsOf(mask, width, height) ?: return null
        val area = FrameArea(
            bounds.left.toFloat() / width,
            bounds.top.toFloat() / height,
            bounds.right.toFloat() / width,
            bounds.bottom.toFloat() / height
        )
        return DepthSubject(render(frame, mask, bounds), area)
    }

    private fun maskOf(foreground: Bitmap): ByteArray {
        val width = foreground.width
        val mask = ByteArray(width * foreground.height)
        val pixels = IntArray(width * STRIP)
        for (top in 0 until foreground.height step STRIP) {
            val rows = min(STRIP, foreground.height - top)
            foreground.getPixels(pixels, 0, width, 0, top, width, rows)
            val start = top * width
            for (index in 0 until rows * width) if (pixels[index] ushr ALPHA_SHIFT >= HALF) mask[start + index] = 1
        }
        return mask
    }

    private fun boundsOf(mask: ByteArray, width: Int, height: Int): Rect? {
        var left = width
        var top = height
        var right = 0
        var bottom = 0
        for (y in 0 until height) {
            val start = y * width
            for (x in 0 until width) {
                if (mask[start + x].toInt() == 0) continue
                left = min(left, x)
                right = max(right, x + 1)
                top = min(top, y)
                bottom = y + 1
            }
        }
        return if (right > left) Rect(left, top, right, bottom) else null
    }

    private fun render(frame: Bitmap, mask: ByteArray, bounds: Rect): Bitmap {
        val width = bounds.width()
        val output = createBitmap(width, bounds.height())
        val pixels = IntArray(width * STRIP)
        for (top in 0 until bounds.height() step STRIP) {
            val rows = min(STRIP, bounds.height() - top)
            frame.getPixels(pixels, 0, width, bounds.left, bounds.top + top, width, rows)
            for (row in 0 until rows) {
                val start = (bounds.top + top + row) * frame.width + bounds.left
                for (x in 0 until width) {
                    val index = row * width + x
                    val alpha = mask[start + x].toInt() and BYTE
                    pixels[index] = if (alpha == 0) 0 else (alpha shl ALPHA_SHIFT) or (pixels[index] and COLOR)
                }
            }
            output.setPixels(pixels, 0, width, 0, top, width, rows)
        }
        return output
    }

    private const val STRIP = 64
    private const val ALPHA_SHIFT = 24
    private const val HALF = 128
    private const val BYTE = 0xFF
    private const val COLOR = 0xFFFFFF
}
