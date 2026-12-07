package com.tacresq.app.ui.profile

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AccountInputRulesTest {
    @Test
    fun normalizesLocalPhilippineMobileToE164() {
        assertEquals("+639171234567", AccountInputRules.normalizePhilippineMobile("0917 123 4567"))
    }

    @Test
    fun acceptsInternationalPhilippineMobileFormats() {
        assertEquals("+639171234567", AccountInputRules.normalizePhilippineMobile("+63 917-123-4567"))
        assertEquals("+639171234567", AccountInputRules.normalizePhilippineMobile("639171234567"))
        assertEquals("+638951234567", AccountInputRules.normalizePhilippineMobile("0895 123 4567"))
    }

    @Test
    fun rejectsNonPhilippineOrMalformedMobileNumbers() {
        assertNull(AccountInputRules.normalizePhilippineMobile("0917123456"))
        assertNull(AccountInputRules.normalizePhilippineMobile("+14155552671"))
        assertNull(AccountInputRules.normalizePhilippineMobile("+639001234567"))
        assertNull(AccountInputRules.normalizePhilippineMobile("09AB1234567"))
    }

    @Test
    fun normalizesAndValidatesSixDigitSmsCodes() {
        assertEquals("123456", AccountInputRules.normalizeSmsCode("12 34a56"))
        assertEquals("123456", AccountInputRules.normalizeSmsCode("123456789"))
        assertEquals(true, AccountInputRules.isValidSmsCode("123456"))
        assertEquals(false, AccountInputRules.isValidSmsCode("12345"))
        assertEquals(false, AccountInputRules.isValidSmsCode("12a456"))
    }

    @Test
    fun trimsAndCollapsesFullNameWhitespace() {
        assertEquals("Juan Dela Cruz", AccountInputRules.normalizeFullName("  Juan   Dela Cruz  "))
        assertNull(AccountInputRules.validateFullName("  Juan   Dela Cruz  "))
    }

    @Test
    fun rejectsBlankAndOverlongNames() {
        assertEquals("Full name is required.", AccountInputRules.validateFullName("   "))
        assertEquals("Full name must be 120 characters or fewer.", AccountInputRules.validateFullName("A".repeat(121)))
    }
}
