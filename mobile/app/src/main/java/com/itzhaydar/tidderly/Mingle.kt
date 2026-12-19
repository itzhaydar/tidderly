package com.itzhaydar.tidderly

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import org.webrtc.AudioSource
import org.webrtc.AudioTrack
import org.webrtc.DataChannel
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.RtpReceiver
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.audio.JavaAudioDeviceModule
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal enum class CallPhase { IDLE, STARTING, WAITING, CONNECTING, CONNECTED, ENDED }
internal data class Match(val id: String, val country: String, val gender: String)
internal data class CallUi(
    val phase: CallPhase = CallPhase.IDLE,
    val match: Match? = null,
    val muted: Boolean = false,
    val speaker: Boolean = false,
    val status: String = "",
    val reported: Boolean = false,
    val blocked: Boolean = false,
    val safetyPending: Boolean = false,
    val safetyAvailable: Boolean = false,
)

internal class Mingle(
    private val context: Context,
    private val api: TidderlyApi,
    private val scope: CoroutineScope,
) {
    var ui by mutableStateOf(CallUi())
        private set

    private val audioManager = context.getSystemService(AudioManager::class.java)
    private var oldAudioMode: Int? = null
    private var oldSpeaker = false
    private var socket: WebSocket? = null
    private var socketOpen = false
    private var socketExpires = 0L
    private var events: Channel<String?>? = null
    private var eventJob: Job? = null
    private var keepAlive: Job? = null
    private var setup: Job? = null
    private var timeout: Job? = null
    private var safetyTimeout: Job? = null
    private var factory: PeerConnectionFactory? = null
    private var peer: PeerConnection? = null
    private var source: AudioSource? = null
    private var track: AudioTrack? = null
    private var configuration: PeerConnection.RTCConfiguration? = null
    private val pendingIce = mutableListOf<IceCandidate>()

    fun start() {
        if (ui.phase != CallPhase.IDLE && ui.phase != CallPhase.ENDED) return
        ui = CallUi(phase = CallPhase.STARTING)
        limit(CallPhase.STARTING, 13_000, "Could not reach Mingle. Try again.")
        if (socketOpen && System.currentTimeMillis() < socketExpires && send("join")) return
        closeSocket()
        setup = scope.launch {
            try {
                val ticket = api.request("mingle/ticket", "POST")
                val ice = ticket.optJSONArray("iceServers").objects().map { server ->
                    val urls = server.optJSONArray("urls")?.let { list ->
                        (0 until list.length()).map(list::getString)
                    } ?: listOf(server.getString("urls"))
                    PeerConnection.IceServer.builder(urls)
                        .setUsername(server.optString("username"))
                        .setPassword(server.optString("credential"))
                        .createIceServer()
                }
                configuration = PeerConnection.RTCConfiguration(ice).apply {
                    sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
                    iceTransportsType = if (ticket.optString("iceTransportPolicy") == "relay")
                        PeerConnection.IceTransportsType.RELAY else PeerConnection.IceTransportsType.ALL
                }
                socketExpires = System.currentTimeMillis() + 40 * 60_000L
                val channel = Channel<String?>(128)
                events = channel
                socket = api.openMingle(ticket.getString("socketUrl"), object : WebSocketListener() {
                    override fun onMessage(webSocket: WebSocket, text: String) {
                        if (text != "pong" && channel.trySend(text).isFailure) webSocket.cancel()
                    }
                    override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                        webSocket.close(code, null)
                    }
                    override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                        channel.close()
                    }
                    override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                        channel.close()
                    }
                })
                eventJob = scope.launch {
                    try {
                        for (event in channel) if (event != null) receive(JSONObject(event))
                        if (events === channel) {
                            if (ui.phase == CallPhase.ENDED) {
                                closeSocket()
                                ui = ui.copy(safetyAvailable = false, safetyPending = false)
                            } else {
                                fail("The Mingle connection was lost. Try again.")
                            }
                        }
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (error: Exception) {
                        Log.w("MingleRtc", "Could not negotiate audio (${error.javaClass.simpleName})")
                        fail("Could not connect the audio. Try again.")
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: ApiFailure) {
                fail(error.message.orEmpty())
            } catch (_: Exception) {
                fail("Could not reach Mingle. Try again.")
            }
        }
    }

    private suspend fun receive(message: JSONObject) {
        when (message.optString("type")) {
            "ready" -> if (ui.phase == CallPhase.STARTING) {
                socketOpen = true
                keepAlive = scope.launch {
                    while (socketOpen) {
                        delay(25_000)
                        if (socket?.send("ping") != true) break
                    }
                }
                if (!send("join")) fail("Could not start searching. Try again.")
            }
            "waiting" -> if (ui.phase == CallPhase.STARTING || ui.phase == CallPhase.WAITING) {
                timeout?.cancel()
                ui = ui.copy(phase = CallPhase.WAITING)
            }
            "matched" -> if (ui.phase == CallPhase.WAITING) {
                connect(Match(message.getString("matchId"), message.getString("country"),
                    message.getString("gender")), message.getBoolean("offerer"))
            }
            "signal" -> if (message.optString("matchId") == ui.match?.id) processSignal(message.getJSONObject("signal"))
            "ended" -> if (message.optString("matchId") == ui.match?.id) finish(
                if (message.optString("reason") == "partner-left") "The other caller left." else "",
            )
            "reported", "blocked" -> if (message.optString("matchId") == ui.match?.id) {
                safetyTimeout?.cancel()
                val blocked = message.getString("type") == "blocked"
                ui = ui.copy(
                    safetyPending = false, reported = ui.reported || !blocked, blocked = blocked,
                    status = if (blocked) "Caller blocked." else "Report submitted.",
                )
            }
            "error" -> {
                val error = message.optString("message", "Mingle could not complete that action.")
                if (ui.phase == CallPhase.STARTING) fail(error)
                else ui = ui.copy(status = error, safetyPending = false)
            }
        }
    }

    private suspend fun connect(match: Match, offerer: Boolean) {
        releaseAudio()
        oldAudioMode = audioManager.mode
        oldSpeaker = audioManager.isSpeakerphoneOn
        audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
        ui = CallUi(phase = CallPhase.CONNECTING, match = match, safetyAvailable = true)
        limit(CallPhase.CONNECTING, 25_000, "Could not connect the audio. Try again.")
        val rtc = factory ?: newFactory().also { factory = it }
        val created = rtc.createPeerConnection(checkNotNull(configuration), observer(match.id))
            ?: error("Audio connection unavailable")
        peer = created
        val audio = rtc.createAudioSource(MediaConstraints()).also { source = it }
        val localTrack = rtc.createAudioTrack("tidderly-audio", audio).also { track = it }
        localTrack.setEnabled(false)
        checkNotNull(created.addTrack(localTrack, listOf("mingle")))
        if (offerer) {
            val offer = awaitSdp { created.createOffer(it, MediaConstraints()) }
            if (peer !== created) return
            awaitSet { created.setLocalDescription(it, offer) }
            if (peer === created) sendSignal(match.id, json("type" to "offer", "sdp" to created.localDescription?.description))
        }
    }

    private fun newFactory(): PeerConnectionFactory {
        PeerConnectionFactory.initialize(PeerConnectionFactory.InitializationOptions.builder(context)
            .setEnableInternalTracer(false).createInitializationOptions())
        val audio = JavaAudioDeviceModule.builder(context).createAudioDeviceModule()
        return try {
            PeerConnectionFactory.builder().setAudioDeviceModule(audio).createPeerConnectionFactory()
        } finally {
            audio.release()
        }
    }

    private suspend fun processSignal(signal: JSONObject) {
        val connection = peer ?: return
        val match = ui.match ?: return
        if (signal.getString("type") == "ice") {
            val data = signal.getJSONObject("candidate")
            val candidate = IceCandidate(data.optString("sdpMid"), data.optInt("sdpMLineIndex", 0),
                data.getString("candidate"))
            if (connection.remoteDescription == null) pendingIce += candidate else connection.addIceCandidate(candidate)
            return
        }
        val type = SessionDescription.Type.fromCanonicalForm(signal.getString("type"))
        val remote = SessionDescription(type, signal.getString("sdp"))
        awaitSet { connection.setRemoteDescription(it, remote) }
        if (peer !== connection) return
        pendingIce.forEach(connection::addIceCandidate)
        pendingIce.clear()
        if (type == SessionDescription.Type.OFFER) {
            val answer = awaitSdp { connection.createAnswer(it, MediaConstraints()) }
            if (peer !== connection) return
            awaitSet { connection.setLocalDescription(it, answer) }
            if (peer === connection) sendSignal(match.id, json("type" to "answer", "sdp" to connection.localDescription?.description))
        }
    }

    private fun observer(matchId: String) = object : PeerConnection.Observer {
        override fun onIceCandidate(candidate: IceCandidate) {
            scope.launch {
                if (ui.match?.id != matchId || peer == null) return@launch
                sendSignal(matchId, json("type" to "ice", "candidate" to json(
                    "sdpMid" to (candidate.sdpMid ?: JSONObject.NULL),
                    "sdpMLineIndex" to candidate.sdpMLineIndex,
                    "candidate" to candidate.sdp,
                )))
            }
        }
        override fun onConnectionChange(state: PeerConnection.PeerConnectionState) {
            scope.launch {
                if (ui.match?.id != matchId || peer == null || ui.phase == CallPhase.ENDED) return@launch
                when (state) {
                    PeerConnection.PeerConnectionState.CONNECTED -> {
                        timeout?.cancel()
                        track?.setEnabled(!ui.muted)
                        ui = ui.copy(phase = CallPhase.CONNECTED, status = "")
                    }
                    PeerConnection.PeerConnectionState.FAILED -> fail("The audio connection was lost.")
                    PeerConnection.PeerConnectionState.DISCONNECTED -> {
                        track?.setEnabled(false)
                        ui = ui.copy(phase = CallPhase.CONNECTING)
                        limit(CallPhase.CONNECTING, 12_000, "The audio connection was lost.")
                    }
                    else -> Unit
                }
            }
        }
        override fun onSignalingChange(state: PeerConnection.SignalingState) = Unit
        override fun onIceConnectionChange(state: PeerConnection.IceConnectionState) = Unit
        override fun onIceConnectionReceivingChange(receiving: Boolean) = Unit
        override fun onIceGatheringChange(state: PeerConnection.IceGatheringState) = Unit
        override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>) = Unit
        override fun onAddStream(stream: MediaStream) = Unit
        override fun onRemoveStream(stream: MediaStream) = Unit
        override fun onDataChannel(channel: DataChannel) = Unit
        override fun onRenegotiationNeeded() = Unit
        override fun onAddTrack(receiver: RtpReceiver, streams: Array<out MediaStream>) = Unit
    }

    fun toggleMute() {
        val audio = track ?: return
        val muted = !ui.muted
        if (audio.setEnabled(!muted)) ui = ui.copy(muted = muted)
    }

    @Suppress("DEPRECATION")
    fun toggleSpeaker() {
        if (peer == null) return
        val enable = !ui.speaker
        if (Build.VERSION.SDK_INT >= 31) {
            if (enable) {
                val device = audioManager.availableCommunicationDevices.firstOrNull {
                    it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
                } ?: return
                if (!audioManager.setCommunicationDevice(device)) return
            } else audioManager.clearCommunicationDevice()
        } else audioManager.isSpeakerphoneOn = enable
        ui = ui.copy(speaker = enable)
    }

    fun skip() {
        val match = ui.match ?: return
        if (!send("skip", match.id)) return fail("Could not find a new caller. Try again.")
        releaseAudio()
        ui = CallUi(phase = CallPhase.WAITING)
        limit(CallPhase.WAITING, 12_000, "Could not find a new caller. Try again.")
    }

    fun disconnect() {
        val id = ui.match?.id ?: return
        if (!send("disconnect", id)) return fail("The Mingle connection was lost.")
        finish("Your microphone is off.")
    }

    fun safety(type: String, reason: String = "", details: String = "") {
        val match = ui.match ?: return
        if (ui.safetyPending || !ui.safetyAvailable) return
        val sent = if (type == "report") send(type, match.id, "reason" to reason, "details" to details)
            else send(type, match.id)
        if (!sent) {
            ui = ui.copy(status = "The connection was lost. This action was not sent.", safetyAvailable = false)
            return
        }
        ui = ui.copy(safetyPending = true, status = "")
        safetyTimeout?.cancel()
        safetyTimeout = scope.launch {
            delay(7_000)
            ui = ui.copy(safetyPending = false, status = "No confirmation received. You can safely retry.")
        }
    }

    fun reset() {
        setup?.cancel()
        timeout?.cancel()
        safetyTimeout?.cancel()
        ui.match?.let { send("disconnect", it.id) }
        closeSocket()
        releaseAudio()
        ui = CallUi()
    }

    fun dispose() {
        reset()
        factory?.dispose()
        factory = null
    }

    private fun send(type: String, matchId: String? = null, vararg data: Pair<String, Any?>): Boolean =
        socketOpen && socket?.send(json("type" to type, "matchId" to matchId, *data).toString()) == true

    private fun sendSignal(matchId: String, signal: JSONObject) {
        if (!send("signal", matchId, "signal" to signal)) fail("The Mingle connection was lost.")
    }

    private fun finish(status: String) {
        timeout?.cancel()
        releaseAudio()
        ui = ui.copy(phase = CallPhase.ENDED, muted = false, speaker = false, status = status)
    }

    private fun fail(message: String) {
        setup?.cancel()
        ui.match?.let { send("disconnect", it.id) }
        closeSocket()
        safetyTimeout?.cancel()
        finish(message)
        ui = ui.copy(safetyAvailable = false, safetyPending = false)
    }

    private fun limit(phase: CallPhase, millis: Long, reason: String) {
        timeout?.cancel()
        timeout = scope.launch {
            delay(millis)
            if (ui.phase == phase) fail(reason)
        }
    }

    private fun closeSocket() {
        socketOpen = false
        keepAlive?.cancel()
        keepAlive = null
        events?.cancel()
        events = null
        eventJob?.cancel()
        eventJob = null
        socket?.close(1000, null)
        socket = null
    }

    @Suppress("DEPRECATION")
    private fun releaseAudio() {
        val connection = peer
        peer = null
        connection?.dispose()
        track?.dispose()
        track = null
        source?.dispose()
        source = null
        pendingIce.clear()
        oldAudioMode?.let {
            if (Build.VERSION.SDK_INT >= 31) audioManager.clearCommunicationDevice()
            else audioManager.isSpeakerphoneOn = oldSpeaker
            audioManager.mode = it
        }
        oldAudioMode = null
    }
}

private open class SdpCallbacks : SdpObserver {
    override fun onCreateSuccess(value: SessionDescription) = Unit
    override fun onSetSuccess() = Unit
    override fun onCreateFailure(error: String) = Unit
    override fun onSetFailure(error: String) = Unit
}

private suspend fun awaitSdp(start: (SdpObserver) -> Unit): SessionDescription =
    suspendCancellableCoroutine { next ->
        start(object : SdpCallbacks() {
            override fun onCreateSuccess(value: SessionDescription) = next.resume(value)
            override fun onCreateFailure(error: String) = next.resumeWithException(IllegalStateException(error))
        })
    }

private suspend fun awaitSet(start: (SdpObserver) -> Unit): Unit =
    suspendCancellableCoroutine { next ->
        start(object : SdpCallbacks() {
            override fun onSetSuccess() = next.resume(Unit)
            override fun onSetFailure(error: String) = next.resumeWithException(IllegalStateException(error))
        })
    }
