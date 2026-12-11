package com.gundil.lifetracking.data

import android.content.Context
import com.google.firebase.FirebaseApp

object ServiceLocator {
    @Volatile private var repo: Repository? = null

    fun repository(context: Context): Repository = repo ?: synchronized(this) {
        repo ?: run {
            val firebaseReady = runCatching { FirebaseApp.getApps(context).isNotEmpty() }.getOrDefault(false)
            (if (firebaseReady) FirebaseRepository() else DemoRepository()).also { repo = it }
        }
    }
}
