package de.sonosmusiccontroller.app.data.api

import de.sonosmusiccontroller.app.data.model.DeviceListResponse
import de.sonosmusiccontroller.app.data.model.DeviceStatus
import de.sonosmusiccontroller.app.data.model.QueueResponse
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.buildJsonObject
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import kotlin.math.min

sealed interface SonosSocketEvent {
    data class StatusUpdate(val deviceId: String, val status: DeviceStatus) : SonosSocketEvent
    data class DevicesUpdate(val payload: DeviceListResponse) : SonosSocketEvent
    data class QueueUpdate(val deviceId: String, val queue: QueueResponse) : SonosSocketEvent
    data class ConnectionChanged(val connected: Boolean) : SonosSocketEvent
}

class SonosEventSocket(
    private val okHttpClient: OkHttpClient,
    private val json: Json = NetworkClientFactory.json,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _events = MutableSharedFlow<SonosSocketEvent>(extraBufferCapacity = 64)
    val events: SharedFlow<SonosSocketEvent> = _events.asSharedFlow()

    private val _connected = MutableStateFlow(false)
    val connected: StateFlow<Boolean> = _connected.asStateFlow()

    private var webSocket: WebSocket? = null
    private var reconnectJob: Job? = null
    private var backoffMs: Long = INITIAL_BACKOFF_MS

    private var backendUrl: String = ""
    private var apiToken: String = ""
    private var subscribedDeviceId: String = ""
    private var isForeground: Boolean = true
    private var shouldRun: Boolean = false

    @Synchronized
    fun configure(url: String, token: String, deviceId: String = subscribedDeviceId) {
        val normalized = UrlUtils.normalizeBackendUrl(url)
        val cleanedToken = token.trim()
        val changed = normalized != backendUrl || cleanedToken != apiToken
        backendUrl = normalized
        apiToken = cleanedToken
        if (deviceId != subscribedDeviceId) {
            subscribedDeviceId = deviceId
            if (_connected.value && subscribedDeviceId.isNotBlank()) {
                sendSubscribe(subscribedDeviceId)
            }
        }
        if (changed) {
            backoffMs = INITIAL_BACKOFF_MS
            closeCurrent()
            if (shouldRun && isForeground) {
                connectInternal()
            }
        }
    }

    @Synchronized
    fun start() {
        shouldRun = true
        if (isForeground && webSocket == null) {
            connectInternal()
        }
    }

    @Synchronized
    fun stop() {
        shouldRun = false
        reconnectJob?.cancel()
        reconnectJob = null
        closeCurrent()
    }

    @Synchronized
    fun setForeground(foreground: Boolean) {
        if (isForeground == foreground) return
        isForeground = foreground
        if (foreground && shouldRun) {
            backoffMs = INITIAL_BACKOFF_MS
            connectInternal()
        } else if (!foreground) {
            reconnectJob?.cancel()
            reconnectJob = null
            closeCurrent()
        }
    }

    @Synchronized
    fun subscribeDevice(deviceId: String) {
        subscribedDeviceId = deviceId
        if (_connected.value && deviceId.isNotBlank()) {
            sendSubscribe(deviceId)
        }
    }

    private fun sendSubscribe(deviceId: String) {
        val frame = buildJsonObject {
            put("type", "subscribe")
            put("device_id", deviceId)
        }.toString()
        webSocket?.send(frame)
    }

    private fun connectInternal() {
        reconnectJob?.cancel()
        reconnectJob = null
        if (!shouldRun || !isForeground) return
        if (backendUrl.isBlank() || apiToken.isBlank()) {
            updateConnected(false)
            return
        }
        val wsUrl = UrlUtils.buildWebSocketUrl(backendUrl, apiToken) ?: run {
            updateConnected(false)
            return
        }
        closeCurrent()
        val request = Request.Builder().url(wsUrl).build()
        webSocket = okHttpClient.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                synchronized(this@SonosEventSocket) {
                    if (webSocket !== this@SonosEventSocket.webSocket) return
                    backoffMs = INITIAL_BACKOFF_MS
                    updateConnected(true)
                    if (subscribedDeviceId.isNotBlank()) {
                        sendSubscribe(subscribedDeviceId)
                    }
                }
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                if (webSocket !== this@SonosEventSocket.webSocket) return
                handleFrame(text)
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(1000, null)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                synchronized(this@SonosEventSocket) {
                    if (webSocket !== this@SonosEventSocket.webSocket) return
                    this@SonosEventSocket.webSocket = null
                    updateConnected(false)
                    scheduleReconnect()
                }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                synchronized(this@SonosEventSocket) {
                    if (webSocket !== this@SonosEventSocket.webSocket) return
                    this@SonosEventSocket.webSocket = null
                    updateConnected(false)
                    scheduleReconnect()
                }
            }
        })
    }

    private fun handleFrame(raw: String) {
        try {
            val obj = json.decodeFromString(JsonObject.serializer(), raw)
            when (obj["type"]?.jsonPrimitive?.content) {
                "status_update" -> {
                    val data = obj["data"] ?: return
                    val status = json.decodeFromJsonElement(DeviceStatus.serializer(), data)
                    val deviceId = obj["device_id"]?.jsonPrimitive?.content ?: status.deviceId
                    _events.tryEmit(SonosSocketEvent.StatusUpdate(deviceId, status))
                }
                "devices_update" -> {
                    val data = obj["data"] ?: return
                    val list = json.decodeFromJsonElement(DeviceListResponse.serializer(), data)
                    _events.tryEmit(SonosSocketEvent.DevicesUpdate(list))
                }
                "queue_update" -> {
                    val data = obj["data"] ?: return
                    val queue = json.decodeFromJsonElement(QueueResponse.serializer(), data)
                    val deviceId = obj["device_id"]?.jsonPrimitive?.content ?: queue.deviceId
                    _events.tryEmit(SonosSocketEvent.QueueUpdate(deviceId, queue))
                }
                "ping" -> {
                    // Server heartbeat received
                }
            }
        } catch (_: Exception) {
            // Ignore malformed or unknown event frames safely
        }
    }

    private fun scheduleReconnect() {
        if (!shouldRun || !isForeground) return
        if (backendUrl.isBlank() || apiToken.isBlank()) return
        val delayMs = backoffMs
        backoffMs = min(backoffMs * 2L, MAX_BACKOFF_MS)
        reconnectJob?.cancel()
        reconnectJob = scope.launch {
            delay(delayMs)
            synchronized(this@SonosEventSocket) {
                if (shouldRun && isForeground && webSocket == null) {
                    connectInternal()
                }
            }
        }
    }

    private fun closeCurrent() {
        val current = webSocket
        webSocket = null
        current?.cancel()
        updateConnected(false)
    }

    private fun updateConnected(value: Boolean) {
        if (_connected.value != value) {
            _connected.value = value
            _events.tryEmit(SonosSocketEvent.ConnectionChanged(value))
        }
    }

    companion object {
        private const val INITIAL_BACKOFF_MS = 1_000L
        private const val MAX_BACKOFF_MS = 30_000L
    }
}
