package com.tacresq.app.data.routing

import android.content.Context
import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import com.tacresq.app.data.maps.OfflineMapPackageRepository
import com.valhalla.valhalla.Valhalla
import com.valhalla.valhalla.config.ValhallaConfigFactory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.Closeable
import java.io.File
import kotlin.math.abs

internal interface ValhallaEngineAdapter : Closeable {
    fun routeRaw(requestJson: String): String
}

internal fun interface ValhallaEngineFactory {
    fun create(tileExtractPath: String, adminDatabasePath: String, timezoneDatabasePath: String): ValhallaEngineAdapter
}

/**
 * Local routing implementation. Route coordinates are passed only to the embedded Valhalla
 * engine; this provider makes no HTTP requests and never falls back to Render.
 */
class ValhallaLocalRoutingProvider private constructor(
    context: Context,
    private val packageRepository: OfflineMapPackageRepository,
    private val engineFactory: ValhallaEngineFactory,
    private val clockMillis: () -> Long,
    private val ioDispatcher: CoroutineDispatcher,
) : RoutingProvider, Closeable {
    constructor(
        context: Context,
        packageRepository: OfflineMapPackageRepository,
    ) : this(
        context.applicationContext,
        packageRepository,
        DefaultValhallaEngineFactory(context.applicationContext),
        System::currentTimeMillis,
        Dispatchers.IO,
    )

    internal constructor(
        context: Context,
        packageRepository: OfflineMapPackageRepository,
        engineFactory: ValhallaEngineFactory,
        clockMillis: () -> Long,
    ) : this(
        context.applicationContext,
        packageRepository,
        engineFactory,
        clockMillis,
        Dispatchers.IO,
    )

    private val appContext = context.applicationContext
    private val gson = Gson()
    private val engineLock = Any()
    private var engine: ValhallaEngineAdapter? = null
    private var enginePackageVersion: String? = null

    override suspend fun providerDisclosure(): Result<RouteProviderDisclosure> =
        Result.success(RouteProviderDisclosure("embedded_valhalla"))

    override suspend fun route(
        incidentId: Long,
        origin: RouteCoordinate,
        destination: RouteCoordinate,
        mode: RouteMode,
    ): Result<RouteResult> = withContext(ioDispatcher) {
        if (incidentId <= 0L) {
            return@withContext Result.failure(IllegalArgumentException("A valid incident is required for route calculation."))
        }
        if (!origin.isValid() || !destination.isValid()) {
            return@withContext Result.failure(IllegalArgumentException("The route coordinates are invalid."))
        }

        try {
            val tileExtractPath = packageRepository.loadInstalledValhallaTileExtractPath()
                ?: return@withContext Result.failure(
                    IllegalStateException("Install the verified Tacloban offline package to enable on-device routing."),
                )
            val supportPaths = packageRepository.loadInstalledValhallaSupportPaths()
                ?: return@withContext Result.failure(
                    IllegalStateException("The installed routing package is missing its admin or timezone database."),
                )
            val packageVersion = packageRepository.state.value.installedVersion
                ?: File(tileExtractPath).parentFile?.name
                ?: return@withContext Result.failure(
                    IllegalStateException("The installed Valhalla package version could not be identified."),
                )

            val responseJson = synchronized(engineLock) {
                if (engine == null || enginePackageVersion != packageVersion) {
                    engine?.close()
                    engine = null
                    enginePackageVersion = null
                    val newEngine = engineFactory.create(
                        tileExtractPath,
                        supportPaths.adminDatabasePath,
                        supportPaths.timezoneDatabasePath,
                    )
                    engine = newEngine
                    enginePackageVersion = packageVersion
                }
                checkNotNull(engine).routeRaw(buildRequestJson(origin, destination, mode))
            }

            val response = gson.fromJson(responseJson, ValhallaRouteResponse::class.java)
                ?: throw IllegalStateException("Valhalla returned an empty route response.")
            val trip = response.trip
                ?: throw IllegalStateException("Valhalla could not find a route between these locations.")
            val summary = trip.summary
                ?: throw IllegalStateException("Valhalla returned a route without a summary.")
            val distanceMeters = summary.lengthKilometers
                ?.takeIf { it.isFinite() && it > 0.0 }
                ?.times(1_000.0)
                ?: throw IllegalStateException("Valhalla returned an invalid route distance.")
            val durationSeconds = summary.timeSeconds
                ?.takeIf { it.isFinite() && it > 0.0 }
                ?: throw IllegalStateException("Valhalla returned an invalid route duration.")

            val geometry = buildList {
                trip.legs.orEmpty().forEach { leg ->
                    val shape = leg.encodedShape?.takeIf(String::isNotBlank) ?: return@forEach
                    val points = decodePolyline6(shape)
                    if (isNotEmpty() && points.isNotEmpty() &&
                        abs(last().latitude - points.first().latitude) < 0.0000001 &&
                        abs(last().longitude - points.first().longitude) < 0.0000001
                    ) {
                        addAll(points.drop(1))
                    } else {
                        addAll(points)
                    }
                }
            }
            val instructions = trip.legs.orEmpty().flatMap { leg ->
                leg.maneuvers.orEmpty().mapNotNull { maneuver ->
                    val text = maneuver.instruction?.trim()?.takeIf(String::isNotEmpty) ?: return@mapNotNull null
                    val maneuverDistance = maneuver.lengthKilometers
                        ?.takeIf { it.isFinite() && it >= 0.0 }
                        ?.times(1_000.0)
                    val maneuverDuration = maneuver.timeSeconds
                        ?.takeIf { it.isFinite() && it >= 0.0 }
                    RouteInstruction(
                        text = text.take(300),
                        distanceMeters = maneuverDistance,
                        durationSeconds = maneuverDuration,
                    )
                }
            }

            val result = RouteResult(
                incidentId = incidentId,
                origin = origin,
                destination = destination,
                geometry = geometry,
                distanceMeters = distanceMeters,
                durationSeconds = durationSeconds,
                instructions = instructions,
                generatedAtEpochMillis = clockMillis(),
            )
            if (!result.isUsable(clockMillis())) {
                Result.failure(IllegalStateException("The on-device route did not pass route validation."))
            } else {
                Result.success(result)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            Result.failure(
                IllegalStateException(
                    failure.message?.takeIf(String::isNotBlank) ?: "On-device route calculation failed.",
                    failure,
                ),
            )
        }
    }

    override fun close() {
        synchronized(engineLock) {
            runCatching { engine?.close() }
            engine = null
            enginePackageVersion = null
        }
    }

    private fun buildRequestJson(
        origin: RouteCoordinate,
        destination: RouteCoordinate,
        mode: RouteMode,
    ): String {
        fun location(point: RouteCoordinate) = JsonObject().apply {
            addProperty("lat", point.latitude)
            addProperty("lon", point.longitude)
        }
        val locations = JsonArray().apply {
            add(location(origin))
            add(location(destination))
        }
        return JsonObject().apply {
            add("locations", locations)
            addProperty("costing", mode.valhallaCosting())
            addProperty("units", "kilometers")
            add("directions_options", JsonObject().apply {
                addProperty("units", "kilometers")
            })
        }.let(gson::toJson)
    }

    private fun decodePolyline6(encoded: String): List<RouteCoordinate> {
        if (encoded.isBlank()) return emptyList()
        val index = intArrayOf(0)
        var latitude = 0L
        var longitude = 0L
        val points = ArrayList<RouteCoordinate>()
        while (index[0] < encoded.length) {
            latitude += decodeDelta(encoded, index)
            longitude += decodeDelta(encoded, index)
            val point = RouteCoordinate(latitude / 1_000_000.0, longitude / 1_000_000.0)
            require(point.isValid()) { "Valhalla returned invalid route geometry." }
            points += point
            require(points.size <= 20_000) { "Valhalla returned too many route geometry points." }
        }
        return points
    }

    private fun decodeDelta(encoded: String, index: IntArray): Long {
        var result = 0L
        var shift = 0
        while (true) {
            require(index[0] < encoded.length) { "Valhalla returned a truncated route geometry." }
            val chunk = encoded[index[0]++].code - 63
            require(chunk in 0..63) { "Valhalla returned invalid encoded route geometry." }
            result = result or ((chunk and 0x1f).toLong() shl shift)
            if (chunk < 0x20) break
            shift += 5
            require(shift <= 60) { "Valhalla returned an overflowing route geometry value." }
        }
        return if ((result and 1L) != 0L) -(result shr 1) else (result shr 1)
    }

    private class DefaultValhallaEngineFactory(
        context: Context,
    ) : ValhallaEngineFactory {
        private val appContext = context.applicationContext

        override fun create(
            tileExtractPath: String,
            adminDatabasePath: String,
            timezoneDatabasePath: String,
        ): ValhallaEngineAdapter {
            val moshi = Moshi.Builder()
                .add(KotlinJsonAdapterFactory())
                .build()
            val baseConfig = ValhallaConfigFactory.usingTileExtract(tileExtractPath)
            val configAdapter = moshi.adapter(baseConfig::class.java)
            val configJson = JsonParser.parseString(configAdapter.toJson(baseConfig)).asJsonObject
            val mjolnir = configJson.getAsJsonObject("mjolnir")
                ?: throw IllegalStateException("The Valhalla config is missing its mjolnir settings.")
            mjolnir.addProperty("admin", adminDatabasePath)
            mjolnir.addProperty("timezone", timezoneDatabasePath)
            val config = ValhallaConfigFactory.fromJson(configJson.toString(), moshi)
            val valhalla = Valhalla(appContext, config)
            return object : ValhallaEngineAdapter {
                override fun routeRaw(requestJson: String): String = valhalla.routeRaw(requestJson)
                override fun close() = valhalla.close()
            }
        }
    }
}
