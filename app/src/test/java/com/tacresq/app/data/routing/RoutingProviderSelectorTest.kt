package com.tacresq.app.data.routing

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RoutingProviderSelectorTest {
    private val route = RouteResult(
        geometry = listOf(RouteCoordinate(11.25, 125.0), RouteCoordinate(11.251, 125.001)),
        distanceMeters = 500.0,
        durationSeconds = 90.0,
        generatedAtEpochMillis = 1_800_000_000_000L,
    )

    @Test
    fun prefersInstalledOnDeviceProvider() = runBlocking {
        val local = FakeProvider(RouteProviderDisclosure("embedded_valhalla"))
        val online = FakeProvider(RouteProviderDisclosure("private_osrm"))
        val selector = RoutingProviderSelector(local, online)

        val disclosure = selector.providerDisclosure(10L).getOrThrow()
        selector.route(route.originForTest(), route.destinationForTest(), RouteMode.DRIVING, 10L).getOrThrow()

        assertTrue(disclosure.isOnDevice())
        assertEquals(1, local.routeCalls)
        assertEquals(0, online.routeCalls)
    }

    @Test
    fun selectsOnlineOnlyWhenLocalPackageIsUnavailable() = runBlocking {
        val local = FakeProvider(null)
        val online = FakeProvider(RouteProviderDisclosure("private_osrm"))
        val selector = RoutingProviderSelector(local, online)

        val disclosure = selector.providerDisclosure(10L).getOrThrow()
        selector.route(route.originForTest(), route.destinationForTest(), RouteMode.DRIVING, 10L).getOrThrow()

        assertEquals("private_osrm", disclosure.providerId)
        assertEquals(0, local.routeCalls)
        assertEquals(1, online.routeCalls)
    }

    @Test
    fun doesNotSilentlyFallbackWhenSelectedLocalRouteFails() = runBlocking {
        val local = FakeProvider(RouteProviderDisclosure("embedded_valhalla"), routeResult = Result.failure(IllegalStateException("No road graph coverage.")))
        val online = FakeProvider(RouteProviderDisclosure("private_osrm"))
        val selector = RoutingProviderSelector(local, online)

        selector.providerDisclosure(10L).getOrThrow()
        val result = selector.route(route.originForTest(), route.destinationForTest(), RouteMode.DRIVING, 10L)

        assertTrue(result.isFailure)
        assertEquals(1, local.routeCalls)
        assertEquals(0, online.routeCalls)
    }

    @Test
    fun providerDisclosureForAnotherIncidentDoesNotChangeAnActiveIncidentSelection() = runBlocking {
        val local = FakeProvider(
            RouteProviderDisclosure("embedded_valhalla"),
            unavailableIncidentIds = setOf(20L),
        )
        val online = FakeProvider(RouteProviderDisclosure("private_osrm"))
        val selector = RoutingProviderSelector(local, online)

        assertTrue(selector.providerDisclosure(10L).getOrThrow().isOnDevice())
        assertEquals("private_osrm", selector.providerDisclosure(20L).getOrThrow().providerId)

        selector.route(route.originForTest(), route.destinationForTest(), RouteMode.DRIVING, 10L).getOrThrow()
        selector.route(route.originForTest(), route.destinationForTest(), RouteMode.DRIVING, 20L).getOrThrow()

        assertEquals(1, local.routeCalls)
        assertEquals(1, online.routeCalls)
    }

    @Test
    fun refusesCoordinatesBeforeProviderDisclosure() = runBlocking {
        val local = FakeProvider(RouteProviderDisclosure("embedded_valhalla"))
        val selector = RoutingProviderSelector(local, null)

        assertTrue(selector.route(route.originForTest(), route.destinationForTest(), RouteMode.DRIVING, 10L).isFailure)
        assertEquals(0, local.routeCalls)
    }

    private class FakeProvider(
        private val disclosure: RouteProviderDisclosure?,
        private val routeResult: Result<RouteResult> = Result.success(
            RouteResult(
                geometry = listOf(RouteCoordinate(11.25, 125.0), RouteCoordinate(11.251, 125.001)),
                distanceMeters = 500.0,
                durationSeconds = 90.0,
                generatedAtEpochMillis = 1_800_000_000_000L,
            ),
        ),
        private val unavailableIncidentIds: Set<Long> = emptySet(),
    ) : RoutingProvider {
        var routeCalls = 0

        override suspend fun providerDisclosure(incidentId: Long): Result<RouteProviderDisclosure> =
            if (incidentId in unavailableIncidentIds) {
                Result.failure(IllegalStateException("No local package for this incident."))
            } else {
                disclosure?.let(Result.Companion::success)
                    ?: Result.failure(IllegalStateException("No local package."))
            }

        override suspend fun route(
            origin: RouteCoordinate,
            destination: RouteCoordinate,
            mode: RouteMode,
            incidentId: Long,
        ): Result<RouteResult> {
            routeCalls += 1
            return routeResult
        }
    }

    private fun RouteResult.originForTest() = RouteCoordinate(11.25, 125.0)
    private fun RouteResult.destinationForTest() = RouteCoordinate(11.251, 125.001)
}
