package com.tacresq.app.ui.profile

/**
 * Account form normalization and validation rules.
 *
 * Philippine mobile numbers are stored in canonical international format
 * (+639XXXXXXXXX), regardless of whether the user enters 09XXXXXXXXX,
 * 639XXXXXXXXX, or +639XXXXXXXXX.
 */
internal object AccountInputRules {
    fun normalizeFullName(value: String): String =
        value.trim().replace(Regex("\\s+"), " ")

    fun validateFullName(value: String): String? {
        val normalized = normalizeFullName(value)
        if (normalized.isEmpty()) return "Full name is required."
        if (normalized.length > 120) return "Full name must be 120 characters or fewer."
        if (normalized.any { Character.isISOControl(it) }) return "Full name contains unsupported characters."
        return null
    }

    fun normalizePhilippineMobile(value: String): String? {
        val compact = value.trim().replace(Regex("[\\s().-]"), "")
        val digits = compact.removePrefix("+")
        val international = when {
            compact.startsWith("+639") && digits.matches(Regex("639[0-9]{9}")) -> digits
            digits.matches(Regex("639[0-9]{9}")) -> digits
            digits.matches(Regex("09[0-9]{9}")) -> "63" + digits.drop(1)
            else -> return null
        }
        return "+$international"
    }
}
