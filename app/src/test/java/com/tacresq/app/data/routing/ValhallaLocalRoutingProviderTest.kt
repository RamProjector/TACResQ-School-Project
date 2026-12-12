package com.tacresq.app.data.routing

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.Closeable
import kotlin.math.roundToLong

class ValhallaLocalRoutingProviderTest {
    @Test
    fun calculatesRouteOnDeviceAndReusesOneEngine() = runBlocking {
        val points = listOf(
            RouteCoordinate(11.250000, 125.000000),
            RouteCoordinate(11.251000, 125.002000),
        )
        val factory = FakeEngineFactory(routeResponse(points))
        val source = FakePackageSource(installedPackage("2026.12.10.1"))
        val provider = ValhallaLocalRoutingProvider(
            packageSource = source,
            engineFactory = factory,
            clockMillis = { 1_800_000_000_000L },
            ioDispatcher = Dispatchers.Unconfined,
        )

        val disclosure = provider.providerDisclosure(41L).getOrThrow()
        assertTrue(disclosure.isOnDevice())
        assertNull(disclosure.consentRecipient())

        val first = provider.route(points.first(), points.last(), RouteMode.DRIVING, 41L).getOrThrow()
        val second = provider.route(points.first(), points.last(), RouteMode.DRIVING, 41L).getOrThrow()

        assertEquals(1_200.0, first.distanceMeters, 0.001)
        assertEquals(300.0, first.durationSeconds, 0.001)
        assertEquals(2, first.geometry.size)
        assertEquals(points.first().latitude, first.geometry.first().latitude, 0.000001)
        assertEquals(points.last().longitude, first.geometry.last().longitude, 0.000001)
        assertEquals("Turn right", first.instructions.single().text)
        assertEquals(1, factory.engines.size)
        assertEquals(first, second)
        assertTrue(factory.engines.single().lastRequest!!.contains("\"costing\":\"auto\""))
        assertTrue(factory.engines.single().lastRequest!!.contains("\"lon\":125.0"))

        provider.close()
        assertTrue(factory.engines.single().closed)
    }

    @Test
    fun rebuildsEngineOnlyWhenInstalledPackageVersionChanges() = runBlocking {
        val points = listOf(RouteCoordinate(11.25, 125.0), RouteCoordinate(11.251, 125.002))
        val factory = FakeEngineFactory(routeResponse(points))
        val source = FakePackageSource(installedPackage("2026.12.10.1"))
        val provider = ValhallaLocalRoutingProvider(
            packageSource = source,
            engineFactory = factory,
            clockMillis = { 1_800_000_000_000L },
            ioDispatcher = Dispatchers.Unconfined,
        )

        provider.route(points.first(), points.last(), RouteMode.DRIVING, 41L).getOrThrow()
        source.current = installedPackage("2026.12.10.2")
        provider.route(points.first(), points.last(), RouteMode.DRIVING, 41L).getOrThrow()

        assertEquals(2, factory.engines.size)
        assertTrue(factory.engines.first().closed)
        assertFalse(factory.engines.last().closed)
        provider.close()
        assertTrue(factory.engines.last().closed)
    }

    @Test
    fun rebuildsEngineWhenSameVersionPackageArtifactsAreRepaired() = runBlocking {
        val points = listOf(RouteCoordinate(11.25, 125.0), RouteCoordinate(11.251, 125.002))
        val factory = FakeEngineFactory(routeResponse(points))
        val source = FakePackageSource(installedPackage("2026.12.10.1", fingerprint = "original"))
        val provider = ValhallaLocalRoutingProvider(
            packageSource = source,
            engineFactory = factory,
            clockMillis = { 1_800_000_000_000L },
            ioDispatcher = Dispatchers.Unconfined,
        )

        provider.route(points.first(), points.last(), RouteMode.DRIVING, 41L).getOrThrow()
        source.current = installedPackage("2026.12.10.1", fingerprint = "repaired")
        provider.route(points.first(), points.last(), RouteMode.DRIVING, 41L).getOrThrow()

        assertEquals(2, factory.engines.size)
        assertTrue(factory.engines.first().closed)
        assertFalse(factory.engines.last().closed)
        provider.close()
    }

    @Test
    fun failsClosedWhenNoVerifiedOfflinePackageIsInstalled() = runBlocking {
        val points = listOf(RouteCoordinate(11.25, 125.0), RouteCoordinate(11.251, 125.002))
        val factory = FakeEngineFactory(routeResponse(points))
        val provider = ValhallaLocalRoutingProvider(
            packageSource = FakePackageSource(null),
            engineFactory = factory,
            clockMillis = { 1_800_000_000_000L },
            ioDispatcher = Dispatchers.Unconfined,
        )

        assertTrue(provider.route(points.first(), points.last(), RouteMode.DRIVING, 41L).isFailure)
        assertTrue(factory.engines.isEmpty())
    }

    private class FakePackageSource(
        var current: InstalledValhallaPackage?,
    ) : OfflineRoutingPackageSource {
        override suspend fun loadInstalledValhallaPackage(): InstalledValhallaPackage? = current
    }

    private class FakeEngineFactory(
        private val response: String,
    ) : ValhallaEngineFactory {
        val engines = mutableListOf<FakeEngine>()

        override fun create(
            tileExtractPath: String,
            adminDatabasePath: String,
            timezoneDatabasePath: String,
        ): ValhallaEngineAdapter {
            assertTrue(tileExtractPath.endsWith("valhalla_tiles.tar"))
            assertTrue(adminDatabasePath.endsWith("admin.sqlite"))
            assertTrue(timezoneDatabasePath.endsWith("tz_world.sqlite"))
            return FakeEngine(response).also(engines::add)
        }
    }

    private class FakeEngine(
        private val response: String,
    ) : ValhallaEngineAdapter {
        var lastRequest: String? = null
        var closed = false

        override fun routeRaw(requestJson: String): String {
            lastRequest = requestJson
            return response
        }

        override fun close() {
            closed = true
        }
    }

    private fun installedPackage(version: String, fingerprint: String = version) = InstalledValhallaPackage(
        version = version,
        tileExtractPath = "/offline/$version/valhalla_tiles.tar",
        adminDatabasePath = "/offline/$version/admin.sqlite",
        timezoneDatabasePath = "/offline/$version/tz_world.sqlite",
        fingerprint = fingerprint,
    )

    private fun routeResponse(points: List<RouteCoordinate>): String {
        val encodedShapeJson = com.google.gson.Gson().toJson(encodePolyline6(points))
        return """
            {
              "trip": {
                "summary": { "length": 1.2, "time": 300 },
                "legs": [
                  {
                    "shape": $encodedShapeJson,
                    "maneuvers": [
                      { "instruction": "Turn right", "length": 0.2, "time": 45 }
                    ]
                  }
                ]
              }
            }
        """.trimIndent()
    }

    private fun encodePolyline6(points: List<RouteCoordinate>): String {
        val output = StringBuilder()
        var previousLatitude = 0L
        var previousLongitude = 0L
        points.forEach { point ->
            val latitude = (point.latitude * 1_000_000.0).roundToLong()
            val longitude = (point.longitude * 1_000_000.0).roundToLong()
            appendEncodedDelta(output, latitude - previousLatitude)
            appendEncodedDelta(output, longitude - previousLongitude)
            previousLatitude = latitude
            previousLongitude = longitude
        }
        return output.toString()
    }

    private fun appendEncodedDelta(output: StringBuilder, delta: Long) {
        var value = if (delta < 0L) (delta shl 1).inv() else delta shl 1
        while (value >= 0x20L) {
            output.append(((0x20L or (value and 0x1fL)) + 63L).toInt().toChar())
            value = value shr 5
        }
        output.append((value + 63L).toInt().toChar())
    }
}
