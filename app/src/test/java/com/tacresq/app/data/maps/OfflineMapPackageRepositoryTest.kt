package com.tacresq.app.data.maps

import com.google.gson.Gson
import com.tacresq.app.data.remote.TacOfflineMapApi
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.Response
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

class OfflineMapPackageRepositoryTest {
    @Test
    fun installSpaceIncludesTheLargestTemporarySupportChunk() {
        val fixture = packageFixture(version = "2026.12.10.1")
        val manifest = Gson().fromJson(fixture.manifestJson, OfflineMapPackageManifest::class.java)
        val largestChunk = manifest.valhallaSupportChunks.maxOf { it.sizeBytes }
        val expected = manifest.packageSizeBytes + manifest.valhallaGraphSizeBytes +
            manifest.valhallaSupportSizeBytes + largestChunk +
            manifest.mapExtractedSizeBytes + manifest.valhallaSupportExtractedSizeBytes +
            20L * 1024L * 1024L

        assertEquals(expected, requiredOfflineMapInstallSpace(manifest))
    }

    @Test
    fun installsVerifiedPackageAndResolvesAllLocalStylePaths() = runBlocking {
        val root = createTempDirectory()
        try {
            val fixture = packageFixture(version = "2026.12.10.1")
            val api = FakeOfflineMapApi(fixture.manifestJson, fixture.archive, fixture.graphArchive, fixture.supportArchive)
            val repository = OfflineMapPackageRepository(root, api)

            assertTrue(repository.refresh().isSuccess)
            assertTrue(repository.downloadAndInstall().isSuccess)
            assertEquals("2026.12.10.1", repository.state.value.installedVersion)

            val installedStyle = repository.loadInstalledStyleJson()
            assertNotNull(installedStyle)
            assertTrue(installedStyle!!.contains("pmtiles://file:///"))
            assertTrue(installedStyle.contains("/tacloban.pmtiles"))
            assertTrue(installedStyle.contains("file:///"))
            assertTrue(installedStyle.contains("/fonts/{fontstack}/{range}.pbf"))
            assertTrue(installedStyle.contains("/sprites/v4/light"))

            val installRoot = File(root, "offline-maps/tacloban")
            assertTrue(File(installRoot, "current.json").isFile)
            assertTrue(File(installRoot, "2026.12.10.1/tacloban.pmtiles").isFile)
            assertTrue(File(installRoot, "2026.12.10.1/valhalla_tiles.tar").isFile)
            assertTrue(repository.loadInstalledValhallaTileExtractPath()?.endsWith("valhalla_tiles.tar") == true)
            assertNotNull(repository.loadInstalledValhallaSupportPaths())
            assertTrue(File(installRoot, "2026.12.10.1/LICENSES/ODbL.txt").isFile)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun repairsCorruptedInstalledPackageWhenTheManifestVersionIsUnchanged() = runBlocking {
        val root = createTempDirectory()
        try {
            val fixture = packageFixture(version = "2026.12.10.1")
            val api = FakeOfflineMapApi(fixture.manifestJson, fixture.archive, fixture.graphArchive, fixture.supportArchive)
            val repository = OfflineMapPackageRepository(root, api)

            assertTrue(repository.refresh().isSuccess)
            assertTrue(repository.downloadAndInstall().isSuccess)
            val graph = File(root, "offline-maps/tacloban/2026.12.10.1/valhalla_tiles.tar")
            graph.writeBytes("corrupted graph".toByteArray())
            assertEquals(null, repository.loadInstalledValhallaPackage())

            assertTrue(repository.downloadAndInstall().isSuccess)
            assertTrue(graph.readBytes().contentEquals(fixture.graphArchive))
            assertNotNull(repository.loadInstalledValhallaPackage())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun checksumMismatchDoesNotReplacePreviouslyInstalledPackage() = runBlocking {
        val root = createTempDirectory()
        try {
            val first = packageFixture(version = "2026.12.10.1")
            val api = FakeOfflineMapApi(first.manifestJson, first.archive, first.graphArchive, first.supportArchive)
            val repository = OfflineMapPackageRepository(root, api)

            assertTrue(repository.refresh().isSuccess)
            assertTrue(repository.downloadAndInstall().isSuccess)
            val originalStyle = repository.loadInstalledStyleJson()

            val second = packageFixture(version = "2026.12.10.2", declaredPackageSha256 = "0".repeat(64))
            api.manifestJson = second.manifestJson
            api.archive = second.archive
            api.graphArchive = second.graphArchive
            api.supportArchive = second.supportArchive

            assertTrue(repository.refresh().isSuccess)
            assertTrue(repository.downloadAndInstall().isFailure)
            assertEquals("2026.12.10.1", repository.state.value.installedVersion)
            assertEquals(originalStyle, repository.loadInstalledStyleJson())
            assertFalse(File(root, "offline-maps/tacloban/2026.12.10.2").exists())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun rejectsZipSlipEntriesBeforeWritingOutsideStagingDirectory() = runBlocking {
        val root = createTempDirectory()
        try {
            val fixture = packageFixture(
                version = "2026.12.10.1",
                extraEntries = mapOf("../escape.txt" to "not allowed".toByteArray()),
            )
            val repository = OfflineMapPackageRepository(
                root,
                FakeOfflineMapApi(fixture.manifestJson, fixture.archive, fixture.graphArchive, fixture.supportArchive),
            )

            assertTrue(repository.refresh().isSuccess)
            assertTrue(repository.downloadAndInstall().isFailure)
            assertFalse(File(root, "offline-maps/escape.txt").exists())
            assertEquals(null, repository.state.value.installedVersion)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun rejectsPackagesLargerThanSupabaseFreeStorageLimit() = runBlocking {
        val root = createTempDirectory()
        try {
            val fixture = packageFixture(
                version = "2026.12.10.1",
                declaredSizeBytes = OfflineMapPackageRepository.MAX_PACKAGE_BYTES + 1L,
            )
            val repository = OfflineMapPackageRepository(
                root,
                FakeOfflineMapApi(fixture.manifestJson, fixture.archive, fixture.graphArchive, fixture.supportArchive),
            )

            assertTrue(repository.refresh().isFailure)
            assertEquals(null, repository.state.value.manifest)
            assertEquals(null, repository.state.value.installedVersion)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun rejectsValhallaGraphChecksumMismatchWithoutInstallingBasemapAlone() = runBlocking {
        val root = createTempDirectory()
        try {
            val fixture = packageFixture(
                version = "2026.12.10.1",
                declaredGraphSha256 = "0".repeat(64),
            )
            val repository = OfflineMapPackageRepository(
                root,
                FakeOfflineMapApi(fixture.manifestJson, fixture.archive, fixture.graphArchive, fixture.supportArchive),
            )

            assertTrue(repository.refresh().isSuccess)
            assertTrue(repository.downloadAndInstall().isFailure)
            assertEquals(null, repository.state.value.installedVersion)
            assertFalse(File(root, "offline-maps/tacloban/2026.12.10.1/tacloban.pmtiles").exists())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun rejectsStylesThatReferenceRemoteMapResources() = runBlocking {
        val root = createTempDirectory()
        try {
            val fixture = packageFixture(
                version = "2026.12.10.1",
                styleOverride = styleTemplate().replace(
                    "file://__TACRESQ_PACKAGE_DIR__/fonts/{fontstack}/{range}.pbf",
                    "https://example.invalid/fonts/{fontstack}/{range}.pbf",
                ),
            )
            val repository = OfflineMapPackageRepository(
                root,
                FakeOfflineMapApi(fixture.manifestJson, fixture.archive, fixture.graphArchive, fixture.supportArchive),
            )

            assertTrue(repository.refresh().isSuccess)
            assertTrue(repository.downloadAndInstall().isFailure)
            assertEquals(null, repository.state.value.installedVersion)
        } finally {
            root.deleteRecursively()
        }
    }

    private data class PackageFixture(
        val manifestJson: String,
        val archive: ByteArray,
        val graphArchive: ByteArray,
        val supportArchive: ByteArray,
    )

    private class FakeOfflineMapApi(
        var manifestJson: String,
        var archive: ByteArray,
        var graphArchive: ByteArray,
        var supportArchive: ByteArray,
    ) : TacOfflineMapApi {
        override suspend fun downloadOfflineMapObject(path: String): Response<okhttp3.ResponseBody> {
            val payload = if (path == OfflineMapPackageRepository.MANIFEST_PATH) {
                manifestJson.toByteArray()
            } else if (path.endsWith(".tar")) {
                graphArchive
            } else if (path.endsWith("support.zip.part000")) {
                supportArchive.copyOfRange(0, supportArchive.size / 2)
            } else if (path.endsWith("support.zip.part001")) {
                supportArchive.copyOfRange(supportArchive.size / 2, supportArchive.size)
            } else {
                archive
            }
            val contentType = when {
                path == OfflineMapPackageRepository.MANIFEST_PATH -> "application/json".toMediaType()
                path.endsWith(".tar") -> "application/x-tar".toMediaType()
                else -> "application/zip".toMediaType()
            }
            return Response.success(payload.toResponseBody(contentType))
        }
    }

    private fun packageFixture(
        version: String,
        declaredPackageSha256: String? = null,
        declaredSizeBytes: Long? = null,
        styleOverride: String? = null,
        declaredGraphSha256: String? = null,
        extraEntries: Map<String, ByteArray> = emptyMap(),
    ): PackageFixture {
        val pmtiles = "PMTiles".toByteArray() + ByteArray(64) { it.toByte() }
        val style = styleOverride ?: styleTemplate()
        val archive = zipPackage(pmtiles, style, extraEntries)
        val graphArchive = ByteArray(1024).apply {
            "tacloban".toByteArray().copyInto(this, 0)
            "ustar".toByteArray().copyInto(this, 257)
        }
        val adminDatabase = sqliteFixture()
        val timezoneDatabase = sqliteFixture()
        val supportArchive = zipSupport(adminDatabase, timezoneDatabase)
        val manifest = OfflineMapPackageManifest(
            schemaVersion = 1,
            packageVersion = version,
            region = "tacloban",
            osmSnapshot = "2026-12-09T00:00:00Z",
            packagePath = "tacloban/$version/tacloban-map.zip",
            packageSizeBytes = declaredSizeBytes ?: archive.size.toLong(),
            mapExtractedSizeBytes = zipUncompressedSize(archive),
            packageSha256 = declaredPackageSha256 ?: sha256(archive),
            pmtilesSha256 = sha256(pmtiles),
            styleTemplateSha256 = sha256(style.toByteArray()),
            valhallaGraphPath = "tacloban/$version/valhalla_tiles.tar",
            valhallaGraphSizeBytes = graphArchive.size.toLong(),
            valhallaGraphSha256 = declaredGraphSha256 ?: sha256(graphArchive),
            valhallaSupportPath = "tacloban/$version/valhalla-support.zip",
            valhallaSupportSizeBytes = supportArchive.size.toLong(),
            valhallaSupportExtractedSizeBytes = adminDatabase.size.toLong() + timezoneDatabase.size.toLong(),
            valhallaSupportSha256 = sha256(supportArchive),
            valhallaSupportChunks = listOf(
                supportArchive.copyOfRange(0, supportArchive.size / 2).let { chunk ->
                    OfflineMapSupportChunk(
                        path = "tacloban/$version/valhalla-support.zip.part000",
                        sizeBytes = chunk.size.toLong(),
                        sha256 = sha256(chunk),
                    )
                },
                supportArchive.copyOfRange(supportArchive.size / 2, supportArchive.size).let { chunk ->
                    OfflineMapSupportChunk(
                        path = "tacloban/$version/valhalla-support.zip.part001",
                        sizeBytes = chunk.size.toLong(),
                        sha256 = sha256(chunk),
                    )
                },
            ),
            valhallaAdminSha256 = sha256(adminDatabase),
            valhallaTimezoneSha256 = sha256(timezoneDatabase),
            minZoom = 0,
            maxZoom = 15,
            bounds = OfflineMapPackageBounds(
                west = 124.8,
                south = 11.1,
                east = 125.2,
                north = 11.4,
            ),
            attribution = "© OpenStreetMap contributors · ODbL 1.0",
        )
        return PackageFixture(Gson().toJson(manifest), archive, graphArchive, supportArchive)
    }

    private fun styleTemplate(): String = """
        {
          "version": 8,
          "glyphs": "file://__TACRESQ_PACKAGE_DIR__/fonts/{fontstack}/{range}.pbf",
          "sprite": "file://__TACRESQ_PACKAGE_DIR__/sprites/v4/light",
          "sources": {
            "protomaps": {
              "type": "vector",
              "url": "pmtiles://file://__TACRESQ_PMTILES_FILE__"
            }
          },
          "layers": []
        }
    """.trimIndent()

    private fun zipPackage(
        pmtiles: ByteArray,
        style: String,
        extraEntries: Map<String, ByteArray>,
    ): ByteArray {
        val output = ByteArrayOutputStream()
        ZipOutputStream(output).use { zip ->
            listOf("fonts/", "sprites/", "LICENSES/").forEach { directory ->
                zip.putNextEntry(ZipEntry(directory))
                zip.closeEntry()
            }
            val entries = linkedMapOf(
                "tacloban.pmtiles" to pmtiles,
                "style.json" to style.toByteArray(),
                "fonts/Noto Sans Regular/0-255.pbf" to byteArrayOf(1, 2, 3),
                "sprites/v4/light.json" to "{}".toByteArray(),
                "sprites/v4/light.png" to byteArrayOf(1, 2, 3),
                "LICENSES/ODbL.txt" to "OpenStreetMap ODbL".toByteArray(),
            )
            entries.putAll(extraEntries)
            entries.forEach { (name, bytes) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(bytes)
                zip.closeEntry()
            }
        }
        return output.toByteArray()
    }

    private fun zipUncompressedSize(archive: ByteArray): Long {
        var total = 0L
        ZipInputStream(ByteArrayInputStream(archive)).use { zip ->
            val buffer = ByteArray(8 * 1024)
            while (true) {
                val entry = zip.nextEntry ?: break
                while (true) {
                    val count = zip.read(buffer)
                    if (count < 0) break
                    total += count
                }
                zip.closeEntry()
            }
        }
        return total
    }

    private fun sqliteFixture(): ByteArray = ByteArray(128).apply {
        byteArrayOf(83, 81, 76, 105, 116, 101, 32, 102, 111, 114, 109, 97, 116, 32, 51, 0).copyInto(this, 0)
    }

    private fun zipSupport(adminDatabase: ByteArray, timezoneDatabase: ByteArray): ByteArray {
        val output = ByteArrayOutputStream()
        ZipOutputStream(output).use { zip ->
            zip.putNextEntry(ZipEntry("admin.sqlite"))
            zip.write(adminDatabase)
            zip.closeEntry()
            zip.putNextEntry(ZipEntry("tz_world.sqlite"))
            zip.write(timezoneDatabase)
            zip.closeEntry()
        }
        return output.toByteArray()
    }

    private fun createTempDirectory(): File =
        java.nio.file.Files.createTempDirectory("tacresq-offline-map-test").toFile()

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') }
}
