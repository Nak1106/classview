package com.example.classview

import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class ClassSocket(
    private val url: String,
    private val scope: CoroutineScope,
    private val onCommand: (Command) -> Unit,
    private val onConnected: (Boolean) -> Unit,
    private val client: OkHttpClient = defaultClient(),
    private val initialBackoffMs: Long = 1_000L,
    private val maxBackoffMs: Long = 30_000L,
) {
    private val lock = Any()
    @Volatile private var ws: WebSocket? = null
    @Volatile private var stopped = false
    private val attempt = AtomicInteger(0)
    private var retryJob: Job? = null

    fun connect() {
        synchronized(lock) {
            if (stopped || ws != null) return
            retryJob?.cancel()
            retryJob = null

            val request = Request.Builder().url(url).build()
            Log.d(TAG, "Connecting to $url (attempt=${attempt.get()})")
            ws = client.newWebSocket(request, object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    if (webSocket !== ws || stopped) return
                    Log.i(TAG, "Connected to $url")
                    attempt.set(0)
                    onConnected(true)
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    if (webSocket !== ws || stopped) return
                    parseCommand(text)?.let(onCommand)
                }

                override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                    if (webSocket !== ws) return
                    Log.d(TAG, "Closing $code $reason")
                    webSocket.close(code, reason)
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    Log.w(TAG, "WebSocket failure: ${t::class.java.simpleName}: ${t.message}", t)
                    handleDisconnect(webSocket)
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    Log.i(TAG, "WebSocket closed: $code $reason")
                    handleDisconnect(webSocket)
                }
            })
        }
    }

    private fun handleDisconnect(webSocket: WebSocket) {
        val shouldRetry = synchronized(lock) {
            if (webSocket !== ws) return
            ws = null
            !stopped
        }
        onConnected(false)
        if (shouldRetry) {
            scheduleRetry()
        }
    }

    private fun scheduleRetry() {
        synchronized(lock) {
            if (stopped || retryJob?.isActive == true) return
            val waitMs = backoffDelayMs(attempt.getAndIncrement(), initialBackoffMs, maxBackoffMs)
            retryJob = scope.launch {
                delay(waitMs)
                connect()
            }
        }
    }

    fun send(json: String): Boolean = ws?.send(json) ?: false

    fun close() {
        val toClose = synchronized(lock) {
            stopped = true
            retryJob?.cancel()
            retryJob = null
            ws.also { ws = null }
        }
        toClose?.close(1000, "Client closed")
        onConnected(false)
    }

    companion object {
        private const val TAG = "ClassSocket"

        internal fun backoffDelayMs(
            attempt: Int,
            initialBackoffMs: Long = 1_000L,
            maxBackoffMs: Long = 30_000L,
        ): Long {
            val exponent = attempt.coerceIn(0, 10)
            return minOf(maxBackoffMs, initialBackoffMs shl exponent)
        }

        private fun defaultClient(): OkHttpClient =
            OkHttpClient.Builder()
                .pingInterval(15, TimeUnit.SECONDS)
                .build()
    }
}
