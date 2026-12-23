package com.drdisagree.xmorphclock.data.repository

import android.graphics.Bitmap
import androidx.core.graphics.scale
import com.drdisagree.xmorphclock.data.source.depth.DepthStore
import com.drdisagree.xmorphclock.data.source.depth.SubjectCutter
import com.drdisagree.xmorphclock.data.source.depth.SubjectSegmenter
import com.drdisagree.xmorphclock.domain.model.DepthModelState
import com.drdisagree.xmorphclock.domain.model.DepthStatus
import com.drdisagree.xmorphclock.domain.model.DepthSubject
import java.nio.ByteBuffer
import java.util.zip.CRC32
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class DepthProcessor(
    private val store: DepthStore,
    private val segmenter: SubjectSegmenter
) {

    private val lock = Mutex()

    suspend fun process(frame: Bitmap?, scale: Float, key: String? = null, force: Boolean = false) = withContext(Dispatchers.Default) {
        lock.withLock {
            if (!store.settings.value.enabled) return@withLock
            val input = frame?.let(::readable) ?: return@withLock store.setStatus(DepthStatus.WAITING)
            val frameKey = key ?: keyOf(input)
            if (!force && frameKey == store.key && !store.isOutdated) {
                store.loadPreview()
                return@withLock
            }
            store.setStatus(DepthStatus.EXTRACTING)
            val subject = extract(input) ?: extractReduced(input)
            when {
                subject != null -> store.save(frameKey, subject, scale)
                segmenter.state.value == DepthModelState.UNAVAILABLE -> {
                    store.clear()
                    store.setStatus(DepthStatus.UNAVAILABLE)
                }
                else -> {
                    store.clear()
                    store.setStatus(DepthStatus.NO_SUBJECT)
                }
            }
        }
    }

    private suspend fun extractReduced(frame: Bitmap): DepthSubject? {
        if (segmenter.state.value != DepthModelState.READY) return null
        return try {
            extract(reduced(frame))
        } catch (_: OutOfMemoryError) {
            null
        }
    }

    private suspend fun extract(frame: Bitmap): DepthSubject? = try {
        segmenter.foreground(frame)?.let { SubjectCutter.cut(frame, it) }
    } catch (_: OutOfMemoryError) {
        null
    }

    private fun readable(bitmap: Bitmap): Bitmap =
        if (bitmap.config == Bitmap.Config.HARDWARE) bitmap.copy(Bitmap.Config.ARGB_8888, false) else bitmap

    private fun reduced(bitmap: Bitmap): Bitmap = bitmap.scale(
        (bitmap.width * REDUCED).roundToInt().coerceAtLeast(1),
        (bitmap.height * REDUCED).roundToInt().coerceAtLeast(1)
    )

    private fun keyOf(bitmap: Bitmap): String {
        val pixels = IntArray(bitmap.width * KEY_ROWS)
        val buffer = ByteBuffer.allocate(pixels.size * Int.SIZE_BYTES)
        val crc = CRC32()
        for (top in 0 until bitmap.height step KEY_ROWS) {
            val rows = min(KEY_ROWS, bitmap.height - top)
            bitmap.getPixels(pixels, 0, bitmap.width, 0, top, bitmap.width, rows)
            buffer.asIntBuffer().put(pixels)
            crc.update(buffer.array(), 0, bitmap.width * rows * Int.SIZE_BYTES)
        }
        return "${bitmap.width}x${bitmap.height}:${crc.value}"
    }

    private companion object {
        const val REDUCED = 0.5f
        const val KEY_ROWS = 64
    }
}
