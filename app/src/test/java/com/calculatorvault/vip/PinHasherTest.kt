package com.calculatorvault.vip

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PinHasherTest {
    @Test fun samePinAndSaltProduceMatchingCredential() {
        val salt = ByteArray(16) { it.toByte() }
        val hash = PinHasher.derive("4826", salt)

        assertTrue(PinHasher.matches("4826", salt, hash))
        assertFalse(PinHasher.matches("4827", salt, hash))
    }

    @Test fun differentSaltsProduceDifferentHashes() {
        val firstSalt = ByteArray(16) { 1 }
        val secondSalt = ByteArray(16) { 2 }

        assertFalse(
            PinHasher.derive("4826", firstSalt).contentEquals(
                PinHasher.derive("4826", secondSalt)
            )
        )
    }
}
