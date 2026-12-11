package com.gundil.lifetracking.car

import android.content.Context
import com.gundil.lifetracking.data.Circle
import com.gundil.lifetracking.data.Repository
import com.gundil.lifetracking.data.ServiceLocator
import com.gundil.lifetracking.data.Settings
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

/** The circle the phone app has selected, or the first one. */
@OptIn(ExperimentalCoroutinesApi::class)
fun selectedCircle(context: Context): Flow<Circle?> {
    val repo: Repository = ServiceLocator.repository(context)
    val wanted = Settings(context).selectedCircleId
    return repo.currentUser.flatMapLatest { user ->
        if (user == null) flowOf(null) else repo.circles().map { list -> list.firstOrNull { it.id == wanted } ?: list.firstOrNull() }
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
fun <T> perSelectedCircle(context: Context, block: (Repository, String) -> Flow<List<T>>): Flow<Pair<Circle?, List<T>>> {
    val repo = ServiceLocator.repository(context)
    return selectedCircle(context).flatMapLatest { c ->
        if (c == null) flowOf(null to emptyList()) else block(repo, c.id).map { c to it }
    }
}

