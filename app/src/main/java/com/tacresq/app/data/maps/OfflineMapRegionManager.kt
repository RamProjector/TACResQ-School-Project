package com.tacresq.app.data.maps

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.google.gson.Gson
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.offline.OfflineManager
import org.maplibre.android.offline.OfflineRegion
import org.maplibre.android.offline.OfflineRegionError
import org.maplibre.android.offline.OfflineRegionStatus
import org.maplibre.android.offline.OfflineTilePyramidRegionDefinition
import java.time.Instant
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.sinh
import kotlin.math.tan

data class OfflineMapRegionSummary(
    val id: Long,
    val label: String,
    val downloadedBytes: Long,
    val downloadedTiles: Long,
    val isComplete: Boolean,
    val isActive: Boolean,
)

data class OfflineMapDownloadProgress(
    val regionId: Long? = null,
    val downloadedBytes: Long = 0L,
    val downloadedTiles: Long = 0L,
    val isActive: Boolean = false,
    val isComplete: Boolean = false,
    val message: String? = null,
)

data class OfflineMapDownloadMetadata(
    val label: String,
    val createdAt: String,
)

/**
 * Owns user-started offline map regions for the OpenFreeMap Liberty style.
 *
 * Every download is bounded to 3,000 tiles and 50 MB, and the request policy limits it to four
 * concurrent requests. Incomplete downloads are discarded after process restart rather than
 * silently resuming in the background.
 */
class OfflineMapRegionManager(context: Context) {
    companion object {
        const val MAX_TILES_PER_DOWNLOAD = 3_000L
        const val MAX_BYTES_PER_DOWNLOAD = OpenFreeMapNetworkPolicy.MAX_DOWNLOAD_BYTES
        const val STYLE_URL = "https://tiles.openfreemap.org/styles/liberty"
        private const val MIN_DOWNLOAD_ZOOM = 8
        private const val MAX_DOWNLOAD_ZOOM = 16
        private const val MAX_MERCATOR_LATITUDE = 85.05112878
        private const val METADATA_LABEL = "Current map area"
    }

    private val appContext = context.applicationContext
    private val manager = OfflineManager.getInstance(appContext)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val operationMutex = Mutex()
    private val initialized = CompletableDeferred<Unit>()
    private val gson = Gson()

    private val _regions = MutableStateFlow<List<OfflineMapRegionSummary>>(emptyList())
    val regions: StateFlow<List<OfflineMapRegionSummary>> = _regions.asStateFlow()

    private val _progress = MutableStateFlow(OfflineMapDownloadProgress())
    val progress: StateFlow<OfflineMapDownloadProgress> = _progress.asStateFlow()

    @Volatile
    private var activeRegion: OfflineRegion? = null

    init {
        scope.launch {
            try {
                cleanupInterruptedDownloads()
                refreshRegions()
            } finally {
                initialized.complete(Unit)
            }
        }
    }

    /**
     * Starts an explicitly requested download for the currently visible map bounds.
     *
     * The zoom range is limited to three adjacent levels around the current camera zoom.
     * Areas estimated to exceed 3,000 tiles are rejected before any network request is made.
     */
    suspend fun downloadArea(bounds: LatLngBounds, cameraZoom: Double): Result<Unit> =
        withContext(Dispatchers.Main.immediate) {
            try {
                initialized.await()
                operationMutex.withLock {
                    require(cameraZoom.isFinite() && cameraZoom in 0.0..22.0) {
                        "The current map zoom is invalid."
                    }
                    require(bounds.longitudeWest <= bounds.longitudeEast) {
                        "Choose a map area that does not cross the international date line."
                    }
                    val centerZoom = floor(cameraZoom).toInt()
                    val minZoom = (centerZoom - 1).coerceIn(MIN_DOWNLOAD_ZOOM, MAX_DOWNLOAD_ZOOM)
                    val maxZoom = (centerZoom + 1).coerceIn(minZoom, MAX_DOWNLOAD_ZOOM)
                    val estimatedTiles = estimateTileCount(bounds, minZoom, maxZoom)
                    require(estimatedTiles in 1L..MAX_TILES_PER_DOWNLOAD) {
                        "This area needs about $estimatedTiles map tiles. Zoom in to a smaller area; each download is limited to 3,000 tiles."
                    }

                    check(activeRegion == null) { "Another offline map download is already running." }
                    val savedRegions = loadRegionObjects()
                    val existingTileCount = savedRegions.sumOf { region ->
                        runCatching { getStatus(region).completedTileCount }.getOrDefault(0L)
                    }
                    manager.setOfflineMapboxTileCountLimit(existingTileCount + MAX_TILES_PER_DOWNLOAD)

                    val definition = OfflineTilePyramidRegionDefinition(
                        STYLE_URL,
                        bounds,
                        minZoom.toDouble(),
                        maxZoom.toDouble(),
                        1f,
                    )
                    val metadata = gson.toJson(
                        OfflineMapDownloadMetadata(
                            label = METADATA_LABEL,
                            createdAt = Instant.now().toString(),
                        ),
                    ).toByteArray(Charsets.UTF_8)
                    val region = createRegion(definition, metadata)
                    activeRegion = region
                    _progress.value = OfflineMapDownloadProgress(
                        regionId = region.id,
                        isActive = true,
                        message = "Preparing this area for offline use…",
                    )
                    OpenFreeMapNetworkPolicy.beginUserStartedDownload {
                        abortRegion(
                            region,
                            "Download stopped at the OpenFreeMap 50 MB limit. Zoom in and start a smaller area.",
                        )
                    }
                    try {
                        region.setObserver(observerFor(region))
                        region.setDownloadState(OfflineRegion.STATE_ACTIVE)
                    } catch (failure: Exception) {
                        activeRegion = null
                        OpenFreeMapNetworkPolicy.endUserStartedDownload()
                        runCatching { delete(region) }
                        throw failure
                    }
                    scope.launch { runCatching { refreshRegions() } }
                }
                Result.success(Unit)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                Result.failure(failure)
            }
        }

    /** Refreshes saved-area sizes and completion state from MapLibre's offline database. */
    suspend fun refreshRegions() = withContext(Dispatchers.Main.immediate) {
        val summaries = loadRegionObjects().mapNotNull { region ->
            val status = runCatching { getStatus(region) }.getOrNull() ?: return@mapNotNull null
            OfflineMapRegionSummary(
                id = region.id,
                label = readMetadataLabel(region.metadata),
                downloadedBytes = status.completedResourceSize,
                downloadedTiles = status.completedTileCount,
                isComplete = status.isComplete,
                isActive = status.downloadState == OfflineRegion.STATE_ACTIVE,
            )
        }
        _regions.value = summaries
    }

    /** Cancels and removes an incomplete area, or removes a completed area selected by the user. */
    suspend fun deleteRegion(regionId: Long): Result<Unit> = withContext(Dispatchers.Main.immediate) {
        try {
            initialized.await()
            val region = loadRegionObjects().firstOrNull { it.id == regionId }
                ?: return@withContext Result.success(Unit)
            if (activeRegion?.id == regionId) {
                region.setDownloadState(OfflineRegion.STATE_INACTIVE)
                activeRegion = null
                OpenFreeMapNetworkPolicy.endUserStartedDownload()
                _progress.value = OfflineMapDownloadProgress(message = "Offline map download cancelled.")
            }
            delete(region)
            refreshRegions()
            Result.success(Unit)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            Result.failure(failure)
        }
    }

    private fun observerFor(region: OfflineRegion) = object : OfflineRegion.OfflineRegionObserver {
        override fun onStatusChanged(status: OfflineRegionStatus) {
            mainHandler.post {
                if (activeRegion?.id != region.id) return@post
                if (status.completedTileCount > MAX_TILES_PER_DOWNLOAD ||
                    status.completedResourceSize > MAX_BYTES_PER_DOWNLOAD
                ) {
                    abortRegion(region, "Download stopped because the provider's offline limit was reached.")
                    return@post
                }
                _progress.value = OfflineMapDownloadProgress(
                    regionId = region.id,
                    downloadedBytes = status.completedResourceSize,
                    downloadedTiles = status.completedTileCount,
                    isActive = !status.isComplete,
                    isComplete = status.isComplete,
                    message = if (status.isComplete) "Map area saved for offline use." else "Downloading map resources…",
                )
                if (status.isComplete) {
                    region.setDownloadState(OfflineRegion.STATE_INACTIVE)
                    region.setObserver(null)
                    activeRegion = null
                    OpenFreeMapNetworkPolicy.endUserStartedDownload()
                    scope.launch { refreshRegions() }
                }
            }
        }

        override fun onError(error: OfflineRegionError) {
            mainHandler.post {
                if (activeRegion?.id == region.id) {
                    _progress.value = _progress.value.copy(
                        message = "A map resource could not be downloaded. MapLibre will retry while this download remains active.",
                    )
                }
            }
        }

        override fun mapboxTileCountLimitExceeded(limit: Long) {
            mainHandler.post {
                abortRegion(
                    region,
                    "Download stopped at the $MAX_TILES_PER_DOWNLOAD-tile limit. Zoom in and start a smaller area.",
                )
            }
        }
    }

    private fun abortRegion(region: OfflineRegion, message: String) {
        if (activeRegion?.id != region.id) return
        region.setDownloadState(OfflineRegion.STATE_INACTIVE)
        region.setObserver(null)
        activeRegion = null
        OpenFreeMapNetworkPolicy.endUserStartedDownload()
        _progress.value = OfflineMapDownloadProgress(regionId = region.id, message = message)
        region.delete(object : OfflineRegion.OfflineRegionDeleteCallback {
            override fun onDelete() {
                scope.launch { refreshRegions() }
            }

            override fun onError(error: String) {
                scope.launch { refreshRegions() }
            }
        })
    }

    private suspend fun cleanupInterruptedDownloads() {
        val regions = loadRegionObjects()
        for (region in regions) {
            val status = runCatching { getStatus(region) }.getOrNull() ?: continue
            if (status.downloadState == OfflineRegion.STATE_ACTIVE) {
                region.setDownloadState(OfflineRegion.STATE_INACTIVE)
            }
            if (!status.isComplete) {
                runCatching { delete(region) }
            }
        }
        activeRegion = null
        OpenFreeMapNetworkPolicy.endUserStartedDownload()
    }

    private suspend fun loadRegionObjects(): List<OfflineRegion> =
        suspendCancellableCoroutine { continuation ->
            manager.listOfflineRegions(object : OfflineManager.ListOfflineRegionsCallback {
                override fun onList(offlineRegions: Array<OfflineRegion>?) {
                    if (continuation.isActive) continuation.resume(offlineRegions?.toList().orEmpty())
                }

                override fun onError(error: String) {
                    if (continuation.isActive) continuation.resumeWithException(IllegalStateException(error))
                }
            })
        }

    private suspend fun createRegion(
        definition: OfflineTilePyramidRegionDefinition,
        metadata: ByteArray,
    ): OfflineRegion = suspendCancellableCoroutine { continuation ->
        manager.createOfflineRegion(definition, metadata, object : OfflineManager.CreateOfflineRegionCallback {
            override fun onCreate(offlineRegion: OfflineRegion) {
                if (continuation.isActive) continuation.resume(offlineRegion)
                else offlineRegion.delete(object : OfflineRegion.OfflineRegionDeleteCallback {
                    override fun onDelete() = Unit
                    override fun onError(error: String) = Unit
                })
            }

            override fun onError(error: String) {
                if (continuation.isActive) continuation.resumeWithException(IllegalStateException(error))
            }
        })
    }

    private suspend fun getStatus(region: OfflineRegion): OfflineRegionStatus =
        suspendCancellableCoroutine { continuation ->
            region.getStatus(object : OfflineRegion.OfflineRegionStatusCallback {
                override fun onStatus(status: OfflineRegionStatus?) {
                    if (continuation.isActive && status != null) continuation.resume(status)
                    else if (continuation.isActive) continuation.resumeWithException(
                        IllegalStateException("MapLibre did not return the offline region status."),
                    )
                }

                override fun onError(error: String?) {
                    if (continuation.isActive) continuation.resumeWithException(
                        IllegalStateException(error ?: "Could not read offline map status."),
                    )
                }
            })
        }

    private suspend fun delete(region: OfflineRegion) =
        suspendCancellableCoroutine<Unit> { continuation ->
            region.delete(object : OfflineRegion.OfflineRegionDeleteCallback {
                override fun onDelete() {
                    if (continuation.isActive) continuation.resume(Unit)
                }

                override fun onError(error: String) {
                    if (continuation.isActive) continuation.resumeWithException(IllegalStateException(error))
                }
            })
        }

    private fun readMetadataLabel(metadata: ByteArray): String {
        val decoded = runCatching {
            gson.fromJson(String(metadata, Charsets.UTF_8), OfflineMapDownloadMetadata::class.java)
        }.getOrNull()
        return decoded?.label?.takeIf { it.isNotBlank() } ?: "Saved map area"
    }

    private fun estimateTileCount(bounds: LatLngBounds, minZoom: Int, maxZoom: Int): Long {
        val north = bounds.latitudeNorth.coerceIn(-MAX_MERCATOR_LATITUDE, MAX_MERCATOR_LATITUDE)
        val south = bounds.latitudeSouth.coerceIn(-MAX_MERCATOR_LATITUDE, MAX_MERCATOR_LATITUDE)
        val west = bounds.longitudeWest.coerceIn(-180.0, 180.0)
        val east = bounds.longitudeEast.coerceIn(-180.0, 180.0)
        if (north < south || west > east) return Long.MAX_VALUE

        var total = 0L
        for (zoom in minZoom..maxZoom) {
            val scale = 1L shl zoom
            val xMin = floor((west + 180.0) / 360.0 * scale).toLong().coerceIn(0L, scale - 1L)
            val xMax = floor((east + 180.0) / 360.0 * scale).toLong().coerceIn(0L, scale - 1L)
            val yMin = tileY(north, scale).coerceIn(0L, scale - 1L)
            val yMax = tileY(south, scale).coerceIn(0L, scale - 1L)
            val rowCount = (yMax - yMin + 1L).coerceAtLeast(0L)
            val columnCount = (xMax - xMin + 1L).coerceAtLeast(0L)
            total += rowCount * columnCount
            if (total > MAX_TILES_PER_DOWNLOAD) return total
        }
        return total
    }

    private fun tileY(latitude: Double, scale: Long): Long {
        val radians = Math.toRadians(latitude)
        val mercator = ln(tan(PI / 4.0 + radians / 2.0))
        return floor((1.0 - mercator / PI) / 2.0 * scale).toLong()
    }
}
