package com.tacresq.app.ui

/**
 * A small, role-neutral navigation stack for the mobile activity.
 *
 * The stack stores only route identity, never incident data or permissions.
 * Screens continue to load and authorize their content through their existing
 * ViewModels and repository calls.
 */
internal data class ActivityRoute(
    val destination: AppDestination,
    val selectedIncidentId: Long? = null,
    val selectedChatIncidentId: Long? = null,
)

internal object ActivityNavigationEngine {
    fun encode(route: ActivityRoute): String = listOf(
        route.destination.name,
        route.selectedIncidentId?.toString().orEmpty(),
        route.selectedChatIncidentId?.toString().orEmpty(),
    ).joinToString("|")

    fun decode(encoded: String?): ActivityRoute? {
        if (encoded.isNullOrBlank()) return null
        val parts = encoded.split("|", limit = 3)
        if (parts.size != 3) return null
        val destination = runCatching { AppDestination.valueOf(parts[0]) }.getOrNull() ?: return null
        fun parseOptionalId(value: String): Long? {
            if (value.isEmpty()) return null
            return value.toLongOrNull()?.takeIf { it > 0L }
        }
        val incidentId = parseOptionalId(parts[1])
        val chatIncidentId = parseOptionalId(parts[2])
        if ((parts[1].isNotEmpty() && incidentId == null) ||
            (parts[2].isNotEmpty() && chatIncidentId == null)
        ) return null
        return ActivityRoute(destination, incidentId, chatIncidentId)
    }

    fun push(stack: List<String>, route: ActivityRoute): List<String> {
        val encoded = encode(route)
        return if (stack.lastOrNull() == encoded) stack else stack + encoded
    }

    /** Top-level tabs are roots, not an unbounded history of repeated tab taps. */
    fun selectTopLevel(destination: AppDestination): List<String> =
        listOf(encode(ActivityRoute(destination)))

    /**
     * Pop a child route. From a top-level tab, Back returns to the role's primary
     * destination; from the primary destination, the system may finish the activity.
     */
    fun back(stack: List<String>): List<String>? {
        if (stack.isEmpty()) return null
        if (stack.size > 1) return stack.dropLast(1)
        val current = decode(stack.last()) ?: return null
        return if (current.destination != AppDestination.PRIMARY) {
            listOf(encode(ActivityRoute(AppDestination.PRIMARY)))
        } else null
    }

    fun consumeIncidentSelection(stack: List<String>): List<String> {
        val route = decode(stack.lastOrNull()) ?: return stack
        if (route.selectedIncidentId == null) return stack
        return stack.dropLast(1) + encode(route.copy(selectedIncidentId = null))
    }

    fun canGoBack(stack: List<String>): Boolean = back(stack) != null
}
