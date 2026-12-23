package com.drdisagree.xmorphclock.domain.model

import com.drdisagree.xmorphclock.data.mapper.FrameAreaMapper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FrameAreaTest {

    @Test
    fun textRoundTrip() {
        val area = FrameArea(0.065f, 0.36f, 0.94f, 1f)
        assertEquals(area, FrameAreaMapper.fromText(FrameAreaMapper.toText(area)))
    }

    @Test
    fun brokenTextIsIgnored() {
        assertNull(FrameAreaMapper.fromText(null))
        assertNull(FrameAreaMapper.fromText("1,2,3"))
        assertNull(FrameAreaMapper.fromText("0.5,0,0.5,1"))
    }

    @Test
    fun zoomKeepsTheCentre() {
        assertEquals(FrameArea(-0.5f, 0f, 1.5f, 1f), FrameArea(0f, 0.25f, 1f, 0.75f).zoomed(2f))
        assertEquals(FrameArea(0f, 0f, 1f, 1f), FrameArea(0f, 0f, 1f, 1f).zoomed(1f))
    }
}
