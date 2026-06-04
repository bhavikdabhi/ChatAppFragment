package com.example.chatappfragment.mainActivity

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import com.example.chatappfragment.databinding.ActivityCreateGroupBinding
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

class CreateGroupActivity : AppCompatActivity() {

    private lateinit var binding: ActivityCreateGroupBinding
    private lateinit var adapter: SelectMembersAdapter
    private var allUsersList = mutableListOf<ChatMessage>()
    private var selectedUserIds = emptySet<String>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityCreateGroupBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.btnBack.setOnClickListener { finish() }

        binding.layoutSkeleton.startPulseAnimation()
        binding.layoutSkeleton.visibility = View.VISIBLE
        binding.rvMembers.visibility = View.GONE

        setupRecyclerView()
        fetchUsers()

        binding.fabCreateGroup.setOnClickListener {
            val groupName = binding.etGroupName.text.toString().trim()
            if (groupName.isEmpty()) {
                Toast.makeText(this, "Please enter a group subject", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            if (selectedUserIds.isEmpty()) {
                Toast.makeText(this, "Please select at least one member", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }

            createGroup(groupName)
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
                Toast.makeText(this@CreateGroupActivity, "Failed to load contacts", Toast.LENGTH_SHORT).show()
            }
        })
    }

    private fun createGroup(groupName: String) {
        val currentUserId = FirebaseAuth.getInstance().currentUser?.uid ?: return
        val dbRef = FirebaseDatabase.getInstance().getReference("Users").child(currentUserId)
        
        dbRef.child("uniqueId").addListenerForSingleValueEvent(object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                val currentUserUniqueId = snapshot.value?.toString() ?: currentUserId
                val database = FirebaseDatabase.getInstance()
                val groupsRef = database.getReference("groups")
                val groupId = groupsRef.push().key ?: return

                val timestamp = System.currentTimeMillis()
                
                // Map UIDs to uniqueIds
                val selectedUniqueIds = selectedUserIds.mapNotNull { uid ->
                    allUsersList.find { it.uid == uid }?.uniqueId
                }
                val memberCount = selectedUniqueIds.size + 1

                // 1. Write Group metadata
                val groupData = mapOf(
                    "groupId" to groupId,
                    "groupName" to groupName,
                    "groupImage" to "default",
                    "description" to "Group created by app",
                    "createdBy" to currentUserUniqueId,
                    "createdAt" to timestamp,
                    "memberCount" to memberCount
                )
                groupsRef.child(groupId).setValue(groupData)

                // 2. Write Group Members
                val groupMembersRef = database.getReference("group_members").child(groupId)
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
                    userConversationsRef.child(memberUniqueId).child(groupId).setValue(mapOf(
                        "conversationId" to groupId,
                        "type" to "group",
                        "lastMessage" to "Group created",
                        "lastMessageType" to "text",
                        "lastMessageSenderId" to currentUserUniqueId,
                        "lastMessageTime" to timestamp,
                        "unreadCount" to 0,
                        "participants" to participantsMap,
                        "groupName" to groupName,
                        "createdBy" to currentUserUniqueId,
                        "createdAt" to timestamp
                    ))
                }

                Toast.makeText(this@CreateGroupActivity, "Group Created Successfully", Toast.LENGTH_SHORT).show()

                // Open Group Chat Detail Screen
                val intent = Intent(this@CreateGroupActivity, ChatDetailActivity::class.java).apply {
                    putExtra("is_group", true)
                    putExtra("group_id", groupId)
                    putExtra("group_name", groupName)
                    flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_NEW_TASK
                }
                startActivity(intent)
                finish()
            }

            override fun onCancelled(error: DatabaseError) {
                Toast.makeText(this@CreateGroupActivity, "Failed to create group: database error", Toast.LENGTH_SHORT).show()
            }
        })
    }
}
