package com.example.game

import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.PrintWriter
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.util.concurrent.ConcurrentHashMap
import kotlin.random.Random

sealed class NetworkState {
    object Idle : NetworkState()
    object Hosting : NetworkState()
    object Connecting : NetworkState()
    data class Connected(val ip: String, val port: Int, val isHost: Boolean) : NetworkState()
    data class Error(val message: String) : NetworkState()
}

class NetworkManager {
    private val TAG = "NetworkManager"
    private val scope = CoroutineScope(Dispatchers.IO)
    
    // Connection State
    private val _networkState = MutableStateFlow<NetworkState>(NetworkState.Idle)
    val networkState: StateFlow<NetworkState> = _networkState

    // Network Events broadcast to GameEngine
    private val _incomingEvents = MutableSharedFlow<String>(extraBufferCapacity = 100)
    val incomingEvents: SharedFlow<String> = _incomingEvents

    // SERVER SIDE
    private var serverSocket: ServerSocket? = null
    private var serverJob: Job? = null
    private val connectedClients = ConcurrentHashMap<String, ClientConnection>()
    
    // CLIENT SIDE
    private var clientSocket: Socket? = null
    private var clientWriter: PrintWriter? = null
    private var clientJob: Job? = null
    private var clientPingJob: Job? = null
    
    // Local player cache to set for connecting
    private var localPlayerId: String = ""

    fun getLocalIpAddress(): String {
        try {
            val interfaces = NetworkInterface.getNetworkInterfaces()
            while (interfaces.hasMoreElements()) {
                val element = interfaces.nextElement()
                val addresses = element.inetAddresses
                while (addresses.hasMoreElements()) {
                    val addr = addresses.nextElement()
                    if (!addr.isLoopbackAddress && addr is Inet4Address) {
                        val ip = addr.hostAddress ?: ""
                        if (ip.isNotEmpty() && !ip.startsWith("127.")) {
                            return ip
                        }
                    }
                }
            }
        } catch (ex: SocketException) {
            Log.e(TAG, "Error getting IP Address", ex)
        }
        return "127.0.0.1" // Fallback
    }

    // 1. Host Game
    fun hostGame(port: Int = 8900) {
        if (_networkState.value is NetworkState.Hosting || _networkState.value is NetworkState.Connected) {
            disconnect()
        }
        _networkState.value = NetworkState.Hosting
        serverJob = scope.launch {
            try {
                serverSocket = ServerSocket(port).apply {
                    reuseAddress = true
                }
                val localIp = getLocalIpAddress()
                _networkState.value = NetworkState.Connected(localIp, port, isHost = true)
                Log.d(TAG, "Server hosted on $localIp:$port")
                
                // Server loop accepting connections
                while (serverSocket != null && !serverSocket!!.isClosed) {
                    val clientSocket = serverSocket!!.accept()
                    clientSocket.tcpNoDelay = true
                    val clientId = "CLIENT_${Random.nextInt(10000, 99999)}"
                    Log.d(TAG, "New socket connection from ${clientSocket.inetAddress.hostAddress}, assigned $clientId")
                    
                    val connection = ClientConnection(clientId, clientSocket) { msg ->
                        // Handle client disconnect or error
                        removeClient(clientId)
                    }
                    connectedClients[clientId] = connection
                    connection.startReading { incomingMsg ->
                        processIncomingClientMessage(clientId, incomingMsg)
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Server socket collapsed", e)
                if (_networkState.value is NetworkState.Connected) {
                    _networkState.value = NetworkState.Error("Server closed error: ${e.localizedMessage}")
                }
                disconnect()
            }
        }
    }

    // 2. Join Game
    fun joinGame(ip: String, port: Int = 8900, username: String, skinHex: String) {
        if (_networkState.value is NetworkState.Connecting || _networkState.value is NetworkState.Connected) {
            disconnect()
        }
        _networkState.value = NetworkState.Connecting
        
        clientJob = scope.launch {
            try {
                val socket = Socket(ip, port).apply {
                    tcpNoDelay = true
                    soTimeout = 8000 // 8 second initial timeout
                }
                clientSocket = socket
                clientWriter = PrintWriter(socket.getOutputStream(), true)
                val reader = BufferedReader(InputStreamReader(socket.getInputStream()))
                
                socket.soTimeout = 0 // Remove timeout for full-duplex session
                _networkState.value = NetworkState.Connected(ip, port, isHost = false)
                Log.d(TAG, "Successfully connected to host on $ip:$port")

                // Immediately send join details
                sendPayload("JOIN:$username:$skinHex")

                // Start ping loop
                startPingLoop()

                // Client loop reading coordinates from server
                while (clientSocket != null && !clientSocket!!.isClosed) {
                    val line = reader.readLine() ?: break
                    _incomingEvents.emit(line)
                }
            } catch (e: Exception) {
                Log.e(TAG, "Client connection failed to $ip:$port", e)
                _networkState.value = NetworkState.Error("Connection Failed: ${e.localizedMessage}")
                disconnect()
            }
        }
    }

    private fun startPingLoop() {
        clientPingJob?.cancel()
        clientPingJob = scope.launch {
            while (clientSocket != null && !clientSocket!!.isClosed) {
                sendPayload("PING")
                delay(2000)
            }
        }
    }

    // 3. Send payload from client to server (or from host back to server context)
    fun sendPayload(msg: String) {
        if (clientWriter != null) {
            scope.launch {
                try {
                    clientWriter?.println(msg)
                } catch (e: Exception) {
                    Log.e(TAG, "Error sending payload from client", e)
                }
            }
        } else if (_networkState.value is NetworkState.Connected && (networkState.value as? NetworkState.Connected)?.isHost == true) {
            // Local client on HOST. Directly channel back into incoming events for server
            scope.launch {
                _incomingEvents.emit("HOST_LOOPBACK:$msg")
            }
        }
    }

    // 4. Server Broadcast to all connected clients
    fun serverBroadcast(msg: String) {
        scope.launch {
            connectedClients.values.forEach { client ->
                try {
                    // Send to socket writer
                    client.writer.println(msg)
                } catch (e: Exception) {
                    Log.e(TAG, "Fail broadcasting to client ${client.id}", e)
                }
            }
        }
    }

    // 4b. Send payload targeted specifically to one client
    fun sendToClient(clientId: String, msg: String) {
        scope.launch {
            try {
                connectedClients[clientId]?.writer?.println(msg)
            } catch (e: Exception) {
                Log.e(TAG, "Fail sending to client $clientId", e)
            }
        }
    }

    private fun removeClient(clientId: String) {
        connectedClients.remove(clientId)?.let { client ->
            client.close()
            scope.launch {
                _incomingEvents.emit("SERVER_EVENT:DISCONNECT:$clientId")
            }
            Log.d(TAG, "Removed client $clientId")
        }
    }

    private fun processIncomingClientMessage(clientId: String, msg: String) {
        scope.launch {
            _incomingEvents.emit("CLIENT_MSG:$clientId:$msg")
        }
    }

    // Clean up all hooks and state
    fun disconnect() {
        Log.d(TAG, "Shutting down networking...")
        
        clientPingJob?.cancel()
        clientPingJob = null
        
        clientJob?.cancel()
        clientJob = null
        
        try {
            clientSocket?.close()
        } catch (_: Exception) {}
        clientSocket = null
        clientWriter = null

        serverJob?.cancel()
        serverJob = null
        
        try {
            serverSocket?.close()
        } catch (_: Exception) {}
        serverSocket = null

        connectedClients.values.forEach { it.close() }
        connectedClients.clear()

        _networkState.value = NetworkState.Idle
    }
}

// Struct to represent client links active under the ServerSocket logic
class ClientConnection(
    val id: String,
    private val socket: Socket,
    private val onConnectionError: (String) -> Unit
) {
    private val scope = CoroutineScope(Dispatchers.IO)
    val writer = PrintWriter(socket.getOutputStream(), true)
    private val reader = BufferedReader(InputStreamReader(socket.getInputStream()))
    private var isClosed = false

    fun startReading(onMessage: (String) -> Unit) {
        scope.launch {
            try {
                while (!isClosed && !socket.isClosed) {
                    val line = reader.readLine()
                    if (line == null) {
                        onConnectionError("Stream ended (Client disconnected)")
                        break
                    }
                    onMessage(line)
                }
            } catch (e: Exception) {
                if (!isClosed) {
                    onConnectionError("Socket read error: ${e.localizedMessage}")
                }
            }
        }
    }

    fun close() {
        isClosed = true
        try {
            socket.close()
        } catch (_: Exception) {}
    }
}
