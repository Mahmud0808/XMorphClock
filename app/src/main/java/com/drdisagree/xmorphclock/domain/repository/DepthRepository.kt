package com.drdisagree.xmorphclock.domain.repository

import com.drdisagree.xmorphclock.domain.model.DepthModelState
import com.drdisagree.xmorphclock.domain.model.DepthSettings
import com.drdisagree.xmorphclock.domain.model.DepthStatus
import com.drdisagree.xmorphclock.domain.model.DepthSubject
import kotlinx.coroutines.flow.Flow

interface DepthRepository {
    val settings: Flow<DepthSettings>
    val subject: Flow<DepthSubject?>
    val modelState: Flow<DepthModelState>
    val status: Flow<DepthStatus>
    suspend fun retry()
    suspend fun setEnabled(enabled: Boolean)
    suspend fun setOpacity(opacity: Float)
    suspend fun setWidgetsFront(front: Boolean)
}
