package com.example

import com.example.account.LocalPinHasher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalOwnerVaultTest {

    @Test
    fun validateNewPinEnforcesLengthBounds() {
        assertNotNull(LocalPinHasher.validateNewPin(""))
        assertNotNull(LocalPinHasher.validateNewPin("12345"))
        assertNull(LocalPinHasher.validateNewPin("123456"))
        assertNull(LocalPinHasher.validateNewPin("piano-owner-2026"))
        assertNotNull(LocalPinHasher.validateNewPin("a".repeat(LocalPinHasher.MAX_PIN_LENGTH + 1)))
    }

    @Test
    fun hashPinUsesSaltAndProducesDistinctDigests() {
        val saltA = LocalPinHasher.generateSalt()
        val saltB = LocalPinHasher.generateSalt()
        val hashA = LocalPinHasher.hashPin("987654".toCharArray(), saltA, iterations = 10_000)
        val hashB = LocalPinHasher.hashPin("987654".toCharArray(), saltB, iterations = 10_000)

        assertEquals(32, hashA.size)
        assertFalse(hashA.contentEquals(hashB))
    }

    @Test
    fun verifyPinAcceptsExactMatchAndRejectsWrongPin() {
        val salt = LocalPinHasher.generateSalt()
        val stored = LocalPinHasher.hashPin("482913".toCharArray(), salt, iterations = 10_000)

        assertTrue(LocalPinHasher.verifyPin("482913".toCharArray(), salt, stored, iterations = 10_000))
        assertFalse(LocalPinHasher.verifyPin("482914".toCharArray(), salt, stored, iterations = 10_000))
        assertFalse(LocalPinHasher.verifyPin("".toCharArray(), salt, stored, iterations = 10_000))
    }

    @Test
    fun computeLockoutMsEscalatesAfterThreshold() {
        assertEquals(0L, LocalPinHasher.computeLockoutMs(0))
        assertEquals(0L, LocalPinHasher.computeLockoutMs(4))
        assertEquals(60_000L, LocalPinHasher.computeLockoutMs(5))
        assertEquals(60_000L, LocalPinHasher.computeLockoutMs(9))
        assertEquals(120_000L, LocalPinHasher.computeLockoutMs(10))
        assertEquals(240_000L, LocalPinHasher.computeLockoutMs(15))
    }
}
