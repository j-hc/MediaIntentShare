package com.jhc.mediaintentshare

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.ByteBuffer
import kotlin.time.Duration.Companion.seconds

class TcpClientService : Service() {

    companion object {
        const val CMD_MANUAL_SEND = 0
        const val CMD_INTENT_SHARE = 1
        const val CMD_VOLUME = 2
        const val CMD_SEEK_FORWARD = 3
        const val CMD_SEEK_BACKWARD = 4
        const val CMD_PAUSE = 5
        const val CMD_RESUME = 6
        const val CMD_STOP = 7
        const val CMD_SEEK_TO = 8
        const val CMD_SEEK_PERCENT = 9
    }

    data class TcpMessage(val command: Int, val data: String)

    private var socket: Socket? = null
    private var isRunning = false
    private lateinit var notificationHelper: TcpNotificationHelper
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val sendChannel = Channel<TcpMessage>(Channel.CONFLATED)
    private val isConnected = MutableStateFlow(false)
    private val reconnectRequest = Channel<Unit>(Channel.CONFLATED)

    override fun onCreate() {
        super.onCreate()
        notificationHelper = TcpNotificationHelper(this)
        startDataSender()
    }

    private fun startDataSender() {
        serviceScope.launch(Dispatchers.IO) {
            for (msg in sendChannel) {
                try {
                    // Wait for connection if not connected
                    if (!isConnected.value) {
                        Log.d("TcpClient", "Waiting for connection to send data...")
                        isConnected.first { it }
                    }

                    if (isSocketOk()) {
                        val dataArr = msg.data.toByteArray()
                        val buffer = ByteBuffer.allocate(4 + 4 + dataArr.size)
                        buffer.putInt(dataArr.size)
                        buffer.putInt(msg.command)
                        buffer.put(dataArr)
                        
                        socket!!.getOutputStream().write(buffer.array())
                        socket!!.getOutputStream().flush()
                        Log.d("TcpClient", "Sent cmd=${msg.command} size=${dataArr.size}")
                    } else {
                        Log.e("TcpClient", "Cannot send data: Socket not connected or closed by server")
                    }
                } catch (e: Exception) {
                    Log.e("TcpClient", "Error sending data: ${e.message}")
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == "STOP_SERVICE") {
            stopSelf()
            return START_NOT_STICKY
        }

        if (!isRunning) {
            isRunning = true
            val notification = notificationHelper.getNotification("Waiting for configuration...")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    TcpNotificationHelper.NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
                )
            } else {
                startForeground(TcpNotificationHelper.NOTIFICATION_ID, notification)
            }
            startTcpClient()
        }

        if (intent?.action == "SEND_DATA") {
            val data = intent.getStringExtra("data")
            val command = intent.getIntExtra("command", 0)
            if (data != null) {
                sendData(command, data)
            }
        }

        return START_STICKY
    }

    fun isSocketOk(): Boolean {
        val s = socket
        return s != null && s.isConnected && !s.isClosed && !s.isOutputShutdown
    }

    fun sendData(command: Int, data: String) {
        if (!isConnected.value) {
            reconnectRequest.trySend(Unit)
        }
        sendChannel.trySend(TcpMessage(command, data))
    }

    private fun updateNotification(status: String) {
        notificationHelper.updateNotification(status)
    }

    private suspend fun tryConnect(host: String, port: Int): Pair<Boolean, String> = withContext(Dispatchers.IO) {
        Log.d("TcpClient", "Connecting to $host:$port")

        val newSocket = try {
            System.setProperty("java.net.preferIPv4Stack", "true")
            val socket = Socket()
            socket.soTimeout = 100
            socket.connect(InetSocketAddress(host, port), 10000)
            socket
        } catch (e: Exception) {
            Log.d("TcpClient", "Exception: $e")
            try {
                socket?.close()
            } catch (_: Exception) {
            }
            socket = null
            return@withContext Pair(false, "Connection failed: ${e.message}")
        }

        try {
            val r = newSocket.getInputStream().read()
            if (r == -1) {
                return@withContext Pair(false, "EOF")
            }
        } catch (_: java.net.SocketTimeoutException) {
        }
        newSocket.soTimeout = 0
        newSocket.keepAlive = true
        socket = newSocket
        Pair(true, "")
    }

    private fun startTcpClient() {
        serviceScope.launch {
            var retryCount = 0
            val maxRetries = 5

            val prefs = getSharedPreferences("TcpPrefs", MODE_PRIVATE)

            while (isRunning) {
                val host = prefs!!.getString("host", null)
                val port = prefs.getInt("port", -1)

                if (host.isNullOrBlank() || port == -1) {
                    updateNotification("Not configured")
                    withTimeoutOrNull(5.seconds) {
                        reconnectRequest.receive()
                    }
                    continue
                }

                val (connected, error) = tryConnect(host, port)
                if (!connected) {
                    retryCount++
                    Log.d("TcpClient", "Connection error ($retryCount/$maxRetries): $error")

                    if (retryCount >= maxRetries) {
                        updateNotification("Connection failed after $maxRetries attempts. Stopping service.")
                        stopSelf()
                        break
                    }

                    updateNotification("Retry $retryCount/$maxRetries in 5s: $error")
                    // Wait 5s or until a reconnect is requested
                    withTimeoutOrNull(5.seconds) {
                        reconnectRequest.receive()
                    }
                    continue
                }

                Log.d("TcpClient", "Connected successfully")
                updateNotification("Connected to $host")
                isConnected.value = true
                retryCount = 0

                val inputStream = socket?.getInputStream()
                if (inputStream != null) {
                    withContext(Dispatchers.IO) {
                        while (isRunning) {
                            try {
                                val result = inputStream.read()
                                if (result == -1) {
                                    Log.d("TcpClient", "Connection closed by remote server")
                                    break
                                }
                            } catch (ioe: Exception) {
                                Log.d("TcpClient", "Connection closed by remote server exception $ioe")
                                break
                            }
                        }
                    }
                }

                isConnected.value = false
                withContext(Dispatchers.IO) {
                    try {
                        socket?.close()
                    } catch (_: Exception) {
                    }
                }
                socket = null
                if (isRunning) {
                    updateNotification("Retry in 5s: Connection closed by remote server")
                    withTimeoutOrNull(5.seconds) {
                        reconnectRequest.receive()
                    }
                }
            }
        }
    }

    override fun onDestroy() {
        isRunning = false
        serviceScope.cancel()
        sendChannel.close()
        reconnectRequest.close()
        
        CoroutineScope(Dispatchers.IO).launch {
            try {
                socket?.close()
            } catch (_: Exception) {
            }
            socket = null
        }
        
        Log.d("TcpClient", "onDestroy")
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
