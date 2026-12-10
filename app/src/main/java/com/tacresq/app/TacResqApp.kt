package com.tacresq.app

import android.app.Application
import com.google.firebase.FirebaseApp
import com.tacresq.app.data.sync.OfflineSyncScheduler
import com.tacresq.app.notifications.PushNotificationChannels

class TacResqApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        if (BuildConfig.FIREBASE_REQUIRED) {
            try {
                // FirebaseInitProvider runs before Application.onCreate and reads the
                // resources generated from the release google-services.json file.
                FirebaseApp.getInstance()
            } catch (failure: IllegalStateException) {
                throw IllegalStateException(
                    "TACResQ production builds require a valid Firebase Android configuration.",
                    failure,
                )
            }
        }
        container = AppContainer(this)
        PushNotificationChannels.ensure(this)
        OfflineSyncScheduler.ensureScheduled(this)
    }

    override fun onTerminate() {
        if (::container.isInitialized) container.close()
        super.onTerminate()
    }
}
