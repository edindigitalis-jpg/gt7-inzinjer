package ba.gt7.inzinjer

import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.SocketTimeoutException

enum class ConnState { STOPPED, SEARCHING, CONNECTED, NO_DATA, ERROR }

/**
 * Prima GT7 telemetriju preko UDP-a.
 * PlayStation šalje podatke na port 33740 tek nakon što mu pošaljemo "heartbeat" (znak 'A') na port 33739.
 * Heartbeat se mora ponavljati, inače konzola prestaje slati nakon ~10 s.
 */
class TelemetryClient(private val onPacket: (GT7Packet) -> Unit) {
    companion object {
        const val SEND_PORT = 33739
        const val RECEIVE_PORT = 33740
    }

    private val _state = MutableStateFlow(ConnState.STOPPED)
    val state: StateFlow<ConnState> = _state
    private val _psAddress = MutableStateFlow<String?>(null)
    /** IP adresa konzole od koje stižu paketi (korisno kod automatske pretrage). */
    val psAddress: StateFlow<String?> = _psAddress
    private val _error = MutableStateFlow("")
    val error: StateFlow<String> = _error

    private var job: Job? = null
    private var socket: DatagramSocket? = null

    /** @param ip IP adresa PS4/PS5; prazno = automatska pretraga broadcastom na lokalnoj mreži. */
    fun start(scope: CoroutineScope, ip: String) {
        stop()
        _state.value = ConnState.SEARCHING
        job = scope.launch(Dispatchers.IO) {
            val sock = try {
                DatagramSocket(null as java.net.SocketAddress?).apply {
                    reuseAddress = true
                    broadcast = true
                    soTimeout = 1000
                    bind(InetSocketAddress(RECEIVE_PORT))
                }
            } catch (e: Exception) {
                _error.value = "Port $RECEIVE_PORT zauzet: ${e.message}"
                _state.value = ConnState.ERROR
                return@launch
            }
            socket = sock
            var target: InetAddress = try {
                InetAddress.getByName(if (ip.isBlank()) "255.255.255.255" else ip.trim())
            } catch (e: Exception) {
                _error.value = "Neispravna IP adresa"; _state.value = ConnState.ERROR; sock.close(); return@launch
            }
            val hb = byteArrayOf('A'.code.toByte())
            var lastHeartbeat = 0L
            var lastPacketAt = 0L
            val buf = ByteArray(1024)
            try {
                while (isActive) {
                    val now = System.currentTimeMillis()
                    if (now - lastHeartbeat > 2000) {
                        runCatching { sock.send(DatagramPacket(hb, hb.size, target, SEND_PORT)) }
                        lastHeartbeat = now
                    }
                    try {
                        val dp = DatagramPacket(buf, buf.size)
                        sock.receive(dp)
                        val pkt = GT7Packet.decode(dp.data, dp.length) ?: continue
                        lastPacketAt = System.currentTimeMillis()
                        if (target.isAnyBroadcast()) target = dp.address // pronađena konzola
                        _psAddress.value = dp.address.hostAddress
                        _state.value = ConnState.CONNECTED
                        try { onPacket(pkt) } catch (_: Exception) { }
                    } catch (_: SocketTimeoutException) {
                        if (lastPacketAt != 0L && System.currentTimeMillis() - lastPacketAt > 3000) {
                            _state.value = ConnState.NO_DATA
                        }
                    }
                }
            } catch (e: Exception) {
                if (isActive) { _error.value = e.message ?: "Greška veze"; _state.value = ConnState.ERROR }
            } finally {
                sock.close()
            }
        }
    }

    fun stop() {
        job?.cancel(); job = null
        socket?.close(); socket = null
        _state.value = ConnState.STOPPED
    }

    private fun InetAddress.isAnyBroadcast() = hostAddress == "255.255.255.255"
}
