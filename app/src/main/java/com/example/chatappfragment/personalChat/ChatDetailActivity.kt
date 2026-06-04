package com.example.chatappfragment.personalChat

import com.example.chatappfragment.voiceCalls.VoiceCallActivity
import com.example.chatappfragment.groupVoiceCall.GroupVoiceCallActivity
import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.widget.ProgressBar
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import com.example.chatappfragment.personalChat.adapter.MessageAdapter
import com.example.chatappfragment.personalChat._bean.Message
import com.example.chatappfragment.R
import com.example.chatappfragment.databinding.ActivityChatDetailBinding
import com.example.chatappfragment.databinding.DialogAttachmentMenuBinding
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.DatabaseReference
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ValueEventListener
import com.google.firebase.storage.FirebaseStorage
import java.util.UUID
import com.example.chatappfragment.utils.startPulseAnimation
import com.example.chatappfragment.utils.stopPulseAnimation

class ChatDetailActivity : AppCompatActivity() {

    private lateinit var binding: ActivityChatDetailBinding
    private lateinit var messageAdapter: MessageAdapter
    private lateinit var messageList: MutableList<Message>

    private var receiverId: String? = null
    private var senderId: String? = FirebaseAuth.getInstance().currentUser?.uid
    private var chatRoomId: String? = null
    private lateinit var chatRef: DatabaseReference
    private lateinit var storage: FirebaseStorage

    private var isGroup = false
    private var isCommunity = false
    private var currentSenderName = "User"
    private var senderUniqueId = ""
    private var receiverUniqueId = ""
    private var receiverName = ""

    private var receiverPresenceListener: ValueEventListener? = null
    private val groupPresencesMap = HashMap<String, String>()
    private val groupPresenceListeners = HashMap<String, ValueEventListener>()

    private val pickImage = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        uri?.let { uploadFile(it, "image") }
    }

    private val pickVideo = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        uri?.let { uploadFile(it, "video") }
    }

    private val pickDoc = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        uri?.let { uploadFile(it, "doc") }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityChatDetailBinding.inflate(layoutInflater)
        setContentView(binding.root)

        storage = FirebaseStorage.getInstance()
        isGroup = intent.getBooleanExtra("is_group", false)
        isCommunity = intent.getBooleanExtra("is_community", false)
        receiverName = when {
            isGroup -> intent.getStringExtra("group_name")
            isCommunity -> intent.getStringExtra("community_name")
            else -> intent.getStringExtra("receiver_name")
        } ?: ""
        binding.tvReceiverName.text = receiverName

        binding.layoutSkeleton.startPulseAnimation()

        val usersRef = FirebaseDatabase.getInstance().getReference("Users")

        if (isGroup || isCommunity) {
            binding.imgReceiver.setImageResource(R.drawable.icon_commu)
            binding.tvStatus.text = if (isGroup) "Group Chat" else "Community Chat"
            binding.btnVoiceCall.visibility = View.VISIBLE
            binding.btnVideoCall.visibility = View.GONE

            if (isGroup) {
                val groupId = intent.getStringExtra("group_id") ?: ""
                chatRoomId = groupId
            } else {
                val communityId = intent.getStringExtra("community_id") ?: ""
                chatRoomId = communityId
            }
            chatRef = FirebaseDatabase.getInstance().getReference("messages").child(chatRoomId!!)

            usersRef.child(senderId!!).addListenerForSingleValueEvent(object : ValueEventListener {
                override fun onDataChange(senderSnapshot: DataSnapshot) {
                    senderUniqueId = senderSnapshot.child("uniqueId").value?.toString() ?: ""
                    currentSenderName = senderSnapshot.child("name").value?.toString() ?: "User"
                    setupRecyclerView()
                    readMessages()
                    markAsRead()
                    observeGroupPresence()
                }

                override fun onCancelled(error: DatabaseError) {
                    setupRecyclerView()
                    readMessages()
                }
            })
        } else {
            receiverId = intent.getStringExtra("receiver_id")
            val intentReceiverUniqueId = intent.getStringExtra("receiver_unique_id") ?: ""

            usersRef.child(senderId!!).addListenerForSingleValueEvent(object : ValueEventListener {
                override fun onDataChange(senderSnapshot: DataSnapshot) {
                    senderUniqueId = senderSnapshot.child("uniqueId").value?.toString() ?: ""
                    currentSenderName = senderSnapshot.child("name").value?.toString() ?: "User"

                    if (intentReceiverUniqueId.isNotEmpty()) {
                        receiverUniqueId = intentReceiverUniqueId
                        initPrivateChat()
                    } else {
                        usersRef.child(receiverId!!).addListenerForSingleValueEvent(object : ValueEventListener {
                            override fun onDataChange(receiverSnapshot: DataSnapshot) {
                                receiverUniqueId = receiverSnapshot.child("uniqueId").value?.toString() ?: ""
                                initPrivateChat()
                            }

                            override fun onCancelled(error: DatabaseError) {
                                initPrivateChat()
                            }
                        })
                    }
                }

                override fun onCancelled(error: DatabaseError) {
                    initPrivateChat()
                }
            })
        }

        binding.btnSend.setOnClickListener {
            val msg = binding.etMessage.text.toString()
            if (msg.isNotEmpty()) {
                sendMessage(msg, "text", "", "")
                binding.etMessage.text.clear()
            }
        }

        binding.ivDoc.setOnClickListener {
            showAttachmentMenu()
        }

        binding.btnBack.setOnClickListener { finish() }

        val profileClickListener = View.OnClickListener {
            if (isGroup) {
                Toast.makeText(this, "Group details coming soon!", Toast.LENGTH_SHORT).show()
            } else {
                val intent = Intent(this, ReceiverProfileActivity::class.java)
                intent.putExtra("receiver_name", receiverName)
                startActivity(intent)
            }
        }

        binding.tvReceiverName.setOnClickListener(profileClickListener)
        binding.imgReceiver.setOnClickListener(profileClickListener)

        binding.btnVoiceCall.setOnClickListener {
            if (isGroup || isCommunity) {
                val intent = Intent(this, GroupVoiceCallActivity::class.java).apply {
                    putExtra("group_id", chatRoomId)
                    putExtra("group_name", receiverName)
                }
                startActivity(intent)
            } else {
                val intent = Intent(this, VoiceCallActivity::class.java).apply {
                    putExtra("is_outgoing", true)
                    putExtra("receiver_id", receiverId)
                    putExtra("receiver_name", receiverName)
                }
                startActivity(intent)
            }
        }

        binding.btnVideoCall.setOnClickListener {
            Toast.makeText(this, "Video calling coming soon!", Toast.LENGTH_SHORT).show()
        }

        binding.btnMenu.setOnClickListener { view ->
            val popup = android.widget.PopupMenu(this, view)
            popup.menu.add("Search")
            popup.setOnMenuItemClickListener { menuItem ->
                if (menuItem.title == "Search") {
                    binding.searchLayout.visibility = View.VISIBLE
                    binding.etSearchMessage.requestFocus()
                    true
                } else {
                    false
                }
            }
            popup.show()
        }

        binding.btnCloseSearch.setOnClickListener {
            binding.searchLayout.visibility = View.GONE
            binding.etSearchMessage.text.clear()
            messageAdapter.updateList(messageList)
        }

        binding.etSearchMessage.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                val query = s.toString().lowercase().trim()
                if (query.isEmpty()) {
                    messageAdapter.updateList(messageList)
                } else {
                    val filteredList = messageList.filter {
                        it.message.lowercase().contains(query)
                    }
                    messageAdapter.updateList(filteredList)
                }
            }
            override fun afterTextChanged(s: Editable?) {}
        })
    }

    private fun showAttachmentMenu() {
        val bottomSheetDialog = BottomSheetDialog(this, R.style.BottomSheetDialogTheme)
        val dialogBinding = DialogAttachmentMenuBinding.inflate(LayoutInflater.from(this))
        bottomSheetDialog.setContentView(dialogBinding.root)

        dialogBinding.btnDocument.setOnClickListener {
            pickDoc.launch("*/*")
            bottomSheetDialog.dismiss()
        }
        dialogBinding.btnGallery.setOnClickListener {
            pickImage.launch("image/*")
            bottomSheetDialog.dismiss()
        }
        dialogBinding.btnCamera.setOnClickListener {
            pickVideo.launch("video/*")
            bottomSheetDialog.dismiss()
        }

        bottomSheetDialog.show()
    }

    private fun uploadFile(uri: Uri, type: String) {
        val progressBar = ProgressBar(this).apply { setPadding(50, 50, 50, 50) }
        val progressDialog = AlertDialog.Builder(this)
            .setTitle("Uploading $type...")
            .setView(progressBar)
            .setCancelable(false)
            .create()
        progressDialog.show()

        val fileName = UUID.randomUUID().toString()
        val ref = storage.reference.child("ChatFiles").child(fileName)

        ref.putFile(uri).addOnSuccessListener {
            ref.downloadUrl.addOnSuccessListener { downloadUri ->
                progressDialog.dismiss()
                sendMessage("", type, downloadUri.toString(), fileName)
            }
        }.addOnFailureListener {
            progressDialog.dismiss()
            Toast.makeText(this, "Failed to upload $type", Toast.LENGTH_SHORT).show()
        }
    }

    private fun initPrivateChat() {
        val id1 = if (senderUniqueId.isNotEmpty()) senderUniqueId else senderId!!
        val id2 = if (receiverUniqueId.isNotEmpty()) receiverUniqueId else receiverId!!
        chatRoomId = if (id1 < id2) id1 + "_" + id2 else id2 + "_" + id1
        chatRef = FirebaseDatabase.getInstance().getReference("messages").child(chatRoomId!!)
        setupRecyclerView()
        readMessages()
        markAsRead()
        observeReceiverPresence()
    }

    private fun sendMessage(msg: String, type: String, fileUrl: String, fileName: String) {
        val messagesRef = FirebaseDatabase.getInstance().getReference("messages").child(chatRoomId!!)
        val messageId = messagesRef.push().key ?: return

        val timestamp = System.currentTimeMillis()
        val senderIdentifier = if (senderUniqueId.isNotEmpty()) senderUniqueId else senderId!!
        
        val messageObject = Message(
            messageId = messageId,
            senderId = senderIdentifier,
            type = type,
            text = msg,
            mediaUrl = fileUrl,
            fileName = fileName,
            sentAt = timestamp,
            deliveredTo = mapOf(senderIdentifier to true),
            readBy = mapOf(senderIdentifier to timestamp),
            senderName = if (isGroup || isCommunity) currentSenderName else ""
        )

        // 1. Write the message
        messagesRef.child(messageId).setValue(messageObject)

        val conversationType = when {
            isGroup -> "group"
            isCommunity -> "community"
            else -> "private"
        }

        // 2. Update user_conversations (Inbox) directly without global conversations node
        if (!isGroup && !isCommunity) {
            val receiverIdentifier = if (receiverUniqueId.isNotEmpty()) receiverUniqueId else receiverId!!

            // Update sender inbox
            val senderConvoRef = FirebaseDatabase.getInstance().getReference("user_conversations")
                .child(senderIdentifier).child(chatRoomId!!)
            senderConvoRef.setValue(mapOf(
                "conversationId" to chatRoomId!!,
                "type" to conversationType,
                "lastMessage" to if (type == "text") msg else "[Media]",
                "lastMessageType" to type,
                "lastMessageSenderId" to senderIdentifier,
                "lastMessageTime" to timestamp,
                "unreadCount" to 0,
                "participants" to mapOf(senderIdentifier to true, receiverIdentifier to true),
                "receiverName" to receiverName,
                "receiverUniqueId" to receiverIdentifier,
                "receiverId" to (receiverId ?: "")
            ))

            // Update receiver inbox (increment unreadCount)
            val receiverConvoRef = FirebaseDatabase.getInstance().getReference("user_conversations")
                .child(receiverIdentifier).child(chatRoomId!!)
            receiverConvoRef.child("unreadCount").addListenerForSingleValueEvent(object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    val currentUnread = snapshot.getValue(Int::class.java) ?: 0
                    receiverConvoRef.setValue(mapOf(
                        "conversationId" to chatRoomId!!,
                        "type" to conversationType,
                        "lastMessage" to if (type == "text") msg else "[Media]",
                        "lastMessageType" to type,
                        "lastMessageSenderId" to senderIdentifier,
                        "lastMessageTime" to timestamp,
                        "unreadCount" to currentUnread + 1,
                        "participants" to mapOf(senderIdentifier to true, receiverIdentifier to true),
                        "receiverName" to currentSenderName,
                        "receiverUniqueId" to senderIdentifier,
                        "receiverId" to (senderId ?: "")
                    ))
                }
                override fun onCancelled(error: DatabaseError) {}
            })
        } else {
            val membersRef = FirebaseDatabase.getInstance().getReference("group_members").child(chatRoomId!!)
            membersRef.addListenerForSingleValueEvent(object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    val participantsMap = HashMap<String, Boolean>()
                    for (memberSnapshot in snapshot.children) {
                        val memberUniqueId = memberSnapshot.key ?: continue
                        participantsMap[memberUniqueId] = true
                    }

                    for (memberSnapshot in snapshot.children) {
                        val memberUniqueId = memberSnapshot.key ?: continue
                        val memberConvoRef = FirebaseDatabase.getInstance().getReference("user_conversations")
                            .child(memberUniqueId).child(chatRoomId!!)

                        if (memberUniqueId == senderIdentifier) {
                            memberConvoRef.setValue(mapOf(
                                "conversationId" to chatRoomId!!,
                                "type" to conversationType,
                                "lastMessage" to if (type == "text") msg else "[Media]",
                                "lastMessageType" to type,
                                "lastMessageSenderId" to senderIdentifier,
                                "lastMessageTime" to timestamp,
                                "unreadCount" to 0,
                                "participants" to participantsMap,
                                "groupName" to receiverName
                            ))
                        } else {
                            memberConvoRef.child("unreadCount").addListenerForSingleValueEvent(object : ValueEventListener {
                                override fun onDataChange(unreadSnapshot: DataSnapshot) {
                                    val currentUnread = unreadSnapshot.getValue(Int::class.java) ?: 0
                                    memberConvoRef.setValue(mapOf(
                                        "conversationId" to chatRoomId!!,
                                        "type" to conversationType,
                                        "lastMessage" to if (type == "text") msg else "[Media]",
                                        "lastMessageType" to type,
                                        "lastMessageSenderId" to senderIdentifier,
                                        "lastMessageTime" to timestamp,
                                        "unreadCount" to currentUnread + 1,
                                        "participants" to participantsMap,
                                        "groupName" to receiverName
                                    ))
                                }
                                override fun onCancelled(error: DatabaseError) {}
                            })
                        }
                    }
                }
                override fun onCancelled(error: DatabaseError) {}
            })
        }
    }

    private fun readMessages() {
        chatRef.addValueEventListener(object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                binding.layoutSkeleton.stopPulseAnimation()
                binding.layoutSkeleton.visibility = View.GONE
                binding.chatRecyclerView.visibility = View.VISIBLE

                messageList.clear()
                for (data in snapshot.children) {
                    if (data.key == "isChat" || data.key == "conversationId" || data.key == "type" || 
                        data.key == "createdBy" || data.key == "createdAt" || data.key == "lastMessage" || 
                        data.key == "lastMessageType" || data.key == "lastMessageSenderId" || 
                        data.key == "lastMessageTime" || data.key == "participants") continue
                    val message = data.getValue(Message::class.java)
                    message?.let { messageList.add(it) }
                }
                messageAdapter.notifyDataSetChanged()
                if (messageList.isNotEmpty()) {
                    binding.chatRecyclerView.scrollToPosition(messageList.size - 1)
                }
            }

            override fun onCancelled(error: DatabaseError) {}
        })
    }

    private fun markAsRead() {
        val senderIdentifier = if (senderUniqueId.isNotEmpty()) senderUniqueId else senderId!!

        FirebaseDatabase.getInstance().getReference("user_conversations")
            .child(senderIdentifier).child(chatRoomId!!).child("unreadCount").setValue(0)

        chatRef.addListenerForSingleValueEvent(object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                val timestamp = System.currentTimeMillis()
                for (data in snapshot.children) {
                    val messageSenderId = data.child("senderId").value?.toString() ?: ""
                    if (messageSenderId.isNotEmpty() && messageSenderId != senderIdentifier) {
                        data.ref.child("readBy").child(senderIdentifier).setValue(timestamp)
                    }
                }
            }
            override fun onCancelled(error: DatabaseError) {}
        })
    }

    private fun observeReceiverPresence() {
        val receiverIdentifier = if (receiverUniqueId.isNotEmpty()) receiverUniqueId else receiverId!!
        val presenceRef = FirebaseDatabase.getInstance().getReference("unique_ids").child(receiverIdentifier)

        receiverPresenceListener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                val isOnline = snapshot.child("isOnline").value?.toString() ?: "false"
                binding.tvStatus.text = if (isOnline == "true") "Online" else "Offline"
            }

            override fun onCancelled(error: DatabaseError) {}
        }
        presenceRef.addValueEventListener(receiverPresenceListener!!)
    }

    private fun observeGroupPresence() {
        val groupId = chatRoomId ?: return
        val membersRef = FirebaseDatabase.getInstance().getReference("group_members").child(groupId)

        membersRef.addListenerForSingleValueEvent(object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                val totalMembers = snapshot.childrenCount
                for (memberSnapshot in snapshot.children) {
                    val memberUniqueId = memberSnapshot.key ?: continue
                    val presenceRef = FirebaseDatabase.getInstance().getReference("unique_ids").child(memberUniqueId)

                    val listener = object : ValueEventListener {
                        override fun onDataChange(presenceSnapshot: DataSnapshot) {
                            val isOnline = presenceSnapshot.child("isOnline").value?.toString() ?: "false"
                            groupPresencesMap[memberUniqueId] = isOnline
                            updateGroupPresenceStatus(totalMembers)
                        }

                        override fun onCancelled(error: DatabaseError) {}
                    }
                    groupPresenceListeners[memberUniqueId] = listener
                    presenceRef.addValueEventListener(listener)
                }
            }

            override fun onCancelled(error: DatabaseError) {}
        })
    }

    private fun updateGroupPresenceStatus(totalMembers: Long) {
        val onlineCount = groupPresencesMap.values.count { it == "true" }
        binding.tvStatus.text = "$totalMembers members, $onlineCount online"
    }

    override fun onDestroy() {
        super.onDestroy()
        receiverPresenceListener?.let { listener ->
            val receiverIdentifier = if (receiverUniqueId.isNotEmpty()) receiverUniqueId else receiverId!!
            FirebaseDatabase.getInstance().getReference("unique_ids")
                .child(receiverIdentifier).removeEventListener(listener)
        }
        for ((memberUniqueId, listener) in groupPresenceListeners) {
            FirebaseDatabase.getInstance().getReference("unique_ids")
                .child(memberUniqueId).removeEventListener(listener)
        }
    }

    private fun setupRecyclerView() {
        messageList = mutableListOf()
        val senderIdentifier = if (senderUniqueId.isNotEmpty()) senderUniqueId else senderId!!
        messageAdapter = MessageAdapter(this, messageList, senderIdentifier)
        binding.chatRecyclerView.layoutManager = LinearLayoutManager(this)
        binding.chatRecyclerView.adapter = messageAdapter
    }
}