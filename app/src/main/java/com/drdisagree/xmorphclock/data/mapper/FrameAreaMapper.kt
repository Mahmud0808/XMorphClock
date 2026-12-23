package com.drdisagree.xmorphclock.data.mapper

import com.drdisagree.xmorphclock.domain.model.FrameArea

object FrameAreaMapper {

    fun toText(area: FrameArea): String = listOf(area.left, area.top, area.right, area.bottom).joinToString(SEPARATOR)

    fun fromText(text: String?): FrameArea? {
        val parts = text?.split(SEPARATOR)?.mapNotNull { it.toFloatOrNull() } ?: return null
        if (parts.size != PARTS) return null
        val (left, top, right, bottom) = parts
        return FrameArea(left, top, right, bottom).takeIf { right > left && bottom > top }
    }

    private const val SEPARATOR = ","
    private const val PARTS = 4
}
