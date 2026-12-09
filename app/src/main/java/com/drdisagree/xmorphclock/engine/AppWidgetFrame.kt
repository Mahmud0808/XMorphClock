package com.drdisagree.xmorphclock.engine

import android.graphics.RectF
import com.drdisagree.xmorphclock.domain.model.AppWidgetRef

data class AppWidgetFrame(
    val layerId: String,
    val ref: AppWidgetRef,
    val rect: RectF,
    val alpha: Float
)
