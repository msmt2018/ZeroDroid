package dev.zerodroid.core.model

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GuestDeviceIdentityTest {
    @Test
    fun acceptsLocallyAdministeredUnicastMacAndValidImei() {
        val identity = GuestDeviceIdentity(
            serialNumber = "zerodroid-guest-01",
            wifiMacAddress = "02:00:00:00:00:01",
            imei = "490154203237518"
        )
        assertTrue(identity.requestsTelephonyIdentity)
    }

    @Test
    fun acceptsLocallyAdministeredMacAddressesBeyondCommonPrefixes() {
        listOf("06:00:00:00:00:02", "0A:00:00:00:00:03", "0E:00:00:00:00:04", "12:00:00:00:00:05")
            .forEach { mac -> GuestDeviceIdentity("guest", mac) }
    }

    @Test
    fun acceptsIdentityWithoutTelephony() {
        val identity = GuestDeviceIdentity("guest-02", "06:00:00:00:00:02")
        assertFalse(identity.requestsTelephonyIdentity)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsMulticastMac() {
        GuestDeviceIdentity("guest", "03:00:00:00:00:01")
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsGloballyAdministeredMac() {
        GuestDeviceIdentity("guest", "00:11:22:33:44:55")
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsMalformedImei() {
        GuestDeviceIdentity("guest", "02:00:00:00:00:01", "12345")
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsImeiWithInvalidLuhnCheckDigit() {
        GuestDeviceIdentity("guest", "02:00:00:00:00:01", "490154203237519")
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsBlankSerial() {
        GuestDeviceIdentity(" ", "02:00:00:00:00:01")
    }
}
