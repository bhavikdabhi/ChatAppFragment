package com.example.chatappfragment.community

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import com.example.chatappfragment.databinding.ActivityCreateCommunityBinding
import com.example.chatappfragment.mainActivity._bean.ChatMessage
import com.example.chatappfragment.mainActivity.adapter.SelectMembersAdapter
import com.example.chatappfragment.personalChat.ChatDetailActivity
import com.example.chatappfragment.utils.startPulseAnimation
import com.example.chatappfragment.utils.stopPulseAnimation
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ValueEventListener

class CreateCommunityActivity : AppCompatActivity() {

    private lateinit var binding: ActivityCreateCommunityBinding
    private lateinit var adapter: SelectMembersAdapter
    private var allUsersList = mutableListOf<ChatMessage>()
    private var selectedUserIds = emptySet<String>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityCreateCommunityBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.btnBack.setOnClickListener { finish() }

        binding.layoutSkeleton.startPulseAnimation()
        binding.layoutSkeleton.visibility = View.VISIBLE
        binding.rvMembers.visibility = View.GONE

        setupRecyclerView()
        fetchUsers()

        binding.fabCreateCommunity.setOnClickListener {
            val communityName = binding.etCommunityName.text.toString().trim()
            if (communityName.isEmpty()) {
                Toast.makeText(this, "Please enter a community name", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            if (selectedUserIds.isEmpty()) {
                Toast.makeText(this, "Please select at least one member", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }

            createCommunity(communityName)
        }
    }

    private fun setupRecyclerView() {
        adapter = SelectMembersAdapter(mutableListOf()) { selected ->
            selectedUserIds = selected
            binding.tvSelectSubtitle.text = "Select participants (${selected.size} selected)"
        }
        binding.rvMembers.layoutManager = LinearLayoutManager(this)
        binding.rvMembers.adapter = adapter
    }

    private fun fetchUsers() {
        val currentUserId = FirebaseAuth.getInstance().currentUser?.uid
        val dbRef = FirebaseDatabase.getInstance().getReference("Users")

        dbRef.addListenerForSingleValueEvent(object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                binding.layoutSkeleton.stopPulseAnimation()
                binding.layoutSkeleton.visibility = View.GONE
                binding.rvMembers.visibility = View.VISIBLE

                allUsersList.clear()
                for (userSnapshot in snapshot.children) {
                    val name = userSnapshot.child("name").value?.toString() ?: ""
                    val uid = userSnapshot.child("uid").value?.toString() ?: ""
                    val mobile = userSnapshot.child("mobile").value?.toString() ?: ""
                    val uniqueId = userSnapshot.child("uniqueId").value?.toString() ?: ""

                    if (uid.isNotEmpty() && uid != currentUserId) {
                        val user = ChatMessage(
                            uid = uid,
                            name = name,
                            message = mobile,
                            uniqueId = uniqueId
                        )
                        allUsersList.add(user)
                    }
                }
                adapter.updateList(allUsersList)
            }

            override fun onCancelled(error: DatabaseError) {
                binding.layoutSkeleton.stopPulseAnimation()
                binding.layoutSkeleton.visibility = View.GONE
                Toast.makeText(this@CreateCommunityActivity, "Failed to load contacts", Toast.LENGTH_SHORT).show()
            }
        })
    }

    private fun createCommunity(communityName: String) {
        val currentUserId = FirebaseAuth.getInstance().currentUser?.uid ?: return
        val dbRef = FirebaseDatabase.getInstance().getReference("Users").child(currentUserId)
        
        dbRef.child("uniqueId").addListenerForSingleValueEvent(object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                val currentUserUniqueId = snapshot.value?.toString() ?: currentUserId
                val database = FirebaseDatabase.getInstance()
                val groupsRef = database.getReference("groups")
                val communityId = groupsRef.push().key ?: return

                val timestamp = System.currentTimeMillis()
                
                // Map UIDs to uniqueIds
                val selectedUniqueIds = selectedUserIds.mapNotNull { uid ->
                    allUsersList.find { it.uid == uid }?.uniqueId
                }
                val memberCount = selectedUniqueIds.size + 1

                // 1. Write Group/Community metadata
                val communityData = mapOf(
                    "groupId" to communityId,
                    "groupName" to communityName,
                    "groupImage" to "default",
                    "description" to "Community created by app",
                    "createdBy" to currentUserUniqueId,
                    "createdAt" to timestamp,
                    "memberCount" to memberCount
                )
                groupsRef.child(communityId).setValue(communityData)

                // 2. Write Members
                val groupMembersRef = database.getReference("group_members").child(communityId)
                val participantsMap = HashMap<String, Boolean>()
                
                // Add creator
                groupMembersRef.child(currentUserUniqueId).setValue(mapOf(
                    "uid" to currentUserUniqueId,
                    "role" to "super_admin",
                    "joinedAt" to timestamp,
                    "addedBy" to currentUserUniqueId
                ))
                participantsMap[currentUserUniqueId] = true

                // Add selected participants
                for (memberUniqueId in selectedUniqueIds) {
                    groupMembersRef.child(memberUniqueId).setValue(mapOf(
                        "uid" to memberUniqueId,
                        "role" to "member",
                        "joinedAt" to timestamp,
                        "addedBy" to currentUserUniqueId
                    ))
                    participantsMap[memberUniqueId] = true
                }

                // 3. Initialize User Conversations (Inbox) for all members
                val userConversationsRef = database.getReference("user_conversations")
                val allMembers = selectedUniqueIds + currentUserUniqueId

                for (memberUniqueId in allMembers) {
                    userConversationsRef.child(memberUniqueId).child(communityId).setValue(mapOf(
                        "conversationId" to communityId,
                        "type" to "community",
                        "lastMessage" to "Community created",
                        "lastMessageType" to "text",
                        "lastMessageSenderId" to currentUserUniqueId,
                        "lastMessageTime" to timestamp,
                        "unreadCount" to 0,
                        "participants" to participantsMap,
                        "groupName" to communityName,
                        "createdBy" to currentUserUniqueId,
                        "createdAt" to timestamp
                    ))
                }

                Toast.makeText(this@CreateCommunityActivity, "Community Created Successfully", Toast.LENGTH_SHORT).show()

                // Open Community Chat Detail Screen
                val intent = Intent(this@CreateCommunityActivity, ChatDetailActivity::class.java).apply {
                    putExtra("is_community", true)
                    putExtra("community_id", communityId)
                    putExtra("community_name", communityName)
                    flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_NEW_TASK
                }
                startActivity(intent)
                finish()
            }

            override fun onCancelled(error: DatabaseError) {
                Toast.makeText(this@CreateCommunityActivity, "Failed to create community: database error", Toast.LENGTH_SHORT).show()
            }
        })
    }
}
