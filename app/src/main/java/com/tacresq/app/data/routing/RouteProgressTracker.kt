package com.tacresq.app.data.routing

import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Tracks progress along one immutable route using validated GPS fixes.
 *
 * Progress is monotonic for the lifetime of this tracker. Create a new tracker
 * when a route is replaced; do not reuse it across destinations or reroutes.
 * This is local guidance only and never changes incident/assignment status.
 */
class RouteProgressTracker(
    private val route: RouteResult,
    private val maxAccuracyMeters: Double = MAX_ACCURACY_METERS,
    private val baseOffRouteMeters: Double = BASE_OFF_ROUTE_METERS,
) {
    private val segments: List<RouteSegment>
    private val totalGeometryMeters: Double
    private var furthestAlongMeters = 0.0

    init {
        require(route.geometry.size in 2..5_000)
        require(route.geometry.all(RouteCoordinate::isValid))
        require(route.distanceMeters.isFinite() && route.distanceMeters > 0.0)
        require(route.durationSeconds.isFinite() && route.durationSeconds > 0.0)
        require(maxAccuracyMeters.isFinite() && maxAccuracyMeters > 0.0)
        require(baseOffRouteMeters.isFinite() && baseOffRouteMeters > 0.0)

        var cumulative = 0.0
        segments = route.geometry.zipWithNext().map { (start, end) ->
            val length = haversineMeters(start, end)
            RouteSegment(start, end, cumulative, length).also { cumulative += length }
        }
        totalGeometryMeters = cumulative
        require(totalGeometryMeters.isFinite() && totalGeometryMeters > 0.0)
    }

    @Synchronized
    fun update(
        location: RouteCoordinate,
        accuracyMeters: Float?,
        nowEpochMillis: Long,
    ): RouteProgress? {
        if (!location.isValid() || !route.isUsable(nowEpochMillis)) return null
        val accuracy = accuracyMeters?.toDouble()
        if (accuracy == null || !accuracy.isFinite() || accuracy < 0.0 ||
            accuracy > maxAccuracyMeters
        ) return null

        val nearest = nearestPoint(location)
        if (!nearest.distanceMeters.isFinite()) return null
        val offRouteThreshold = maxOf(baseOffRouteMeters, accuracy * 2.0)
        val offRoute = nearest.distanceMeters > offRouteThreshold
        if (!offRoute) {
            furthestAlongMeters = maxOf(
                furthestAlongMeters,
                nearest.alongRouteMeters.coerceIn(0.0, totalGeometryMeters),
            )
        }

        val progressFraction = (furthestAlongMeters / totalGeometryMeters).coerceIn(0.0, 1.0)
        // Use the provider's road distance for user-facing values; simplified route geometry
        // can be slightly shorter or longer than the routed road distance.
        val distanceAlongRouteMeters = route.distanceMeters * progressFraction
        val nextInstruction = nextInstruction(distanceAlongRouteMeters)
        return RouteProgress(
            updatedAtEpochMillis = nowEpochMillis,
            distanceFromRouteMeters = nearest.distanceMeters,
            distanceAlongRouteMeters = distanceAlongRouteMeters,
            distanceRemainingMeters = (route.distanceMeters - distanceAlongRouteMeters).coerceAtLeast(0.0),
            progressFraction = progressFraction,
            nearestRoutePoint = nearest.coordinate,
            segmentIndex = nearest.segmentIndex,
            isOffRoute = offRoute,
            nextInstruction = nextInstruction?.instruction,
            distanceToNextInstructionMeters = nextInstruction?.distanceRemainingMeters,
        )
    }

    private fun nearestPoint(location: RouteCoordinate): NearestPoint {
        val latitudeScale = METERS_PER_DEGREE_LATITUDE
        val longitudeScale = latitudeScale * cos(Math.toRadians(location.latitude))
        var best: NearestPoint? = null

        segments.forEachIndexed { index, segment ->
            val ax = (segment.start.longitude - location.longitude) * longitudeScale
            val ay = (segment.start.latitude - location.latitude) * latitudeScale
            val bx = (segment.end.longitude - location.longitude) * longitudeScale
            val by = (segment.end.latitude - location.latitude) * latitudeScale
            val dx = bx - ax
            val dy = by - ay
            val lengthSquared = dx * dx + dy * dy
            val fraction = if (lengthSquared <= 0.0) 0.0
                else (-(ax * dx + ay * dy) / lengthSquared).coerceIn(0.0, 1.0)
            val projectedX = ax + fraction * dx
            val projectedY = ay + fraction * dy
            val distance = sqrt(projectedX * projectedX + projectedY * projectedY)
            val along = segment.distanceBeforeMeters + segment.lengthMeters * fraction
            val candidate = NearestPoint(
                distanceMeters = distance,
                alongRouteMeters = along,
                coordinate = RouteCoordinate(
                    latitude = segment.start.latitude +
                        (segment.end.latitude - segment.start.latitude) * fraction,
                    longitude = segment.start.longitude +
                        (segment.end.longitude - segment.start.longitude) * fraction,
                ),
                segmentIndex = index,
            )
            if (best == null || candidate.distanceMeters < best!!.distanceMeters) best = candidate
        }
        return requireNotNull(best)
    }

    private fun nextInstruction(alongMeters: Double): InstructionProgress? {
        var cumulative = 0.0
        route.instructions.forEach { instruction ->
            val distance = instruction.distanceMeters
            if (distance == null || !distance.isFinite() || distance < 0.0) return@forEach
            val end = cumulative + distance
            if (alongMeters < end) {
                return InstructionProgress(instruction, (end - alongMeters).coerceAtLeast(0.0))
            }
            cumulative = end
        }
        return null
    }

    private data class RouteSegment(
        val start: RouteCoordinate,
        val end: RouteCoordinate,
        val distanceBeforeMeters: Double,
        val lengthMeters: Double,
    )

    private data class NearestPoint(
        val distanceMeters: Double,
        val alongRouteMeters: Double,
        val coordinate: RouteCoordinate,
        val segmentIndex: Int,
    )

    private data class InstructionProgress(
        val instruction: RouteInstruction,
        val distanceRemainingMeters: Double,
    )

    companion object {
        const val MAX_ACCURACY_METERS = 75.0
        const val BASE_OFF_ROUTE_METERS = 75.0
        private const val METERS_PER_DEGREE_LATITUDE = 111_195.0
        private const val EARTH_RADIUS_METERS = 6_371_000.0

        private fun haversineMeters(a: RouteCoordinate, b: RouteCoordinate): Double {
            val lat1 = Math.toRadians(a.latitude)
            val lat2 = Math.toRadians(b.latitude)
            val deltaLat = lat2 - lat1
            val deltaLon = Math.toRadians(b.longitude - a.longitude)
            val h = sin(deltaLat / 2.0) * sin(deltaLat / 2.0) +
                cos(lat1) * cos(lat2) * sin(deltaLon / 2.0) * sin(deltaLon / 2.0)
            return 2.0 * EARTH_RADIUS_METERS * atan2(sqrt(h.coerceIn(0.0, 1.0)), sqrt((1.0 - h).coerceAtLeast(0.0)))
        }
    }
}

/** A display-only snapshot; it cannot be used to mutate incident or assignment state. */
data class RouteProgress(
    val updatedAtEpochMillis: Long,
    val distanceFromRouteMeters: Double,
    val distanceAlongRouteMeters: Double,
    val distanceRemainingMeters: Double,
    val progressFraction: Double,
    val nearestRoutePoint: RouteCoordinate,
    val segmentIndex: Int,
    val isOffRoute: Boolean,
    val nextInstruction: RouteInstruction?,
    val distanceToNextInstructionMeters: Double?,
)
