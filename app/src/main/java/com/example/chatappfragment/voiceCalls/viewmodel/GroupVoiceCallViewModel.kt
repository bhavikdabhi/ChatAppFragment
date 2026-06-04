package com.example.chatappfragment.voiceCalls.viewmodel

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.chatappfragment.voiceCalls.webrtc.GroupWebRtcClient
import com.example.chatappfragment.voiceCalls.audio.AudioRoutingManager
import com.example.chatappfragment.voiceCalls._bean.CallHistoryModel
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.*
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import org.webrtc.IceCandidate
import org.webrtc.PeerConnection
import org.webrtc.SessionDescription
import javax.inject.Inject

@HiltViewModel
class GroupVoiceCallViewModel @Inject constructor(
    application: Application,
    private val firebaseDatabase: FirebaseDatabase,
    private val firebaseAuth: FirebaseAuth
) : AndroidViewModel(application), GroupWebRtcClient.Listener {

    private val TAG = "GroupVoiceCallViewModel"

    private val _callState = MutableStateFlow("connecting") // connecting, connected, ended
    val callState: StateFlow<String> get() = _callState

    private val _duration = MutableStateFlow(0L)
    val duration: StateFlow<Long> get() = _duration

    private val _isMuted = MutableStateFlow(false)
    val isMuted: StateFlow<Boolean> get() = _isMuted

    private val _isSpeakerOn = MutableStateFlow(false)
    val isSpeakerOn: StateFlow<Boolean> get() = _isSpeakerOn

    var groupId: String = ""
    var groupName: String = ""
    var myUniqueId: String = ""
    var groupCallId: String = ""
    private var myRawId: String = ""

    private var inviterRawId: String = ""
    private var inviterName: String = ""
    private var myName: String = "User"
    private var hasSentRecall = false
    private var callTimeoutJob: Job? = null

    private var groupWebRtcClient: GroupWebRtcClient? = null
    private var participantsListener: ValueEventListener? = null
    private var signalingListener: ChildEventListener? = null
    private var callStatusListener: ValueEventListener? = null
    
    private val activeConnections = HashSet<String>() // targetUniqueId
    private val processedOffers = HashSet<String>() // negotiationId
    private val processedAnswers = HashSet<String>() // negotiationId
    private val participantSessions = HashMap<String, Long>() // targetUniqueId -> lastKnownJoinTime

    private var timerJob: Job? = null
    private var startedAt: Long = 0L

    fun joinGroupCall(
        gId: String,
        gName: String,
        gCallId: String? = null,
        inviterRawId: String = "",
        inviterName: String = ""
    ) {
        groupId = gId
        groupName = gName
        myRawId = firebaseAuth.currentUser?.uid ?: ""
        startedAt = System.currentTimeMillis()

        Log.d(TAG, "Joining group call: $groupId")

        this.inviterRawId = inviterRawId
        this.inviterName = inviterName

        firebaseDatabase.getReference("Users").child(myRawId)
            .addListenerForSingleValueEvent(object : ValueEventListener {
                override fun onDataChange(userSnapshot: DataSnapshot) {
                    myUniqueId = userSnapshot.child("uniqueId").value?.toString() ?: ""
                    val fetchedName = userSnapshot.child("name").value?.toString() ?: "User"
                    myName = fetchedName
                    if (myUniqueId.isEmpty()) {
                        Log.e(TAG, "Could not fetch uniqueId for presence. Aborting call.")
                        _callState.value = "ended"
                        return
                    }

                    // Fetch or generate the active groupCallId
                    val groupCallRef = firebaseDatabase.getReference("group_calls").child(groupId)
                    groupCallRef.addListenerForSingleValueEvent(object : ValueEventListener {
                        override fun onDataChange(groupCallSnapshot: DataSnapshot) {
                            val dbCallId = groupCallSnapshot.child("callId").value?.toString() ?: ""
                            val hasParticipants = groupCallSnapshot.child("participants").exists() &&
                                    (groupCallSnapshot.child("participants").childrenCount > 0L)

                            var activeCallId = gCallId ?: dbCallId
                            val isInitiator = gCallId == null && (dbCallId.isEmpty() || !hasParticipants)

                            if (isInitiator) {
                                activeCallId = firebaseDatabase.getReference("calls").push().key ?: System.currentTimeMillis().toString()
                                groupCallRef.child("callId").setValue(activeCallId)
                                // Wipe old signaling node if starting fresh
                                groupCallRef.child("signaling").removeValue()
                            }
                            groupCallId = activeCallId

                            // 1. Initialize Group WebRTC Client
                            groupWebRtcClient = GroupWebRtcClient(getApplication(), this@GroupVoiceCallViewModel)

                            // 2. Add self to participants list
                            val participantRef = groupCallRef.child("participants").child(myUniqueId)
                            participantRef.setValue(startedAt)
                            participantRef.onDisconnect().removeValue()

                            // Update call status to active
                            groupCallRef.child("status").setValue("active")
                            groupCallRef.child("status").onDisconnect().setValue("ended")

                            // Listen for call status changes to end call if remote ends it
                            val callStatusRef = groupCallRef.child("status")
                            callStatusListener = object : ValueEventListener {
                                override fun onDataChange(statusSnapshot: DataSnapshot) {
                                    val status = statusSnapshot.value?.toString() ?: ""
                                    if (status == "ended") {
                                        Log.d(TAG, "Group call status is ended. Hanging up...")
                                        endCall(forceEnd = false)
                                    }
                                }
                                override fun onCancelled(error: DatabaseError) {}
                            }
                            callStatusRef.addValueEventListener(callStatusListener!!)

                            // 3. Listen for other participants
                            listenToParticipants()

                            // 4. Listen for signaling exchanges (offers, answers, candidates)
                            listenToSignaling()
                            
                            _callState.value = "connecting"

                            // If initiator, send invitations to all members
                            if (isInitiator) {
                                sendGroupCallInvitations(groupCallId, myName)
                            } else {
                                // If joining an existing call, update our history to "completed"
                                updateMyHistoryOnJoin(groupCallId)
                            }
                        }

                        override fun onCancelled(error: DatabaseError) {
                            _callState.value = "ended"
                        }
                    })
                }

                override fun onCancelled(error: DatabaseError) {
                    _callState.value = "ended"
                }
            })
    }

    private fun listenToParticipants() {
        val participantsRef = firebaseDatabase.getReference("group_calls").child(groupId).child("participants")
        participantsListener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                val totalParticipants = if (snapshot.exists()) snapshot.childrenCount else 0L

                if (totalParticipants <= 1L) {
                    startCallTimeoutTimer()
                    if (inviterRawId.isNotEmpty() && !hasSentRecall) {
                        sendRecallInvitation()
                    }
                    _callState.value = "ringing"
                    stopTimer()
                } else {
                    cancelCallTimeoutTimer()
                    _callState.value = "connected"
                    startTimer()
                }

                if (!snapshot.exists()) return

                val activeInSnapshot = HashSet<String>()

                for (pSnapshot in snapshot.children) {
                    val otherUniqueId = pSnapshot.key ?: continue
                    if (otherUniqueId == myUniqueId) continue
                    activeInSnapshot.add(otherUniqueId)

                    val otherJoinTime = pSnapshot.value as? Long ?: 0L
                    val lastKnownJoinTime = participantSessions[otherUniqueId] ?: 0L

                    if (lastKnownJoinTime > 0L && otherJoinTime > lastKnownJoinTime) {
                        Log.d(TAG, "Participant $otherUniqueId rejoined. Old join time: $lastKnownJoinTime, New join time: $otherJoinTime. Resetting connection.")
                        groupWebRtcClient?.removeParticipant(otherUniqueId)
                        activeConnections.remove(otherUniqueId)
                        val negotiationId = if (myUniqueId < otherUniqueId) "${myUniqueId}_${otherUniqueId}" else "${otherUniqueId}_${myUniqueId}"
                        processedOffers.remove(negotiationId)
                        processedAnswers.remove(negotiationId)
                    }

                    participantSessions[otherUniqueId] = otherJoinTime

                    if (!activeConnections.contains(otherUniqueId)) {
                        activeConnections.add(otherUniqueId)
                        if (myUniqueId < otherUniqueId) {
                            Log.d(TAG, "Initiating P2P WebRTC Offer to $otherUniqueId")
                            groupWebRtcClient?.createOffer(otherUniqueId)
                        }
                    }
                }

                val iterator = participantSessions.iterator()
                while (iterator.hasNext()) {
                    val entry = iterator.next()
                    val otherUniqueId = entry.key
                    if (!activeInSnapshot.contains(otherUniqueId)) {
                        Log.d(TAG, "Participant $otherUniqueId left the call. Cleaning up.")
                        groupWebRtcClient?.removeParticipant(otherUniqueId)
                        activeConnections.remove(otherUniqueId)
                        val negotiationId = if (myUniqueId < otherUniqueId) "${myUniqueId}_${otherUniqueId}" else "${otherUniqueId}_${myUniqueId}"
                        processedOffers.remove(negotiationId)
                        processedAnswers.remove(negotiationId)
                        iterator.remove()
                    }
                }
            }

            override fun onCancelled(error: DatabaseError) {}
        }
        participantsRef.addValueEventListener(participantsListener!!)
    }

    private fun listenToSignaling() {
        val signalingRef = firebaseDatabase.getReference("group_calls").child(groupId).child("signaling")
        signalingListener = object : ChildEventListener {
            override fun onChildAdded(snapshot: DataSnapshot, previousChildName: String?) {
                handleSignalingNode(snapshot)
            }

            override fun onChildChanged(snapshot: DataSnapshot, previousChildName: String?) {
                handleSignalingNode(snapshot)
            }

            override fun onChildRemoved(snapshot: DataSnapshot) {
                val negotiationId = snapshot.key ?: return
                val parts = negotiationId.split("_")
                if (parts.size == 2) {
                    val otherId = if (parts[0] == myUniqueId) parts[1] else parts[0]
                    groupWebRtcClient?.removeParticipant(otherId)
                    activeConnections.remove(otherId)
                }
            }
            override fun onChildMoved(snapshot: DataSnapshot, previousChildName: String?) {}
            override fun onCancelled(error: DatabaseError) {}
        }
        signalingRef.addChildEventListener(signalingListener!!)
    }

    private fun handleSignalingNode(snapshot: DataSnapshot) {
        val negotiationId = snapshot.key ?: return
        val parts = negotiationId.split("_")
        if (parts.size != 2 || !parts.contains(myUniqueId)) return

        val otherUniqueId = if (parts[0] == myUniqueId) parts[1] else parts[0]

        // 1. Process Offer
        if (snapshot.hasChild("offer") && !processedOffers.contains(negotiationId)) {
            val offeredBy = snapshot.child("offer").child("offeredBy").value?.toString() ?: ""
            if (offeredBy.isNotEmpty() && offeredBy != myUniqueId) {
                processedOffers.add(negotiationId)
                val sdp = snapshot.child("offer").child("sdp").value?.toString() ?: ""
                if (sdp.isNotEmpty()) {
                    Log.d(TAG, "Received SDP Offer from $otherUniqueId")
                    groupWebRtcClient?.setRemoteDescription(otherUniqueId, SessionDescription(SessionDescription.Type.OFFER, sdp))
                }
            }
        }

        // 2. Process Answer
        if (snapshot.hasChild("answer") && !processedAnswers.contains(negotiationId)) {
            val answeredBy = snapshot.child("answer").child("answeredBy").value?.toString() ?: ""
            if (answeredBy.isNotEmpty() && answeredBy != myUniqueId) {
                processedAnswers.add(negotiationId)
                val sdp = snapshot.child("answer").child("sdp").value?.toString() ?: ""
                if (sdp.isNotEmpty()) {
                    Log.d(TAG, "Received SDP Answer from $otherUniqueId")
                    groupWebRtcClient?.setRemoteDescription(otherUniqueId, SessionDescription(SessionDescription.Type.ANSWER, sdp))
                }
            }
        }

        // 3. Process ICE Candidates
        if (snapshot.hasChild("candidates")) {
            for (candidateSnapshot in snapshot.child("candidates").children) {
                val sender = candidateSnapshot.child("sender").value?.toString() ?: ""
                if (sender.isNotEmpty() && sender != myUniqueId) {
                    val candidateKey = candidateSnapshot.key ?: continue
                    val sdpMid = candidateSnapshot.child("sdpMid").value?.toString() ?: ""
                    val sdpMLineIndex = (candidateSnapshot.child("sdpMLineIndex").value as? Long)?.toInt() ?: 0
                    val sdp = candidateSnapshot.child("sdp").value?.toString() ?: ""

                    if (sdp.isNotEmpty()) {
                        val candidate = IceCandidate(sdpMid, sdpMLineIndex, sdp)
                        groupWebRtcClient?.addRemoteIceCandidate(otherUniqueId, candidate)
                    }
                }
            }
        }
    }

    fun endCall(forceEnd: Boolean = true) {
        if (_callState.value == "ended") return
        _callState.value = "ended"
        stopTimer()
        cancelCallTimeoutTimer()

        val durationSec = _duration.value
        val endedAt = System.currentTimeMillis()

        if (groupId.isNotEmpty() && myUniqueId.isNotEmpty() && groupCallId.isNotEmpty()) {
            // Update our call history record with duration and endedAt
            val myCallHistoryRef = firebaseDatabase.getReference("calls").child("${groupCallId}_$myUniqueId")
            myCallHistoryRef.child("duration").setValue(durationSec)
            myCallHistoryRef.child("endedAt").setValue(endedAt)

            // Remove self from participants
            val participantsRef = firebaseDatabase.getReference("group_calls")
                .child(groupId).child("participants")
            participantsRef.child(myUniqueId).removeValue().addOnCompleteListener {
                // Check if we were the last participant to clean up
                if (forceEnd) {
                    participantsRef.addListenerForSingleValueEvent(object : ValueEventListener {
                        override fun onDataChange(snapshot: DataSnapshot) {
                            if (!snapshot.exists() || snapshot.childrenCount == 0L) {
                                val groupCallRef = firebaseDatabase.getReference("group_calls").child(groupId)
                                groupCallRef.child("status").setValue("ended")
                                groupCallRef.child("callId").removeValue()
                                groupCallRef.child("signaling").removeValue()

                                // Delete any lingering invitations for all members
                                cleanAllGroupCallInvitations()
                            }
                        }
                        override fun onCancelled(error: DatabaseError) {}
                    })
                }
            }

            // Remove our listener references
            participantsListener?.let {
                participantsRef.removeEventListener(it)
            }
            signalingListener?.let {
                firebaseDatabase.getReference("group_calls").child(groupId).child("signaling").removeEventListener(it)
            }
            callStatusListener?.let {
                firebaseDatabase.getReference("group_calls").child(groupId).child("status").removeEventListener(it)
            }
            callStatusListener = null

            // Delete signaling paths involving us
            val myOffersRef = firebaseDatabase.getReference("group_calls").child(groupId).child("signaling")
            myOffersRef.addListenerForSingleValueEvent(object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    for (child in snapshot.children) {
                        val key = child.key ?: continue
                        if (key.contains(myUniqueId)) {
                            child.ref.removeValue()
                        }
                    }
                }
                override fun onCancelled(error: DatabaseError) {}
            })
        }

        activeConnections.clear()
        processedOffers.clear()
        processedAnswers.clear()
        participantSessions.clear()
        groupWebRtcClient?.clear()
        groupWebRtcClient = null
    }

    private fun startCallTimeoutTimer() {
        if (callTimeoutJob != null) return
        Log.d(TAG, "Starting alone timeout timer (30s)")
        callTimeoutJob = viewModelScope.launch {
            delay(30000)
            Log.d(TAG, "Alone timeout reached. Hanging up...")
            endCall(forceEnd = false)
        }
    }

    private fun cancelCallTimeoutTimer() {
        if (callTimeoutJob != null) {
            Log.d(TAG, "Canceling alone timeout timer")
            callTimeoutJob?.cancel()
            callTimeoutJob = null
        }
    }

    private fun sendRecallInvitation() {
        if (inviterRawId.isEmpty() || hasSentRecall) return
        hasSentRecall = true
        Log.d(TAG, "Sending recall invitation to: $inviterRawId")

        val invitationsRef = firebaseDatabase.getReference("call_invitations")
        val invitationMap = mapOf(
            "callId" to groupId,
            "callerId" to myRawId,
            "callerUniqueId" to myUniqueId,
            "callerName" to myName,
            "receiverName" to groupName,
            "status" to "ringing",
            "isGroupCall" to true,
            "groupId" to groupId,
            "groupCallId" to groupCallId,
            "startedAt" to System.currentTimeMillis()
        )
        invitationsRef.child(inviterRawId).child(groupId).setValue(invitationMap)
    }

    private fun updateMyHistoryOnJoin(callId: String) {
        val callDetailRef = firebaseDatabase.getReference("calls").child("${callId}_$myUniqueId")
        callDetailRef.child("status").setValue("completed")
        // Ensure user_calls index is present
        firebaseDatabase.getReference("user_calls").child(myUniqueId).child("${callId}_$myUniqueId").setValue(startedAt)
    }

    private fun sendGroupCallInvitations(callId: String, myName: String) {
        val callsRef = firebaseDatabase.getReference("calls")
        val userCallsRef = firebaseDatabase.getReference("user_calls")
        val invitationsRef = firebaseDatabase.getReference("call_invitations")

        // 1. Log initiator's own history details
        val initiatorLog = CallHistoryModel(
            callId = "${callId}_$myUniqueId",
            callerId = myRawId,
            callerUniqueId = myUniqueId,
            receiverId = groupId,
            receiverUniqueId = groupId,
            callerName = myName,
            receiverName = groupName,
            callType = "group_voice",
            status = "completed",
            startedAt = startedAt,
            type = "outgoing"
        )
        callsRef.child("${callId}_$myUniqueId").setValue(initiatorLog)
        userCallsRef.child(myUniqueId).child("${callId}_$myUniqueId").setValue(startedAt)

        // 2. Fetch all members from group_members/$groupId to invite them
        firebaseDatabase.getReference("group_members").child(groupId)
            .addListenerForSingleValueEvent(object : ValueEventListener {
                override fun onDataChange(membersSnapshot: DataSnapshot) {
                    for (memberSnapshot in membersSnapshot.children) {
                        val memberUniqueId = memberSnapshot.key ?: continue
                        if (memberUniqueId == myUniqueId) continue

                        // A. Log a default "missed" history details entry for this member
                        val receiverLog = CallHistoryModel(
                            callId = "${callId}_$memberUniqueId",
                            callerId = myRawId,
                            callerUniqueId = myUniqueId,
                            receiverId = groupId,
                            receiverUniqueId = groupId,
                            callerName = myName,
                            receiverName = groupName,
                            callType = "group_voice",
                            status = "missed",
                            startedAt = startedAt,
                            type = "incoming"
                        )
                        callsRef.child("${callId}_$memberUniqueId").setValue(receiverLog)
                        userCallsRef.child(memberUniqueId).child("${callId}_$memberUniqueId").setValue(startedAt)

                        // B. Resolve their raw Auth UID to write the call invitation
                        firebaseDatabase.getReference("unique_ids").child(memberUniqueId).child("uid")
                            .addListenerForSingleValueEvent(object : ValueEventListener {
                                override fun onDataChange(uidSnapshot: DataSnapshot) {
                                    val memberRawUid = uidSnapshot.value?.toString() ?: return
                                    
                                    // Write call invitation under call_invitations/$memberRawUid/$groupId
                                    val invitationMap = mapOf(
                                        "callId" to groupId,
                                        "callerId" to myRawId,
                                        "callerUniqueId" to myUniqueId,
                                        "callerName" to myName,
                                        "receiverName" to groupName,
                                        "status" to "ringing",
                                        "isGroupCall" to true,
                                        "groupId" to groupId,
                                        "groupCallId" to callId,
                                        "startedAt" to startedAt
                                    )
                                    invitationsRef.child(memberRawUid).child(groupId).setValue(invitationMap)
                                }
                                override fun onCancelled(error: DatabaseError) {}
                            })
                    }
                }
                override fun onCancelled(error: DatabaseError) {}
            })
    }

    private fun cleanAllGroupCallInvitations() {
        firebaseDatabase.getReference("group_members").child(groupId)
            .addListenerForSingleValueEvent(object : ValueEventListener {
                override fun onDataChange(membersSnapshot: DataSnapshot) {
                    for (memberSnapshot in membersSnapshot.children) {
                        val memberUniqueId = memberSnapshot.key ?: continue
                        if (memberUniqueId == myUniqueId) continue
                        
                        firebaseDatabase.getReference("unique_ids").child(memberUniqueId).child("uid")
                            .addListenerForSingleValueEvent(object : ValueEventListener {
                                override fun onDataChange(uidSnapshot: DataSnapshot) {
                                    val memberRawUid = uidSnapshot.value?.toString() ?: return
                                    firebaseDatabase.getReference("call_invitations")
                                        .child(memberRawUid)
                                        .child(groupId)
                                        .removeValue()
                                }
                                override fun onCancelled(error: DatabaseError) {}
                            })
                    }
                }
                override fun onCancelled(error: DatabaseError) {}
            })
    }

    fun toggleMute() {
        _isMuted.value = !_isMuted.value
        groupWebRtcClient?.toggleMic(_isMuted.value)
    }

    fun toggleSpeaker(route: AudioRoutingManager.AudioRoute) {
        _isSpeakerOn.value = (route == AudioRoutingManager.AudioRoute.SPEAKER)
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

    // GroupWebRtcClient Listener callbacks
    override fun onIceCandidate(targetUniqueId: String, candidate: IceCandidate) {
        val negotiationId = if (myUniqueId < targetUniqueId) "${myUniqueId}_${targetUniqueId}" else "${targetUniqueId}_${myUniqueId}"
        val candidateMap = mapOf(
            "sender" to myUniqueId,
            "sdpMid" to candidate.sdpMid,
            "sdpMLineIndex" to candidate.sdpMLineIndex,
            "sdp" to candidate.sdp
        )
        firebaseDatabase.getReference("group_calls")
            .child(groupId)
            .child("signaling")
            .child(negotiationId)
            .child("candidates")
            .push()
            .setValue(candidateMap)
    }

    override fun onLocalDescription(targetUniqueId: String, sdp: SessionDescription) {
        val negotiationId = if (myUniqueId < targetUniqueId) "${myUniqueId}_${targetUniqueId}" else "${targetUniqueId}_${myUniqueId}"
        val typeStr = if (sdp.type == SessionDescription.Type.OFFER) "offer" else "answer"
        val sdpMap = mapOf(
            "sdp" to sdp.description,
            (if (sdp.type == SessionDescription.Type.OFFER) "offeredBy" else "answeredBy") to myUniqueId
        )
        firebaseDatabase.getReference("group_calls")
            .child(groupId)
            .child("signaling")
            .child(negotiationId)
            .child(typeStr)
            .setValue(sdpMap)
    }

    override fun onAudioTrackAdded(targetUniqueId: String) {
        Log.d(TAG, "Audio track added from peer: $targetUniqueId")
    }

    override fun onIceConnectionStateChange(targetUniqueId: String, state: PeerConnection.IceConnectionState) {
        Log.d(TAG, "ICE state for peer $targetUniqueId changed to: $state")
        if (state == PeerConnection.IceConnectionState.CLOSED || state == PeerConnection.IceConnectionState.FAILED) {
            activeConnections.remove(targetUniqueId)
        }
    }

    override fun onCleared() {
        endCall()
        super.onCleared()
    }
}
