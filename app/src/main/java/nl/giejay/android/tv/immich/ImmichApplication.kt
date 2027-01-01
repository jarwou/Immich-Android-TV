/*
 * Copyright 2020 Google LLC
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package nl.giejay.android.tv.immich

import android.app.Application
import android.content.Context
import android.util.Log
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import com.google.firebase.FirebaseApp
import com.google.firebase.crashlytics.FirebaseCrashlytics
import dagger.hilt.android.HiltAndroidApp
import nl.giejay.android.tv.immich.homescreenchannels.HomeScreenChannelManager
import nl.giejay.android.tv.immich.shared.prefs.DEBUG_MODE
import nl.giejay.android.tv.immich.shared.prefs.PreferenceManager
import nl.giejay.android.tv.immich.shared.prefs.USER_ID
import timber.log.Timber
import java.util.UUID


/**
 * Initializes libraries, such as Timber, and sets up application wide settings.
 */
@HiltAndroidApp
class ImmichApplication : Application() {

    override fun onCreate() {
        super.onCreate()

        // AppContextInitializer (initOrder set higher than Firebase's) sets this first;
        // kept as a cheap no-op for direct Application construction.
        appContext = this
        PreferenceManager.init(this)

        when {
            BuildConfig.DEBUG -> Timber.plant(Timber.DebugTree())
            BuildConfig.BUILD_TYPE == "optimizedTest" -> Timber.plant(LocalPlaybackDiagnosticsTree())
            else -> Timber.plant(CrashReportingTree())
        }

        var userId = PreferenceManager.get(USER_ID)
        if (userId.isBlank()) {
            userId = UUID.randomUUID().toString()
            PreferenceManager.save(USER_ID, userId)
        }
        if (FirebaseApp.getApps(this).isNotEmpty()) {
            FirebaseCrashlytics.getInstance().setUserId(userId)
        }

        HomeScreenChannelManager.initSubscriptions()
        ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) {
                HomeScreenChannelManager.scheduleRefresh("app_foreground", force = false)
            }
        })
    }

    companion object {
        var appContext: Context? = null
    }

    // Keep just the playback diagnostics needed for regression tests instead of verbose debug logs.
    private class LocalPlaybackDiagnosticsTree : Timber.Tree() {
        override fun isLoggable(tag: String?, priority: Int): Boolean =
            isLocalPlaybackDiagnosticLog(tag, priority)

        override fun log(priority: Int, tag: String?, message: String, t: Throwable?) {
            Log.println(priority, tag ?: "ImmichTV", message)
        }
    }

    private class CrashReportingTree : Timber.Tree() {
        val instance = FirebaseCrashlytics.getInstance()

        override fun log(priority: Int, tag: String?, message: String, t: Throwable?) {
            if (priority == Log.VERBOSE || (priority == Log.DEBUG && !PreferenceManager.get(DEBUG_MODE))) {
                return
            }
            instance.log("$tag : $message")
            if (t != null) {
                instance.recordException(t)
            } else if (priority == Log.ERROR) {
                instance.recordException(UnknownError(message))
            }
        }
    }
}

/** Keep optimized-test diagnostics useful without sending unrelated debug logs to logcat. */
internal fun isLocalPlaybackDiagnosticLog(tag: String?, priority: Int): Boolean =
    priority >= Log.WARN || when (tag) {
        "VideoPlaybackSource", "SlideshowPreload", "VideoStartup", "LandscapeRotation" -> true
        else -> false
    }
