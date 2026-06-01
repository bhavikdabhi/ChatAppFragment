package com.example.chatappfragment.mainActivity.fragment

import android.content.Intent
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.PopupMenu
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.example.chatappfragment.mainActivity.adapter.ChatMessageAdapter
import com.example.chatappfragment.mainActivity.SelectUserActivity
import com.example.chatappfragment.mainActivity._bean.ChatFilter
import com.example.chatappfragment.mainActivity._bean.ChatMessage
import com.example.chatappfragment.profile.ProfileActivity
import com.example.chatappfragment.R
import com.example.chatappfragment.databinding.FragmentChatBinding
import com.example.chatappfragment.databinding.ItemChatfilterBinding
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ValueEventListener
import com.example.chatappfragment.utils.startPulseAnimation
import com.example.chatappfragment.utils.stopPulseAnimation

class ChatFragment : Fragment() {

    private lateinit var binding : FragmentChatBinding
    var selectedPosition =0
    var  lastselectedPosition = -1
    private lateinit var chatAdapter: ChatMessageAdapter
    private var allUsersList = mutableListOf<ChatMessage>()
    private var originalChatList: List<ChatMessage> = listOf()

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View? {

        binding = FragmentChatBinding.inflate(inflater, container, false)

        binding.threeDots.setOnClickListener {
            showPopupMenu(it)
        }

        binding.fabNewChat.setOnClickListener {
            startActivity(Intent(requireContext(), SelectUserActivity::class.java))
        }

        chatFilterCompo()
        chatMessageCompo()
        setupSearch()

        return binding.root
    }

    private fun setupSearch() {
        binding.etSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                val query = s.toString().lowercase().trim()
                if (query.isEmpty()) {
                    chatAdapter.updateList(originalChatList)
                } else {
                    val filteredList = allUsersList.filter {
                        it.name.lowercase().contains(query) || 
                        it.message.lowercase().contains(query) ||
                        it.uniqueId.lowercase().contains(query)
                    }
                    chatAdapter.updateList(filteredList)
                }
            }
            override fun afterTextChanged(s: Editable?) {}
        })
    }

    private fun showPopupMenu(view: View) {
        val popup = PopupMenu(requireContext(), view)
        popup.menuInflater.inflate(R.menu.chat_menu, popup.menu)

        popup.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                R.id.menu_profile -> {
                    startActivity(Intent(requireContext(), ProfileActivity::class.java))
                    true
                }
                R.id.menu_settings -> true
                else -> false
            }
        }
        popup.show()
    }

    private fun chatFilterCompo() {
        val dataList = listOf(
            ChatFilter("All"),
            ChatFilter("Unread"),
            ChatFilter("Group"),
            ChatFilter("Favourite"),
            ChatFilter("+")
        )

        val adapter = ChatFilterAdapter(dataList)
        binding.FilterChatView.layoutManager =
            LinearLayoutManager(requireContext(), LinearLayoutManager.HORIZONTAL, false)
        binding.FilterChatView.adapter = adapter
    }

    private fun chatMessageCompo() {
        val currentUserId = FirebaseAuth.getInstance().currentUser?.uid
        val dbRef = FirebaseDatabase.getInstance().getReference("Users")
        val chatsRef = FirebaseDatabase.getInstance().getReference("Chats")

        binding.layoutSkeleton.startPulseAnimation()

        chatAdapter = ChatMessageAdapter(mutableListOf())
        binding.recyclerViewChats.layoutManager = LinearLayoutManager(requireContext())
        binding.recyclerViewChats.adapter = chatAdapter

        dbRef.addValueEventListener(object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                val currentUserUniqueId = currentUserId?.let { uid ->
                    snapshot.child(uid).child("uniqueId").value?.toString()
                } ?: ""

                val users = mutableListOf<ChatMessage>()
                for (userSnapshot in snapshot.children) {
                    val name = userSnapshot.child("name").value.toString()
                    val uid = userSnapshot.child("uid").value.toString()
                    val mobile = userSnapshot.child("mobile").value.toString()
                    val uniqueId = userSnapshot.child("uniqueId").value?.toString() ?: ""

                    if (uid != currentUserId) {
                        // For each user, let's count unread messages in the chat room
                        val id1 = if (currentUserUniqueId.isNotEmpty()) currentUserUniqueId else (currentUserId ?: "")
                        val id2 = if (uniqueId.isNotEmpty()) uniqueId else uid
                        val roomId = if (id1 < id2) id1 + id2 else id2 + id1

                        chatsRef.child(roomId).addValueEventListener(object : ValueEventListener {
                            override fun onDataChange(chatSnapshot: DataSnapshot) {
                                var unreadCount = 0
                                var lastMessage = mobile // default to mobile if no chat
                                var lastTime = ""

                                for (messageSnapshot in chatSnapshot.children) {
                                    val sender = messageSnapshot.child("senderId").value.toString()
                                    val isRead = messageSnapshot.child("read").getValue(Boolean::class.java) ?: false
                                    lastMessage = messageSnapshot.child("message").value.toString()

                                    if (sender != currentUserId && !isRead) {
                                        unreadCount++
                                    }
                                }

                                if (chatSnapshot.childrenCount > 0) {
                                    val updatedUser = ChatMessage(
                                        uid = uid,
                                        name = name,
                                        message = lastMessage,
                                        time = lastTime,
                                        imageUrl = R.drawable.a,
                                        unreadCount = unreadCount,
                                        isGroup = false,
                                        isFavourite = false,
                                        uniqueId = uniqueId
                                    )

                                    // Update user in the list
                                    val index = users.indexOfFirst { it.uid == uid }
                                    if (index != -1) {
                                        users[index] = updatedUser
                                    } else {
                                        users.add(updatedUser)
                                    }
                                } else {
                                    val index = users.indexOfFirst { it.uid == uid }
                                    if (index != -1) {
                                        users.removeAt(index)
                                    }
                                }

                                binding.layoutSkeleton.stopPulseAnimation()
                                binding.layoutSkeleton.visibility = View.GONE
                                binding.recyclerViewChats.visibility = View.VISIBLE

                                allUsersList = users
                                originalChatList = users
                                chatAdapter.updateList(users)
                            }

                            override fun onCancelled(error: DatabaseError) {}
                        })
                    }
                }
            }
            override fun onCancelled(error: DatabaseError) {}
        })
    }

    inner class ChatFilterAdapter(private val dataList: List<ChatFilter>) :
        RecyclerView.Adapter<ChatFilterAdapter.ViewHolderClass>() {

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolderClass {
            val binding = ItemChatfilterBinding.inflate(LayoutInflater.from(parent.context), parent, false)
            return ViewHolderClass(binding)
        }

        override fun onBindViewHolder(holder: ViewHolderClass, position: Int) {
            val item = dataList[position]
            holder.binding.ChatFiltertxt.text = item.title

            if (selectedPosition == position) {
                holder.binding.ChatFiltertxt.setBackgroundResource(R.drawable.stroke_green_bg)
                holder.binding.ChatFiltertxt.setTextColor(ContextCompat.getColor(holder.itemView.context, R.color.white))
            } else {
                holder.binding.ChatFiltertxt.setBackgroundResource(R.drawable.stroke_bg)
                holder.binding.ChatFiltertxt.setTextColor(ContextCompat.getColor(holder.itemView.context, R.color.wa_search_hint))
            }

            holder.itemView.setOnClickListener {
                lastselectedPosition = selectedPosition
                selectedPosition = position
                notifyItemChanged(lastselectedPosition)
                notifyItemChanged(selectedPosition)

                val filteredList = when (item.title) {
                    "All" -> originalChatList
                    "Unread" -> originalChatList.filter { it.unreadCount > 0 }
                    "Group" -> originalChatList.filter { it.isGroup }
                    "Favourite" -> originalChatList.filter { it.isFavourite }
                    else -> originalChatList
                }
                chatAdapter.updateList(filteredList)
            }
        }

        override fun getItemCount(): Int = dataList.size

        inner class ViewHolderClass(val binding: ItemChatfilterBinding) :
            RecyclerView.ViewHolder(binding.root)
    }
}