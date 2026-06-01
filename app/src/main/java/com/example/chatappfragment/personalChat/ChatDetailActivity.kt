package com.example.chatappfragment.personalChat

import com.example.chatappfragment.voiceCalls.VoiceCallActivity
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
        receiverId = intent.getStringExtra("receiver_id")
        val receiverName = intent.getStringExtra("receiver_name")
        val intentReceiverUniqueId = intent.getStringExtra("receiver_unique_id") ?: ""
        binding.tvReceiverName.text = receiverName

        binding.layoutSkeleton.startPulseAnimation()

        val usersRef = FirebaseDatabase.getInstance().getReference("Users")
        usersRef.child(senderId!!).addListenerForSingleValueEvent(object : ValueEventListener {
            override fun onDataChange(senderSnapshot: DataSnapshot) {
                val senderUniqueId = senderSnapshot.child("uniqueId").value?.toString() ?: ""
                
                if (intentReceiverUniqueId.isNotEmpty()) {
                    setupChatRoom(senderUniqueId, intentReceiverUniqueId)
                } else {
                    usersRef.child(receiverId!!).addListenerForSingleValueEvent(object : ValueEventListener {
                        override fun onDataChange(receiverSnapshot: DataSnapshot) {
                            val receiverUniqueId = receiverSnapshot.child("uniqueId").value?.toString() ?: ""
                            setupChatRoom(senderUniqueId, receiverUniqueId)
                        }

                        override fun onCancelled(error: DatabaseError) {
                            setupChatRoom("", "")
                        }
                    })
                }
            }

            override fun onCancelled(error: DatabaseError) {
                setupChatRoom("", "")
            }
        })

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
            val intent = Intent(this, ReceiverProfileActivity::class.java)
            // You can pass the receiver ID, name, or image URI here to display in the profile
            intent.putExtra("receiver_name", receiverName)
            startActivity(intent)
        }

        binding.tvReceiverName.setOnClickListener(profileClickListener)
        binding.imgReceiver.setOnClickListener(profileClickListener)

        binding.btnVoiceCall.setOnClickListener {
            val intent = Intent(this, VoiceCallActivity::class.java).apply {
                putExtra("is_outgoing", true)
                putExtra("receiver_id", receiverId)
                putExtra("receiver_name", receiverName)
            }
            startActivity(intent)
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

    private fun sendMessage(msg: String, type: String, fileUrl: String, fileName: String) {
        val messageObject = Message(
            message = msg,
            senderId = senderId!!,
            timestamp = System.currentTimeMillis(),
            read = false,
            type = type,
            fileUrl = fileUrl,
            fileName = fileName
        )
        chatRef.push().setValue(messageObject)
    }

    private fun readMessages() {
        chatRef.addValueEventListener(object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                binding.layoutSkeleton.stopPulseAnimation()
                binding.layoutSkeleton.visibility = View.GONE
                binding.chatRecyclerView.visibility = View.VISIBLE

                messageList.clear()
                for (data in snapshot.children) {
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
        chatRef.addListenerForSingleValueEvent(object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                for (data in snapshot.children) {
                    val message = data.getValue(Message::class.java)
                    if (message != null && message.senderId != senderId && !message.read) {
                        data.ref.child("read").setValue(true)
                    }
                }
            }
            override fun onCancelled(error: DatabaseError) {}
        })
    }

    private fun setupRecyclerView() {
        messageList = mutableListOf()
        messageAdapter = MessageAdapter(this, messageList)
        binding.chatRecyclerView.layoutManager = LinearLayoutManager(this)
        binding.chatRecyclerView.adapter = messageAdapter
    }

    private fun setupChatRoom(senderUniqueId: String, receiverUniqueId: String) {
        val id1 = if (senderUniqueId.isNotEmpty()) senderUniqueId else senderId!!
        val id2 = if (receiverUniqueId.isNotEmpty()) receiverUniqueId else receiverId!!
        
        chatRoomId = if (id1 < id2) id1 + id2 else id2 + id1
        chatRef = FirebaseDatabase.getInstance().getReference("Chats").child(chatRoomId!!)
        
        setupRecyclerView()
        readMessages()
        markAsRead()
    }
}