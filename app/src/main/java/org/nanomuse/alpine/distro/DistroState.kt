package org.nanomuse.alpine.distro

/** Lifecycle states of a distribution. UI and services must never invent states. */
enum class DistroState {
    NOT_INSTALLED,
    DOWNLOADING,
    DOWNLOADED,
    INSTALLING,
    INSTALLED,
    STARTING,
    RUNNING,
    STOPPING,
    STOPPED,
    FAILED
}

data class DistroStatus(
    val id: String,
    val state: DistroState,
    val errorFa: String? = null,
    val updatedAt: Long = 0L
) {
    companion object {
        fun initial(id: String) = DistroStatus(id, DistroState.NOT_INSTALLED)
    }
}

/** Guards against invalid or contradictory lifecycle transitions. */
object DistroStateMachine {
    private val transitions: Map<DistroState, Set<DistroState>> = mapOf(
        DistroState.NOT_INSTALLED to setOf(
            DistroState.DOWNLOADING, DistroState.INSTALLING, DistroState.FAILED
        ),
        DistroState.DOWNLOADING to setOf(
            DistroState.DOWNLOADED, DistroState.NOT_INSTALLED, DistroState.FAILED
        ),
        DistroState.DOWNLOADED to setOf(
            DistroState.INSTALLING, DistroState.DOWNLOADING, DistroState.NOT_INSTALLED, DistroState.FAILED
        ),
        DistroState.INSTALLING to setOf(
            DistroState.INSTALLED, DistroState.NOT_INSTALLED, DistroState.FAILED
        ),
        DistroState.INSTALLED to setOf(
            DistroState.STARTING, DistroState.INSTALLING, DistroState.NOT_INSTALLED, DistroState.FAILED
        ),
        DistroState.STARTING to setOf(
            DistroState.RUNNING, DistroState.INSTALLED, DistroState.STOPPING, DistroState.FAILED
        ),
        DistroState.RUNNING to setOf(
            DistroState.STOPPING, DistroState.FAILED
        ),
        DistroState.STOPPING to setOf(
            DistroState.STOPPED, DistroState.INSTALLED, DistroState.FAILED
        ),
        DistroState.STOPPED to setOf(
            DistroState.STARTING, DistroState.INSTALLED, DistroState.NOT_INSTALLED, DistroState.FAILED
        ),
        DistroState.FAILED to setOf(
            DistroState.NOT_INSTALLED, DistroState.DOWNLOADING, DistroState.DOWNLOADED,
            DistroState.INSTALLING, DistroState.STARTING, DistroState.INSTALLED
        )
    )

    fun isTransitionAllowed(from: DistroState, to: DistroState): Boolean =
        from == to || transitions[from]?.contains(to) == true

    fun requireTransition(from: DistroState, to: DistroState) {
        if (!isTransitionAllowed(from, to)) {
            throw IllegalStateException("گذار وضعیت نامعتبر است: $from → $to")
        }
    }
}
