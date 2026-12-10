package com.tacresq.app.data.local

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.google.gson.Gson
import com.tacresq.app.data.model.Session
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.flow.onEach
import java.io.IOException
import java.io.File
import kotlinx.coroutines.delay
import java.security.KeyStore
import java.util.UUID
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

private val Context.sessionDataStore by preferencesDataStore(name = "tacresq_session")

internal const val REQUESTER_STATUS_CACHE_MAX_AGE_MILLIS = 24L * 60L * 60L * 1000L

internal fun isRequesterStatusCacheFresh(cachedAtEpochMillis: Long, nowEpochMillis: Long): Boolean =
    nowEpochMillis >= cachedAtEpochMillis && nowEpochMillis - cachedAtEpochMillis <= REQUESTER_STATUS_CACHE_MAX_AGE_MILLIS

/**
 * Persists the session encrypted with an AES-GCM key held by Android Keystore.
 *
 * Existing plaintext sessions cannot be migrated safely without reading them. They are treated
 * as signed out after this update; users must sign in again. If Keystore decryption fails, the
 * session is not restored rather than falling back to plaintext.
 */
class SessionStore(
    private val context: Context,
    private val persistSessions: Boolean = true,
    private val dataStore: DataStore<Preferences> = context.sessionDataStore,
) {
    private val gson = Gson()
    private val inMemorySession = MutableStateFlow<Session?>(null)
    private val sessionReadRetrySignal = MutableStateFlow(0)
    val sessionReadError = MutableStateFlow(false)
    val sessionReadLoading = MutableStateFlow(persistSessions)
    private val encryptedSessionKey = stringPreferencesKey("encrypted_session_v1")
    private val encryptedRecoverySessionKey = stringPreferencesKey("encrypted_password_recovery_session_v1")
    private val pendingIncidentEnvelopeKey = stringPreferencesKey("pending_incident_envelope_v1")
    private val pendingChatMessageKey = stringPreferencesKey("pending_chat_message_v1")
    private val pendingChatImageKey = stringPreferencesKey("pending_chat_image_v1")
    private val pendingResponderLocationKey = stringPreferencesKey("pending_responder_location_v1")
    private val encryptedRequesterDraftKey = stringPreferencesKey("requester_draft_v1")
    private val encryptedRequesterIncidentsKey = stringPreferencesKey("requester_incidents_v1")
    private val encryptedPendingRequesterMediaKey = stringPreferencesKey("pending_requester_media_v1")
    private val pendingIncidentMutex = Mutex()
    private val pendingChatMessageMutex = Mutex()
    private val pendingResponderLocationMutex = Mutex()
    private val requesterDraftMutex = Mutex()
    private val requesterIncidentsMutex = Mutex()
    private val pendingRequesterMediaMutex = Mutex()
    // Fake/test API mode must never write pending SOS state into the real app's DataStore.
    private var inMemoryRecoverySession: RecoverySession? = null
    private var inMemoryPendingIncident: PendingIncidentSubmission? = null
    private var inMemoryPendingChatMessage: PendingChatMessage? = null
    private var inMemoryPendingChatImage: PendingChatImage? = null
    private var inMemoryPendingResponderLocation: PendingResponderLocation? = null
    private var inMemoryRequesterDraft: RequesterDraft? = null
    private var inMemoryRequesterIncidents: CachedRequesterIncidents? = null
    private var inMemoryPendingRequesterMedia: PendingRequesterMedia? = null

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val session: Flow<Session?> = if (persistSessions) {
        sessionReadRetrySignal.flatMapLatest {
            dataStore.data
                // Retry transient storage failures, but bound the retry window so startup can
                // expose a recoverable error instead of remaining on an endless loading screen.
                .retryWhen { cause, attempt ->
                    if (shouldRetrySessionStoreRead(cause, attempt)) {
                        delay(sessionStoreReadRetryDelayMillis(attempt))
                        true
                    } else {
                        false
                    }
                }
                .onEach { prefs ->
                    // Remove pre-encryption credentials as soon as this store is first read,
                    // not only after the user signs in successfully again.
                    if (prefs.contains(stringPreferencesKey("token")) ||
                        prefs.contains(stringPreferencesKey("user_json"))
                    ) {
                        dataStore.edit { current ->
                            current.remove(stringPreferencesKey("token"))
                            current.remove(stringPreferencesKey("user_json"))
                        }
                    }
                }
                .map { prefs ->
                    prefs[encryptedSessionKey]
                        ?.let { encrypted -> runCatching { decrypt(encrypted) }.getOrNull() }
                        ?.let { json -> runCatching { gson.fromJson(json, Session::class.java) }.getOrNull() }
                }
                .onEach {
                    sessionReadError.value = false
                    sessionReadLoading.value = false
                }
                .catch { cause ->
                    // Cancellation is control flow, not a restore failure. Surface other
                    // storage exceptions too, so an unexpected provider/security error cannot
                    // strand the app on the initial loading state.
                    if (cause is kotlinx.coroutines.CancellationException) throw cause
                    if (cause is Exception) {
                        sessionReadError.value = true
                        sessionReadLoading.value = false
                        emit(null)
                    } else {
                        throw cause
                    }
                }
        }
    } else {
        inMemorySession
    }

    /** Retry restoring the saved session after a recoverable DataStore read failure. */
    fun retrySessionRead() {
        sessionReadError.value = false
        sessionReadLoading.value = true
        sessionReadRetrySignal.value += 1
    }

    suspend fun save(session: Session) {
        if (!persistSessions) {
            inMemorySession.value = session
            inMemoryRecoverySession = null
            return
        }
        val encrypted = encrypt(gson.toJson(session))
        dataStore.edit { prefs ->
            // Remove legacy plaintext token/user preferences if present.
            prefs.remove(stringPreferencesKey("token"))
            prefs.remove(stringPreferencesKey("user_json"))
            prefs.remove(encryptedRecoverySessionKey)
            prefs[encryptedSessionKey] = encrypted
        }
    }

    data class RecoverySession(
        val accessToken: String,
        val expiresAtEpochMillis: Long,
    )

    /** Recovery credentials are isolated from the signed-in app session and encrypted with Android Keystore. */
    suspend fun saveRecoverySession(session: RecoverySession) {
        require(session.accessToken.isNotBlank())
        require(session.expiresAtEpochMillis > System.currentTimeMillis())
        if (!persistSessions) {
            inMemoryRecoverySession = session
            return
        }
        val encrypted = encrypt(gson.toJson(session))
        dataStore.edit { prefs ->
            prefs.remove(encryptedSessionKey)
            prefs[encryptedRecoverySessionKey] = encrypted
        }
    }

    suspend fun getRecoverySession(nowEpochMillis: Long = System.currentTimeMillis()): RecoverySession? {
        val session = if (!persistSessions) {
            inMemoryRecoverySession
        } else {
            val encoded = dataStore.data.first()[encryptedRecoverySessionKey] ?: return null
            runCatching { gson.fromJson(decrypt(encoded), RecoverySession::class.java) }.getOrNull()
        }
        if (session == null || session.accessToken.isBlank() || session.expiresAtEpochMillis <= nowEpochMillis) {
            clearRecoverySession()
            return null
        }
        return session
    }

    suspend fun clearRecoverySession() {
        if (!persistSessions) {
            inMemoryRecoverySession = null
            return
        }
        dataStore.edit { prefs -> prefs.remove(encryptedRecoverySessionKey) }
    }

    data class PendingIncidentSubmission(
        val requestId: String,
        val fingerprint: String,
        val payloadJson: String,
        val ownerUserId: Long? = null,
    )

    data class PendingChatMessage(val incidentId: Long, val message: String, val clientMessageId: String, val ownerUserId: Long)

    /**
     * Stores only retry identity and a content digest, never image bytes. The user must
     * reselect the exact same image after process death before an uncertain upload is retried.
     */
    data class PendingChatImage(
        val incidentId: Long,
        val caption: String,
        val clientMessageId: String,
        val mimeType: String,
        val sha256: String,
        val ownerUserId: Long,
    )

    /** One encrypted latest-fix slot; older unsent points are coalesced, never replayed as live. */
    data class PendingResponderLocation(
        val clientEventId: String,
        val incidentId: Long,
        val ownerUserId: Long,
        val latitude: Double,
        val longitude: Double,
        val accuracyM: Float?,
        val capturedAtEpochMillis: Long,
        val queuedAtEpochMillis: Long = System.currentTimeMillis(),
    )


    /** Persist the newest responder fix before network I/O. */
    suspend fun savePendingResponderLocation(record: PendingResponderLocation): PendingResponderLocation =
        pendingResponderLocationMutex.withLock {
            require(record.incidentId > 0L && record.ownerUserId > 0L)
            UUID.fromString(record.clientEventId)
            require(record.latitude.isFinite() && record.latitude in -90.0..90.0)
            require(record.longitude.isFinite() && record.longitude in -180.0..180.0)
            require(record.accuracyM == null || (record.accuracyM.isFinite() && record.accuracyM in 0f..100000f))
            val now = System.currentTimeMillis()
            require(record.capturedAtEpochMillis in (now - 14L * 60L * 1000L)..(now + 5L * 60L * 1000L)) {
                "Responder location is outside the safe retry window."
            }
            if (!persistSessions) {
                inMemoryPendingResponderLocation = record
                return@withLock record
            }
            dataStore.edit { prefs -> prefs[pendingResponderLocationKey] = encrypt(gson.toJson(record)) }
            record
        }

    /** Clear only the matching event so an older completion cannot erase a newer queued fix. */
    suspend fun clearPendingResponderLocation(clientEventId: String) =
        pendingResponderLocationMutex.withLock {
            UUID.fromString(clientEventId)
            if (!persistSessions) {
                if (inMemoryPendingResponderLocation?.clientEventId == clientEventId) inMemoryPendingResponderLocation = null
                return@withLock
            }
            dataStore.edit { prefs ->
                val encoded = prefs[pendingResponderLocationKey] ?: return@edit
                val saved = runCatching { gson.fromJson(decrypt(encoded), PendingResponderLocation::class.java) }.getOrNull()
                if (saved?.clientEventId == clientEventId) prefs.remove(pendingResponderLocationKey)
            }
        }

    suspend fun clearPendingResponderLocationForIncident(incidentId: Long) =
        pendingResponderLocationMutex.withLock {
            require(incidentId > 0L)
            if (!persistSessions) {
                if (inMemoryPendingResponderLocation?.incidentId == incidentId) inMemoryPendingResponderLocation = null
                return@withLock
            }
            dataStore.edit { prefs ->
                val encoded = prefs[pendingResponderLocationKey] ?: return@edit
                val saved = runCatching { gson.fromJson(decrypt(encoded), PendingResponderLocation::class.java) }.getOrNull()
                if (saved?.incidentId == incidentId) prefs.remove(pendingResponderLocationKey)
            }
        }

    data class RequesterDraft(
        val ownerUserId: Long,
        val type: String? = null,
        val description: String = "",
        val locationNotes: String = "",
        val savedAtEpochMillis: Long = System.currentTimeMillis(),
    )

    enum class RequesterDraftField { INCIDENT_TYPE, DESCRIPTION, LOCATION_NOTES }

    data class CachedRequesterIncidents(
        val ownerUserId: Long,
        val statusesJson: String?,
        val cachedAtEpochMillis: Long = System.currentTimeMillis(),
    )

    data class PendingRequesterMediaFile(
        val clientUploadId: String,
        val displayName: String,
        val mimeType: String,
        val sizeBytes: Long,
        val filePath: String,
    )

    data class PendingRequesterMedia(
        val incidentId: Long,
        val ownerUserId: Long,
        val attachments: List<PendingRequesterMediaFile>,
        val savedAtEpochMillis: Long = System.currentTimeMillis(),
    )

    class PendingIncidentConflictException(
        message: String = "An earlier SOS submission is still unresolved. Retry it with the original details before creating another SOS."
    ) : IllegalStateException(message)

    private fun requirePendingOwner(saved: PendingIncidentSubmission, ownerUserId: Long) {
        if (saved.ownerUserId != ownerUserId) {
            val message = if (saved.ownerUserId == null) {
                "An older saved SOS has no verified requester owner. Contact dispatch before creating another request; this account cannot safely retry or discard it."
            } else {
                "A saved SOS belongs to a different requester account on this device. Sign in with the original requester account to resolve it; this account cannot send or discard that request."
            }
            throw PendingIncidentConflictException(message)
        }
    }

    /** Persist the exact payload and key together; never overwrite an ambiguous submission. */
    suspend fun getOrCreatePendingIncident(
        fingerprint: String,
        payloadJson: String,
        ownerUserId: Long,
    ): PendingIncidentSubmission = pendingIncidentMutex.withLock {
        require(ownerUserId > 0L) { "A signed-in requester account is required to save an SOS." }
        if (!persistSessions) {
            val saved = inMemoryPendingIncident
            if (saved != null) {
                requirePendingOwner(saved, ownerUserId)
                if (saved.fingerprint != fingerprint) throw PendingIncidentConflictException()
                return@withLock saved
            }
            return@withLock PendingIncidentSubmission(UUID.randomUUID().toString(), fingerprint, payloadJson, ownerUserId)
                .also { inMemoryPendingIncident = it }
        }
        var submission: PendingIncidentSubmission? = null
        dataStore.edit { prefs ->
            val hasSavedEnvelope = prefs.contains(pendingIncidentEnvelopeKey)
            val saved = prefs[pendingIncidentEnvelopeKey]?.let { encoded ->
                runCatching { gson.fromJson(decrypt(encoded), PendingIncidentSubmission::class.java) }
                    .getOrElse { throw PendingIncidentConflictException() }
            }
            if (hasSavedEnvelope && saved == null) throw PendingIncidentConflictException()
            if (saved != null) {
                requirePendingOwner(saved, ownerUserId)
                if (saved.fingerprint != fingerprint) throw PendingIncidentConflictException()
                submission = saved
            } else {
                val legacyId = prefs[stringPreferencesKey("pending_incident_request_id")]
                val legacyFingerprint = prefs[stringPreferencesKey("pending_incident_fingerprint")]
                if (!legacyId.isNullOrBlank() || !legacyFingerprint.isNullOrBlank()) {
                    throw PendingIncidentConflictException(
                        "An older saved SOS has no verified requester owner. Contact dispatch before creating another request."
                    )
                }
                val created = PendingIncidentSubmission(UUID.randomUUID().toString(), fingerprint, payloadJson, ownerUserId)
                prefs[pendingIncidentEnvelopeKey] = encrypt(gson.toJson(created))
                prefs.remove(stringPreferencesKey("pending_incident_request_id"))
                prefs.remove(stringPreferencesKey("pending_incident_fingerprint"))
                submission = created
            }
        }
        checkNotNull(submission)
    }

    /** Returns the saved submission so the UI can retry it without rebuilding from current GPS/form state. */
    suspend fun getPendingIncidentSubmission(ownerUserId: Long): PendingIncidentSubmission? = pendingIncidentMutex.withLock {
        require(ownerUserId > 0L) { "A signed-in requester account is required to restore an SOS." }
        if (!persistSessions) {
            val saved = inMemoryPendingIncident ?: return@withLock null
            requirePendingOwner(saved, ownerUserId)
            return@withLock saved
        }
        val prefs = dataStore.data.first()
        val encoded = prefs[pendingIncidentEnvelopeKey] ?: return@withLock null
        val saved = runCatching { gson.fromJson(decrypt(encoded), PendingIncidentSubmission::class.java) }
            .getOrElse { throw PendingIncidentConflictException() }
            ?: throw PendingIncidentConflictException()
        requirePendingOwner(saved, ownerUserId)
        saved
    }

    suspend fun clearPendingIncidentRequestId(requestId: String, ownerUserId: Long) {
        pendingIncidentMutex.withLock {
            if (!persistSessions) {
                val saved = inMemoryPendingIncident
                if (saved?.requestId == requestId) {
                    requirePendingOwner(saved, ownerUserId)
                    inMemoryPendingIncident = null
                }
                return@withLock
            }
            dataStore.edit { prefs ->
                val saved = prefs[pendingIncidentEnvelopeKey]?.let { encoded -> runCatching { gson.fromJson(decrypt(encoded), PendingIncidentSubmission::class.java) }.getOrNull() }
                if (saved?.requestId == requestId) {
                    requirePendingOwner(saved, ownerUserId)
                    prefs.remove(pendingIncidentEnvelopeKey)
                }
            }
        }
    }

    /** Stores one uncertain text send before network I/O; the record is encrypted and account-bound. */
    suspend fun savePendingChatMessage(record: PendingChatMessage): Unit = pendingChatMessageMutex.withLock {
        require(record.incidentId > 0L && record.ownerUserId > 0L)
        require(record.message == record.message.trim() && record.message.length in 1..2000)
        UUID.fromString(record.clientMessageId)
        fun verify(saved: PendingChatMessage) {
            if (saved.ownerUserId != record.ownerUserId) throw PendingIncidentConflictException("A pending chat message belongs to another account on this device.")
            if (saved != record) throw PendingIncidentConflictException("Resolve the earlier unconfirmed message in its original incident before sending different content.")
        }
        if (!persistSessions) {
            if (inMemoryPendingChatImage != null) {
                throw PendingIncidentConflictException("An image message is awaiting confirmation. Resolve it before sending another message.")
            }
            val saved = inMemoryPendingChatMessage
            if (saved != null) verify(saved) else inMemoryPendingChatMessage = record
            return@withLock
        }
        dataStore.edit { prefs ->
            if (prefs.contains(pendingChatImageKey)) {
                throw PendingIncidentConflictException("An image message is awaiting confirmation. Resolve it before sending another message.")
            }
            val encoded = prefs[pendingChatMessageKey]
            if (encoded != null) {
                val saved = runCatching { gson.fromJson(decrypt(encoded), PendingChatMessage::class.java) }
                    .getOrElse { throw PendingIncidentConflictException("The saved chat message could not be restored safely.") }
                    ?: throw PendingIncidentConflictException("The saved chat message could not be restored safely.")
                verify(saved)
            } else {
                prefs[pendingChatMessageKey] = encrypt(gson.toJson(record))
            }
        }
    }

    suspend fun savePendingChatImage(record: PendingChatImage): Unit = pendingChatMessageMutex.withLock {
        require(record.incidentId > 0L && record.ownerUserId > 0L)
        require(record.caption == record.caption.trim() && record.caption.length <= 2000)
        require(record.mimeType in setOf("image/jpeg", "image/png", "image/webp"))
        require(record.sha256.matches(Regex("^[a-f0-9]{64}$")))
        UUID.fromString(record.clientMessageId)
        if (!persistSessions) {
            if (inMemoryPendingChatMessage != null) throw PendingIncidentConflictException("A text message is awaiting confirmation. Resolve it before sending an image.")
            val saved = inMemoryPendingChatImage
            if (saved != null && saved != record) throw PendingIncidentConflictException("Resolve the earlier unconfirmed image before sending different content.")
            inMemoryPendingChatImage = record
            return@withLock
        }
        dataStore.edit { prefs ->
            if (prefs.contains(pendingChatMessageKey)) {
                throw PendingIncidentConflictException("A text message is awaiting confirmation. Resolve it before sending an image.")
            }
            val encoded = prefs[pendingChatImageKey]
            if (encoded != null) {
                val saved = runCatching { gson.fromJson(decrypt(encoded), PendingChatImage::class.java) }
                    .getOrElse { throw PendingIncidentConflictException("The saved image retry could not be restored safely.") }
                    ?: throw PendingIncidentConflictException("The saved image retry could not be restored safely.")
                if (saved.ownerUserId != record.ownerUserId) throw PendingIncidentConflictException("A pending image belongs to another account on this device.")
                if (saved != record) throw PendingIncidentConflictException("Resolve the earlier unconfirmed image in its original incident before sending different content.")
            } else {
                prefs[pendingChatImageKey] = encrypt(gson.toJson(record))
            }
        }
    }

    suspend fun getPendingChatImage(ownerUserId: Long): PendingChatImage? = pendingChatMessageMutex.withLock {
        require(ownerUserId > 0L)
        if (!persistSessions) {
            val saved = inMemoryPendingChatImage ?: return@withLock null
            if (saved.ownerUserId != ownerUserId) throw PendingIncidentConflictException("A saved image retry belongs to another account on this device.")
            return@withLock saved
        }
        val encoded = dataStore.data.first()[pendingChatImageKey] ?: return@withLock null
        val saved = runCatching { gson.fromJson(decrypt(encoded), PendingChatImage::class.java) }
            .getOrElse { throw PendingIncidentConflictException("The saved image retry could not be restored safely.") }
            ?: throw PendingIncidentConflictException("The saved image retry could not be restored safely.")
        if (saved.ownerUserId != ownerUserId) throw PendingIncidentConflictException("A saved image retry belongs to another account on this device.")
        saved
    }

    suspend fun clearPendingChatImage(clientMessageId: String, ownerUserId: Long): Unit = pendingChatMessageMutex.withLock {
        require(ownerUserId > 0L)
        if (!persistSessions) {
            val saved = inMemoryPendingChatImage
            if (saved?.clientMessageId == clientMessageId) {
                if (saved.ownerUserId != ownerUserId) throw PendingIncidentConflictException("This image retry belongs to another account.")
                inMemoryPendingChatImage = null
            }
            return@withLock
        }
        dataStore.edit { prefs ->
            val encoded = prefs[pendingChatImageKey] ?: return@edit
            val saved = runCatching { gson.fromJson(decrypt(encoded), PendingChatImage::class.java) }
                .getOrElse { throw PendingIncidentConflictException("The saved image retry could not be cleared safely.") }
                ?: throw PendingIncidentConflictException("The saved image retry could not be cleared safely.")
            if (saved.clientMessageId == clientMessageId) {
                if (saved.ownerUserId != ownerUserId) throw PendingIncidentConflictException("This image retry belongs to another account.")
                prefs.remove(pendingChatImageKey)
            }
        }
    }

    suspend fun getPendingChatMessage(ownerUserId: Long): PendingChatMessage? = pendingChatMessageMutex.withLock {
        require(ownerUserId > 0L)
        val saved = if (!persistSessions) inMemoryPendingChatMessage else {
            val encoded = dataStore.data.first()[pendingChatMessageKey] ?: return@withLock null
            runCatching { gson.fromJson(decrypt(encoded), PendingChatMessage::class.java) }
                .getOrElse { throw PendingIncidentConflictException("The saved chat message could not be restored safely.") }
        } ?: return@withLock null
        if (saved.ownerUserId != ownerUserId) throw PendingIncidentConflictException("A saved chat message belongs to another account on this device. Sign in with the original account to retry it.")
        saved
    }

    suspend fun clearPendingChatMessage(clientMessageId: String, ownerUserId: Long): Unit = pendingChatMessageMutex.withLock {
        require(ownerUserId > 0L)
        if (!persistSessions) {
            val saved = inMemoryPendingChatMessage
            if (saved?.clientMessageId == clientMessageId) {
                if (saved.ownerUserId != ownerUserId) throw PendingIncidentConflictException("This chat retry belongs to another account.")
                inMemoryPendingChatMessage = null
            }
            return@withLock
        }
        dataStore.edit { prefs ->
            val encoded = prefs[pendingChatMessageKey] ?: return@edit
            val saved = runCatching { gson.fromJson(decrypt(encoded), PendingChatMessage::class.java) }
                .getOrElse { throw PendingIncidentConflictException("The saved chat message could not be cleared safely.") }
                ?: throw PendingIncidentConflictException("The saved chat message could not be cleared safely.")
            if (saved.clientMessageId == clientMessageId) {
                if (saved.ownerUserId != ownerUserId) throw PendingIncidentConflictException("This chat retry belongs to another account.")
                prefs.remove(pendingChatMessageKey)
            }
        }
    }

    /**
     * Merge one changed form field into the encrypted requester draft immediately.
     * Separate field updates prevent an older UI snapshot from overwriting another field.
     */
    suspend fun updateRequesterDraftField(
        ownerUserId: Long,
        field: RequesterDraftField,
        value: String,
    ) = requesterDraftMutex.withLock {
        require(ownerUserId > 0L) { "A signed-in requester account is required to save a draft." }
        val normalized = when (field) {
            RequesterDraftField.INCIDENT_TYPE -> value.take(64)
            RequesterDraftField.DESCRIPTION -> value.take(2_000)
            RequesterDraftField.LOCATION_NOTES -> value.take(500)
        }

        fun merge(current: RequesterDraft?): RequesterDraft {
            if (current != null) requireDraftOwner(current, ownerUserId)
            val draft = current ?: RequesterDraft(ownerUserId = ownerUserId)
            return when (field) {
                RequesterDraftField.INCIDENT_TYPE -> draft.copy(
                    type = normalized.takeIf(String::isNotBlank),
                    savedAtEpochMillis = System.currentTimeMillis(),
                )
                RequesterDraftField.DESCRIPTION -> draft.copy(
                    description = normalized,
                    savedAtEpochMillis = System.currentTimeMillis(),
                )
                RequesterDraftField.LOCATION_NOTES -> draft.copy(
                    locationNotes = normalized,
                    savedAtEpochMillis = System.currentTimeMillis(),
                )
            }
        }

        if (!persistSessions) {
            val updated = merge(inMemoryRequesterDraft)
            inMemoryRequesterDraft = updated.takeUnless {
                it.type.isNullOrBlank() && it.description.isBlank() && it.locationNotes.isBlank()
            }
            return@withLock
        }

        dataStore.edit { prefs ->
            val encoded = prefs[encryptedRequesterDraftKey]
            val current = encoded?.let { stored ->
                runCatching {
                    gson.fromJson(decrypt(stored), RequesterDraft::class.java)
                }.getOrElse {
                    throw PendingIncidentConflictException("The saved request draft could not be restored safely.")
                } ?: throw PendingIncidentConflictException("The saved request draft could not be restored safely.")
            }
            val updated = merge(current)
            if (updated.type.isNullOrBlank() && updated.description.isBlank() && updated.locationNotes.isBlank()) {
                prefs.remove(encryptedRequesterDraftKey)
            } else {
                prefs[encryptedRequesterDraftKey] = encrypt(gson.toJson(updated))
            }
        }
    }

    suspend fun saveRequesterDraft(draft: RequesterDraft) = requesterDraftMutex.withLock {
        require(draft.ownerUserId > 0L) { "A signed-in requester account is required to save a draft." }
        val isEmpty = draft.type.isNullOrBlank() && draft.description.isBlank() && draft.locationNotes.isBlank()
        if (!persistSessions) {
            inMemoryRequesterDraft = draft.takeUnless { isEmpty }
            return@withLock
        }
        dataStore.edit { prefs ->
            if (isEmpty) prefs.remove(encryptedRequesterDraftKey)
            else prefs[encryptedRequesterDraftKey] = encrypt(gson.toJson(draft))
        }
    }

    suspend fun getRequesterDraft(ownerUserId: Long): RequesterDraft? = requesterDraftMutex.withLock {
        require(ownerUserId > 0L) { "A signed-in requester account is required to restore a draft." }
        if (!persistSessions) {
            val draft = inMemoryRequesterDraft ?: return@withLock null
            requireDraftOwner(draft, ownerUserId)
            if (draft.type.isNullOrBlank() && draft.description.isBlank() && draft.locationNotes.isBlank()) {
                inMemoryRequesterDraft = null
                return@withLock null
            }
            return@withLock draft
        }
        val encoded = dataStore.data.first()[encryptedRequesterDraftKey] ?: return@withLock null
        val draft = runCatching { gson.fromJson(decrypt(encoded), RequesterDraft::class.java) }
            .getOrElse { throw PendingIncidentConflictException("The saved request draft could not be restored safely.") }
        requireDraftOwner(draft, ownerUserId)
        if (draft.type.isNullOrBlank() && draft.description.isBlank() && draft.locationNotes.isBlank()) {
            dataStore.edit { prefs -> prefs.remove(encryptedRequesterDraftKey) }
            return@withLock null
        }
        draft
    }

    suspend fun clearRequesterDraft(ownerUserId: Long) = requesterDraftMutex.withLock {
        require(ownerUserId > 0L) { "A signed-in requester account is required to clear a draft." }
        if (!persistSessions) {
            inMemoryRequesterDraft?.let { requireDraftOwner(it, ownerUserId) }
            inMemoryRequesterDraft = null
            return@withLock
        }
        dataStore.edit { prefs ->
            val encoded = prefs[encryptedRequesterDraftKey] ?: return@edit
            val draft = runCatching { gson.fromJson(decrypt(encoded), RequesterDraft::class.java) }
                .getOrElse { throw PendingIncidentConflictException("The saved request draft could not be cleared safely.") }
            requireDraftOwner(draft, ownerUserId)
            prefs.remove(encryptedRequesterDraftKey)
        }
    }


    /** Persist local SOS evidence metadata encrypted so retries survive process death and logout. */
    suspend fun savePendingRequesterMedia(record: PendingRequesterMedia) = pendingRequesterMediaMutex.withLock {
        require(record.incidentId > 0L && record.ownerUserId > 0L)
        require(record.attachments.size in 1..5)
        val evidenceDirectory = File(context.filesDir, "requester-evidence").canonicalFile
        record.attachments.forEach { attachment ->
            require(attachment.mimeType in setOf("image/jpeg", "image/png", "image/webp", "video/mp4", "video/webm"))
            val maxBytes = (if (attachment.mimeType.startsWith("video/")) 50L else 10L) * 1024L * 1024L
            require(attachment.sizeBytes in 1..maxBytes)
            UUID.fromString(attachment.clientUploadId)
            val file = File(attachment.filePath).canonicalFile
            require(file.path.startsWith(evidenceDirectory.path + File.separator)) {
                "Pending request evidence must remain inside the private requester-evidence directory."
            }
            require(file.isFile && file.length() == attachment.sizeBytes) {
                "A saved request evidence file is missing or has changed size."
            }
        }
        if (!persistSessions) {
            val existing = inMemoryPendingRequesterMedia
            if (existing != null && (existing.ownerUserId != record.ownerUserId || existing.incidentId != record.incidentId)) {
                throw PendingIncidentConflictException("Resolve the earlier request evidence uploads before replacing their retry queue.")
            }
            inMemoryPendingRequesterMedia = record
            return@withLock
        }
        dataStore.edit { prefs ->
            val encoded = prefs[encryptedPendingRequesterMediaKey]
            if (encoded != null) {
                val existing = runCatching { gson.fromJson(decrypt(encoded), PendingRequesterMedia::class.java) }
                    .getOrElse { throw PendingIncidentConflictException("The saved request evidence retry could not be restored safely.") }
                    ?: throw PendingIncidentConflictException("The saved request evidence retry could not be restored safely.")
                if (existing.ownerUserId != record.ownerUserId || existing.incidentId != record.incidentId) {
                    throw PendingIncidentConflictException("Resolve the earlier request evidence uploads in their original request before replacing them.")
                }
            }
            prefs[encryptedPendingRequesterMediaKey] = encrypt(gson.toJson(record))
        }
    }

    suspend fun getPendingRequesterMedia(ownerUserId: Long): PendingRequesterMedia? = pendingRequesterMediaMutex.withLock {
        require(ownerUserId > 0L)
        val record = if (!persistSessions) {
            inMemoryPendingRequesterMedia
        } else {
            val encoded = dataStore.data.first()[encryptedPendingRequesterMediaKey] ?: return@withLock null
            runCatching { gson.fromJson(decrypt(encoded), PendingRequesterMedia::class.java) }
                .getOrElse { throw PendingIncidentConflictException("The saved request evidence retry could not be restored safely.") }
        } ?: return@withLock null
        if (record.ownerUserId != ownerUserId) {
            throw PendingIncidentConflictException("Saved request evidence belongs to another account. Sign in with the original account to resolve it.")
        }
        record
    }

    suspend fun clearPendingRequesterMedia(incidentId: Long, ownerUserId: Long) = pendingRequesterMediaMutex.withLock {
        require(incidentId > 0L && ownerUserId > 0L)
        if (!persistSessions) {
            val existing = inMemoryPendingRequesterMedia ?: return@withLock
            if (existing.ownerUserId != ownerUserId || existing.incidentId != incidentId) {
                throw PendingIncidentConflictException("This request evidence retry belongs to a different account or request.")
            }
            inMemoryPendingRequesterMedia = null
            return@withLock
        }
        dataStore.edit { prefs ->
            val encoded = prefs[encryptedPendingRequesterMediaKey] ?: return@edit
            val existing = runCatching { gson.fromJson(decrypt(encoded), PendingRequesterMedia::class.java) }
                .getOrElse { throw PendingIncidentConflictException("The saved request evidence retry could not be cleared safely.") }
                ?: throw PendingIncidentConflictException("The saved request evidence retry could not be cleared safely.")
            if (existing.ownerUserId != ownerUserId || existing.incidentId != incidentId) {
                throw PendingIncidentConflictException("This request evidence retry belongs to a different account or request.")
            }
            prefs.remove(encryptedPendingRequesterMediaKey)
        }
    }

    private fun requireDraftOwner(draft: RequesterDraft, ownerUserId: Long) {
        if (draft.ownerUserId != ownerUserId) {
            throw PendingIncidentConflictException(
                "A saved request draft belongs to a different requester account on this device. Sign in with the original account to resolve it."
            )
        }
    }

    suspend fun saveRequesterIncidents(ownerUserId: Long, statusesJson: String) = requesterIncidentsMutex.withLock {
        require(ownerUserId > 0L) { "A signed-in requester account is required to cache incident status." }
        val cached = CachedRequesterIncidents(ownerUserId, statusesJson)
        if (!persistSessions) {
            inMemoryRequesterIncidents = cached
            return@withLock
        }
        dataStore.edit { prefs -> prefs[encryptedRequesterIncidentsKey] = encrypt(gson.toJson(cached)) }
    }

    suspend fun getRequesterIncidents(ownerUserId: Long): CachedRequesterIncidents? = requesterIncidentsMutex.withLock {
        require(ownerUserId > 0L) { "A signed-in requester account is required to restore incident status." }
        if (!persistSessions) {
            val cached = inMemoryRequesterIncidents ?: return@withLock null
            requireIncidentOwner(cached, ownerUserId)
            if (cached.statusesJson.isNullOrBlank() || !isRequesterStatusCacheFresh(cached.cachedAtEpochMillis, System.currentTimeMillis())) {
                inMemoryRequesterIncidents = null
                return@withLock null
            }
            return@withLock cached
        }
        val encoded = dataStore.data.first()[encryptedRequesterIncidentsKey] ?: return@withLock null
        val cached = runCatching { gson.fromJson(decrypt(encoded), CachedRequesterIncidents::class.java) }
            .getOrElse { throw PendingIncidentConflictException("The cached incident status could not be restored safely.") }
        requireIncidentOwner(cached, ownerUserId)
        if (cached.statusesJson.isNullOrBlank() || !isRequesterStatusCacheFresh(cached.cachedAtEpochMillis, System.currentTimeMillis())) {
            dataStore.edit { it.remove(encryptedRequesterIncidentsKey) }
            return@withLock null
        }
        cached
    }

    private fun requireIncidentOwner(cached: CachedRequesterIncidents, ownerUserId: Long) {
        if (cached.ownerUserId != ownerUserId) {
            throw PendingIncidentConflictException("Cached incident status belongs to a different requester account on this device.")
        }
    }

    suspend fun clear() {
        if (!persistSessions) {
            inMemorySession.value = null
            inMemoryRecoverySession = null
            inMemoryPendingResponderLocation = null
            pendingIncidentMutex.withLock { inMemoryPendingIncident = null }
            requesterDraftMutex.withLock { inMemoryRequesterDraft = null }
            requesterIncidentsMutex.withLock { inMemoryRequesterIncidents = null }
            return
        }
        dataStore.edit { prefs ->
            // Preserve unresolved SOS submissions across logout so a retry cannot get a new key.
            prefs.remove(encryptedSessionKey)
            prefs.remove(encryptedRecoverySessionKey)
            prefs.remove(pendingResponderLocationKey)
            prefs.remove(stringPreferencesKey("token"))
            prefs.remove(stringPreferencesKey("user_json"))
            // A last-confirmed status is only a short-lived read-only aid, not a recoverable SOS.
            prefs.remove(encryptedRequesterIncidentsKey)
        }
    }

    private fun encrypt(plainText: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val cipherText = cipher.doFinal(plainText.toByteArray(Charsets.UTF_8))
        val combined = cipher.iv + cipherText
        return Base64.encodeToString(combined, Base64.NO_WRAP)
    }

    private fun decrypt(encoded: String): String {
        val combined = Base64.decode(encoded, Base64.NO_WRAP)
        require(combined.size > GCM_IV_LENGTH_BYTES) { "Invalid encrypted session" }
        val iv = combined.copyOfRange(0, GCM_IV_LENGTH_BYTES)
        val cipherText = combined.copyOfRange(GCM_IV_LENGTH_BYTES, combined.size)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv))
        return String(cipher.doFinal(cipherText), Charsets.UTF_8)
    }

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build()
        )
        return generator.generateKey()
    }

    private companion object {
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val KEY_ALIAS = "tacresq_session_aes_gcm_v1"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val GCM_IV_LENGTH_BYTES = 12
        const val GCM_TAG_LENGTH_BITS = 128
    }
}

/** Capped exponential backoff for recoverable DataStore read failures. */
internal const val SESSION_STORE_MAX_READ_RETRIES = 5L

internal fun shouldRetrySessionStoreRead(cause: Throwable): Boolean =
    cause is IOException && cause !is kotlinx.coroutines.CancellationException

internal fun shouldRetrySessionStoreRead(cause: Throwable, attempt: Long): Boolean =
    shouldRetrySessionStoreRead(cause) && attempt < SESSION_STORE_MAX_READ_RETRIES

internal fun sessionStoreReadRetryDelayMillis(attempt: Long): Long {
    val exponent = attempt.coerceIn(0L, 5L).toInt()
    return (1_000L shl exponent).coerceAtMost(30_000L)
}
