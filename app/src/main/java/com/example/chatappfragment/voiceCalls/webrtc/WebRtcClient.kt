package com.example.chatappfragment.voiceCalls.webrtc

import android.content.Context
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.webrtc.*
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class WebRtcClient @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val TAG = "WebRtcClient"

    interface Listener {
        fun onIceCandidate(candidate: IceCandidate)
        fun onLocalDescription(sdp: SessionDescription)
        fun onIceConnectionStateChange(state: PeerConnection.IceConnectionState)
        fun onAudioTrackAdded()
    }

    private var listener: Listener? = null

    private var peerConnectionFactory: PeerConnectionFactory? = null
    private var peerConnection: PeerConnection? = null
    private var localAudioSource: AudioSource? = null
    private var localAudioTrack: AudioTrack? = null
    private var localStream: MediaStream? = null

    private val scope = CoroutineScope(Dispatchers.Main)
    private var reconnectionJob: Job? = null
    private var isReconnecting = false

    private val queuedRemoteCandidates = mutableListOf<IceCandidate>()
    private var isRemoteDescriptionSet = false
    private val addedRemoteCandidates = mutableSetOf<String>()

    init {
        createPeerConnectionFactory()
    }

    fun setListener(listener: Listener) {
        this.listener = listener
    }

    private fun createPeerConnectionFactory() {
        val options = PeerConnectionFactory.Options()
        peerConnectionFactory = PeerConnectionFactory.builder()
            .setOptions(options)
            .createPeerConnectionFactory()
        Log.d(TAG, "PeerConnectionFactory created successfully")
    }

    fun initializePeerConnection() {
        if (peerConnection != null) return

        val iceServers = listOf(
            PeerConnection.IceServer.builder("stun:stun.l.google.com:19302").createIceServer(),
            PeerConnection.IceServer.builder("stun:openrelay.metered.ca:80").createIceServer(),
            PeerConnection.IceServer.builder("turn:openrelay.metered.ca:80")
                .setUsername("openrelayproject")
                .setPassword("openrelayproject")
                .createIceServer(),
            PeerConnection.IceServer.builder("turn:openrelay.metered.ca:443")
                .setUsername("openrelayproject")
                .setPassword("openrelayproject")
                .createIceServer(),
            PeerConnection.IceServer.builder("turn:openrelay.metered.ca:443?transport=tcp")
                .setUsername("openrelayproject")
                .setPassword("openrelayproject")
                .createIceServer()
        )

        val rtcConfig = PeerConnection.RTCConfiguration(iceServers).apply {
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
            continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY
        }

        peerConnection = peerConnectionFactory?.createPeerConnection(rtcConfig, object : PeerConnection.Observer {
            override fun onSignalingChange(state: PeerConnection.SignalingState?) {
                Log.d(TAG, "SignalingState changed: $state")
            }

            override fun onIceConnectionChange(state: PeerConnection.IceConnectionState?) {
                Log.d(TAG, "IceConnectionState changed: $state")
                state?.let {
                    listener?.onIceConnectionStateChange(it)
                    handleIceConnectionStateChange(it)
                }
            }

            override fun onIceConnectionReceivingChange(receiving: Boolean) {
                Log.d(TAG, "IceConnectionReceiving changed: $receiving")
            }

            override fun onIceGatheringChange(state: PeerConnection.IceGatheringState?) {
                Log.d(TAG, "IceGatheringState changed: $state")
            }

            override fun onIceCandidate(candidate: IceCandidate?) {
                Log.d(TAG, "New local ICE candidate: $candidate")
                candidate?.let { listener?.onIceCandidate(it) }
            }

            override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>?) {
                Log.d(TAG, "ICE Candidates removed")
            }

            override fun onAddStream(stream: MediaStream?) {
                Log.d(TAG, "Remote stream added")
            }

            override fun onRemoveStream(stream: MediaStream?) {
                Log.d(TAG, "Remote stream removed")
            }

            override fun onDataChannel(channel: DataChannel?) {}

            override fun onRenegotiationNeeded() {
                Log.d(TAG, "Renegotiation needed")
            }

            override fun onAddTrack(receiver: RtpReceiver?, streams: Array<out MediaStream>?) {
                Log.d(TAG, "Remote track added")
                if (receiver?.track()?.kind() == "audio") {
                    listener?.onAudioTrackAdded()
                }
            }
        })

        addLocalAudioTrack()
    }

    private fun addLocalAudioTrack() {
        val audioConstraints = MediaConstraints().apply {
            mandatory.add(MediaConstraints.KeyValuePair("googEchoCancellation", "true"))
            mandatory.add(MediaConstraints.KeyValuePair("googNoiseSuppression", "true"))
        }
        localAudioSource = peerConnectionFactory?.createAudioSource(audioConstraints)
        localAudioTrack = peerConnectionFactory?.createAudioTrack("local_audio_track", localAudioSource)
        localAudioTrack?.setEnabled(true)

        localStream = peerConnectionFactory?.createLocalMediaStream("local_stream")
        localStream?.addTrack(localAudioTrack)

        peerConnection?.addTrack(localAudioTrack, listOf("local_stream"))
        Log.d(TAG, "Local audio track added to PeerConnection")
    }

    fun toggleMic(isMuted: Boolean) {
        localAudioTrack?.setEnabled(!isMuted)
        Log.d(TAG, "Microphone enabled state set to: ${!isMuted}")
    }

    fun createOffer() {
        val constraints = MediaConstraints().apply {
            mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "true"))
        }
        peerConnection?.createOffer(object : SdpObserver {
            override fun onCreateSuccess(desc: SessionDescription?) {
                desc?.let {
                    peerConnection?.setLocalDescription(object : SdpObserver {
                        override fun onCreateSuccess(sdp: SessionDescription?) {}
                        override fun onSetSuccess() {
                            Log.d(TAG, "SetLocalDescription Success (Offer)")
                            listener?.onLocalDescription(it)
                        }
                        override fun onCreateFailure(error: String?) {}
                        override fun onSetFailure(error: String?) {
                            Log.e(TAG, "SetLocalDescription Failure: $error")
                        }
                    }, it)
                }
            }

            override fun onSetSuccess() {}
            override fun onCreateFailure(error: String?) {
                Log.e(TAG, "CreateOffer Failure: $error")
            }
            override fun onSetFailure(error: String?) {}
        }, constraints)
    }

    fun createAnswer() {
        val constraints = MediaConstraints().apply {
            mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "true"))
        }
        peerConnection?.createAnswer(object : SdpObserver {
            override fun onCreateSuccess(desc: SessionDescription?) {
                desc?.let {
                    peerConnection?.setLocalDescription(object : SdpObserver {
                        override fun onCreateSuccess(sdp: SessionDescription?) {}
                        override fun onSetSuccess() {
                            Log.d(TAG, "SetLocalDescription Success (Answer)")
                            listener?.onLocalDescription(it)
                        }
                        override fun onCreateFailure(error: String?) {}
                        override fun onSetFailure(error: String?) {
                            Log.e(TAG, "SetLocalDescription Failure: $error")
                        }
                    }, it)
                }
            }

            override fun onSetSuccess() {}
            override fun onCreateFailure(error: String?) {
                Log.e(TAG, "CreateAnswer Failure: $error")
            }
            override fun onSetFailure(error: String?) {}
        }, constraints)
    }

    fun setRemoteDescription(sdp: SessionDescription) {
        peerConnection?.setRemoteDescription(object : SdpObserver {
            override fun onCreateSuccess(sdp: SessionDescription?) {}
            override fun onSetSuccess() {
                Log.d(TAG, "SetRemoteDescription Success")
                scope.launch {
                    isRemoteDescriptionSet = true
                    // Add all queued remote ICE candidates to the peer connection
                    val iterator = queuedRemoteCandidates.iterator()
                    while (iterator.hasNext()) {
                        val candidate = iterator.next()
                        peerConnection?.addIceCandidate(candidate)
                        Log.d(TAG, "Added queued remote ICE candidate: $candidate")
                        iterator.remove()
                    }
                    
                    if (sdp.type == SessionDescription.Type.OFFER) {
                        Log.d(TAG, "Remote description is OFFER. Creating answer.")
                        createAnswer()
                    }
                }
            }
            override fun onCreateFailure(error: String?) {}
            override fun onSetFailure(error: String?) {
                Log.e(TAG, "SetRemoteDescription Failure: $error")
            }
        }, sdp)
    }

    fun addRemoteIceCandidate(candidate: IceCandidate) {
        scope.launch {
            val candidateKey = "${candidate.sdpMid}:${candidate.sdpMLineIndex}:${candidate.sdp}"
            if (addedRemoteCandidates.contains(candidateKey)) {
                Log.d(TAG, "Ignore duplicate remote ICE candidate: $candidate")
                return@launch
            }
            addedRemoteCandidates.add(candidateKey)

            if (isRemoteDescriptionSet) {
                peerConnection?.addIceCandidate(candidate)
                Log.d(TAG, "Added remote ICE candidate: $candidate")
            } else {
                queuedRemoteCandidates.add(candidate)
                Log.d(TAG, "Queued remote ICE candidate: $candidate")
            }
        }
    }

    private fun handleIceConnectionStateChange(state: PeerConnection.IceConnectionState) {
        when (state) {
            PeerConnection.IceConnectionState.DISCONNECTED,
            PeerConnection.IceConnectionState.FAILED -> {
                startReconnectionTimer()
            }
            PeerConnection.IceConnectionState.CONNECTED,
            PeerConnection.IceConnectionState.COMPLETED -> {
                stopReconnectionTimer()
            }
            else -> {}
        }
    }

    private fun startReconnectionTimer() {
        if (isReconnecting) return
        isReconnecting = true
        Log.d(TAG, "Starting ICE reconnection process (30s timeout)")

        // Trigger ICE Restart
        peerConnection?.restartIce()

        reconnectionJob = scope.launch {
            delay(30000) // 30 seconds
            if (isReconnecting) {
                Log.w(TAG, "Reconnection failed within 30 seconds, terminating call")
                // Notify via state change as ended
                listener?.onIceConnectionStateChange(PeerConnection.IceConnectionState.CLOSED)
            }
        }
    }

    private fun stopReconnectionTimer() {
        if (!isReconnecting) return
        isReconnecting = false
        reconnectionJob?.cancel()
        reconnectionJob = null
        Log.d(TAG, "ICE Reconnected successfully!")
    }

    fun clearPeerConnection() {
        stopReconnectionTimer()
        peerConnection?.close()
        peerConnection = null
        localAudioSource?.dispose()
        localAudioSource = null
        localAudioTrack = null
        localStream = null
        scope.launch {
            isRemoteDescriptionSet = false
            queuedRemoteCandidates.clear()
            addedRemoteCandidates.clear()
        }
        Log.d(TAG, "WebRTC PeerConnection cleared")
    }
}
