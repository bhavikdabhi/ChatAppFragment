package com.example.chatappfragment.mainActivity

import android.content.Intent
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import com.example.chatappfragment.mainActivity.adapter.ChatMessageAdapter
import com.example.chatappfragment.mainActivity._bean.ChatMessage
import com.example.chatappfragment.R
import com.example.chatappfragment.databinding.ActivitySelectUserBinding
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.*
import android.view.View
import com.example.chatappfragment.utils.startPulseAnimation
import com.example.chatappfragment.utils.stopPulseAnimation

class SelectUserActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySelectUserBinding
    private lateinit var adapter: ChatMessageAdapter
    private var allUsersList = mutableListOf<ChatMessage>()
    private var originalUserList = mutableListOf<ChatMessage>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySelectUserBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.btnBack.setOnClickListener { finish() }

        binding.layoutSkeleton.startPulseAnimation()

        binding.btnNewGroup.setOnClickListener {
            startActivity(Intent(this, CreateGroupActivity::class.java))
        }

        setupRecyclerView()
        fetchUsers()
        setupSearch()
    }

    private fun setupRecyclerView() {
        adapter = ChatMessageAdapter(mutableListOf())
        binding.rvUsers.layoutManager = LinearLayoutManager(this)
        binding.rvUsers.adapter = adapter
    }

    private fun fetchUsers() {
        val currentUserId = FirebaseAuth.getInstance().currentUser?.uid
        val dbRef = FirebaseDatabase.getInstance().getReference("Users")

        dbRef.addValueEventListener(object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                binding.layoutSkeleton.stopPulseAnimation()
                binding.layoutSkeleton.visibility = View.GONE
                binding.rvUsers.visibility = View.VISIBLE

                allUsersList.clear()
                for (userSnapshot in snapshot.children) {
                    val name = userSnapshot.child("name").value.toString()
                    val uid = userSnapshot.child("uid").value.toString()
                    val mobile = userSnapshot.child("mobile").value.toString()
                    val uniqueId = userSnapshot.child("uniqueId").value?.toString() ?: ""

                    if (uid != currentUserId) {
                        val user = ChatMessage(
                            uid = uid,
                            name = name,
                            message = mobile, // show mobile number below name
                            time = "",
                            imageUrl = R.drawable.a,
                            unreadCount = 0,
                            isGroup = false,
                            isFavourite = false,
                            uniqueId = uniqueId
                        )
                        allUsersList.add(user)
                    }
                }
                originalUserList = ArrayList(allUsersList)
                adapter.updateList(allUsersList)
            }

            override fun onCancelled(error: DatabaseError) {}
        })
    }

    private fun setupSearch() {
        binding.etSearchUser.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                val query = s.toString().lowercase().trim()
                if (query.isEmpty()) {
                    adapter.updateList(originalUserList)
                } else {
                    val filteredList = allUsersList.filter { 
                        it.name.lowercase().contains(query) || 
                        it.message.lowercase().contains(query) ||
                        it.uniqueId.lowercase().contains(query)
                    }
                    adapter.updateList(filteredList)
                }
            }
            override fun afterTextChanged(s: Editable?) {}
        })
    }
}
