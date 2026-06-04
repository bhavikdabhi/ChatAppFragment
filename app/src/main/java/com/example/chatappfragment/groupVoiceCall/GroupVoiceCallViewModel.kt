package com.example.chatappfragment.groupVoiceCall

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.chatappfragment.groupVoiceCall._bean.GroupCallParticipant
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
    private val firebaseAuth: FirebaseAuth,
    private val audioRoutingManager: AudioRoutingManager
) : AndroidViewModel(application), GroupWebRtcClient.Listener {

    private val TAG = "GroupVoiceCallViewModel"

    private val _callState = MutableStateFlow("connecting") // connecting, ringing, connected, ended
    val callState: StateFlow<String> get() = _callState

    private val _duration = MutableStateFlow(0L)
    val duration: StateFlow<Long> get() = _duration

    private val _isMuted = MutableStateFlow(false)
    val isMuted: StateFlow<Boolean> get() = _isMuted

    private val _isSpeakerOn = MutableStateFlow(false)
    val isSpeakerOn: StateFlow<Boolean> get() = _isSpeakerOn

    private val _participants = MutableStateFlow<List<GroupCallParticipant>>(emptyList())
    val participants: StateFlow<List<GroupCallParticipant>> get() = _participants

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
    private val processedOffers = HashMap<String, String>() // negotiationId -> sdp
    private val processedAnswers = HashMap<String, String>() // negotiationId -> sdp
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

        Log.d(TAG, "Joining group call for group: $groupId")

        this.inviterRawId = inviterRawId
        this.inviterName = inviterName

        // Fetch my uniqueId first
        firebaseDatabase.getReference("Users").child(myRawId)
            .addListenerForSingleValueEvent(object : ValueEventListener {
                override fun onDataChange(userSnapshot: DataSnapshot) {
                    myUniqueId = userSnapshot.child("uniqueId").value?.toString() ?: ""
                    myName = userSnapshot.child("name").value?.toString() ?: "User"
                    
                    if (myUniqueId.isEmpty()) {
                        Log.e(TAG, "Could not fetch uniqueId for user. Aborting call.")
                        _callState.value = "ended"
                        return
                    }

                    // Fetch or generate group call session
                    val groupCallRef = firebaseDatabase.getReference("group_calls").child(groupId)
                    groupCallRef.addListenerForSingleValueEvent(object : ValueEventListener {
                        override fun onDataChange(groupCallSnapshot: DataSnapshot) {
                            val dbCallId = groupCallSnapshot.child("callId").value?.toString() ?: ""
                            val hasConnectedParticipants = groupCallSnapshot.child("participants").children.any {
                                val pId = it.key ?: ""
                                val pStatus = it.child("status").value?.toString() ?: ""
                                pId != myUniqueId && pStatus == "connected"
                            }

                            val isInitiator = gCallId == null && (dbCallId.isEmpty() || !hasConnectedParticipants)
                            groupCallId = gCallId ?: if (dbCallId.isNotEmpty()) dbCallId else {
                                firebaseDatabase.getReference("calls").push().key ?: System.currentTimeMillis().toString()
                            }

                            if (isInitiator) {
                                // Clear old signaling nodes
                                groupCallRef.child("signaling").removeValue()
                                groupCallRef.child("participants").removeValue()
                                groupCallRef.child("callId").setValue(groupCallId)
                            }

                            // Initialize Group WebRTC Client
                            groupWebRtcClient = GroupWebRtcClient(getApplication(), this@GroupVoiceCallViewModel)
                            audioRoutingManager.startAudioSession()

                            // Set speaker route by default or earpiece
                            _isSpeakerOn.value = (audioRoutingManager.getActiveRoute() == AudioRoutingManager.AudioRoute.SPEAKER)

                            // Add self to participants list in Database
                            val myParticipantRef = groupCallRef.child("participants").child(myUniqueId)
                            val selfInfo = mapOf(
                                "uniqueId" to myUniqueId,
                                "name" to myName,
                                "status" to "connected",
                                "isMuted" to _isMuted.value,
                                "joinTime" to startedAt
                            )
                            myParticipantRef.setValue(selfInfo)
                            myParticipantRef.onDisconnect().removeValue()

                            // Set call status to active
                            groupCallRef.child("status").setValue("active")
                            groupCallRef.child("status").onDisconnect().setValue("ended")

                            // Listen for call status changes to end call if session is closed
                            callStatusListener = object : ValueEventListener {
                                override fun onDataChange(statusSnapshot: DataSnapshot) {
                                    val status = statusSnapshot.value?.toString() ?: ""
                                    if (status == "ended") {
                                        Log.d(TAG, "Group call session is ended in DB. Hanging up...")
                                        endCall(forceEnd = false)
                                    }
                                }
                                override fun onCancelled(error: DatabaseError) {}
                            }
                            groupCallRef.child("status").addValueEventListener(callStatusListener!!)

                            // Listen for participants changes
                            listenToParticipants()

                            // Listen for WebRTC signaling messages
                            listenToSignaling()

                            _callState.value = "connecting"

                            if (isInitiator) {
                                sendGroupCallInvitations(groupCallId, myName)
                            } else {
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
                if (!snapshot.exists()) {
                    // Nobody in call, timeout or end
                    _participants.value = emptyList()
                    return
                }

                val list = mutableListOf<GroupCallParticipant>()
                var activeCount = 0

                for (pSnapshot in snapshot.children) {
                    val pId = pSnapshot.key ?: continue
                    val name = pSnapshot.child("name").value?.toString() ?: "User"
                    val status = pSnapshot.child("status").value?.toString() ?: "ringing"
                    val isMutedVal = pSnapshot.child("isMuted").value as? Boolean ?: false
                    val joinTimeVal = pSnapshot.child("joinTime").value as? Long ?: 0L

                    // Keep track of our local speaking overlay
                    val existing = _participants.value.find { it.uniqueId == pId }
                    val isSpeakingVal = existing?.isSpeaking ?: false

                    val participant = GroupCallParticipant(
                        uniqueId = pId,
                        name = name,
                        status = status,
                        isMuted = isMutedVal,
                        isSpeaking = isSpeakingVal,
                        joinTime = joinTimeVal
                    )
                    list.add(participant)

                    if (status == "connected") {
                        activeCount++
                    }
                }

                _participants.value = list

                // Handle overall call connection state flow
                if (activeCount <= 1) {
                    // Only me in the call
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

                // Process WebRTC PeerConnections for other connected participants
                for (p in list) {
                    val otherUniqueId = p.uniqueId
                    if (otherUniqueId == myUniqueId) continue
                    if (p.status != "connected") {
                        // Disconnect if they left or declined
                        if (activeConnections.contains(otherUniqueId)) {
                            Log.d(TAG, "Participant $otherUniqueId is not connected in DB. Removing WebRTC link.")
                            groupWebRtcClient?.removeParticipant(otherUniqueId)
                            activeConnections.remove(otherUniqueId)
                            val negotiationId = getNegotiationId(otherUniqueId)
                            processedOffers.remove(negotiationId)
                            processedAnswers.remove(negotiationId)
                        }
                        continue
                    }

                    // Check for rejoins or new connections
                    val lastKnownJoinTime = participantSessions[otherUniqueId] ?: 0L
                    if (lastKnownJoinTime > 0L && p.joinTime > lastKnownJoinTime) {
                        Log.d(TAG, "Participant $otherUniqueId rejoined. Resetting WebRTC link.")
                        groupWebRtcClient?.removeParticipant(otherUniqueId)
                        activeConnections.remove(otherUniqueId)
                        val negotiationId = getNegotiationId(otherUniqueId)
                        processedOffers.remove(negotiationId)
                        processedAnswers.remove(negotiationId)
                    }

                    participantSessions[otherUniqueId] = p.joinTime

                    if (!activeConnections.contains(otherUniqueId)) {
                        activeConnections.add(otherUniqueId)
                        if (myUniqueId < otherUniqueId) {
                            Log.d(TAG, "Initiator ($myUniqueId < $otherUniqueId): Clearing signaling and creating WebRTC Offer to $otherUniqueId")
                            val negotiationId = getNegotiationId(otherUniqueId)
                            
                            // 100% clean signaling node in Firebase before offering to prevent stale ICE candidates/glare!
                            firebaseDatabase.getReference("group_calls")
                                .child(groupId)
                                .child("signaling")
                                .child(negotiationId)
                                .removeValue()
                                .addOnCompleteListener {
                                    groupWebRtcClient?.createOffer(otherUniqueId)
                                }
                        }
                    }
                }

                // Cleanup connections for users no longer in the DB snapshot
                val iterator = participantSessions.iterator()
                while (iterator.hasNext()) {
                    val entry = iterator.next()
                    val otherUniqueId = entry.key
                    if (list.none { it.uniqueId == otherUniqueId }) {
                        Log.d(TAG, "Participant $otherUniqueId removed from DB. Cleaning up WebRTC connection.")
                        groupWebRtcClient?.removeParticipant(otherUniqueId)
                        activeConnections.remove(otherUniqueId)
                        val negotiationId = getNegotiationId(otherUniqueId)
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
                val parts = negotiationId.split("-")
                if (parts.size == 2 && parts.contains(myUniqueId)) {
                    val otherId = if (parts[0] == myUniqueId) parts[1] else parts[0]
                    Log.d(TAG, "Signaling node removed for $otherId. Closing PeerConnection.")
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
        val parts = negotiationId.split("-")
        if (parts.size != 2 || !parts.contains(myUniqueId)) return

        val otherUniqueId = if (parts[0] == myUniqueId) parts[1] else parts[0]

        // 1. Process SDP Offer
        if (snapshot.hasChild("offer")) {
            val offeredBy = snapshot.child("offer").child("offeredBy").value?.toString() ?: ""
            if (offeredBy.isNotEmpty() && offeredBy != myUniqueId) {
                val sdp = snapshot.child("offer").child("sdp").value?.toString() ?: ""
                val lastSdp = processedOffers[negotiationId]
                if (sdp.isNotEmpty() && sdp != lastSdp) {
                    processedOffers[negotiationId] = sdp
                    Log.d(TAG, "SDP Offer received from $otherUniqueId")
                    groupWebRtcClient?.setRemoteDescription(otherUniqueId, SessionDescription(SessionDescription.Type.OFFER, sdp))
                }
            }
        }

        // 2. Process SDP Answer
        if (snapshot.hasChild("answer")) {
            val answeredBy = snapshot.child("answer").child("answeredBy").value?.toString() ?: ""
            if (answeredBy.isNotEmpty() && answeredBy != myUniqueId) {
                val sdp = snapshot.child("answer").child("sdp").value?.toString() ?: ""
                val lastSdp = processedAnswers[negotiationId]
                if (sdp.isNotEmpty() && sdp != lastSdp) {
                    processedAnswers[negotiationId] = sdp
                    Log.d(TAG, "SDP Answer received from $otherUniqueId")
                    groupWebRtcClient?.setRemoteDescription(otherUniqueId, SessionDescription(SessionDescription.Type.ANSWER, sdp))
                }
            }
        }

        // 3. Process ICE Candidates
        if (snapshot.hasChild("candidates")) {
            for (candidateSnapshot in snapshot.child("candidates").children) {
                val sender = candidateSnapshot.child("sender").value?.toString() ?: ""
                if (sender.isNotEmpty() && sender != myUniqueId) {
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
            // Update my local call history record
            val myCallHistoryRef = firebaseDatabase.getReference("calls").child("${groupCallId}_$myUniqueId")
            myCallHistoryRef.child("duration").setValue(durationSec)
            myCallHistoryRef.child("endedAt").setValue(endedAt)

            val participantsRef = firebaseDatabase.getReference("group_calls")
                .child(groupId).child("participants")
            
            // Remove myself from participants list or mark as left
            participantsRef.child(myUniqueId).removeValue().addOnCompleteListener {
                if (forceEnd) {
                    // Check if we were the last participant to close the DB call node
                    participantsRef.addListenerForSingleValueEvent(object : ValueEventListener {
                        override fun onDataChange(snapshot: DataSnapshot) {
                            var connectedCount = 0
                            for (p in snapshot.children) {
                                val status = p.child("status").value?.toString() ?: ""
                                if (status == "connected") connectedCount++
                            }
                            if (connectedCount == 0) {
                                val groupCallRef = firebaseDatabase.getReference("group_calls").child(groupId)
                                groupCallRef.child("status").setValue("ended")
                                groupCallRef.child("callId").removeValue()
                                groupCallRef.child("signaling").removeValue()
                                groupCallRef.child("participants").removeValue()
                                cleanAllGroupCallInvitations()
                            }
                        }
                        override fun onCancelled(error: DatabaseError) {}
                    })
                }
            }

            // Remove database listeners
            participantsListener?.let { participantsRef.removeEventListener(it) }
            signalingListener?.let {
                firebaseDatabase.getReference("group_calls").child(groupId).child("signaling").removeEventListener(it)
            }
            callStatusListener?.let {
                firebaseDatabase.getReference("group_calls").child(groupId).child("status").removeEventListener(it)
            }
            callStatusListener = null

            // Delete signaling paths involving my ID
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

        audioRoutingManager.stopAudioSession()

        activeConnections.clear()
        processedOffers.clear()
        processedAnswers.clear()
        participantSessions.clear()
        groupWebRtcClient?.clear()
        groupWebRtcClient = null
    }

    private fun startCallTimeoutTimer() {
        if (callTimeoutJob != null) return
        Log.d(TAG, "Alone in call. Starting 30s timeout timer.")
        callTimeoutJob = viewModelScope.launch {
            delay(30000)
            Log.d(TAG, "Timeout reached. Hanging up...")
            endCall(forceEnd = false)
        }
    }

    private fun cancelCallTimeoutTimer() {
        callTimeoutJob?.cancel()
        callTimeoutJob = null
    }

    private fun sendRecallInvitation() {
        if (inviterRawId.isEmpty() || hasSentRecall) return
        hasSentRecall = true
        Log.d(TAG, "Re-sending invite to inviter: $inviterRawId")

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
        firebaseDatabase.getReference("user_calls").child(myUniqueId).child("${callId}_$myUniqueId").setValue(startedAt)
    }

    private fun sendGroupCallInvitations(callId: String, myName: String) {
        val callsRef = firebaseDatabase.getReference("calls")
        val userCallsRef = firebaseDatabase.getReference("user_calls")
        val invitationsRef = firebaseDatabase.getReference("call_invitations")

        // Log initiator call history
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

        // Fetch all group members from group_members/$groupId to populate ringing users and send invitations
        firebaseDatabase.getReference("group_members").child(groupId)
            .addListenerForSingleValueEvent(object : ValueEventListener {
                override fun onDataChange(membersSnapshot: DataSnapshot) {
                    val groupCallParticipantsRef = firebaseDatabase.getReference("group_calls").child(groupId).child("participants")

                    for (memberSnapshot in membersSnapshot.children) {
                        val memberUniqueId = memberSnapshot.key ?: continue
                        if (memberUniqueId == myUniqueId) continue

                        // Fetch member's name and set status to ringing in group call session
                        firebaseDatabase.getReference("unique_ids").child(memberUniqueId).child("uid")
                            .addListenerForSingleValueEvent(object : ValueEventListener {
                                override fun onDataChange(uidSnapshot: DataSnapshot) {
                                    val memberRawUid = uidSnapshot.value?.toString() ?: return
                                    
                                    // Fetch display name from Users
                                    firebaseDatabase.getReference("Users").child(memberRawUid)
                                        .addListenerForSingleValueEvent(object : ValueEventListener {
                                            override fun onDataChange(userSnap: DataSnapshot) {
                                                val mName = userSnap.child("name").value?.toString() ?: "Member"
                                                
                                                // Create a ringing participant record in DB so they appear in grid
                                                val participantRef = groupCallParticipantsRef.child(memberUniqueId)
                                                participantRef.setValue(mapOf(
                                                    "uniqueId" to memberUniqueId,
                                                    "name" to mName,
                                                    "status" to "ringing",
                                                    "isMuted" to false,
                                                    "joinTime" to 0L
                                                ))

                                                // Set initial missed call history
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

                                                // Write call invitation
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
                                                    "receiverUniqueId" to memberUniqueId,
                                                    "startedAt" to startedAt
                                                )
                                                invitationsRef.child(memberRawUid).child(groupId).setValue(invitationMap)
                                            }
                                            override fun onCancelled(err: DatabaseError) {}
                                        })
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
        val newMuted = !_isMuted.value
        _isMuted.value = newMuted
        groupWebRtcClient?.toggleMic(newMuted)
        
        // Sync mute state to Firebase DB participants list
        if (groupId.isNotEmpty() && myUniqueId.isNotEmpty()) {
            firebaseDatabase.getReference("group_calls")
                .child(groupId)
                .child("participants")
                .child(myUniqueId)
                .child("isMuted")
                .setValue(newMuted)
        }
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

    private fun getNegotiationId(otherUniqueId: String): String {
        return if (myUniqueId < otherUniqueId) "${myUniqueId}-${otherUniqueId}" else "${otherUniqueId}-${myUniqueId}"
    }

    // WebRTC Listener Callbacks
    override fun onIceCandidate(targetUniqueId: String, candidate: IceCandidate) {
        val negotiationId = getNegotiationId(targetUniqueId)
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
        val negotiationId = getNegotiationId(targetUniqueId)
        val typeStr = if (sdp.type == SessionDescription.Type.OFFER) "offer" else "answer"
        val sdpMap = mapOf(
            "sdp" to sdp.description,
            (if (sdp.type == SessionDescription.Type.OFFER) "offeredBy" to myUniqueId else "answeredBy" to myUniqueId)
        )
        firebaseDatabase.getReference("group_calls")
            .child(groupId)
            .child("signaling")
            .child(negotiationId)
            .child(typeStr)
            .setValue(sdpMap)
    }

    override fun onAudioTrackAdded(targetUniqueId: String) {
        Log.d(TAG, "Audio track successfully added from peer: $targetUniqueId")
    }

    override fun onIceConnectionStateChange(targetUniqueId: String, state: PeerConnection.IceConnectionState) {
        Log.d(TAG, "ICE State change for peer $targetUniqueId: $state")
        if (state == PeerConnection.IceConnectionState.CLOSED || state == PeerConnection.IceConnectionState.FAILED) {
            activeConnections.remove(targetUniqueId)
        }
    }

    override fun onSpeakerDetected(targetUniqueId: String, isSpeaking: Boolean) {
        // Update local list of participants to reflect speaking state instantly without writing to Firebase!
        val currentList = _participants.value
        val index = currentList.indexOfFirst { it.uniqueId == targetUniqueId }
        if (index != -1) {
            val p = currentList[index]
            if (p.isSpeaking != isSpeaking) {
                val updatedParticipant = p.copy(isSpeaking = isSpeaking)
                val newList = currentList.toMutableList()
                newList[index] = updatedParticipant
                _participants.value = newList
            }
        }
    }

    override fun onCleared() {
        endCall()
        super.onCleared()
    }
}
