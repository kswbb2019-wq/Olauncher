package app.olauncher.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SecretPinTest {
    @Test fun defaultIs0911() {
        assertTrue(SecretPin.matches("", "0911"))
        assertFalse(SecretPin.matches("", "1234"))
        assertFalse(SecretPin.matches("", "09110"))
        assertEquals(4, SecretPin.length(""))
    }

    @Test fun changedPin() {
        val stored = SecretPin.encode("246813")
        assertTrue(SecretPin.matches(stored, "246813"))
        assertFalse(SecretPin.matches(stored, "0911"))
        assertFalse(SecretPin.matches(stored, "24681"))
        assertEquals(6, SecretPin.length(stored))
        assertFalse(stored.contains("246813"))
    }

    @Test fun saltDiffers() {
        assertNotEquals(SecretPin.encode("1111"), SecretPin.encode("1111"))
    }

    @Test fun brokenStoredFallsBackToDefault() {
        assertTrue(SecretPin.matches("garbage", "0911"))
        assertTrue(SecretPin.matches("4:zz:yy", "0911"))
        assertTrue(SecretPin.matches("4:abc:00", "0911"))
        assertEquals(4, SecretPin.length("99:aa:bb"))
    }

    @Test fun validity() {
        assertTrue(SecretPin.isValid("0000"))
        assertTrue(SecretPin.isValid("12345678"))
        assertFalse(SecretPin.isValid("123"))
        assertFalse(SecretPin.isValid("123456789"))
        assertFalse(SecretPin.isValid("12a4"))
        assertFalse(SecretPin.isValid("١٢٣٤"))
    }
}
