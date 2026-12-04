package com.tacresq.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.lifecycle.lifecycleScope
import com.tacresq.app.notifications.PushNotificationTap
import com.tacresq.app.notifications.PushNotificationIdentity
import com.tacresq.app.ui.AppRoot
import com.tacresq.app.ui.theme.TACResQTheme
import com.tacresq.app.ui.theme.ThemeMode
import com.tacresq.app.ui.theme.observeThemeMode
import com.tacresq.app.ui.theme.persistThemeMode
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private var authReturnMessage by androidx.compose.runtime.mutableStateOf<String?>(null)
    private var authRecoveryTokenHash by androidx.compose.runtime.mutableStateOf<String?>(null)
    private var notificationTap by androidx.compose.runtime.mutableStateOf<PushNotificationTap?>(null)

    private companion object {
        const val STATE_NOTIFICATION_ID = "tacresq.state.notification_id"
        const val STATE_NOTIFICATION_ACKNOWLEDGE = "tacresq.state.notification_acknowledge"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        acceptAuthReturn(intent)
        // A new notification launch intent takes precedence over an older saved tap.
        notificationTap = PushNotificationTap.from(intent)
            ?: savedInstanceState?.let { state ->
                state.getString(STATE_NOTIFICATION_ID)
                    ?.takeIf(PushNotificationIdentity::isValidNotificationId)
                    ?.let { id ->
                        PushNotificationTap(
                            id,
                            state.getBoolean(STATE_NOTIFICATION_ACKNOWLEDGE, false),
                        )
                    }
            }
        val container = (application as TacResqApp).container
        val themeModeFlow = observeThemeMode()
        setContent {
            val themeMode by themeModeFlow.collectAsState(initial = ThemeMode.SYSTEM)
            TACResQTheme(themeMode = themeMode) {
                AppRoot(
                    container = container,
                    authReturnMessage = authReturnMessage,
                    onAuthReturnMessageDismissed = { authReturnMessage = null },
                    authRecoveryTokenHash = authRecoveryTokenHash,
                    onAuthRecoveryTokenHashConsumed = { authRecoveryTokenHash = null },
                    notificationTap = notificationTap,
                    onNotificationTapConsumed = { consumeNotificationTap() },
                    themeMode = themeMode,
                    onThemeModeChanged = { mode ->
                        lifecycleScope.launch { persistThemeMode(mode) }
                    },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        acceptAuthReturn(intent)
        notificationTap = PushNotificationTap.from(intent)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        notificationTap?.let {
            outState.putString(STATE_NOTIFICATION_ID, it.notificationId)
            outState.putBoolean(STATE_NOTIFICATION_ACKNOWLEDGE, it.acknowledge)
        }
        super.onSaveInstanceState(outState)
    }

    private fun consumeNotificationTap() {
        notificationTap = null
        intent?.removeExtra(com.tacresq.app.notifications.TacResqFirebaseMessagingService.EXTRA_NOTIFICATION_ID)
        intent?.removeExtra(PushNotificationTap.EXTRA_ACKNOWLEDGE_ALERT)
        if (intent?.data?.scheme == "tacresq" && intent?.data?.host == "notification") {
            intent?.data = null
        }
    }

    /**
     * A deep link is untrusted input. Only the one-time recovery token hash from
     * TACResQ's exact recovery callback is accepted, and it must be redeemed by
     * Supabase Auth before a separate, short-lived recovery session is created.
     * Access/refresh tokens in URL queries or fragments are never accepted.
     *
     * Clear a recognized callback from the launch Intent after parsing it. Android
     * can recreate this Activity with the same Intent; retaining the one-time proof
     * there would cause an already-redeemed link to be replayed and invalidate the
     * locally stored recovery session.
     */
    private fun acceptAuthReturn(intent: Intent?) {
        val callbackUri = intent?.dataString
        authRecoveryTokenHash = AuthCallbackMessage.recoveryTokenHash(callbackUri)
        authReturnMessage = AuthCallbackMessage.from(callbackUri)
        if (authRecoveryTokenHash != null || authReturnMessage != null) {
            intent?.data = null
        }
    }
}
