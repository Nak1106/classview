package com.example.classview

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow

object ClassConnection {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _commands = MutableSharedFlow<Command>(extraBufferCapacity = 16)
    val commands: SharedFlow<Command> = _commands.asSharedFlow()
    private val _connected = MutableStateFlow(false)
    val connected: StateFlow<Boolean> = _connected.asStateFlow()

    @Volatile private var socket: ClassSocket? = null

    @Synchronized
    fun start(studentId: String, baseUrl: String = "ws://10.0.2.2:8000") {
        if (socket != null) return
        socket = ClassSocket(
            url = "$baseUrl/ws/student/$studentId",
            scope = scope,
            onCommand = { _commands.tryEmit(it) },
            onConnected = { _connected.value = it },
        ).also { it.connect() }
    }

    fun send(json: String): Boolean = socket?.send(json) ?: false

    @Synchronized
    fun stop() {
        socket?.close()
        socket = null
    }
}
