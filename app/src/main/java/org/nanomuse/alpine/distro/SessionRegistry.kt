package org.nanomuse.alpine.distro

/** Process-wide knowledge about the running Linux session. */
object SessionRegistry {
    @Volatile
    var activeDistroId: String? = null
        private set

    /** Loopback noVNC address, published only after the endpoint answered. */
    @Volatile
    var vncUrl: String? = null
        private set

    fun markRunning(id: String, url: String) {
        activeDistroId = id
        vncUrl = url
    }

    fun clear() {
        activeDistroId = null
        vncUrl = null
    }

    fun isActive(id: String): Boolean = activeDistroId == id
}
