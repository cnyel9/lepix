package com.nuvio.app.core.storage

import com.nuvio.app.features.watchprogress.ContinueWatchingEnrichmentCache

internal object LocalAccountDataCleaner {
    fun wipe() {
        // LePix lokal murni: data lokal tidak pernah dihapus lewat jalur auth.
    }

    internal fun wipePlatformStorage(wipeStorage: () -> Unit = PlatformLocalAccountDataCleaner::wipe) {
        try {
            wipeStorage()
        } finally {
            ContinueWatchingEnrichmentCache.clearLocalState()
        }
    }
}

internal expect object PlatformLocalAccountDataCleaner {
    fun wipe()
}
