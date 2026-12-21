package com.tacresq.app.data.routing

import kotlinx.coroutines.CancellationException
import java.util.LinkedHashMap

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
    private val disclosedProviders = LinkedHashMap<Long, RoutingProvider>()

    override suspend fun providerDisclosure(incidentId: Long): Result<RouteProviderDisclosure> {
        if (incidentId <= 0L) {
            return Result.failure(IllegalArgumentException("A valid incident is required to verify its routing provider."))
        }
        synchronized(disclosedProviders) { disclosedProviders.remove(incidentId) }
        val localDisclosure = try {
            localProvider.providerDisclosure(incidentId)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            Result.failure(failure)
        }
        val local = localDisclosure.getOrNull()
        if (local != null && local.isOnDevice()) {
            rememberProvider(incidentId, localProvider)
            return Result.success(local)
        }

        val online = onlineProvider
            ?: return Result.failure(
                localDisclosure.exceptionOrNull()
                    ?: IllegalStateException("No verified offline routing package or online route provider is available."),
            )
        val onlineDisclosure = try {
            online.providerDisclosure(incidentId)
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
        rememberProvider(incidentId, online)
        return Result.success(disclosure)
    }

    override suspend fun route(
        origin: RouteCoordinate,
        destination: RouteCoordinate,
        mode: RouteMode,
        incidentId: Long,
    ): Result<RouteResult> {
        if (incidentId <= 0L) {
            return Result.failure(IllegalArgumentException("A valid incident is required for routing."))
        }
        val provider = synchronized(disclosedProviders) { disclosedProviders[incidentId] }
            ?: return Result.failure(
                IllegalStateException("Verify the routing provider for this incident before sending route coordinates."),
            )
        return try {
            provider.route(origin, destination, mode, incidentId)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            Result.failure(failure)
        }
    }

    private fun rememberProvider(incidentId: Long, provider: RoutingProvider) {
        synchronized(disclosedProviders) {
            disclosedProviders.remove(incidentId)
            disclosedProviders[incidentId] = provider
            while (disclosedProviders.size > 128) {
                disclosedProviders.remove(disclosedProviders.keys.first())
            }
        }
    }
}
