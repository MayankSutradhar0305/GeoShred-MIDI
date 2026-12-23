package com.geoshred.midi.midi

import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.random.Random

/**
 * RFC 6295 / AppleMIDI (RTP-MIDI) transport over Wi-Fi UDP.
 * Compatible with Tobias Erichsen rtpMIDI on Windows.
 */
class RtpMidiTransport(
    private val onStatusChanged: (connected: Boolean, info: String) -> Unit
) {
    private val running = AtomicBoolean(false)
    private val sessionEstablished = AtomicBoolean(false)
    private var controlSocket: DatagramSocket? = null
    private var dataSocket: DatagramSocket? = null
    private var workerThread: Thread? = null

    private val localSsrc: Int = Random.nextInt()
    @Volatile private var initiatorToken: Int = Random.nextInt()
    @Volatile private var remoteHost: InetAddress? = null
    @Volatile private var remoteControlPort: Int = 5004
    @Volatile private var remoteDataPort: Int = 5005
    @Volatile private var seqNum: Int = 0
    private val startTimeMs = System.currentTimeMillis()

    val isConnected: Boolean get() = sessionEstablished.get()

    fun startClient(hostIp: String, controlPort: Int = 5004) {
        stop()
        running.set(true)
        workerThread = Thread({
            try {
                val targetAddr = InetAddress.getByName(hostIp.trim())
                remoteHost = targetAddr
                remoteControlPort = controlPort
                remoteDataPort = controlPort + 1

                val ctrlSock = DatagramSocket(null).apply { reuseAddress = true; bind(InetSocketAddress(controlPort)) }
                val datSock = DatagramSocket(null).apply { reuseAddress = true; bind(InetSocketAddress(controlPort + 1)) }
                controlSocket = ctrlSock
                dataSocket = datSock
                ctrlSock.soTimeout = 200
                datSock.soTimeout = 200

                onStatusChanged(false, "RTP inviting $hostIp:$controlPort...")
                initiatorToken = Random.nextInt()
                val inv = buildInvitePacket(initiatorToken, localSsrc, "GeoShredMIDI")
                ctrlSock.send(DatagramPacket(inv, inv.size, targetAddr, controlPort))

                val rxBuf = ByteArray(1024)
                var controlDone = false
                var lastInviteMs = System.currentTimeMillis()

                while (running.get()) {
                    val now = System.currentTimeMillis()
                    if (!sessionEstablished.get() && now - lastInviteMs > 1500) {
                        lastInviteMs = now
                        if (!controlDone) {
                            ctrlSock.send(DatagramPacket(inv, inv.size, targetAddr, controlPort))
                        } else {
                            datSock.send(DatagramPacket(inv, inv.size, targetAddr, controlPort + 1))
                        }
                    }

                    try {
                        val dp = DatagramPacket(rxBuf, rxBuf.size)
                        ctrlSock.receive(dp)
                        if (isCommand(rxBuf, dp.length, 'O', 'K')) {
                            controlDone = true
                            datSock.send(DatagramPacket(inv, inv.size, dp.address, controlPort + 1))
                        } else if (isCommand(rxBuf, dp.length, 'I', 'N')) {
                            val tok = readInt32(rxBuf, 8)
                            val ok = buildOkPacket(tok, localSsrc, "GeoShredMIDI")
                            ctrlSock.send(DatagramPacket(ok, ok.size, dp.address, dp.port))
                            remoteHost = dp.address
                            remoteControlPort = dp.port
                            remoteDataPort = dp.port + 1
                        } else if (isCommand(rxBuf, dp.length, 'B', 'Y')) {
                            sessionEstablished.set(false)
                            onStatusChanged(false, "RTP disconnected by peer")
                        }
                    } catch (_: Throwable) {}

                    try {
                        val dp = DatagramPacket(rxBuf, rxBuf.size)
                        datSock.receive(dp)
                        if (isCommand(rxBuf, dp.length, 'O', 'K')) {
                            sessionEstablished.set(true)
                            remoteHost = dp.address
                            remoteDataPort = dp.port
                            onStatusChanged(true, "RTP-MIDI -> ${dp.address.hostAddress}:$remoteDataPort")
                        } else if (isCommand(rxBuf, dp.length, 'I', 'N')) {
                            val tok = readInt32(rxBuf, 8)
                            val ok = buildOkPacket(tok, localSsrc, "GeoShredMIDI")
                            datSock.send(DatagramPacket(ok, ok.size, dp.address, dp.port))
                            sessionEstablished.set(true)
                            remoteHost = dp.address
                            remoteDataPort = dp.port
                            onStatusChanged(true, "RTP-MIDI <- ${dp.address.hostAddress}:$remoteDataPort")
                        } else if (isCommand(rxBuf, dp.length, 'C', 'K')) {
                            handleClockSync(datSock, rxBuf, dp.length, dp.address, dp.port)
                        } else if (isCommand(rxBuf, dp.length, 'B', 'Y')) {
                            sessionEstablished.set(false)
                            onStatusChanged(false, "RTP disconnected")
                        }
                    } catch (_: Throwable) {}
                }
            } catch (t: Throwable) {
                onStatusChanged(false, "RTP error: ${t.message ?: "failed"}")
            }
        }, "RtpMidiWorker").apply {
            priority = Thread.MAX_PRIORITY
            start()
        }
    }

    fun sendMidi(data: ByteArray, length: Int) {
        if (!sessionEstablished.get() || length <= 0) return
        val host = remoteHost ?: return
        val sock = dataSocket ?: return
        val pkt = encodeRtpMidiPacket(
            seqNum = (seqNum++ and 0xFFFF),
            timestamp10kHz = ((System.currentTimeMillis() - startTimeMs) * 10L).toInt(),
            ssrc = localSsrc,
            midiBytes = data,
            midiLen = length
        )
        try {
            sock.send(DatagramPacket(pkt, pkt.size, host, remoteDataPort))
        } catch (_: Throwable) {}
    }

    private fun handleClockSync(sock: DatagramSocket, buf: ByteArray, len: Int, addr: InetAddress, port: Int) {
        if (len < 36) return
        val count = buf[8].toInt() and 0xFF
        if (count >= 2) return
        val reply = buf.copyOf(36)
        reply[4] = ((localSsrc ushr 24) and 0xFF).toByte()
        reply[5] = ((localSsrc ushr 16) and 0xFF).toByte()
        reply[6] = ((localSsrc ushr 8) and 0xFF).toByte()
        reply[7] = (localSsrc and 0xFF).toByte()
        reply[8] = (count + 1).toByte()
        val ts10k = (System.currentTimeMillis() - startTimeMs) * 10L
        val off = if (count == 0) 20 else 28
        ByteBuffer.wrap(reply, off, 8).putLong(ts10k)
        sock.send(DatagramPacket(reply, reply.size, addr, port))
    }

    fun stop() {
        running.set(false)
        val wasConnected = sessionEstablished.getAndSet(false)
        val host = remoteHost
        val cSock = controlSocket
        val dSock = dataSocket
        controlSocket = null
        dataSocket = null
        val prevWorker = workerThread
        workerThread = null

        if (wasConnected && host != null && (cSock != null || dSock != null)) {
            val bye = buildByePacket(initiatorToken, localSsrc)
            val cPort = remoteControlPort
            val dPort = remoteDataPort
            Thread({
                try { cSock?.send(DatagramPacket(bye, bye.size, host, cPort)) } catch (_: Throwable) {}
                try { dSock?.send(DatagramPacket(bye, bye.size, host, dPort)) } catch (_: Throwable) {}
                try { cSock?.close() } catch (_: Throwable) {}
                try { dSock?.close() } catch (_: Throwable) {}
            }, "RtpByeClose").apply {
                isDaemon = true
                start()
            }
        } else {
            try { cSock?.close() } catch (_: Throwable) {}
            try { dSock?.close() } catch (_: Throwable) {}
        }

        prevWorker?.interrupt()
        if (prevWorker != null && Thread.currentThread() != prevWorker) {
            try { prevWorker.join(250) } catch (_: Throwable) {}
        }
        onStatusChanged(false, "RTP-MIDI idle")
    }

    companion object {
        fun isCommand(buf: ByteArray, len: Int, c1: Char, c2: Char): Boolean {
            return len >= 12 &&
                buf[0] == 0xFF.toByte() &&
                buf[1] == 0xFF.toByte() &&
                buf[2] == c1.code.toByte() &&
                buf[3] == c2.code.toByte()
        }

        private fun readInt32(buf: ByteArray, offset: Int): Int {
            return ((buf[offset].toInt() and 0xFF) shl 24) or
                ((buf[offset + 1].toInt() and 0xFF) shl 16) or
                ((buf[offset + 2].toInt() and 0xFF) shl 8) or
                (buf[offset + 3].toInt() and 0xFF)
        }

        fun buildInvitePacket(token: Int, ssrc: Int, name: String): ByteArray {
            val nameBytes = (name + "\u0000").toByteArray(Charsets.UTF_8)
            val bb = ByteBuffer.allocate(16 + nameBytes.size)
            bb.put(0xFF.toByte()).put(0xFF.toByte()).put('I'.code.toByte()).put('N'.code.toByte())
            bb.putInt(2) // AppleMIDI protocol version 2
            bb.putInt(token)
            bb.putInt(ssrc)
            bb.put(nameBytes)
            return bb.array()
        }

        fun buildOkPacket(token: Int, ssrc: Int, name: String): ByteArray {
            val nameBytes = (name + "\u0000").toByteArray(Charsets.UTF_8)
            val bb = ByteBuffer.allocate(16 + nameBytes.size)
            bb.put(0xFF.toByte()).put(0xFF.toByte()).put('O'.code.toByte()).put('K'.code.toByte())
            bb.putInt(2)
            bb.putInt(token)
            bb.putInt(ssrc)
            bb.put(nameBytes)
            return bb.array()
        }

        fun buildByePacket(token: Int, ssrc: Int): ByteArray {
            val bb = ByteBuffer.allocate(16)
            bb.put(0xFF.toByte()).put(0xFF.toByte()).put('B'.code.toByte()).put('Y'.code.toByte())
            bb.putInt(2)
            bb.putInt(token)
            bb.putInt(ssrc)
            return bb.array()
        }

        fun encodeRtpMidiPacket(
            seqNum: Int,
            timestamp10kHz: Int,
            ssrc: Int,
            midiBytes: ByteArray,
            midiLen: Int
        ): ByteArray {
            val longHeader = midiLen > 15
            val cmdHdrSize = if (longHeader) 2 else 1
            val bb = ByteBuffer.allocate(12 + cmdHdrSize + midiLen)
            bb.put(0x80.toByte())
            bb.put(0x61.toByte()) // PT = 97 (RTP-MIDI)
            bb.putShort(seqNum.toShort())
            bb.putInt(timestamp10kHz)
            bb.putInt(ssrc)
            if (longHeader) {
                val hdr = 0x8000 or (midiLen and 0x0FFF)
                bb.putShort(hdr.toShort())
            } else {
                bb.put((midiLen and 0x0F).toByte())
            }
            bb.put(midiBytes, 0, midiLen)
            return bb.array()
        }
    }
}
