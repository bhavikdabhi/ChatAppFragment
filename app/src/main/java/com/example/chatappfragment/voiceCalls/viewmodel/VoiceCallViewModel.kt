package com.example.chatappfragment.voiceCalls.viewmodel

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.chatappfragment.voiceCalls._bean.CallHistoryModel
import com.example.chatappfragment.voiceCalls.repository.CallRepository
import com.example.chatappfragment.voiceCalls.webrtc.WebRtcClient
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.ChildEventListener
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ValueEventListener
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import org.webrtc.IceCandidate
import org.webrtc.PeerConnection
import org.webrtc.SessionDescription
import com.example.chatappfragment.voiceCalls.audio.AudioRoutingManager
import javax.inject.Inject

@HiltViewModel
class VoiceCallViewModel @Inject constructor(
    private val callRepository: CallRepository,
    private val webRtcClient: WebRtcClient,
    private val firebaseDatabase: FirebaseDatabase,
    private val firebaseAuth: FirebaseAuth
) : ViewModel(), WebRtcClient.Listener {

    private val TAG = "VoiceCallViewModel"

    private val _callState = MutableStateFlow("connecting") // connecting, ringing, reconnecting, connected, ended
    val callState: StateFlow<String> get() = _callState

    private val _duration = MutableStateFlow(0L)
    val duration: StateFlow<Long> get() = _duration

    private val _isMuted = MutableStateFlow(false)
    val isMuted: StateFlow<Boolean> get() = _isMuted

    private val _isSpeakerOn = MutableStateFlow(false)
    val isSpeakerOn: StateFlow<Boolean> get() = _isSpeakerOn

    var callId: String = ""
    var isOutgoing: Boolean = true
    var receiverId: String = ""
    var receiverName: String = ""
    var callerId: String = ""
    var callerName: String = ""
    var callerUniqueId: String = ""
    var receiverUniqueId: String = ""

    private var signalingRefListener: ValueEventListener? = null
    private var candidatesChildListener: ChildEventListener? = null
    private var timerJob: Job? = null
    private var startedAt: Long = 0L
    private var isAnswerProcessed = false

    init {
        webRtcClient.setListener(this)
    }

    fun startCall(recId: String, recName: String) {
        isOutgoing = true
        receiverId = recId
        receiverName = recName
        callerId = firebaseAuth.currentUser?.uid ?: ""
        isAnswerProcessed = false

        // Generate callId synchronously first to ensure CallForegroundService starts with a valid ID
        val callsRef = firebaseDatabase.getReference("calls")
        callId = callsRef.push().key ?: System.currentTimeMillis().toString()
        startedAt = System.currentTimeMillis()

        viewModelScope.launch {
            // Fetch caller's actual name and uniqueId from database
            firebaseDatabase.getReference("Users").child(callerId)
                .addListenerForSingleValueEvent(object : ValueEventListener {
                    override fun onDataChange(callerSnapshot: DataSnapshot) {
                        callerName = callerSnapshot.child("name").value?.toString() ?: "User"
                        callerUniqueId = callerSnapshot.child("uniqueId").value?.toString() ?: ""

                        // Fetch receiver's uniqueId
                        firebaseDatabase.getReference("Users").child(receiverId)
                            .addListenerForSingleValueEvent(object : ValueEventListener {
                                override fun onDataChange(receiverSnapshot: DataSnapshot) {
                                    receiverUniqueId = receiverSnapshot.child("uniqueId").value?.toString() ?: ""

                                    Log.d(TAG, "Initiating call: $callId to $receiverName ($receiverId)")

                                    // 1. Create call node in Firebase Realtime Database with unique IDs
                                    val callMap = mapOf(
                                        "callId" to callId,
                                        "callerId" to callerId,
                                        "callerUniqueId" to callerUniqueId,
                                        "receiverId" to receiverId,
                                        "receiverUniqueId" to receiverUniqueId,
                                        "callerName" to callerName,
                                        "receiverName" to receiverName,
                                        "status" to "ringing",
                                        "type" to "voice",
                                        "startedAt" to startedAt
                                    )
                                    callsRef.child(callId).setValue(callMap)

                                    // 2. Dual signaling: Wake up receiver via call invitation node
                                    firebaseDatabase.getReference("call_invitations")
                                        .child(receiverId)
                                        .child(callId)
                                        .setValue(callMap)

                                    // 3. Initialize WebRTC and create offer
                                    webRtcClient.initializePeerConnection()
                                    webRtcClient.createOffer()

                                    // 4. Listen to signaling status, remote SDP Answer, and remote ICE candidates
                                    listenToSignaling()
                                }

                                override fun onCancelled(error: DatabaseError) {}
                            })
                    }

                    override fun onCancelled(error: DatabaseError) {}
                })
        }
    }

    fun joinCall(cId: String, cIdCaller: String, cNameCaller: String, cNameReceiver: String) {
        isOutgoing = false
        callId = cId
        callerId = cIdCaller
        callerName = cNameCaller
        receiverId = firebaseAuth.currentUser?.uid ?: ""
        receiverName = cNameReceiver
        startedAt = System.currentTimeMillis()

        Log.d(TAG, "Joining call: $callId as receiver")

        _callState.value = "connecting"

        // Fetch unique IDs from active call node
        firebaseDatabase.getReference("calls").child(callId)
            .addListenerForSingleValueEvent(object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    callerUniqueId = snapshot.child("callerUniqueId").value?.toString() ?: ""
                    receiverUniqueId = snapshot.child("receiverUniqueId").value?.toString() ?: ""
                }

                override fun onCancelled(error: DatabaseError) {}
            })

        // Initialize WebRTC connection
        webRtcClient.initializePeerConnection()

        // Listen for the remote offer SDP from the caller
        listenToRemoteOffer()
    }

    private fun listenToSignaling() {
        val callRef = firebaseDatabase.getReference("calls").child(callId)
        signalingRefListener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                if (!snapshot.exists()) {
                    _callState.value = "ended"
                    return
                }
                val status = snapshot.child("status").value?.toString() ?: ""
                Log.d(TAG, "Signaling status change: $status")

                when (status) {
                    "answering" -> {
                        // Receiver answered, read answer SDP
                        if (!isAnswerProcessed) {
                            val sdp = snapshot.child("answer").child("sdp").value?.toString() ?: ""
                            if (sdp.isNotEmpty()) {
                                isAnswerProcessed = true
                                webRtcClient.setRemoteDescription(SessionDescription(SessionDescription.Type.ANSWER, sdp))
                            }
                        }
                    }
                    "rejected" -> {
                        Log.d(TAG, "Call rejected by receiver")
                        _callState.value = "ended"
                    }
                    "ended" -> {
                        Log.d(TAG, "Call ended by remote peer")
                        _callState.value = "ended"
                    }
                }
            }

            override fun onCancelled(error: DatabaseError) {}
        }
        callRef.addValueEventListener(signalingRefListener!!)

        // Listen for remote ICE candidates
        listenToRemoteIceCandidates("receiver")
    }

    private fun listenToRemoteOffer() {
        val callRef = firebaseDatabase.getReference("calls").child(callId)
        signalingRefListener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                if (!snapshot.exists()) {
                    _callState.value = "ended"
                    return
                }
                val status = snapshot.child("status").value?.toString() ?: ""
                Log.d(TAG, "Receiver side - Call Status: $status")

                if (status == "ringing" || status == "answering" || status == "connecting") {
                    val sdp = snapshot.child("offer").child("sdp").value?.toString() ?: ""
                    if (sdp.isNotEmpty()) {
                        // Set remote offer SDP and create answer SDP
                        webRtcClient.setRemoteDescription(SessionDescription(SessionDescription.Type.OFFER, sdp))
                        webRtcClient.createAnswer()
                        
                        // Stop listening to offer once processed
                        callRef.removeEventListener(this)
                        
                        // Keep listening to future state changes like 'ended'
                        listenToCallStateChanges()
                    }
                } else if (status == "ended") {
                    _callState.value = "ended"
                }
            }

            override fun onCancelled(error: DatabaseError) {}
        }
        callRef.addValueEventListener(signalingRefListener!!)

        // Listen for remote ICE candidates from the caller
        listenToRemoteIceCandidates("caller")
    }

    private fun listenToCallStateChanges() {
        val callRef = firebaseDatabase.getReference("calls").child(callId)
        signalingRefListener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                if (!snapshot.exists()) {
                    _callState.value = "ended"
                    return
                }
                val status = snapshot.child("status").value?.toString() ?: ""
                if (status == "ended") {
                    _callState.value = "ended"
                }
            }
            override fun onCancelled(error: DatabaseError) {}
        }
        callRef.addValueEventListener(signalingRefListener!!)
    }

    private fun listenToRemoteIceCandidates(remoteSender: String) {
        val candidatesRef = firebaseDatabase.getReference("calls").child(callId).child("candidates")
        candidatesChildListener = object : ChildEventListener {
            override fun onChildAdded(snapshot: DataSnapshot, previousChildName: String?) {
                val sender = snapshot.child("sender").value?.toString() ?: ""
                if (sender == remoteSender) {
                    val sdpMid = snapshot.child("sdpMid").value?.toString() ?: ""
                    val sdpMLineIndex = (snapshot.child("sdpMLineIndex").value as? Long)?.toInt() ?: 0
                    val sdp = snapshot.child("sdp").value?.toString() ?: ""

                    if (sdp.isNotEmpty()) {
                        val candidate = IceCandidate(sdpMid, sdpMLineIndex, sdp)
                        webRtcClient.addRemoteIceCandidate(candidate)
                    }
                }
            }

            override fun onChildChanged(snapshot: DataSnapshot, previousChildName: String?) {}
            override fun onChildRemoved(snapshot: DataSnapshot) {}
            override fun onChildMoved(snapshot: DataSnapshot, previousChildName: String?) {}
            override fun onCancelled(error: DatabaseError) {}
        }
        candidatesRef.addChildEventListener(candidatesChildListener!!)
    }

    // WebRtcClient callbacks
    override fun onIceCandidate(candidate: IceCandidate) {
        val sender = if (isOutgoing) "caller" else "receiver"
        val candidateMap = mapOf(
            "sender" to sender,
            "sdpMid" to candidate.sdpMid,
            "sdpMLineIndex" to candidate.sdpMLineIndex,
            "sdp" to candidate.sdp
        )
        firebaseDatabase.getReference("calls")
            .child(callId)
            .child("candidates")
            .push()
            .setValue(candidateMap)
    }

    override fun onLocalDescription(sdp: SessionDescription) {
        val typeStr = if (sdp.type == SessionDescription.Type.OFFER) "offer" else "answer"
        val sdpMap = mapOf(
            "type" to typeStr,
            "sdp" to sdp.description
        )
        firebaseDatabase.getReference("calls")
            .child(callId)
            .child(typeStr)
            .setValue(sdpMap)
    }

    override fun onIceConnectionStateChange(state: PeerConnection.IceConnectionState) {
        Log.d(TAG, "WebRTC IceConnectionState: $state")
        viewModelScope.launch {
            when (state) {
                PeerConnection.IceConnectionState.CONNECTED,
                PeerConnection.IceConnectionState.COMPLETED -> {
                    _callState.value = "connected"
                    firebaseDatabase.getReference("calls").child(callId).child("status").setValue("connected")
                    startTimer()
                }
                PeerConnection.IceConnectionState.DISCONNECTED,
                PeerConnection.IceConnectionState.FAILED -> {
                    _callState.value = "reconnecting"
                }
                PeerConnection.IceConnectionState.CLOSED -> {
                    endCall()
                }
                else -> {}
            }
        }
    }

    override fun onAudioTrackAdded() {
        Log.d(TAG, "Remote audio track added & activated")
    }

    private fun startTimer() {
        if (timerJob != null) return
        timerJob = viewModelScope.launch {
            while (true) {
                delay(1000)
                _duration.value += 1
            }
        }
    }

    private fun stopTimer() {
        timerJob?.cancel()
        timerJob = null
    }

    fun endCall() {
        if (_callState.value == "ended") return
        _callState.value = "ended"
        stopTimer()

        Log.d(TAG, "Ending calling session: $callId")

        // Update database signaling and delete the active node after a short delay
        if (callId.isNotEmpty()) {
            val callRef = firebaseDatabase.getReference("calls").child(callId)
            callRef.child("status").setValue("ended")
            
            // Delete the call signaling node after 3 seconds to keep DB clean
            viewModelScope.launch {
                delay(3000)
                callRef.removeValue()
            }

            // Clean invitation node
            firebaseDatabase.getReference("call_invitations")
                .child(if (isOutgoing) receiverId else callerId)
                .child(callId)
                .removeValue()
        }

        // Insert Call History
        saveCallHistory()

        // Clear WebRTC
        webRtcClient.clearPeerConnection()
    }

    private fun saveCallHistory() {
        val endedAt = System.currentTimeMillis()
        val durationSec = _duration.value

        val currentUserId = firebaseAuth.currentUser?.uid ?: ""
        
        if (currentUserId.isNotEmpty() && callId.isNotEmpty()) {
            val callerLog = CallHistoryModel(
                callId = callId,
                callerId = callerId,
                receiverId = receiverId,
                callerName = callerName,
                receiverName = receiverName,
                type = "outgoing",
                status = if (durationSec > 0) "completed" else "cancelled",
                duration = durationSec,
                startedAt = startedAt,
                endedAt = endedAt,
                callerUniqueId = callerUniqueId,
                receiverUniqueId = receiverUniqueId
            )

            val receiverLog = CallHistoryModel(
                callId = callId,
                callerId = callerId,
                receiverId = receiverId,
                callerName = callerName,
                receiverName = receiverName,
                type = "incoming",
                status = if (durationSec > 0) "completed" else "missed",
                duration = durationSec,
                startedAt = startedAt,
                endedAt = endedAt,
                callerUniqueId = callerUniqueId,
                receiverUniqueId = receiverUniqueId
            )

            callRepository.insertCallHistory(callerLog, receiverLog)
        }
    }

    fun toggleMute() {
        _isMuted.value = !_isMuted.value
        webRtcClient.toggleMic(_isMuted.value)
    }

    fun toggleSpeaker(route: AudioRoutingManager.AudioRoute) {
        _isSpeakerOn.value = route == AudioRoutingManager.AudioRoute.SPEAKER
    }

    override fun onCleared() {
        super.onCleared()
        cleanupSignaling()
    }

    private fun cleanupSignaling() {
        signalingRefListener?.let {
            if (callId.isNotEmpty()) {
                firebaseDatabase.getReference("calls").child(callId).removeEventListener(it)
            }
        }
        candidatesChildListener?.let {
            if (callId.isNotEmpty()) {
                firebaseDatabase.getReference("calls").child(callId).child("candidates").removeEventListener(it)
            }
        }
        signalingRefListener = null
        candidatesChildListener = null
    }
}
