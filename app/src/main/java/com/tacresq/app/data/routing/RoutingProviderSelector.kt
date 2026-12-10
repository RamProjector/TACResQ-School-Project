package com.tacresq.app.data.routing

import kotlinx.coroutines.CancellationException

/**
 * Selects one routing recipient before any route coordinates are sent.
 * A verified installed local graph is preferred. Online routing is considered only when the
 * local package is unavailable and its own disclosure succeeds. Route failures never trigger
 * silent fallback to another provider.
 */
class RoutingProviderSelector(
    private val localProvider: RoutingProvider,
    private val onlineProvider: RoutingProvider?,
) : RoutingProvider {
    @Volatile
    private var disclosedProvider: RoutingProvider? = null

    override suspend fun providerDisclosure(): Result<RouteProviderDisclosure> {
        disclosedProvider = null
        val localDisclosure = try {
            localProvider.providerDisclosure()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            Result.failure(failure)
        }
        val local = localDisclosure.getOrNull()
        if (local != null && local.isOnDevice()) {
            disclosedProvider = localProvider
            return Result.success(local)
        }

        val online = onlineProvider
            ?: return Result.failure(
                localDisclosure.exceptionOrNull()
                    ?: IllegalStateException("No verified offline routing package or online route provider is available."),
            )
        val onlineDisclosure = try {
            online.providerDisclosure()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            Result.failure(failure)
        }
        val disclosure = onlineDisclosure.getOrNull()
            ?: return Result.failure(
                onlineDisclosure.exceptionOrNull()
                    ?: IllegalStateException("The online routing provider could not be verified."),
            )
        if (disclosure.isOnDevice() || disclosure.consentRecipient() == null) {
            return Result.failure(IllegalStateException("The online routing provider disclosure is invalid."))
        }
        disclosedProvider = online
        return Result.success(disclosure)
    }

    override suspend fun route(
        origin: RouteCoordinate,
        destination: RouteCoordinate,
        mode: RouteMode,
        incidentId: Long,
    ): Result<RouteResult> {
        val provider = disclosedProvider
            ?: return Result.failure(
                IllegalStateException("Verify the routing provider before sending route coordinates."),
            )
        return try {
            provider.route(origin, destination, mode, incidentId)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            Result.failure(failure)
        }
    }
}
