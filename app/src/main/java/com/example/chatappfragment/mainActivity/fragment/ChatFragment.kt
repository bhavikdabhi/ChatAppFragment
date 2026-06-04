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
    private val activeChatsMap = HashMap<String, ChatMessage>()

    private fun updateChatsList() {
        val sortedChats = activeChatsMap.values.sortedByDescending { it.lastMessageTimestamp }
        allUsersList = sortedChats.toMutableList()
        originalChatList = sortedChats
        chatAdapter.updateList(sortedChats)

        binding.layoutSkeleton.stopPulseAnimation()
        binding.layoutSkeleton.visibility = View.GONE
        binding.recyclerViewChats.visibility = View.VISIBLE
    }

    private fun formatTime(timestamp: Long): String {
        if (timestamp == 0L) return ""
        val sdf = java.text.SimpleDateFormat("hh:mm a", java.util.Locale.getDefault())
        return sdf.format(java.util.Date(timestamp))
    }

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
        val currentUserId = FirebaseAuth.getInstance().currentUser?.uid ?: return
        val dbRef = FirebaseDatabase.getInstance().getReference("Users")

        binding.layoutSkeleton.startPulseAnimation()

        chatAdapter = ChatMessageAdapter(mutableListOf())
        binding.recyclerViewChats.layoutManager = LinearLayoutManager(requireContext())
        binding.recyclerViewChats.adapter = chatAdapter

        // Fetch current user's uniqueId first
        dbRef.child(currentUserId).child("uniqueId").addListenerForSingleValueEvent(object : ValueEventListener {
            override fun onDataChange(userSnap: DataSnapshot) {
                val currentUserUniqueId = userSnap.value?.toString() ?: currentUserId
                val userConvosRef = FirebaseDatabase.getInstance().getReference("user_conversations").child(currentUserUniqueId)

                // Listen to User's Inbox (user_conversations under uniqueId)
                userConvosRef.addValueEventListener(object : ValueEventListener {
                    override fun onDataChange(snapshot: DataSnapshot) {
                        if (!snapshot.exists()) {
                            binding.layoutSkeleton.stopPulseAnimation()
                            binding.layoutSkeleton.visibility = View.GONE
                            activeChatsMap.clear()
                            updateChatsList()
                            return
                        }

                        val activeConvos = mutableListOf<String>()
                        for (convoSnapshot in snapshot.children) {
                            val conversationId = convoSnapshot.child("conversationId").value?.toString() ?: continue
                            val type = convoSnapshot.child("type").value?.toString() ?: "private"
                            val unreadCount = convoSnapshot.child("unreadCount").getValue(Int::class.java) ?: 0
                            val lastMessage = convoSnapshot.child("lastMessage").value?.toString() ?: ""
                            val lastMessageTime = convoSnapshot.child("lastMessageTime").getValue(Long::class.java) ?: 0L

                            activeConvos.add(conversationId)

                            if (type == "private") {
                                val name = convoSnapshot.child("receiverName").value?.toString() ?: "User"
                                val uniqueId = convoSnapshot.child("receiverUniqueId").value?.toString() ?: ""
                                val receiverId = convoSnapshot.child("receiverId").value?.toString() ?: ""

                                val updatedUser = ChatMessage(
                                    uid = receiverId,
                                    name = name,
                                    message = lastMessage,
                                    time = formatTime(lastMessageTime),
                                    imageUrl = R.drawable.profileicon,
                                    unreadCount = unreadCount,
                                    isGroup = false,
                                    isFavourite = false,
                                    uniqueId = uniqueId,
                                    lastMessageTimestamp = lastMessageTime,
                                    isChat = "personal"
                                )
                                activeChatsMap[conversationId] = updatedUser
                            } else {
                                val groupName = convoSnapshot.child("groupName").value?.toString() ?: "Group"

                                val groupItem = ChatMessage(
                                    uid = conversationId,
                                    name = groupName,
                                    message = lastMessage,
                                    time = formatTime(lastMessageTime),
                                    imageUrl = R.drawable.icon_commu,
                                    unreadCount = unreadCount,
                                    isGroup = (type == "group"),
                                    isFavourite = false,
                                    uniqueId = "",
                                    lastMessageTimestamp = lastMessageTime,
                                    isChat = if (type == "group") "Group" else "Community"
                                )
                                activeChatsMap[conversationId] = groupItem
                            }
                        }

                        // Remove stale conversations
                        val keysToRemove = activeChatsMap.keys.filter { !activeConvos.contains(it) }
                        for (key in keysToRemove) {
                            activeChatsMap.remove(key)
                        }
                        updateChatsList()
                    }

                    override fun onCancelled(error: DatabaseError) {
                        binding.layoutSkeleton.stopPulseAnimation()
                        binding.layoutSkeleton.visibility = View.GONE
                    }
                })
            }

            override fun onCancelled(error: DatabaseError) {
                binding.layoutSkeleton.stopPulseAnimation()
                binding.layoutSkeleton.visibility = View.GONE
            }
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
                    "Group" -> originalChatList.filter { it.isChat == "Group" || it.isChat == "Community" }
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