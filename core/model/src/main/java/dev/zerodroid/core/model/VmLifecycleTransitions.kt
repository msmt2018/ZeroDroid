package dev.zerodroid.core.model

/**
 * Authoritative lifecycle transition policy shared by UI and runtime adapters.
 *
 * A permitted transition only validates orchestration order. It does not claim
 * that a hypervisor operation has completed; callers must publish the next state
 * only after the backend returns verified evidence for that operation.
 */
fun VmState.canTransitionTo(next: VmState): Boolean = when (this) {
    VmState.CREATED -> next in setOf(VmState.PREFLIGHT, VmState.DESTROYING)
    VmState.PREFLIGHT -> next in setOf(VmState.PREPARED, VmState.STOPPED, VmState.FAILED)
    VmState.PREPARED -> next in setOf(VmState.STARTING, VmState.DESTROYING, VmState.FAILED)
    VmState.STARTING -> next in setOf(VmState.RUNNING, VmState.STOPPING, VmState.FAILED)
    VmState.RUNNING -> next in setOf(VmState.STOPPING, VmState.FAILED)
    VmState.STOPPING -> next in setOf(VmState.STOPPED, VmState.FAILED)
    VmState.STOPPED -> next in setOf(VmState.PREFLIGHT, VmState.DESTROYING)
    VmState.FAILED -> next in setOf(VmState.PREFLIGHT, VmState.DESTROYING)
    VmState.DESTROYING -> next in setOf(VmState.DESTROYED, VmState.FAILED)
    VmState.DESTROYED -> false
}
