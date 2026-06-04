package com.example.chatappfragment.mainActivity

import android.content.Intent
import android.os.Bundle
import android.util.Log
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.fragment.app.Fragment
import com.example.chatappfragment.authentication.LoginActivity
import com.example.chatappfragment.voiceCalls.CallHistoryFragment
import com.example.chatappfragment.mainActivity.fragment.ChatFragment
import com.example.chatappfragment.community.CommunityFragment
import com.example.chatappfragment.status.StatusFragment
import com.example.chatappfragment.R
import com.example.chatappfragment.databinding.ActivityMainBinding
import com.example.chatappfragment.voiceCalls.IncomingCallActivity
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.ChildEventListener
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.DatabaseReference
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.messaging.FirebaseMessaging
import dagger.hilt.android.AndroidEntryPoint

import com.google.firebase.database.ValueEventListener

@AndroidEntryPoint
class MainActivity : AppCompatActivity() {

    private val TAG = "MainActivity"
    private lateinit var binding : ActivityMainBinding
    private var callInvitationsRef: DatabaseReference? = null
    private var callInvitationsListener: ChildEventListener? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)


        val auth = FirebaseAuth.getInstance()
        if (auth.currentUser == null) {
            startActivity(Intent(this, LoginActivity::class.java))
            finish()
            return
        }

        // Migrate existing users to have a unique ID if they don't have one
        checkAndMigrateUserUniqueId()

        replaceFragment(ChatFragment())

        binding.bottomNavigationView.setOnItemSelectedListener { menuItem ->
            when(menuItem.itemId){
                R.id.BottomChat -> {
                    replaceFragment(ChatFragment())
                    true
                }
                R.id.BottomStatus -> {
                    replaceFragment(StatusFragment())
                    true
                }
                R.id.BottomCommu -> {
                    replaceFragment(CommunityFragment())
                    true
                }
                R.id.BottomCall -> {
                    replaceFragment(CallHistoryFragment())
                    true
                }
                else -> false
            }
        }

        // Start listening to incoming call invitations and update token
        setupCallInvitationListener()
        updateFcmToken()
        setupPresenceSystem()
    }

    private fun setupCallInvitationListener() {
        val currentUserId = FirebaseAuth.getInstance().currentUser?.uid ?: return
        Log.d(TAG, "Setting up call invitation listener for: $currentUserId")
        callInvitationsRef = FirebaseDatabase.getInstance().getReference("call_invitations").child(currentUserId)
        
        callInvitationsListener = object : ChildEventListener {
            override fun onChildAdded(snapshot: DataSnapshot, previousChildName: String?) {
                val callId = snapshot.child("callId").value?.toString() ?: ""
                val callerId = snapshot.child("callerId").value?.toString() ?: ""
                val callerName = snapshot.child("callerName").value?.toString() ?: "Unknown User"
                val receiverName = snapshot.child("receiverName").value?.toString() ?: "User"
                val status = snapshot.child("status").value?.toString() ?: ""
                val startedAt = snapshot.child("startedAt").value as? Long ?: 0L
                val currentTime = System.currentTimeMillis()
                val isGroupCall = snapshot.child("isGroupCall").value as? Boolean ?: false
                val groupId = snapshot.child("groupId").value?.toString() ?: ""
                val groupCallId = snapshot.child("groupCallId").value?.toString() ?: ""
                val receiverUniqueId = snapshot.child("receiverUniqueId").value?.toString() ?: ""

                // Validate if call is active (less than 5 minutes old to allow clock drift) and status is ringing
                if (callId.isNotEmpty() && callerId.isNotEmpty() && status == "ringing" && (currentTime - startedAt < 300000)) {
                    Log.d(TAG, "Received call invitation: $callId from $callerName. Launching IncomingCallActivity.")
                    val intent = Intent(this@MainActivity, IncomingCallActivity::class.java).apply {
                        putExtra("call_id", callId)
                        putExtra("caller_id", callerId)
                        putExtra("caller_name", callerName)
                        putExtra("receiver_name", receiverName)
                        putExtra("is_group_call", isGroupCall)
                        putExtra("group_id", groupId)
                        putExtra("group_call_id", groupCallId)
                        putExtra("receiver_unique_id", receiverUniqueId)
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    }
                    startActivity(intent)
                } else if (callId.isNotEmpty()) {
                    Log.d(TAG, "Ignored stale or non-ringing call invitation: $callId, status: $status, age: ${currentTime - startedAt}ms")
                }
            }

            override fun onChildChanged(snapshot: DataSnapshot, previousChildName: String?) {}
            override fun onChildRemoved(snapshot: DataSnapshot) {}
            override fun onChildMoved(snapshot: DataSnapshot, previousChildName: String?) {}
            override fun onCancelled(error: DatabaseError) {
                Log.e(TAG, "Call invitation database error: ${error.message}")
            }
        }
        
        callInvitationsRef?.addChildEventListener(callInvitationsListener!!)
    }

    private fun updateFcmToken() {
        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return
        FirebaseMessaging.getInstance().token.addOnCompleteListener { task ->
            if (task.isSuccessful) {
                val token = task.result
                if (!token.isNullOrEmpty()) {
                    Log.d(TAG, "Updating FCM Token in DB: $token")
                    FirebaseDatabase.getInstance().getReference("Users")
                        .child(uid)
                        .child("fcmToken")
                        .setValue(token)
                }
            } else {
                Log.w(TAG, "Fetching FCM registration token failed", task.exception)
            }
        }
    }

    private fun checkAndMigrateUserUniqueId() {
        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return
        val userRef = FirebaseDatabase.getInstance().getReference("Users").child(uid)
        val uniqueIdsRef = FirebaseDatabase.getInstance().getReference("unique_ids")

        userRef.addListenerForSingleValueEvent(object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                if (snapshot.exists() && !snapshot.hasChild("uniqueId")) {
                    generateUniqueId(uniqueIdsRef) { uniqueId ->
                        userRef.child("uniqueId").setValue(uniqueId)
                        uniqueIdsRef.child(uniqueId).setValue(mapOf("uid" to uid, "isOnline" to "true"))
                    }
                }
            }
            override fun onCancelled(error: DatabaseError) {}
        })
    }

    private fun generateUniqueId(
        uniqueIdsRef: DatabaseReference,
        onComplete: (String) -> Unit
    ) {
        val uniqueId = "_" + (10000000..99999999).random().toString()
        uniqueIdsRef.child(uniqueId).addListenerForSingleValueEvent(object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                if (snapshot.exists()) {
                    generateUniqueId(uniqueIdsRef, onComplete)
                } else {
                    onComplete(uniqueId)
                }
            }

            override fun onCancelled(error: DatabaseError) {
                onComplete(uniqueId)
            }
        })
    }

    private fun replaceFragment(fragment: Fragment){
        supportFragmentManager.beginTransaction().replace(R.id.fragment_container, fragment).commit()

    }

    override fun onDestroy() {
        callInvitationsListener?.let { listener ->
            callInvitationsRef?.removeEventListener(listener)
        }
        super.onDestroy()
    }

    private fun setupPresenceSystem() {
        val currentUserId = FirebaseAuth.getInstance().currentUser?.uid ?: return
        val database = FirebaseDatabase.getInstance()
        val usersRef = database.getReference("Users").child(currentUserId)

        usersRef.child("uniqueId").addListenerForSingleValueEvent(object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                val uniqueId = snapshot.value?.toString() ?: return
                val presenceRef = database.getReference("unique_ids").child(uniqueId)

                // When connected, set isOnline: "true"
                presenceRef.child("uid").setValue(currentUserId)
                presenceRef.child("isOnline").setValue("true")

                // Update Users/$uid/online to true
                usersRef.child("online").setValue(true)

                // On disconnect, set isOnline: "false" and update Users/$uid/online to false
                presenceRef.child("isOnline").onDisconnect().setValue("false")
                usersRef.child("online").onDisconnect().setValue(false)
            }
            override fun onCancelled(error: DatabaseError) {}
        })
    }
}