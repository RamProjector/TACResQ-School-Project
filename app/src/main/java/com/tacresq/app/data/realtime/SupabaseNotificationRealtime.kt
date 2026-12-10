package com.tacresq.app.data.realtime

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.tacresq.app.AppConfig
import com.tacresq.app.data.repo.TokenHolder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/**
 * Minimal Supabase Realtime v1 client for a private, user-scoped broadcast topic.
 * Broadcast payloads are hints only; the notification RPC remains authoritative.
 */
class SupabaseNotificationRealtime(
    private val tokenHolder: TokenHolder,
    private val userIdProvider: () -> Long?,
    private val scope: CoroutineScope,
) : NotificationRealtime {
    private val _state = MutableStateFlow(RealtimeConnectionState.FALLBACK_SYNC)
    override val state: StateFlow<RealtimeConnectionState> = _state
    private val _notificationHints = MutableSharedFlow<Unit>(extraBufferCapacity = 8)
    override val notificationHints: SharedFlow<Unit> = _notificationHints
    private val _responderLocationHints = MutableSharedFlow<Unit>(replay = 1, extraBufferCapacity = 16)
    override val responderLocationHints: SharedFlow<Unit> = _responderLocationHints
    private val client = OkHttpClient.Builder()
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .build()
    private val ref = AtomicLong(0)
    private var socket: WebSocket? = null
    private var heartbeatJob: Job? = null
    private var reconnectJob: Job? = null
    private var stopped = true
    private var retryCount = 0
    private var activeProfileId: Long? = null

    override fun start() {
        val requestedProfileId = userIdProvider()
        if (activeProfileId != null && activeProfileId != requestedProfileId) {
            // A new authenticated account must get a new socket identity and join ref.
            stop()
        }
        activeProfileId = requestedProfileId
        stopped = false
        reconnectJob?.cancel()
        connectSafely(isReconnect = false)
    }

    /**
     * Socket URL/request construction can fail synchronously before OkHttp invokes
     * its listener. Keep that failure inside the transport so opening the inbox
     * can continue through its authenticated HTTP refresh fallback.
     */
    private fun connectSafely(isReconnect: Boolean) {
        try {
            connect(isReconnect)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: IllegalArgumentException) {
            socket = null
            heartbeatJob?.cancel()
            heartbeatJob = null
            _state.value = RealtimeConnectionState.FALLBACK_SYNC
        } catch (_: Exception) {
            socket = null
            heartbeatJob?.cancel()
            heartbeatJob = null
            _state.value = RealtimeConnectionState.FALLBACK_SYNC
            scheduleReconnect()
        }
    }

    override fun stop() {
        stopped = true
        reconnectJob?.cancel()
        heartbeatJob?.cancel()
        reconnectJob = null
        heartbeatJob = null
        socket?.close(1000, "monitor stopped")
        socket = null
        activeProfileId = null
        _state.value = RealtimeConnectionState.FALLBACK_SYNC
    }

    private fun connect(isReconnect: Boolean) {
        if (stopped || socket != null) return
        val token = tokenHolder.value?.takeIf { it.isNotBlank() }
        val profileId = activeProfileId
        if (token == null || profileId == null || userIdProvider() != profileId) {
            _state.value = RealtimeConnectionState.UNAVAILABLE
            return
        }
        _state.value = if (isReconnect) RealtimeConnectionState.RECONNECTING else RealtimeConnectionState.CONNECTING
        // Bind the socket to the profile identity used at connection time. A later
        // account switch must never retarget token refresh onto a different topic.
        val channelTopic = "user:$profileId"
        val url = AppConfig.SUPABASE_URL.toHttpUrl().newBuilder()
            .addPathSegments("realtime/v1/websocket")
            .addQueryParameter("apikey", AppConfig.SUPABASE_PUBLISHABLE_KEY)
            .addQueryParameter("vsn", "1.0.0")
            .build()
        socket = client.newWebSocket(
            Request.Builder().url(url).build(),
            Listener(token, profileId, channelTopic),
        )
    }

    private fun scheduleReconnect(failedSocket: WebSocket? = socket) {
        if (stopped) return
        // Detach and cancel the failed transport before scheduling its replacement.
        // This prevents a rejected join or stale socket from overlapping a new one.
        if (failedSocket != null) {
            if (socket === failedSocket) socket = null
            failedSocket.cancel()
        }
        heartbeatJob?.cancel()
        heartbeatJob = null
        if (reconnectJob?.isActive == true) return
        retryCount = (retryCount + 1).coerceAtMost(6)
        val delayMs = (1_000L shl (retryCount - 1)).coerceAtMost(30_000L)
        _state.value = RealtimeConnectionState.RECONNECTING
        reconnectJob = scope.launch(Dispatchers.IO) {
            delay(delayMs)
            reconnectJob = null
            if (!stopped) connectSafely(isReconnect = true)
        }
    }

    private fun sendJoin(webSocket: WebSocket, token: String, channelTopic: String): String {
        // Supabase Realtime v1 requires the channel's join_ref on phx_join and
        // subsequent channel-scoped messages. Reuse the join ref as the join
        // request ref so its phx_reply can be correlated without heartbeat noise.
        val joinRef = ref.incrementAndGet().toString()
        val config = JsonObject().apply {
            add("broadcast", JsonObject().apply {
                addProperty("ack", false)
                addProperty("self", false)
            })
            add("presence", JsonObject().apply { addProperty("enabled", false) })
            addProperty("private", true)
        }
        val payload = JsonObject().apply {
            add("config", config)
            addProperty("access_token", token)
        }
        webSocket.send(
            message(
                topic = channelTopic,
                event = "phx_join",
                payload = payload,
                joinRef = joinRef,
                messageRef = joinRef,
            ),
        )
        return joinRef
    }

    private fun startHeartbeat(webSocket: WebSocket, listener: Listener) {
        heartbeatJob?.cancel()
        heartbeatJob = scope.launch(Dispatchers.IO) {
            try {
                while (!stopped && socket === webSocket) {
                    // Leave scheduling/network margin under Supabase's 25-second limit.
                    delay(20_000L)
                    listener.refreshAccessToken(webSocket)
                    webSocket.send(message("phoenix", "heartbeat", JsonObject()))
                }
            } catch (_: CancellationException) {
                // Service stop or socket replacement is expected.
            }
        }
    }

    private fun message(
        topic: String,
        event: String,
        payload: JsonObject,
        joinRef: String? = null,
        messageRef: String = ref.incrementAndGet().toString(),
    ): String = JsonObject().apply {
        addProperty("topic", topic)
        addProperty("event", event)
        add("payload", payload)
        addProperty("ref", messageRef)
        // Heartbeats are connection-scoped and intentionally carry a JSON null join_ref.
        addProperty("join_ref", joinRef)
    }.toString()

    private fun quote(value: String): String =
        com.google.gson.Gson().toJson(value)

    private inner class Listener(
        initialToken: String,
        private val profileId: Long,
        private val channelTopic: String,
    ) : WebSocketListener() {
        @Volatile
        private var token: String = initialToken

        @Volatile
        private var joinRef: String? = null

        fun refreshAccessToken(webSocket: WebSocket) {
            // Never send a newly authenticated account's JWT on a socket opened
            // for the previous profile. The service will stop that listener.
            if (userIdProvider() != profileId) return
            val latestToken = tokenHolder.value?.takeIf { it.isNotBlank() } ?: return
            if (latestToken == token) return
            val activeJoinRef = joinRef ?: return
            val payload = JsonObject().apply { addProperty("access_token", latestToken) }
            if (webSocket.send(
                    message(
                        topic = channelTopic,
                        event = "access_token",
                        payload = payload,
                        joinRef = activeJoinRef,
                    ),
                )
            ) {
                token = latestToken
            }
        }

        override fun onOpen(webSocket: WebSocket, response: okhttp3.Response) {
            if (stopped || socket !== webSocket || userIdProvider() != profileId) {
                webSocket.close(1000, "monitor stopped, replaced, or account changed")
                return
            }
            tokenHolder.value?.takeIf { it.isNotBlank() }?.let { token = it }
            joinRef = sendJoin(webSocket, token, channelTopic)
            startHeartbeat(webSocket, this)
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            if (stopped || socket !== webSocket) return
            val message = runCatching { JsonParser.parseString(text).asJsonObject }.getOrNull() ?: return
            when (message.get("event")?.asString) {
                "phx_reply" -> {
                    // Only the correlated channel-join reply establishes subscription.
                    // Heartbeat replies have their own refs and must not mark the
                    // private channel connected or trigger a false inbox reconciliation.
                    val activeJoinRef = joinRef ?: return
                    if (
                        message.get("ref")?.asString != activeJoinRef ||
                        message.get("join_ref")?.asString != activeJoinRef ||
                        message.get("topic")?.asString != channelTopic
                    ) return
                    val status = message.getAsJsonObject("payload")?.get("status")?.asString
                    if (status == "ok") {
                        retryCount = 0
                        _state.value = RealtimeConnectionState.CONNECTED
                        // A successful initial join or reconnect is not proof that
                        // events sent while offline were received. Reconcile from
                        // the authenticated inbox RPC immediately after subscription.
                        _notificationHints.tryEmit(Unit)
                        // Reconcile location state after initial join and reconnect; events
                        // missed while disconnected are never treated as durable state.
                        _responderLocationHints.tryEmit(Unit)
                    } else if (status == "error") {
                        _state.value = RealtimeConnectionState.ERROR
                        scheduleReconnect(webSocket)
                    }
                }
                "phx_error" -> {
                    _state.value = RealtimeConnectionState.ERROR
                    scheduleReconnect(webSocket)
                }
                "phx_close" -> {
                    _state.value = RealtimeConnectionState.RECONNECTING
                    scheduleReconnect(webSocket)
                }
                "system" -> {
                    val status = message.getAsJsonObject("payload")?.get("status")?.asString
                    if (status == "error") _state.value = RealtimeConnectionState.ERROR
                }
                "broadcast" -> {
                    val payload = message.getAsJsonObject("payload") ?: return
                    when (payload.get("event")?.asString) {
                        "notification_created" -> {
                            val hint = payload.getAsJsonObject("payload") ?: return
                            if (hint.get("notification_id")?.asLong ?: 0L > 0L &&
                                hint.get("event_type")?.asString in setOf(
                                    "incident_assigned",
                                    "incident_status_changed",
                                    "incident_message",
                                    "incident_request_updated",
                                    "incident_cancelled",
                                    "incident_request_created",
                                )
                            ) {
                                _notificationHints.tryEmit(Unit)
                            }
                        }
                        "responder_location_updated" -> {
                            val hint = payload.getAsJsonObject("payload") ?: return
                            // The payload intentionally contains no coordinates. The
                            // dispatcher reloads authorized locations through the RPC.
                            if ((hint.get("incident_id")?.asLong ?: 0L) > 0L &&
                                (hint.get("responder_user_id")?.asLong ?: 0L) > 0L &&
                                (hint.get("location_log_id")?.asLong ?: 0L) > 0L
                            ) {
                                _responderLocationHints.tryEmit(Unit)
                            }
                        }
                    }
                }
            }
        }

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            if (socket !== webSocket) return
            scheduleReconnect(webSocket)
        }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: okhttp3.Response?) {
            if (socket !== webSocket) return
            _state.value = RealtimeConnectionState.ERROR
            scheduleReconnect(webSocket)
        }
    }
}
