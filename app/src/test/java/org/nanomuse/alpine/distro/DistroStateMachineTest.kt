package org.nanomuse.alpine.distro

import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class DistroStateMachineTest {

    @Test
    fun `happy path transitions are allowed`() {
        val path = listOf(
            DistroState.NOT_INSTALLED,
            DistroState.DOWNLOADING,
            DistroState.DOWNLOADED,
            DistroState.INSTALLING,
            DistroState.INSTALLED,
            DistroState.STARTING,
            DistroState.RUNNING,
            DistroState.STOPPING,
            DistroState.STOPPED
        )
        for (i in 0 until path.lastIndex) {
            assertTrue(
                "${path[i]} -> ${path[i + 1]} باید مجاز باشد",
                DistroStateMachine.isTransitionAllowed(path[i], path[i + 1])
            )
        }
    }

    @Test
    fun `cannot jump from not installed straight to running`() {
        assertFalse(
            DistroStateMachine.isTransitionAllowed(DistroState.NOT_INSTALLED, DistroState.RUNNING)
        )
        assertThrows(IllegalStateException::class.java) {
            DistroStateMachine.requireTransition(DistroState.NOT_INSTALLED, DistroState.RUNNING)
        }
    }

    @Test
    fun `cannot start twice while running`() {
        assertFalse(
            DistroStateMachine.isTransitionAllowed(DistroState.RUNNING, DistroState.STARTING)
        )
    }

    @Test
    fun `failure can be retried`() {
        assertTrue(
            DistroStateMachine.isTransitionAllowed(DistroState.FAILED, DistroState.DOWNLOADING)
        )
        assertTrue(
            DistroStateMachine.isTransitionAllowed(DistroState.FAILED, DistroState.STARTING)
        )
    }

    @Test
    fun `same state is idempotent`() {
        DistroState.values().forEach {
            assertTrue(DistroStateMachine.isTransitionAllowed(it, it))
        }
    }
}
