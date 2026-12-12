package dev.zerodroid.core.model

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VmLifecycleTransitionTest {
    @Test
    fun acceptsNormalBootAndShutdownSequence() {
        val sequence = listOf(
            VmState.CREATED, VmState.PREFLIGHT, VmState.PREPARED,
            VmState.STARTING, VmState.RUNNING, VmState.STOPPING, VmState.STOPPED
        )
        sequence.zipWithNext().forEach { (from, to) ->
            assertTrue("$from -> $to", from.canTransitionTo(to))
        }
    }

    @Test
    fun permitsRetryOnlyAfterStoppedOrFailedState() {
        assertTrue(VmState.STOPPED.canTransitionTo(VmState.PREFLIGHT))
        assertTrue(VmState.FAILED.canTransitionTo(VmState.PREFLIGHT))
        assertFalse(VmState.RUNNING.canTransitionTo(VmState.PREFLIGHT))
    }

    @Test
    fun refusesSkippingPreflightAndResurrectingDestroyedVm() {
        assertFalse(VmState.CREATED.canTransitionTo(VmState.RUNNING))
        assertFalse(VmState.PREPARED.canTransitionTo(VmState.RUNNING))
        assertFalse(VmState.DESTROYED.canTransitionTo(VmState.PREFLIGHT))
    }
}
