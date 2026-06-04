package com.example.chatappfragment.voiceCalls.webrtc

import android.content.Context
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.webrtc.*

class GroupWebRtcClient(
    private val context: Context,
    private val listener: Listener
) {
    private val TAG = "GroupWebRtcClient"
    private val scope = CoroutineScope(Dispatchers.Main)

    interface Listener {
        fun onIceCandidate(targetUniqueId: String, candidate: IceCandidate)
        fun onLocalDescription(targetUniqueId: String, sdp: SessionDescription)
        fun onAudioTrackAdded(targetUniqueId: String)
        fun onIceConnectionStateChange(targetUniqueId: String, state: PeerConnection.IceConnectionState)
    }

    private var peerConnectionFactory: PeerConnectionFactory? = null
    private val peerConnections = HashMap<String, PeerConnection>() // targetUniqueId -> PeerConnection
    
    private val isRemoteDescriptionSet = HashMap<String, Boolean>()
    private val queuedRemoteCandidates = HashMap<String, MutableList<IceCandidate>>()
    private val addedRemoteCandidates = HashMap<String, MutableSet<String>>()
    
    private var localAudioSource: AudioSource? = null
    private var localAudioTrack: AudioTrack? = null
    private var localStream: MediaStream? = null

    init {
        createPeerConnectionFactory()
        initializeLocalStream()
    }

    private fun createPeerConnectionFactory() {
        val options = PeerConnectionFactory.Options()
        peerConnectionFactory = PeerConnectionFactory.builder()
            .setOptions(options)
            .createPeerConnectionFactory()
        Log.d(TAG, "PeerConnectionFactory created successfully")
    }

    private fun initializeLocalStream() {
        val audioConstraints = MediaConstraints().apply {
            mandatory.add(MediaConstraints.KeyValuePair("googEchoCancellation", "true"))
            mandatory.add(MediaConstraints.KeyValuePair("googNoiseSuppression", "true"))
        }
        localAudioSource = peerConnectionFactory?.createAudioSource(audioConstraints)
        localAudioTrack = peerConnectionFactory?.createAudioTrack("local_audio_track_group", localAudioSource)
        localAudioTrack?.setEnabled(true)

        localStream = peerConnectionFactory?.createLocalMediaStream("local_stream_group")
        localStream?.addTrack(localAudioTrack)
        Log.d(TAG, "Local media stream initialized")
    }

    fun getOrCreatePeerConnection(targetUniqueId: String): PeerConnection {
        var pc = peerConnections[targetUniqueId]
        if (pc != null) return pc

        if (!isRemoteDescriptionSet.containsKey(targetUniqueId)) {
            isRemoteDescriptionSet[targetUniqueId] = false
            queuedRemoteCandidates[targetUniqueId] = mutableListOf()
            addedRemoteCandidates[targetUniqueId] = mutableSetOf()
        }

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
                .createIceServer()
        )

        val rtcConfig = PeerConnection.RTCConfiguration(iceServers).apply {
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
            continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY
        }

        pc = peerConnectionFactory?.createPeerConnection(rtcConfig, object : PeerConnection.Observer {
            override fun onSignalingChange(state: PeerConnection.SignalingState?) {}
            override fun onIceConnectionChange(state: PeerConnection.IceConnectionState?) {
                state?.let {
                    listener.onIceConnectionStateChange(targetUniqueId, it)
                }
            }
            override fun onIceConnectionReceivingChange(receiving: Boolean) {}
            override fun onIceGatheringChange(state: PeerConnection.IceGatheringState?) {}
            override fun onIceCandidate(candidate: IceCandidate?) {
                candidate?.let {
                    listener.onIceCandidate(targetUniqueId, it)
                }
            }
            override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>?) {}
            override fun onAddStream(stream: MediaStream?) {}
            override fun onRemoveStream(stream: MediaStream?) {}
            override fun onDataChannel(channel: DataChannel?) {}
            override fun onRenegotiationNeeded() {}
            override fun onAddTrack(receiver: RtpReceiver?, streams: Array<out MediaStream>?) {
                if (receiver?.track()?.kind() == "audio") {
                    listener.onAudioTrackAdded(targetUniqueId)
                }
            }
        }) ?: throw IllegalStateException("Could not create PeerConnection")

        // Add local track
        localAudioTrack?.let {
            pc.addTrack(it, listOf("local_stream_group"))
        }

        peerConnections[targetUniqueId] = pc
        Log.d(TAG, "PeerConnection created for participant: $targetUniqueId")
        return pc
    }

    fun toggleMic(isMuted: Boolean) {
        localAudioTrack?.setEnabled(!isMuted)
        Log.d(TAG, "Mute toggled: $isMuted")
    }

    fun createOffer(targetUniqueId: String) {
        val pc = getOrCreatePeerConnection(targetUniqueId)
        val constraints = MediaConstraints().apply {
            mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "true"))
        }
        pc.createOffer(object : SdpObserver {
            override fun onCreateSuccess(desc: SessionDescription?) {
                desc?.let {
                    pc.setLocalDescription(object : SdpObserver {
                        override fun onCreateSuccess(sdp: SessionDescription?) {}
                        override fun onSetSuccess() {
                            listener.onLocalDescription(targetUniqueId, it)
                        }
                        override fun onCreateFailure(error: String?) {}
                        override fun onSetFailure(error: String?) {}
                    }, it)
                }
            }
            override fun onSetSuccess() {}
            override fun onCreateFailure(error: String?) {}
            override fun onSetFailure(error: String?) {}
        }, constraints)
    }

    fun createAnswer(targetUniqueId: String) {
        val pc = getOrCreatePeerConnection(targetUniqueId)
        val constraints = MediaConstraints().apply {
            mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "true"))
        }
        pc.createAnswer(object : SdpObserver {
            override fun onCreateSuccess(desc: SessionDescription?) {
                desc?.let {
                    pc.setLocalDescription(object : SdpObserver {
                        override fun onCreateSuccess(sdp: SessionDescription?) {}
                        override fun onSetSuccess() {
                            listener.onLocalDescription(targetUniqueId, it)
                        }
                        override fun onCreateFailure(error: String?) {}
                        override fun onSetFailure(error: String?) {}
                    }, it)
                }
            }
            override fun onSetSuccess() {}
            override fun onCreateFailure(error: String?) {}
            override fun onSetFailure(error: String?) {}
        }, constraints)
    }

    fun setRemoteDescription(targetUniqueId: String, sdp: SessionDescription) {
        val pc = getOrCreatePeerConnection(targetUniqueId)
        pc.setRemoteDescription(object : SdpObserver {
            override fun onCreateSuccess(sdp: SessionDescription?) {}
            override fun onSetSuccess() {
                Log.d(TAG, "SetRemoteDescription Success for peer: $targetUniqueId")
                scope.launch {
                    isRemoteDescriptionSet[targetUniqueId] = true
                    val candidates = queuedRemoteCandidates[targetUniqueId]
                    if (candidates != null) {
                        val iterator = candidates.iterator()
                        while (iterator.hasNext()) {
                            val candidate = iterator.next()
                            pc.addIceCandidate(candidate)
                            Log.d(TAG, "Added queued remote ICE candidate for $targetUniqueId: $candidate")
                            iterator.remove()
                        }
                    }
                    
                    // Automatically generate answer if the remote description was an Offer
                    if (sdp.type == SessionDescription.Type.OFFER) {
                        Log.d(TAG, "Remote description is OFFER. Creating answer for $targetUniqueId")
                        createAnswer(targetUniqueId)
                    }
                }
            }
            override fun onCreateFailure(error: String?) {}
            override fun onSetFailure(error: String?) {
                Log.e(TAG, "SetRemoteDescription Failure for $targetUniqueId: $error")
            }
        }, sdp)
    }

    fun addRemoteIceCandidate(targetUniqueId: String, candidate: IceCandidate) {
        scope.launch {
            val pc = getOrCreatePeerConnection(targetUniqueId)
            val candidateKey = "${candidate.sdpMid}:${candidate.sdpMLineIndex}:${candidate.sdp}"
            val addedSet = addedRemoteCandidates[targetUniqueId] ?: mutableSetOf()
            if (addedSet.contains(candidateKey)) {
                Log.d(TAG, "Ignore duplicate remote ICE candidate for $targetUniqueId: $candidate")
                return@launch
            }
            addedSet.add(candidateKey)
            addedRemoteCandidates[targetUniqueId] = addedSet

            if (isRemoteDescriptionSet[targetUniqueId] == true) {
                pc.addIceCandidate(candidate)
                Log.d(TAG, "Added remote ICE candidate for $targetUniqueId: $candidate")
            } else {
                val list = queuedRemoteCandidates[targetUniqueId] ?: mutableListOf()
                list.add(candidate)
                queuedRemoteCandidates[targetUniqueId] = list
                Log.d(TAG, "Queued remote ICE candidate for $targetUniqueId: $candidate")
            }
        }
    }

    fun removeParticipant(targetUniqueId: String) {
        peerConnections[targetUniqueId]?.close()
        peerConnections.remove(targetUniqueId)
        isRemoteDescriptionSet.remove(targetUniqueId)
        queuedRemoteCandidates.remove(targetUniqueId)
        addedRemoteCandidates.remove(targetUniqueId)
        Log.d(TAG, "Removed peer connection for participant: $targetUniqueId")
    }

    fun clear() {
        for (pc in peerConnections.values) {
            pc.close()
        }
        peerConnections.clear()
        isRemoteDescriptionSet.clear()
        queuedRemoteCandidates.clear()
        addedRemoteCandidates.clear()
        localAudioSource?.dispose()
        localAudioSource = null
        localAudioTrack = null
        localStream = null
        Log.d(TAG, "All PeerConnections cleared")
    }
}
