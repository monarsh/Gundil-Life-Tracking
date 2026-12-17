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
                server.backend == Backend.SUPABASE && server.supabaseUrl.isNotBlank() && server.supabaseKey.isNotBlank() ->
                    com.gundil.lifetracking.data.supabase.SupabaseRepository(context.applicationContext, server.supabaseUrl, server.supabaseKey)
                firebaseReady -> FirebaseRepository()
                else -> DemoRepository()
            }.also {
                repo = it
                if (it !is FirebaseRepository && firebaseReady) PushTokens.stopFirebase(context.applicationContext)
            }
        }
    }
}
