package com.example.chatappfragment.Activity

import android.app.ProgressDialog
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import com.example.chatappfragment.Adapter.MessageAdapter
import com.example.chatappfragment.DataClass.Message
import com.example.chatappfragment.R
import com.example.chatappfragment.databinding.ActivityChatDetailBinding
import com.example.chatappfragment.databinding.DialogAttachmentMenuBinding
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.*
import com.google.firebase.storage.FirebaseStorage
import java.util.*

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
        binding.tvReceiverName.text = receiverName

        chatRoomId = if (senderId!! < receiverId!!) senderId + receiverId else receiverId + senderId
        chatRef = FirebaseDatabase.getInstance().getReference("Chats").child(chatRoomId!!)

        setupRecyclerView()
        readMessages()
        markAsRead()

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

        binding.btnSearchMessage.setOnClickListener {
            binding.searchLayout.visibility = View.VISIBLE
            binding.etSearchMessage.requestFocus()
        }

        binding.btnCloseSearch.setOnClickListener {
            binding.searchLayout.visibility = View.GONE
            binding.etSearchMessage.text.clear()
            messageAdapter.updateList(messageList)
        }

        binding.etSearchMessage.addTextChangedListener(object : android.text.TextWatcher {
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
            override fun afterTextChanged(s: android.text.Editable?) {}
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
        val progressBar = android.widget.ProgressBar(this).apply { setPadding(50, 50, 50, 50) }
        val progressDialog = android.app.AlertDialog.Builder(this)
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
}