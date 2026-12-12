package dev.zerodroid.core.runtime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GuestHypervisorBackendContractTest {
    @Test
    fun acceptsAlignedNonOverlappingGuestRamAndReservedRegion() {
        val regions = listOf(
            GuestMemoryRegionSpec(0x40000000L, 0x40000000L, GuestMemoryRegionSpec.Kind.RAM),
            GuestMemoryRegionSpec(0x80000000L, 0x100000L, GuestMemoryRegionSpec.Kind.RESERVED)
        )
        assertTrue(validateGuestMemoryLayout(regions, 0x40000000L).isEmpty())
    }

    @Test
    fun rejectsOverlappingRegions() {
        val regions = listOf(
            GuestMemoryRegionSpec(0x40000000L, 0x20000000L, GuestMemoryRegionSpec.Kind.RAM),
            GuestMemoryRegionSpec(0x50000000L, 0x100000L, GuestMemoryRegionSpec.Kind.RESERVED)
        )
        assertTrue("MEMORY_REGIONS_OVERLAP" in validateGuestMemoryLayout(regions, 0x20000000L))
    }

    @Test
    fun rejectsIncorrectRamBaseAndTotal() {
        val regions = listOf(
            GuestMemoryRegionSpec(0x50000000L, 0x10000000L, GuestMemoryRegionSpec.Kind.RAM)
        )
        assertEquals(
            listOf("GUEST_RAM_TOTAL_MISMATCH", "GUEST_RAM_BASE_MISMATCH"),
            validateGuestMemoryLayout(regions, 0x20000000L)
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsUnalignedRegionAtConstruction() {
        GuestMemoryRegionSpec(0x40000001L, 4096L, GuestMemoryRegionSpec.Kind.RAM)
    }
}
