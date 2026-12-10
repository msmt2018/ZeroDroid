package dev.zerodroid.core.runtime

import android.net.Uri
import dev.zerodroid.core.common.ErrorDomain
import dev.zerodroid.core.common.ZeroDroidError
import dev.zerodroid.core.common.ZeroDroidResult
import dev.zerodroid.core.model.VmSpec

/**
 * Boundary between VM orchestration and a hardware-backed Android Guest backend.
 * Only actual AVF or authorized KVM adapters may implement this interface.
 */
enum class GuestBackendPhase {
    PREFLIGHT, VM_CREATED, MEMORY_READY, VCPUS_READY, INTERRUPTS_READY,
    DEVICES_READY, BOOT_ARTIFACTS_READY, GUEST_ENTERED, ANDROID_READY, STOPPED, DESTROYED
}

data class GuestBackendSessionId(val value: String) {
    init { require(value.isNotBlank() && value.length <= 160) }
}

data class GuestMemoryRegionSpec(
    val guestPhysicalAddress: Long,
    val sizeBytes: Long,
    val kind: Kind
) {
    enum class Kind { RAM, RESERVED, SHARED }
    init {
        require(guestPhysicalAddress >= 0L && sizeBytes > 0L)
        require(guestPhysicalAddress % 4096L == 0L && sizeBytes % 4096L == 0L)
        require(guestPhysicalAddress <= Long.MAX_VALUE - sizeBytes)
    }
}

data class GuestBootArtifact(
    val uri: Uri,
    val format: String,
    val declaredSizeBytes: Long,
    val sha256: String? = null
) {
    init {
        require(format.isNotBlank() && declaredSizeBytes > 0L)
        require(sha256 == null || sha256.matches(Regex("^[a-fA-F0-9]{64}$")))
    }
}

data class GuestBootInputs(
    val kernel: GuestBootArtifact,
    val dtb: GuestBootArtifact,
    val initramfs: GuestBootArtifact? = null,
    val bootConfig: GuestBootArtifact? = null,
    val kernelCommandLine: String
) {
    init { require(kernelCommandLine.length <= 8192) }
}

data class GuestInterruptControllerSpec(
    val version: Version,
    val distributorBase: Long,
    val redistributorBase: Long,
    val vcpuCount: Int
) {
    enum class Version { GIC_V2, GIC_V3 }
    init {
        require(distributorBase >= 0L && redistributorBase >= 0L)
        require(vcpuCount in 1..256)
    }
}

data class GuestDeviceModelSpec(
    val console: Boolean,
    val blockDevices: Int,
    val pciRootComplex: Boolean,
    val virtioBlock: Boolean,
    val virtioConsole: Boolean
) {
    init { require(blockDevices >= 0) }
}

data class GuestBackendEvidence(
    val backend: VirtualizationBackend,
    val phase: GuestBackendPhase,
    val operationId: String,
    val backendHandle: String?,
    val details: Map<String, String> = emptyMap()
) {
    init {
        require(operationId.isNotBlank())
        require(details.all { (key, value) -> key.isNotBlank() && value.length <= 1024 })
    }
}

data class GuestBackendCreatedSession(
    val sessionId: GuestBackendSessionId,
    val evidence: GuestBackendEvidence
)

/**
 * Each successful method must return backend-originated evidence for that exact phase.
 * A request being accepted is not proof that the VM advanced to the next phase.
 */
interface GuestHypervisorBackend {
    val backend: VirtualizationBackend
    suspend fun preflight(spec: VmSpec): ZeroDroidResult<GuestBackendEvidence>
    suspend fun createVm(spec: VmSpec): ZeroDroidResult<GuestBackendCreatedSession>
    suspend fun mapGuestMemory(sessionId: GuestBackendSessionId, regions: List<GuestMemoryRegionSpec>): ZeroDroidResult<GuestBackendEvidence>
    suspend fun createVcpus(sessionId: GuestBackendSessionId, count: Int): ZeroDroidResult<GuestBackendEvidence>
    suspend fun configureInterruptController(sessionId: GuestBackendSessionId, spec: GuestInterruptControllerSpec): ZeroDroidResult<GuestBackendEvidence>
    suspend fun attachDevices(sessionId: GuestBackendSessionId, spec: GuestDeviceModelSpec): ZeroDroidResult<GuestBackendEvidence>
    suspend fun loadBootArtifacts(sessionId: GuestBackendSessionId, inputs: GuestBootInputs): ZeroDroidResult<GuestBackendEvidence>
    suspend fun enterGuest(sessionId: GuestBackendSessionId): ZeroDroidResult<GuestBackendEvidence>
    suspend fun awaitAndroidReady(sessionId: GuestBackendSessionId): ZeroDroidResult<GuestBackendEvidence>
    suspend fun shutdown(sessionId: GuestBackendSessionId): ZeroDroidResult<GuestBackendEvidence>
    suspend fun destroy(sessionId: GuestBackendSessionId): ZeroDroidResult<GuestBackendEvidence>
}

/** Default backend until a real AVF/KVM adapter is installed and verified. */
class UnsupportedGuestHypervisorBackend(
    override val backend: VirtualizationBackend,
    private val reason: String = "No hardware-backed Guest backend is implemented for this host"
) : GuestHypervisorBackend {
    private fun <T> unsupported(): ZeroDroidResult<T> = ZeroDroidResult.Failure(
        ZeroDroidError(ErrorDomain.BACKEND, "GUEST_BACKEND_UNSUPPORTED", reason, retryable = false)
    )
    override suspend fun preflight(spec: VmSpec) = unsupported<GuestBackendEvidence>()
    override suspend fun createVm(spec: VmSpec) = unsupported<GuestBackendCreatedSession>()
    override suspend fun mapGuestMemory(sessionId: GuestBackendSessionId, regions: List<GuestMemoryRegionSpec>) = unsupported<GuestBackendEvidence>()
    override suspend fun createVcpus(sessionId: GuestBackendSessionId, count: Int) = unsupported<GuestBackendEvidence>()
    override suspend fun configureInterruptController(sessionId: GuestBackendSessionId, spec: GuestInterruptControllerSpec) = unsupported<GuestBackendEvidence>()
    override suspend fun attachDevices(sessionId: GuestBackendSessionId, spec: GuestDeviceModelSpec) = unsupported<GuestBackendEvidence>()
    override suspend fun loadBootArtifacts(sessionId: GuestBackendSessionId, inputs: GuestBootInputs) = unsupported<GuestBackendEvidence>()
    override suspend fun enterGuest(sessionId: GuestBackendSessionId) = unsupported<GuestBackendEvidence>()
    override suspend fun awaitAndroidReady(sessionId: GuestBackendSessionId) = unsupported<GuestBackendEvidence>()
    override suspend fun shutdown(sessionId: GuestBackendSessionId) = unsupported<GuestBackendEvidence>()
    override suspend fun destroy(sessionId: GuestBackendSessionId) = unsupported<GuestBackendEvidence>()
}

/** Validates the Guest IPA map before any host memory is allocated. */
fun validateGuestMemoryLayout(regions: List<GuestMemoryRegionSpec>, expectedRamBytes: Long): List<String> {
    val errors = mutableListOf<String>()
    if (expectedRamBytes <= 0L || expectedRamBytes % 4096L != 0L) errors += "EXPECTED_RAM_SIZE_INVALID"
    if (regions.isEmpty()) return errors + "MEMORY_REGION_LIST_EMPTY"
    val ordered = regions.sortedBy { it.guestPhysicalAddress }
    ordered.zipWithNext().forEach { (left, right) ->
        val end = runCatching { Math.addExact(left.guestPhysicalAddress, left.sizeBytes) }.getOrNull()
        if (end == null) errors += "MEMORY_REGION_ADDRESS_OVERFLOW"
        else if (end > right.guestPhysicalAddress) errors += "MEMORY_REGIONS_OVERLAP"
    }
    val ram = regions.filter { it.kind == GuestMemoryRegionSpec.Kind.RAM }
    if (ram.isEmpty()) errors += "GUEST_RAM_MISSING"
    val total = ram.fold(0L) { acc, region ->
        runCatching { Math.addExact(acc, region.sizeBytes) }.getOrElse { Long.MIN_VALUE }
    }
    if (total != expectedRamBytes) errors += "GUEST_RAM_TOTAL_MISMATCH"
    if (ram.none { it.guestPhysicalAddress == 0x40000000L }) errors += "GUEST_RAM_BASE_MISMATCH"
    return errors.distinct()
}
