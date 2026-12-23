package com.drdisagree.xmorphclock.domain.usecase

import com.drdisagree.xmorphclock.domain.model.DepthSubject
import com.drdisagree.xmorphclock.domain.repository.DepthRepository
import kotlinx.coroutines.flow.Flow

class ObserveDepthSubjectUseCase(private val repository: DepthRepository) {
    operator fun invoke(): Flow<DepthSubject?> = repository.subject
}
