package com.tacresq.app.data.security

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class PlayIntegrityTokenProviderTest {
    @Test
    fun requestHashMatchesServerCanonicalEncoding() {
        val hash = PlayIntegrityTokenProvider.buildRequestHash(
            challengeId = "123e4567-e89b-42d3-a456-426614174000",
            challenge = "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA",
            profileId = "42",
            authSessionId = "123e4567-e89b-42d3-a456-426614174001",
            deviceUid = "123e4567-e89b-42d3-a456-426614174002",
        )

        assertEquals(
            "00359ecbf1bb24b3da4377b176d35f965f96e89991bb1e835ce586769f3cbab5",
            hash,
        )
    }

    @Test
    fun requestHashChangesWhenDeviceBindingChanges() {
        val first = PlayIntegrityTokenProvider.buildRequestHash(
            "123e4567-e89b-42d3-a456-426614174000",
            "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA",
            "42",
            "123e4567-e89b-42d3-a456-426614174001",
            "123e4567-e89b-42d3-a456-426614174002",
        )
        val second = PlayIntegrityTokenProvider.buildRequestHash(
            "123e4567-e89b-42d3-a456-426614174000",
            "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA",
            "42",
            "123e4567-e89b-42d3-a456-426614174001",
            "123e4567-e89b-42d3-a456-426614174003",
        )

        assertNotEquals(first, second)
    }

    @Test
    fun requestHashRejectsMalformedContext() {
        assertThrows(IllegalArgumentException::class.java) {
            PlayIntegrityTokenProvider.buildRequestHash(
                "not-a-uuid",
                "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA",
                "42",
                "123e4567-e89b-42d3-a456-426614174001",
                "123e4567-e89b-42d3-a456-426614174002",
            )
        }
    }
}
