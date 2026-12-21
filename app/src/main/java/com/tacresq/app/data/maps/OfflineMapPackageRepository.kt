package com.tacresq.app.data.maps

import com.google.gson.Gson
import com.google.gson.JsonParser
import com.google.gson.annotations.SerializedName
import com.tacresq.app.data.remote.TacOfflineMapApi
import com.tacresq.app.data.routing.InstalledValhallaPackage
import com.tacresq.app.data.routing.OfflineRoutingPackageSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import retrofit2.Response
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.time.Instant
import java.util.Locale
import java.util.UUID
import java.util.zip.ZipInputStream

data class OfflineMapPackageBounds(
    @SerializedName("west") val west: Double,
    @SerializedName("south") val south: Double,
    @SerializedName("east") val east: Double,
    @SerializedName("north") val north: Double,
)

data class OfflineMapSupportChunk(
    @SerializedName("path") val path: String,
    @SerializedName("size_bytes") val sizeBytes: Long,
    @SerializedName("sha256") val sha256: String,
)

data class OfflineMapPackageManifest(
    @SerializedName("schema_version") val schemaVersion: Int,
    @SerializedName("package_version") val packageVersion: String,
    @SerializedName("region") val region: String,
    @SerializedName("osm_snapshot") val osmSnapshot: String,
    @SerializedName("package_path") val packagePath: String,
    @SerializedName("package_size_bytes") val packageSizeBytes: Long,
    @SerializedName("map_extracted_size_bytes") val mapExtractedSizeBytes: Long,
    @SerializedName("package_sha256") val packageSha256: String,
    @SerializedName("pmtiles_sha256") val pmtilesSha256: String,
    @SerializedName("style_template_sha256") val styleTemplateSha256: String,
    @SerializedName("valhalla_graph_path") val valhallaGraphPath: String,
    @SerializedName("valhalla_graph_size_bytes") val valhallaGraphSizeBytes: Long,
    @SerializedName("valhalla_graph_sha256") val valhallaGraphSha256: String,
    @SerializedName("valhalla_support_path") val valhallaSupportPath: String,
    @SerializedName("valhalla_support_size_bytes") val valhallaSupportSizeBytes: Long,
    @SerializedName("valhalla_support_extracted_size_bytes") val valhallaSupportExtractedSizeBytes: Long,
    @SerializedName("valhalla_support_sha256") val valhallaSupportSha256: String,
    @SerializedName("valhalla_support_chunks") val valhallaSupportChunks: List<OfflineMapSupportChunk>,
    @SerializedName("valhalla_admin_sha256") val valhallaAdminSha256: String,
    @SerializedName("valhalla_timezone_sha256") val valhallaTimezoneSha256: String,
    @SerializedName("min_zoom") val minZoom: Int,
    @SerializedName("max_zoom") val maxZoom: Int,
    @SerializedName("bounds") val bounds: OfflineMapPackageBounds,
    @SerializedName("attribution") val attribution: String,
)

data class OfflineMapValhallaSupportPaths(
    val adminDatabasePath: String,
    val timezoneDatabasePath: String,
)

data class OfflineMapPackageState(
    val manifest: OfflineMapPackageManifest? = null,
    val installedVersion: String? = null,
    val isChecking: Boolean = false,
    val isDownloading: Boolean = false,
    val downloadedBytes: Long = 0L,
    val message: String? = null,
    val error: String? = null,
)

/**
 * Includes the reassembled support archive and the largest in-flight chunk. Chunks are deleted
 * as soon as they have been verified and appended, so only one chunk needs temporary space.
 */
internal fun requiredOfflineMapInstallSpace(manifest: OfflineMapPackageManifest): Long {
    val largestSupportChunk = manifest.valhallaSupportChunks.maxOfOrNull { it.sizeBytes } ?: 0L
    return manifest.packageSizeBytes + manifest.valhallaGraphSizeBytes +
        manifest.valhallaSupportSizeBytes + largestSupportChunk +
        manifest.mapExtractedSizeBytes + manifest.valhallaSupportExtractedSizeBytes +
        20L * 1024L * 1024L
}

/**
 * Downloads a versioned, authenticated PMTiles package from Supabase Storage and installs it
 * atomically. The archive contains the PMTiles file, a local MapLibre style, fonts, sprites, and
 * their licenses. No map tile downloads are made from OpenFreeMap by the Android client.
 */
class OfflineMapPackageRepository(
    private val filesDir: File,
    private val api: TacOfflineMapApi?,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : OfflineRoutingPackageSource {
    companion object {
        const val STORAGE_BUCKET = TacOfflineMapApi.STORAGE_BUCKET
        const val MANIFEST_PATH = "tacloban/manifest.json"
        const val MAX_PACKAGE_BYTES = 50L * 1024L * 1024L
        private const val MAX_MANIFEST_BYTES = 64L * 1024L
        private const val MAX_EXTRACTED_BYTES = 160L * 1024L * 1024L
        private const val MAX_SUPPORT_EXTRACTED_BYTES = 160L * 1024L * 1024L
        private const val MAX_ARCHIVE_ENTRIES = 8_000
        private const val REGION_DIRECTORY = "tacloban"
        private const val PMTILES_FILE = "tacloban.pmtiles"
        private const val VALHALLA_GRAPH_FILE = "valhalla_tiles.tar"
        private const val VALHALLA_ADMIN_FILE = "admin.sqlite"
        private const val VALHALLA_TIMEZONE_FILE = "tz_world.sqlite"
        private const val STYLE_FILE = "style.json"
        private const val PMTILES_TOKEN = "__TACRESQ_PMTILES_FILE__"
        private const val PACKAGE_DIR_TOKEN = "__TACRESQ_PACKAGE_DIR__"
        private val VERSION_PATTERN = Regex("^[0-9]{4}\\.[0-9]{2}\\.[0-9]{2}\\.[0-9]+$")
        private val SHA256_PATTERN = Regex("^[0-9a-f]{64}$")
    }

    private data class RawManifest(
        @SerializedName("schema_version") val schemaVersion: Int?,
        @SerializedName("package_version") val packageVersion: String?,
        @SerializedName("region") val region: String?,
        @SerializedName("osm_snapshot") val osmSnapshot: String?,
        @SerializedName("package_path") val packagePath: String?,
        @SerializedName("package_size_bytes") val packageSizeBytes: Long?,
        @SerializedName("map_extracted_size_bytes") val mapExtractedSizeBytes: Long?,
        @SerializedName("package_sha256") val packageSha256: String?,
        @SerializedName("pmtiles_sha256") val pmtilesSha256: String?,
        @SerializedName("style_template_sha256") val styleTemplateSha256: String?,
        @SerializedName("valhalla_graph_path") val valhallaGraphPath: String?,
        @SerializedName("valhalla_graph_size_bytes") val valhallaGraphSizeBytes: Long?,
        @SerializedName("valhalla_graph_sha256") val valhallaGraphSha256: String?,
        @SerializedName("valhalla_support_path") val valhallaSupportPath: String?,
        @SerializedName("valhalla_support_size_bytes") val valhallaSupportSizeBytes: Long?,
        @SerializedName("valhalla_support_extracted_size_bytes") val valhallaSupportExtractedSizeBytes: Long?,
        @SerializedName("valhalla_support_sha256") val valhallaSupportSha256: String?,
        @SerializedName("valhalla_support_chunks") val valhallaSupportChunks: List<OfflineMapSupportChunk>?,
        @SerializedName("valhalla_admin_sha256") val valhallaAdminSha256: String?,
        @SerializedName("valhalla_timezone_sha256") val valhallaTimezoneSha256: String?,
        @SerializedName("min_zoom") val minZoom: Int?,
        @SerializedName("max_zoom") val maxZoom: Int?,
        @SerializedName("bounds") val bounds: OfflineMapPackageBounds?,
        @SerializedName("attribution") val attribution: String?,
    )

    private data class InstalledPointer(
        @SerializedName("package_version") val packageVersion: String,
        @SerializedName("installed_at") val installedAt: String,
        @SerializedName("pmtiles_sha256") val pmtilesSha256: String?,
        @SerializedName("valhalla_graph_sha256") val valhallaGraphSha256: String?,
        @SerializedName("valhalla_admin_sha256") val valhallaAdminSha256: String?,
        @SerializedName("valhalla_timezone_sha256") val valhallaTimezoneSha256: String?,
        @SerializedName("installed_style_sha256") val installedStyleSha256: String?,
    )

    private val gson = Gson()
    private val downloadMutex = Mutex()
    private val installRoot = File(File(filesDir, "offline-maps"), REGION_DIRECTORY)
    private val pointerFile = File(installRoot, "current.json")

    private val _state = MutableStateFlow(
        OfflineMapPackageState(installedVersion = readInstalledVersion()),
    )
    val state: StateFlow<OfflineMapPackageState> = _state.asStateFlow()

    suspend fun refresh(): Result<OfflineMapPackageManifest> = withContext(ioDispatcher) {
        _state.value = _state.value.copy(
            isChecking = true,
            error = null,
            message = "Checking for the latest Tacloban map package…",
            installedVersion = readInstalledVersion()?.takeIf(::isInstalledPackageIntact),
        )
        try {
            val manifest = fetchManifest()
            _state.value = _state.value.copy(
                manifest = manifest,
                installedVersion = readInstalledVersion()?.takeIf(::isInstalledPackageIntact),
                isChecking = false,
                message = if (readInstalledVersion()?.takeIf(::isInstalledPackageIntact) == manifest.packageVersion) {
                    "The latest offline map package is installed."
                } else {
                    "Offline map package ${manifest.packageVersion} is available."
                },
                error = null,
            )
            Result.success(manifest)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            _state.value = _state.value.copy(
                isChecking = false,
                installedVersion = readInstalledVersion()?.takeIf(::isInstalledPackageIntact),
                message = null,
                error = failure.message ?: "Could not check the offline map package.",
            )
            Result.failure(failure)
        }
    }

    suspend fun downloadAndInstall(): Result<Unit> = withContext(ioDispatcher) {
        downloadMutex.withLock {
            var archiveFile: File? = null
            var graphArchiveFile: File? = null
            var supportArchiveFile: File? = null
            val supportChunkFiles = mutableListOf<File>()
            var stagingDirectory: File? = null
            try {
                val manifest = _state.value.manifest ?: fetchManifest()
                validateManifest(manifest)
                if (readInstalledVersion() == manifest.packageVersion && isInstalledPackageIntact(manifest.packageVersion)) {
                    _state.value = _state.value.copy(
                        isDownloading = false,
                        downloadedBytes = manifest.packageSizeBytes + manifest.valhallaGraphSizeBytes + manifest.valhallaSupportSizeBytes,
                        message = "Offline map package ${manifest.packageVersion} is already installed.",
                        error = null,
                    )
                    return@withLock Result.success(Unit)
                }

                val requiredSpace = requiredOfflineMapInstallSpace(manifest)
                installRoot.mkdirs()
                if (installRoot.usableSpace < requiredSpace) {
                    throw IOException("Free at least ${formatMegabytes(requiredSpace)} of device storage before installing the offline map.")
                }

                _state.value = _state.value.copy(
                    isDownloading = true,
                    downloadedBytes = 0L,
                    message = "Downloading the verified offline map and routing packages…",
                    error = null,
                )

                val archive = File(installRoot, ".${manifest.packageVersion}-${UUID.randomUUID()}.zip.part")
                archiveFile = archive
                downloadArtifact(
                    path = manifest.packagePath,
                    expectedSize = manifest.packageSizeBytes,
                    expectedSha256 = manifest.packageSha256,
                    destination = archive,
                    progressOffset = 0L,
                )

                val graphArchive = File(installRoot, ".${manifest.packageVersion}-${UUID.randomUUID()}.tar.part")
                graphArchiveFile = graphArchive
                downloadArtifact(
                    path = manifest.valhallaGraphPath,
                    expectedSize = manifest.valhallaGraphSizeBytes,
                    expectedSha256 = manifest.valhallaGraphSha256,
                    destination = graphArchive,
                    progressOffset = manifest.packageSizeBytes,
                )

                val supportArchive = File(installRoot, ".${manifest.packageVersion}-${UUID.randomUUID()}.support.zip.part")
                supportArchiveFile = supportArchive
                var supportProgress = manifest.packageSizeBytes + manifest.valhallaGraphSizeBytes
                FileOutputStream(supportArchive).use { combined ->
                    manifest.valhallaSupportChunks.forEachIndexed { index, chunk ->
                        val chunkFile = File(installRoot, ".${manifest.packageVersion}-${UUID.randomUUID()}.support-chunk.part")
                        supportChunkFiles += chunkFile
                        downloadArtifact(
                            path = chunk.path,
                            expectedSize = chunk.sizeBytes,
                            expectedSha256 = chunk.sha256,
                            destination = chunkFile,
                            progressOffset = supportProgress,
                        )
                        FileInputStream(chunkFile).use { input -> input.copyTo(combined) }
                        if (!chunkFile.delete()) {
                            throw IOException("A verified Valhalla support chunk could not be removed after reassembly.")
                        }
                        supportChunkFiles.remove(chunkFile)
                        supportProgress += chunk.sizeBytes
                    }
                    combined.fd.sync()
                }
                require(supportArchive.length() == manifest.valhallaSupportSizeBytes &&
                    sha256(supportArchive) == manifest.valhallaSupportSha256
                ) { "The reconstructed Valhalla support archive did not match its manifest." }

                val staging = File(installRoot, ".staging-${manifest.packageVersion}-${UUID.randomUUID()}")
                stagingDirectory = staging
                if (!staging.mkdirs()) {
                    throw IOException("Could not create the offline map staging directory.")
                }
                extractAndVerify(manifest, archive, graphArchive, supportArchive, staging)

                val finalDirectory = File(installRoot, manifest.packageVersion)
                val backupDirectory = if (finalDirectory.exists()) {
                    File(installRoot, ".backup-${manifest.packageVersion}-${UUID.randomUUID()}").also { backup ->
                        if (!finalDirectory.renameTo(backup)) {
                            throw IOException("Could not preserve the previous offline map package before repair.")
                        }
                    }
                } else {
                    null
                }
                if (!staging.renameTo(finalDirectory)) {
                    backupDirectory?.renameTo(finalDirectory)
                    throw IOException("Could not atomically install the verified offline map package.")
                }
                stagingDirectory = null

                try {
                    writeInstalledPointer(manifest)
                } catch (failure: Exception) {
                    finalDirectory.deleteRecursively()
                    backupDirectory?.renameTo(finalDirectory)
                    throw failure
                }
                backupDirectory?.deleteRecursively()
                _state.value = _state.value.copy(
                    isDownloading = false,
                    downloadedBytes = manifest.packageSizeBytes + manifest.valhallaGraphSizeBytes + manifest.valhallaSupportSizeBytes,
                    installedVersion = manifest.packageVersion,
                    message = "Offline map package installed. The map will use it on the next style refresh.",
                    error = null,
                )
                Result.success(Unit)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                _state.value = _state.value.copy(
                    isDownloading = false,
                    installedVersion = readInstalledVersion()?.takeIf(::isInstalledPackageIntact),
                    message = null,
                    error = failure.message ?: "Offline map installation failed.",
                )
                Result.failure(failure)
            } finally {
                archiveFile?.delete()
                graphArchiveFile?.delete()
                supportArchiveFile?.delete()
                supportChunkFiles.forEach(File::delete)
                stagingDirectory?.deleteRecursively()
            }
        }
    }

    suspend fun loadInstalledStyleJson(): String? = withContext(ioDispatcher) {
        val version = readInstalledVersion() ?: return@withContext null
        if (!VERSION_PATTERN.matches(version)) return@withContext null
        if (!isInstalledPackageIntact(version)) return@withContext null
        val styleFile = File(File(installRoot, version), STYLE_FILE)
        runCatching { styleFile.readText(Charsets.UTF_8) }.getOrNull()
    }

    override suspend fun loadInstalledValhallaPackage(): InstalledValhallaPackage? = withContext(ioDispatcher) {
        val version = readInstalledVersion() ?: return@withContext null
        if (!isInstalledPackageIntact(version)) return@withContext null
        val packageDirectory = File(installRoot, version)
        val graph = File(packageDirectory, VALHALLA_GRAPH_FILE)
        val admin = File(packageDirectory, VALHALLA_ADMIN_FILE)
        val timezone = File(packageDirectory, VALHALLA_TIMEZONE_FILE)
        val pointer = readInstalledPointer() ?: return@withContext null
        if (!graph.isFile || !admin.isFile || !timezone.isFile) return@withContext null
        InstalledValhallaPackage(
            version = version,
            tileExtractPath = graph.absolutePath,
            adminDatabasePath = admin.absolutePath,
            timezoneDatabasePath = timezone.absolutePath,
            fingerprint = "${pointer.installedAt}:${pointer.valhallaGraphSha256}",
        )
    }

    suspend fun loadInstalledValhallaTileExtractPath(): String? = withContext(ioDispatcher) {
        val version = readInstalledVersion() ?: return@withContext null
        if (!isInstalledPackageIntact(version)) return@withContext null
        val graphFile = File(File(installRoot, version), VALHALLA_GRAPH_FILE)
        graphFile.absolutePath.takeIf { graphFile.isFile && graphFile.length() >= 512L }
    }

    suspend fun loadInstalledValhallaSupportPaths(): OfflineMapValhallaSupportPaths? = withContext(ioDispatcher) {
        val version = readInstalledVersion() ?: return@withContext null
        if (!isInstalledPackageIntact(version)) return@withContext null
        val packageDirectory = File(installRoot, version)
        val admin = File(packageDirectory, VALHALLA_ADMIN_FILE)
        val timezone = File(packageDirectory, VALHALLA_TIMEZONE_FILE)
        if (!admin.isFile || !timezone.isFile) return@withContext null
        OfflineMapValhallaSupportPaths(admin.absolutePath, timezone.absolutePath)
    }

    private suspend fun fetchManifest(): OfflineMapPackageManifest {
        val storageApi = api ?: throw IOException("Offline map packages are unavailable in this build.")
        val response = storageApi.downloadOfflineMapObject(MANIFEST_PATH)
        if (!response.isSuccessful) {
            response.errorBody()?.close()
            throw IOException("The offline map manifest is not available in Supabase Storage (HTTP ${response.code()}).")
        }
        val body = response.body() ?: throw IOException("The offline map manifest response was empty.")
        val manifestText = body.use { readLimitedText(it, MAX_MANIFEST_BYTES) }
        val raw = runCatching { gson.fromJson(manifestText, RawManifest::class.java) }
            .getOrElse { throw IOException("The offline map manifest is invalid JSON.", it) }
            ?: throw IOException("The offline map manifest was empty.")
        return validateRawManifest(raw)
    }

    private fun validateRawManifest(raw: RawManifest): OfflineMapPackageManifest {
        val manifest = OfflineMapPackageManifest(
            schemaVersion = raw.schemaVersion ?: 0,
            packageVersion = raw.packageVersion.orEmpty(),
            region = raw.region.orEmpty(),
            osmSnapshot = raw.osmSnapshot.orEmpty(),
            packagePath = raw.packagePath.orEmpty(),
            packageSizeBytes = raw.packageSizeBytes ?: 0L,
            mapExtractedSizeBytes = raw.mapExtractedSizeBytes ?: 0L,
            packageSha256 = raw.packageSha256.orEmpty().lowercase(Locale.ROOT),
            pmtilesSha256 = raw.pmtilesSha256.orEmpty().lowercase(Locale.ROOT),
            styleTemplateSha256 = raw.styleTemplateSha256.orEmpty().lowercase(Locale.ROOT),
            valhallaGraphPath = raw.valhallaGraphPath.orEmpty(),
            valhallaGraphSizeBytes = raw.valhallaGraphSizeBytes ?: 0L,
            valhallaGraphSha256 = raw.valhallaGraphSha256.orEmpty().lowercase(Locale.ROOT),
            valhallaSupportPath = raw.valhallaSupportPath.orEmpty(),
            valhallaSupportSizeBytes = raw.valhallaSupportSizeBytes ?: 0L,
            valhallaSupportExtractedSizeBytes = raw.valhallaSupportExtractedSizeBytes ?: 0L,
            valhallaSupportSha256 = raw.valhallaSupportSha256.orEmpty().lowercase(Locale.ROOT),
            valhallaSupportChunks = raw.valhallaSupportChunks.orEmpty(),
            valhallaAdminSha256 = raw.valhallaAdminSha256.orEmpty().lowercase(Locale.ROOT),
            valhallaTimezoneSha256 = raw.valhallaTimezoneSha256.orEmpty().lowercase(Locale.ROOT),
            minZoom = raw.minZoom ?: -1,
            maxZoom = raw.maxZoom ?: -1,
            bounds = raw.bounds ?: throw IOException("Offline map manifest is missing its bounds."),
            attribution = raw.attribution.orEmpty(),
        )
        validateManifest(manifest)
        return manifest
    }

    private fun validateManifest(manifest: OfflineMapPackageManifest) {
        require(manifest.schemaVersion == 1) { "This offline map package uses an unsupported manifest version." }
        require(manifest.region == REGION_DIRECTORY) { "The offline map package targets an unsupported region." }
        require(VERSION_PATTERN.matches(manifest.packageVersion)) { "The offline map package version is invalid." }
        require(manifest.packagePath == "$REGION_DIRECTORY/${manifest.packageVersion}/tacloban-map.zip") {
            "The offline map package path does not match its version."
        }
        require(manifest.valhallaGraphPath == "$REGION_DIRECTORY/${manifest.packageVersion}/valhalla_tiles.tar") {
            "The Valhalla graph path does not match its map package version."
        }
        require(manifest.valhallaSupportPath == "$REGION_DIRECTORY/${manifest.packageVersion}/valhalla-support.zip") {
            "The Valhalla support-data path does not match its map package version."
        }
        val supportChunkPath = Regex(
            "^$REGION_DIRECTORY/${Regex.escape(manifest.packageVersion)}/valhalla-support\\.zip\\.part[0-9]{3}$",
        )
        require(manifest.valhallaSupportChunks.isNotEmpty() &&
            manifest.valhallaSupportChunks.size <= 8 &&
            manifest.valhallaSupportChunks.mapIndexed { index, chunk ->
                chunk.path.matches(supportChunkPath) &&
                    chunk.path.endsWith("part${index.toString().padStart(3, '0')}") &&
                    chunk.sizeBytes in 1L..MAX_PACKAGE_BYTES &&
                    SHA256_PATTERN.matches(chunk.sha256)
            }.all { it } &&
            manifest.valhallaSupportChunks.sumOf { it.sizeBytes } == manifest.valhallaSupportSizeBytes
        ) { "The Valhalla support archive chunks are invalid." }
        require(manifest.packageSizeBytes in 1L..MAX_PACKAGE_BYTES &&
            manifest.valhallaGraphSizeBytes in 1L..MAX_PACKAGE_BYTES &&
            manifest.valhallaSupportSizeBytes in 1L..(MAX_PACKAGE_BYTES * 8L)
        ) {
            "Offline map and routing artifacts exceed their supported storage limits."
        }
        require(manifest.mapExtractedSizeBytes in 1L..MAX_EXTRACTED_BYTES) {
            "The extracted offline map package exceeds the supported size."
        }
        require(manifest.valhallaSupportExtractedSizeBytes in 1L..MAX_SUPPORT_EXTRACTED_BYTES) {
            "The extracted Valhalla support databases exceed the supported size."
        }
        require(SHA256_PATTERN.matches(manifest.packageSha256)) { "The offline map package checksum is invalid." }
        require(SHA256_PATTERN.matches(manifest.pmtilesSha256)) { "The PMTiles checksum is invalid." }
        require(SHA256_PATTERN.matches(manifest.styleTemplateSha256)) { "The map style checksum is invalid." }
        require(SHA256_PATTERN.matches(manifest.valhallaGraphSha256)) { "The Valhalla graph checksum is invalid." }
        require(SHA256_PATTERN.matches(manifest.valhallaSupportSha256)) { "The Valhalla support archive checksum is invalid." }
        require(SHA256_PATTERN.matches(manifest.valhallaAdminSha256)) { "The Valhalla admin database checksum is invalid." }
        require(SHA256_PATTERN.matches(manifest.valhallaTimezoneSha256)) { "The Valhalla timezone database checksum is invalid." }
        require(runCatching { Instant.parse(manifest.osmSnapshot) }.isSuccess) {
            "The offline map package does not identify a valid OSM snapshot."
        }
        require(manifest.minZoom in 0..15 && manifest.maxZoom in manifest.minZoom..15) {
            "The offline map zoom range is invalid."
        }
        require(
            manifest.bounds.west.isFinite() && manifest.bounds.east.isFinite() &&
                manifest.bounds.south.isFinite() && manifest.bounds.north.isFinite() &&
                manifest.bounds.west in -180.0..180.0 &&
                manifest.bounds.east in -180.0..180.0 &&
                manifest.bounds.south in -90.0..90.0 &&
                manifest.bounds.north in -90.0..90.0 &&
                manifest.bounds.west < manifest.bounds.east &&
                manifest.bounds.south < manifest.bounds.north
        ) { "The offline map package bounds are invalid." }
        require(
            manifest.attribution.contains("OpenStreetMap", ignoreCase = true) &&
                manifest.attribution.contains("ODbL", ignoreCase = true)
        ) { "The offline map package is missing its OpenStreetMap ODbL attribution." }
    }

    private suspend fun downloadArtifact(
        path: String,
        expectedSize: Long,
        expectedSha256: String,
        destination: File,
        progressOffset: Long,
    ) {
        val storageApi = api ?: throw IOException("Offline map packages are unavailable in this build.")
        val response = storageApi.downloadOfflineMapObject(path)
        if (!response.isSuccessful) {
            response.errorBody()?.close()
            throw IOException("An offline map artifact could not be downloaded (HTTP ${response.code()}).")
        }
        val body = response.body() ?: throw IOException("The offline map package response was empty.")
        val digest = MessageDigest.getInstance("SHA-256")
        var downloaded = 0L
        var lastProgress = 0L
        body.use { responseBody ->
            if (responseBody.contentLength() > MAX_PACKAGE_BYTES) {
                throw IOException("An offline map artifact exceeds the 50 MB storage limit.")
            }
            responseBody.byteStream().use { input ->
                FileOutputStream(destination).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        downloaded += count
                        if (downloaded > expectedSize || downloaded > MAX_PACKAGE_BYTES) {
                            throw IOException("An offline map artifact exceeded its declared size.")
                        }
                        digest.update(buffer, 0, count)
                        output.write(buffer, 0, count)
                        if (downloaded - lastProgress >= 256L * 1024L) {
                            lastProgress = downloaded
                            _state.value = _state.value.copy(downloadedBytes = progressOffset + downloaded)
                        }
                    }
                    output.fd.sync()
                }
            }
        }
        require(downloaded == expectedSize) {
            "An offline map artifact size did not match its manifest."
        }
        require(toHex(digest.digest()) == expectedSha256) {
            "An offline map artifact checksum did not match. The existing installed package was preserved."
        }
        _state.value = _state.value.copy(downloadedBytes = progressOffset + downloaded)
    }

    private fun extractAndVerify(
        manifest: OfflineMapPackageManifest,
        archiveFile: File,
        graphArchiveFile: File,
        supportArchiveFile: File,
        stagingDirectory: File,
    ) {
        val canonicalRoot = stagingDirectory.canonicalFile
        var extractedBytes = 0L
        var entryCount = 0
        val writtenFiles = mutableSetOf<String>()

        ZipInputStream(FileInputStream(archiveFile)).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                entryCount += 1
                require(entryCount <= MAX_ARCHIVE_ENTRIES) { "The offline map archive contains too many files." }
                val rawName = entry.name
                val name = if (entry.isDirectory) rawName.removeSuffix("/") else rawName
                require(
                    name.isNotBlank() && !name.startsWith("/") && !name.contains('\\') &&
                        name.split('/').none { it == ".." || it == "." || it.isBlank() } &&
                        !name.contains(':')
                ) { "The offline map archive contains an unsafe path." }
                val allowed = name == PMTILES_FILE || name == STYLE_FILE ||
                    name.startsWith("fonts/") || name.startsWith("sprites/") ||
                    name.startsWith("LICENSES/") || name == "fonts" || name == "sprites" || name == "LICENSES"
                require(allowed) { "The offline map archive contains an unexpected file: $name" }

                val outputFile = File(canonicalRoot, name).canonicalFile
                require(outputFile.path.startsWith(canonicalRoot.path + File.separator)) {
                    "The offline map archive attempted to write outside its package directory."
                }
                if (entry.isDirectory) {
                    outputFile.mkdirs()
                    zip.closeEntry()
                    continue
                }
                require(writtenFiles.add(name)) { "The offline map archive contains a duplicate file." }
                outputFile.parentFile?.mkdirs()
                FileOutputStream(outputFile).use { output ->
                    val buffer = ByteArray(32 * 1024)
                    while (true) {
                        val count = zip.read(buffer)
                        if (count < 0) break
                        extractedBytes += count
                        require(extractedBytes <= MAX_EXTRACTED_BYTES) {
                            "The extracted offline map package exceeds the supported size."
                        }
                        output.write(buffer, 0, count)
                    }
                    output.fd.sync()
                }
                zip.closeEntry()
            }
        }
        require(extractedBytes == manifest.mapExtractedSizeBytes) {
            "The extracted map package size did not match its manifest."
        }

        val pmtilesFile = File(stagingDirectory, PMTILES_FILE)
        val graphFile = File(stagingDirectory, VALHALLA_GRAPH_FILE)
        require(graphArchiveFile.renameTo(graphFile)) {
            "The verified Valhalla graph could not be moved into the staging package."
        }
        require(graphFile.length() == manifest.valhallaGraphSizeBytes) {
            "The Valhalla graph size did not match its manifest."
        }
        require(sha256(graphFile) == manifest.valhallaGraphSha256) {
            "The Valhalla graph checksum did not match the package manifest."
        }
        require(graphFile.length() >= 512L) { "The Valhalla tile extract is too small to be valid." }
        val graphMagic = ByteArray(5)
        java.io.RandomAccessFile(graphFile, "r").use { file ->
            file.seek(257L)
            require(file.read(graphMagic) == graphMagic.size && String(graphMagic, Charsets.US_ASCII) == "ustar") {
                "The Valhalla graph is not a supported USTAR tile extract."
            }
        }
        extractSupportArchive(manifest, supportArchiveFile, stagingDirectory)
        val styleTemplateFile = File(stagingDirectory, STYLE_FILE)
        require(pmtilesFile.isFile && pmtilesFile.length() > 8L) {
            "The offline map archive is missing its PMTiles file."
        }
        require(styleTemplateFile.isFile && styleTemplateFile.length() in 1L..2_000_000L) {
            "The offline map archive is missing a valid local style."
        }
        require(hasFilesUnder(File(stagingDirectory, "fonts"))) {
            "The offline map archive is missing its local MapLibre fonts."
        }
        require(hasFilesUnder(File(stagingDirectory, "sprites"))) {
            "The offline map archive is missing its local MapLibre sprites."
        }
        require(hasFilesUnder(File(stagingDirectory, "LICENSES"))) {
            "The offline map archive is missing its data and asset licenses."
        }
        require(sha256(pmtilesFile) == manifest.pmtilesSha256) {
            "The PMTiles file checksum did not match the package manifest."
        }
        val magic = ByteArray(7)
        FileInputStream(pmtilesFile).use { input ->
            require(input.read(magic) == magic.size && String(magic, Charsets.US_ASCII) == "PMTiles") {
                "The downloaded map archive does not contain a valid PMTiles file."
            }
        }

        val styleTemplate = styleTemplateFile.readText(Charsets.UTF_8)
        require(sha256(styleTemplate.toByteArray(Charsets.UTF_8)) == manifest.styleTemplateSha256) {
            "The local MapLibre style checksum did not match the package manifest."
        }
        validateStyleTemplate(styleTemplate)

        // Resolve file URIs against the final versioned directory before the staging
        // directory is atomically renamed into place.
        val finalDirectory = File(installRoot, manifest.packageVersion)
        val pmtilesPath = encodeAbsolutePath(File(finalDirectory, PMTILES_FILE))
        val packageDirectoryPath = encodeAbsolutePath(finalDirectory)
        val installedStyle = styleTemplate
            .replace(PMTILES_TOKEN, pmtilesPath)
            .replace(PACKAGE_DIR_TOKEN, packageDirectoryPath)
        require(!installedStyle.contains(PMTILES_TOKEN) && !installedStyle.contains(PACKAGE_DIR_TOKEN)) {
            "The local MapLibre style contains an unresolved package path."
        }
        FileOutputStream(styleTemplateFile, false).use { output ->
            output.write(installedStyle.toByteArray(Charsets.UTF_8))
            output.fd.sync()
        }
    }

    private fun extractSupportArchive(
        manifest: OfflineMapPackageManifest,
        archiveFile: File,
        stagingDirectory: File,
    ) {
        val allowedFiles = setOf(VALHALLA_ADMIN_FILE, VALHALLA_TIMEZONE_FILE)
        val extracted = mutableSetOf<String>()
        var extractedBytes = 0L
        ZipInputStream(FileInputStream(archiveFile)).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                require(!entry.isDirectory) { "The Valhalla support archive must contain files at its root." }
                val name = entry.name
                require(name in allowedFiles && !name.contains('/') && !name.contains('\\') && !name.contains(':')) {
                    "The Valhalla support archive contains an unexpected or unsafe path."
                }
                require(extracted.add(name)) { "The Valhalla support archive contains a duplicate file." }
                val outputFile = File(stagingDirectory, name).canonicalFile
                require(outputFile.parentFile == stagingDirectory.canonicalFile) {
                    "The Valhalla support archive attempted to write outside its package directory."
                }
                FileOutputStream(outputFile).use { output ->
                    val buffer = ByteArray(32 * 1024)
                    while (true) {
                        val count = zip.read(buffer)
                        if (count < 0) break
                        extractedBytes += count
                        require(extractedBytes <= MAX_SUPPORT_EXTRACTED_BYTES) {
                            "The Valhalla support databases exceed the supported extracted size."
                        }
                        output.write(buffer, 0, count)
                    }
                    output.fd.sync()
                }
                zip.closeEntry()
            }
        }
        require(extracted == allowedFiles) {
            "The Valhalla support archive must include both admin.sqlite and tz_world.sqlite."
        }
        require(extractedBytes == manifest.valhallaSupportExtractedSizeBytes) {
            "The extracted Valhalla support database size did not match its manifest."
        }
        val admin = File(stagingDirectory, VALHALLA_ADMIN_FILE)
        val timezone = File(stagingDirectory, VALHALLA_TIMEZONE_FILE)
        require(isSqliteDatabase(admin) && isSqliteDatabase(timezone)) {
            "The Valhalla support archive contains an invalid SQLite database."
        }
        require(sha256(admin) == manifest.valhallaAdminSha256) {
            "The Valhalla admin database checksum did not match the package manifest."
        }
        require(sha256(timezone) == manifest.valhallaTimezoneSha256) {
            "The Valhalla timezone database checksum did not match the package manifest."
        }
    }

    private fun isSqliteDatabase(file: File): Boolean {
        if (!file.isFile || file.length() < 100L) return false
        val header = ByteArray(16)
        FileInputStream(file).use { input ->
            if (input.read(header) != header.size) return false
        }
        return String(header, Charsets.US_ASCII) == "SQLite format 3\u0000"
    }

    private fun validateStyleTemplate(style: String) {
        val root = runCatching { JsonParser.parseString(style).asJsonObject }
            .getOrElse { throw IOException("The local MapLibre style is invalid JSON.", it) }
        val sources = root.getAsJsonObject("sources")
            ?: throw IOException("The local MapLibre style is missing its PMTiles source.")
        val sourceUrls = sources.entrySet().mapNotNull { (_, value) ->
            value.takeIf { it.isJsonObject }?.asJsonObject?.get("url")?.takeIf { it.isJsonPrimitive }?.asString
        }
        require(sourceUrls.size == sources.size() && sourceUrls.isNotEmpty() && sourceUrls.all {
            it == "pmtiles://file://$PMTILES_TOKEN"
        } && sources.entrySet().all { (_, source) ->
            source.isJsonObject && !source.asJsonObject.has("tiles")
        }) { "The local MapLibre style must use only the packaged PMTiles source." }
        val glyphs = root.get("glyphs")?.asString.orEmpty()
        val sprite = root.get("sprite")?.asString.orEmpty()
        require(glyphs == "file://$PACKAGE_DIR_TOKEN/fonts/{fontstack}/{range}.pbf") {
            "The local MapLibre style must use its packaged glyph fonts."
        }
        require(sprite == "file://$PACKAGE_DIR_TOKEN/sprites/v4/light") {
            "The local MapLibre style must use its packaged sprite assets."
        }
    }

    private fun writeInstalledPointer(manifest: OfflineMapPackageManifest) {
        val packageDirectory = File(installRoot, manifest.packageVersion)
        val styleFile = File(packageDirectory, STYLE_FILE)
        val pointer = InstalledPointer(
            packageVersion = manifest.packageVersion,
            installedAt = Instant.now().toString(),
            pmtilesSha256 = manifest.pmtilesSha256,
            valhallaGraphSha256 = manifest.valhallaGraphSha256,
            valhallaAdminSha256 = manifest.valhallaAdminSha256,
            valhallaTimezoneSha256 = manifest.valhallaTimezoneSha256,
            installedStyleSha256 = sha256(styleFile),
        )
        val temporary = File(installRoot, "current.json.tmp")
        FileOutputStream(temporary, false).use { output ->
            output.write(gson.toJson(pointer).toByteArray(Charsets.UTF_8))
            output.fd.sync()
        }
        val destination = pointerFile.toPath()
        try {
            java.nio.file.Files.move(
                temporary.toPath(),
                destination,
                java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                java.nio.file.StandardCopyOption.ATOMIC_MOVE,
            )
        } catch (_: java.nio.file.AtomicMoveNotSupportedException) {
            java.nio.file.Files.move(
                temporary.toPath(),
                destination,
                java.nio.file.StandardCopyOption.REPLACE_EXISTING,
            )
        }
    }

    private fun readInstalledPointer(): InstalledPointer? {
        if (!pointerFile.isFile || pointerFile.length() !in 1L..16_384L) return null
        return runCatching {
            gson.fromJson(pointerFile.readText(Charsets.UTF_8), InstalledPointer::class.java)
        }.getOrNull()
    }

    private fun readInstalledVersion(): String? {
        val pointer = readInstalledPointer() ?: return null
        return pointer.packageVersion.takeIf(VERSION_PATTERN::matches)
            ?.takeIf { version ->
                val packageDirectory = File(installRoot, version)
                File(packageDirectory, STYLE_FILE).isFile &&
                    File(packageDirectory, PMTILES_FILE).isFile &&
                    File(packageDirectory, VALHALLA_GRAPH_FILE).isFile &&
                    File(packageDirectory, VALHALLA_ADMIN_FILE).isFile &&
                    File(packageDirectory, VALHALLA_TIMEZONE_FILE).isFile
            }
    }

    private fun isInstalledPackageIntact(version: String): Boolean = runCatching {
        if (!VERSION_PATTERN.matches(version)) return@runCatching false
        val pointer = readInstalledPointer() ?: return@runCatching false
        if (pointer.packageVersion != version) return@runCatching false
        val directory = File(installRoot, version)
        val style = File(directory, STYLE_FILE)
        val pmtiles = File(directory, PMTILES_FILE)
        val graph = File(directory, VALHALLA_GRAPH_FILE)
        val admin = File(directory, VALHALLA_ADMIN_FILE)
        val timezone = File(directory, VALHALLA_TIMEZONE_FILE)
        if (
            !style.isFile || style.length() !in 1L..2_000_000L ||
            !pmtiles.isFile || !graph.isFile || graph.length() < 512L ||
            !admin.isFile || !timezone.isFile ||
            !hasFilesUnder(File(directory, "fonts")) ||
            !hasFilesUnder(File(directory, "sprites")) ||
            !hasFilesUnder(File(directory, "LICENSES"))
        ) return@runCatching false
        listOf(
            pointer.pmtilesSha256 to pmtiles,
            pointer.valhallaGraphSha256 to graph,
            pointer.valhallaAdminSha256 to admin,
            pointer.valhallaTimezoneSha256 to timezone,
            pointer.installedStyleSha256 to style,
        ).all { (expected, file) ->
            expected?.matches(Regex("[0-9a-f]{64}")) == true && sha256(file) == expected
        }
    }.getOrDefault(false)

    private fun readLimitedText(body: okhttp3.ResponseBody, limit: Long): String {
        if (body.contentLength() > limit) throw IOException("The offline map manifest is larger than the supported limit.")
        val output = java.io.ByteArrayOutputStream()
        body.byteStream().use { input ->
            val buffer = ByteArray(8 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                if (output.size().toLong() + count > limit) {
                    throw IOException("The offline map manifest is larger than the supported limit.")
                }
                output.write(buffer, 0, count)
            }
        }
        return output.toString(Charsets.UTF_8.name())
    }

    private fun hasFilesUnder(directory: File): Boolean =
        directory.isDirectory && directory.walkTopDown().any { it.isFile && it.length() > 0L }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return toHex(digest.digest())
    }

    private fun sha256(bytes: ByteArray): String =
        toHex(MessageDigest.getInstance("SHA-256").digest(bytes))

    private fun toHex(bytes: ByteArray): String =
        bytes.joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') }

    private fun encodeAbsolutePath(file: File): String = file.absolutePath
        .replace("%", "%25")
        .replace(" ", "%20")
        .replace("#", "%23")
        .replace("?", "%3F")

    private fun formatMegabytes(bytes: Long): String =
        String.format(Locale.US, "%.1f MB", bytes.toDouble() / (1024.0 * 1024.0))
}
