package com.gundil.lifetracking.data

import android.content.Context
import com.google.firebase.FirebaseApp

object ServiceLocator {
    @Volatile private var repo: Repository? = null

    fun repository(context: Context): Repository = repo ?: synchronized(this) {
        repo ?: run {
            val server = ServerConfig(context)
            val firebaseReady = runCatching { FirebaseApp.getApps(context).isNotEmpty() }.getOrDefault(false)
            when {
                server.backend == Backend.POCKETBASE && server.url.isNotBlank() ->
                    com.gundil.lifetracking.data.pocketbase.PocketBaseRepository(context.applicationContext, server.url)
                firebaseReady -> FirebaseRepository()
                else -> DemoRepository()
            }.also { repo = it }
        }
    }
}
