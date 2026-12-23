package com.drdisagree.xmorphclock.data.source.depth

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EdgeSmootherTest {

    private val width = 200
    private val height = 300

    private fun smoothed(inside: (Int, Int) -> Boolean): Array<IntArray> {
        val mask = ByteArray(width * height) { index -> if (inside(index % width, index / width)) 1 else 0 }
        EdgeSmoother(width, height).smooth(mask)
        return Array(height) { y -> IntArray(width) { x -> mask[y * width + x].toInt() and 0xFF } }
    }

    @Test
    fun emptyMaskStaysEmpty() {
        assertTrue(smoothed { _, _ -> false }.all { row -> row.all { it == 0 } })
    }

    @Test
    fun fullMaskStaysSolid() {
        assertTrue(smoothed { _, _ -> true }.all { row -> row.all { it == 255 } })
    }

    @Test
    fun straightEdgeIsTheSameInEveryStrip() {
        val result = smoothed { x, _ -> x < 100 }
        assertTrue(result[0].any { it in 1..254 })
        assertEquals(255, result[0][80])
        assertEquals(0, result[0][110])
        result.forEach { row -> row.forEachIndexed { x, value -> assertEquals(result[0][x].toDouble(), value.toDouble(), 1.0) } }
    }

    @Test
    fun diagonalEdgeHasNoHardSteps() {
        val result = smoothed { x, y -> x * 2 < y }
        for (y in 20 until height - 20) {
            for (x in 1 until width) assertTrue(result[y][x - 1] - result[y][x] < 200)
        }
    }

    @Test
    fun horizontalEdgeOnStripBorderIsSymmetric() {
        val result = smoothed { _, y -> y in 64 until 192 }
        for (offset in 0 until 20) assertEquals(result[64 + offset][50].toDouble(), result[191 - offset][50].toDouble(), 1.0)
        assertEquals(255, result[128][50])
    }

    @Test
    fun thinLineStaysVisible() {
        val result = smoothed { x, _ -> x in 100..101 }
        result.forEach { row -> assertTrue(row.max() > 240) }
    }
}
