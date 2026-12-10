package com.tacresq.app.data.maps

import android.content.Context
import android.os.Handler
import android.os.Looper
import okhttp3.Call
import okhttp3.Dispatcher
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody
import okio.Buffer
import okio.BufferedSource
import okio.ForwardingSource
import okio.buffer
import org.maplibre.android.MapLibre
import org.maplibre.android.module.http.HttpRequestUtil
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/**
 * Applies OpenFreeMap's native-app request identity and user-started offline-download limits.
 *
 * Offline requests are accepted only while an explicit bounded download is active. Unknown-size
 * responses and requests to other hosts fail closed so a style cannot silently exceed the provider
 * limits through an unmetered third-party source.
 */
internal object OpenFreeMapNetworkPolicy {
    const val HOST = "tiles.openfreemap.org"
    const val MAX_DOWNLOAD_BYTES = 50L * 1024L * 1024L
    const val MAX_CONCURRENT_DOWNLOAD_REQUESTS = 4
    private const val USER_AGENT = "TACResQ-Android/1.0"

    private val reservedBytes = AtomicLong(0L)
    private val downloadActive = AtomicBoolean(false)
    private val limitReported = AtomicBoolean(false)
    private val limitCallback = AtomicReference<(() -> Unit)?>(null)
    private val mainHandler = Handler(Looper.getMainLooper())

    fun install(context: Context) {
        MapLibre.getInstance(context.applicationContext)
        HttpRequestUtil.setOkHttpClient(OpenFreeMapCallFactory())
    }

    fun beginUserStartedDownload(onLimitReached: () -> Unit) {
        reservedBytes.set(0L)
        limitReported.set(false)
        limitCallback.set(onLimitReached)
        downloadActive.set(true)
    }

    fun endUserStartedDownload() {
        downloadActive.set(false)
        limitCallback.set(null)
    }

    private fun reserve(bytes: Long): Boolean {
        if (bytes < 0L) return false
        while (true) {
            val current = reservedBytes.get()
            if (bytes > MAX_DOWNLOAD_BYTES - current) return false
            if (reservedBytes.compareAndSet(current, current + bytes)) return true
        }
    }

    private fun releaseUnused(bytes: Long) {
        if (bytes > 0L) reservedBytes.addAndGet(-bytes)
    }

    private fun reportLimitReached() {
        if (!limitReported.compareAndSet(false, true)) return
        val callback = limitCallback.get() ?: return
        mainHandler.post { callback() }
    }

    private class OpenFreeMapCallFactory : Call.Factory {
        private val onlineClient = OkHttpClient.Builder()
            .addInterceptor { chain -> identifyOpenFreeMap(chain) }
            .build()

        private val offlineDispatcher = Dispatcher().apply {
            maxRequests = MAX_CONCURRENT_DOWNLOAD_REQUESTS
            maxRequestsPerHost = MAX_CONCURRENT_DOWNLOAD_REQUESTS
        }

        private val offlineClient = OkHttpClient.Builder()
            .dispatcher(offlineDispatcher)
            .addInterceptor(::identifyOpenFreeMap)
            .addInterceptor { chain -> enforceOfflineBudget(chain) }
            .build()

        override fun newCall(request: Request): Call {
            return if (request.url.queryParameter("offline") == "true") {
                offlineClient.newCall(request)
            } else {
                onlineClient.newCall(request)
            }
        }

        private fun identifyOpenFreeMap(chain: Interceptor.Chain): Response {
            val request = chain.request()
            val identified = if (request.url.host.equals(HOST, ignoreCase = true)) {
                request.newBuilder().header("User-Agent", USER_AGENT).build()
            } else {
                request
            }
            return chain.proceed(identified)
        }

        private fun enforceOfflineBudget(chain: Interceptor.Chain): Response {
            val original = chain.request()
            if (original.url.queryParameter("offline") != "true") {
                return chain.proceed(original)
            }
            if (!original.url.host.equals(HOST, ignoreCase = true)) {
                reportLimitReached()
                throw IOException("Offline map download stopped because the style references an unapproved tile host.")
            }
            if (!downloadActive.get()) {
                throw IOException("Offline map downloads must be started explicitly in TACResQ.")
            }

            // Identity encoding keeps Content-Length usable for a strict byte reservation.
            val request = original.newBuilder()
                .header("User-Agent", USER_AGENT)
                .header("Accept-Encoding", "identity")
                .build()
            val response = chain.proceed(request)
            val body = response.body ?: return response
            val contentLength = if (response.code == 304 || response.code == 204) 0L else body.contentLength()
            if (contentLength < 0L) {
                response.close()
                reportLimitReached()
                throw IOException("Offline map download stopped because the tile provider did not declare the resource size.")
            }
            if (!reserve(contentLength)) {
                response.close()
                reportLimitReached()
                throw IOException("Offline map download reached the 50 MB per-download limit.")
            }

            return response.newBuilder()
                .body(BudgetedResponseBody(body, contentLength, ::releaseUnused))
                .build()
        }
    }

    private class BudgetedResponseBody(
        private val delegate: ResponseBody,
        private val reservedLength: Long,
        private val releaseUnused: (Long) -> Unit,
    ) : ResponseBody() {
        private var consumedBytes = 0L
        private var settled = false

        private val bufferedSource: BufferedSource by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
            object : ForwardingSource(delegate.source()) {
                override fun read(sink: Buffer, byteCount: Long): Long {
                    val read = super.read(sink, byteCount)
                    if (read > 0L) consumedBytes += read
                    if (read == -1L) settleReservation()
                    return read
                }

                override fun close() {
                    try {
                        super.close()
                    } finally {
                        settleReservation()
                    }
                }
            }.buffer()
        }

        override fun contentType() = delegate.contentType()

        override fun contentLength(): Long = delegate.contentLength()

        override fun source(): BufferedSource = bufferedSource

        @Synchronized
        private fun settleReservation() {
            if (settled) return
            settled = true
            releaseUnused((reservedLength - consumedBytes).coerceAtLeast(0L))
        }
    }
}
