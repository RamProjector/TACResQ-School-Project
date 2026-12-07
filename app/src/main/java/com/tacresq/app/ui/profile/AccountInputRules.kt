package com.tacresq.app.ui.profile

import com.google.i18n.phonenumbers.PhoneNumberUtil

/**
 * Account form normalization and validation rules.
 * Phone parsing uses Google's maintained numbering metadata rather than
 * assuming every Philippine mobile prefix begins with 09.
 */
internal object AccountInputRules {
    private val phoneUtil: PhoneNumberUtil = PhoneNumberUtil.getInstance()

    fun normalizeFullName(value: String): String =
        value.trim().replace(Regex("\\s+"), " ")

    fun normalizeSmsCode(value: String): String = value.filter(Char::isDigit).take(6)

    fun isValidSmsCode(value: String): Boolean = value.matches(Regex("^[0-9]{6}$"))

    fun validateFullName(value: String): String? {
        val normalized = normalizeFullName(value)
        if (normalized.isEmpty()) return "Full name is required."
        if (normalized.length > 120) return "Full name must be 120 characters or fewer."
        if (normalized.any { Character.isISOControl(it) }) return "Full name contains unsupported characters."
        return null
    }

    fun normalizePhilippineMobile(value: String): String? {
        val candidate = value.trim()
        if (candidate.isEmpty()) return null
        return runCatching {
            val parsed = phoneUtil.parse(candidate, "PH")
            if (parsed.countryCode != 63 ||
                !phoneUtil.isValidNumberForRegion(parsed, "PH") ||
                phoneUtil.getNumberType(parsed) != PhoneNumberUtil.PhoneNumberType.MOBILE
            ) {
                null
            } else {
                phoneUtil.format(parsed, PhoneNumberUtil.PhoneNumberFormat.E164)
            }
        }.getOrNull()
    }
}
