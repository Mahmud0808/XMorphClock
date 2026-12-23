package com.drdisagree.xmorphclock.domain.model

data class FrameArea(val left: Float, val top: Float, val right: Float, val bottom: Float) {

    fun zoomed(scale: Float): FrameArea {
        if (scale <= 1f) return this
        return FrameArea(zoom(left, scale), zoom(top, scale), zoom(right, scale), zoom(bottom, scale))
    }

    private fun zoom(value: Float, scale: Float): Float = (value - CENTER) * scale + CENTER

    private companion object {
        const val CENTER = 0.5f
    }
}
