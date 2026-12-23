package com.drdisagree.xmorphclock.data.source.depth

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

class EdgeSmoother(private val width: Int, private val height: Int) {

    private val radius = max(MIN_RADIUS, (max(width, height) / SIDE_PER_RADIUS).roundToInt())
    private val padding = radius * PASSES
    private val capacity = min(STRIP, height) + padding * 2
    private var values = FloatArray(width * capacity)
    private var spare = FloatArray(width * capacity)
    private val peaks = FloatArray(width * capacity)
    private val columns = FloatArray(width)

    fun smooth(mask: ByteArray) {
        val source = ByteArray(width * padding)
        val next = ByteArray(width * padding)
        var top = 0
        while (top < height) {
            val rows = min(STRIP, height - top)
            val total = rows + padding * 2
            load(mask, source, top, total)
            keepRows(mask, next, top + rows)
            if (isUniform(total)) {
                if (values[0] > 0f) mask.fill(SOLID, top * width, (top + rows) * width)
            } else {
                repeat(2) {
                    blurRows(total)
                    blurColumns(total)
                }
                findPeaks(total)
                write(mask, top, rows)
            }
            next.copyInto(source)
            top += rows
        }
    }

    private fun keepRows(mask: ByteArray, into: ByteArray, end: Int) {
        for (row in 0 until padding) {
            val y = (end - padding + row).coerceIn(0, height - 1)
            mask.copyInto(into, row * width, y * width, (y + 1) * width)
        }
    }

    private fun load(mask: ByteArray, above: ByteArray, top: Int, total: Int) {
        for (row in 0 until total) {
            val y = (top - padding + row).coerceIn(0, height - 1)
            val fromAbove = y < top
            val data = if (fromAbove) above else mask
            val start = if (fromAbove) row * width else y * width
            val target = row * width
            for (x in 0 until width) values[target + x] = if (data[start + x].toInt() != 0) 1f else 0f
        }
    }

    private fun isUniform(total: Int): Boolean {
        val first = values[0]
        for (index in 1 until total * width) if (values[index] != first) return false
        return true
    }

    private fun blurRows(total: Int) {
        val size = radius * 2 + 1
        for (row in 0 until total) {
            val start = row * width
            var sum = 0f
            for (offset in -radius..radius) sum += values[start + offset.coerceIn(0, width - 1)]
            for (x in 0 until width) {
                spare[start + x] = sum / size
                sum += values[start + min(x + radius + 1, width - 1)] - values[start + max(x - radius, 0)]
            }
        }
        swap()
    }

    private fun blurColumns(total: Int) {
        val size = radius * 2 + 1
        columns.fill(0f)
        for (offset in -radius..radius) {
            val start = offset.coerceIn(0, total - 1) * width
            for (x in 0 until width) columns[x] += values[start + x]
        }
        for (row in 0 until total) {
            val start = row * width
            val entering = min(row + radius + 1, total - 1) * width
            val leaving = max(row - radius, 0) * width
            for (x in 0 until width) {
                spare[start + x] = columns[x] / size
                columns[x] += values[entering + x] - values[leaving + x]
            }
        }
        swap()
    }

    private fun findPeaks(total: Int) {
        for (row in 0 until total) {
            val start = row * width
            for (x in 0 until width) {
                var peak = 0f
                for (near in max(x - radius, 0)..min(x + radius, width - 1)) peak = max(peak, values[start + near])
                spare[start + x] = peak
            }
        }
        for (row in 0 until total) {
            val start = row * width
            peaks.fill(0f, start, start + width)
            for (near in max(row - radius, 0)..min(row + radius, total - 1)) {
                val from = near * width
                for (x in 0 until width) peaks[start + x] = max(peaks[start + x], spare[from + x])
            }
        }
    }

    private fun write(mask: ByteArray, top: Int, rows: Int) {
        for (row in 0 until rows) {
            val from = (row + padding) * width
            val target = (top + row) * width
            for (x in 0 until width) {
                val level = values[from + x] / max(peaks[from + x], MIN_PEAK)
                val step = ((level - EDGE_START) / (EDGE_END - EDGE_START)).coerceIn(0f, 1f)
                mask[target + x] = (step * step * (3f - 2f * step) * OPAQUE).roundToInt().toByte()
            }
        }
    }

    private fun swap() {
        val previous = values
        values = spare
        spare = previous
    }

    private companion object {
        const val STRIP = 64
        const val PASSES = 3
        const val MIN_RADIUS = 2
        const val SIDE_PER_RADIUS = 800f
        const val EDGE_START = 0.5f
        const val EDGE_END = 0.95f
        const val MIN_PEAK = 0.2f
        const val OPAQUE = 255f
        const val SOLID: Byte = -1
    }
}
