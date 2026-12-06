package com.nuvio.app.features.servers

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow

data class ServersUiState(
    val connections: List<ServerConnection> = emptyList(),
    val failures: Map<String, ServerFailure> = emptyMap(),
    val revision: Int = 0,
) {
    val enabledConnections: List<ServerConnection>
        get() = connections.filter { it.enabled }
}

object ServerRepository {
    private val _uiState = MutableStateFlow(ServersUiState())
    val uiState: StateFlow<ServersUiState> = _uiState.asStateFlow()

    private val _localChanges = MutableSharedFlow<Int>(extraBufferCapacity = 8)
    val localChanges: SharedFlow<Int> = _localChanges.asSharedFlow()

    fun ensureLoaded() = Unit

    fun onProfileChanged() = Unit

    fun clearLocalState() = Unit

    fun removeProfile(profileId: Int) = Unit

    fun connection(connectionId: String): ServerConnection? = null

    fun enabledConnections(): List<ServerConnection> = emptyList()

    fun provider(connection: ServerConnection): ServerProvider? = null

    fun sourceLabel(connection: ServerConnection): String = connection.name

    fun session(connectionId: String): ServerSession? = null

    suspend fun <T> call(
        connectionId: String,
        block: suspend (ServerProvider, ServerSession) -> T,
    ): T = throw ServerException(ServerFailure.NOT_FOUND)
}
