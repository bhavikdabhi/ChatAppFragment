package com.example.chatappfragment.community

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.example.chatappfragment.R
import com.example.chatappfragment.databinding.FragmentCommunityBinding
import com.example.chatappfragment.databinding.ItemCommunityGroupBinding
import com.example.chatappfragment.personalChat.ChatDetailActivity
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ValueEventListener

class CommunityFragment : Fragment() {

    private lateinit var binding: FragmentCommunityBinding
    private lateinit var adapter: CommunityAdapter
    private val communityList = mutableListOf<CommunityItem>()

    data class CommunityItem(
        val communityId: String,
        val communityName: String,
        val lastMessage: String,
        val imageRes: Int
    )

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View? {
        binding = FragmentCommunityBinding.inflate(inflater, container, false)

        binding.btnCreateCommunity.setOnClickListener {
            startActivity(Intent(requireContext(), CreateCommunityActivity::class.java))
        }

        setupRecycler()
        loadCommunities()

        return binding.root
    }

    private fun setupRecycler() {
        adapter = CommunityAdapter(communityList)
        binding.recyclerCommunityGroups.layoutManager =
            LinearLayoutManager(requireContext(), LinearLayoutManager.VERTICAL, false)
        binding.recyclerCommunityGroups.adapter = adapter
    }

    private fun loadCommunities() {
        val currentUserId = FirebaseAuth.getInstance().currentUser?.uid ?: return
        val database = FirebaseDatabase.getInstance()
        val usersRef = database.getReference("Users")

        usersRef.child(currentUserId).child("uniqueId").addListenerForSingleValueEvent(object : ValueEventListener {
            override fun onDataChange(userSnap: DataSnapshot) {
                val currentUserUniqueId = userSnap.value?.toString() ?: currentUserId
                val userConvosRef = database.getReference("user_conversations").child(currentUserUniqueId)

                userConvosRef.addValueEventListener(object : ValueEventListener {
                    override fun onDataChange(snapshot: DataSnapshot) {
                        communityList.clear()
                        if (!snapshot.exists()) {
                            adapter.notifyDataSetChanged()
                            return
                        }

                        for (convoSnapshot in snapshot.children) {
                            val conversationId = convoSnapshot.child("conversationId").value?.toString() ?: continue
                            val type = convoSnapshot.child("type").value?.toString() ?: ""
                            val lastMessage = convoSnapshot.child("lastMessage").value?.toString() ?: ""

                            if (type == "community") {
                                val communityName = convoSnapshot.child("groupName").value?.toString() ?: "Community"

                                val item = CommunityItem(
                                    communityId = conversationId,
                                    communityName = communityName,
                                    lastMessage = lastMessage,
                                    imageRes = R.drawable.icon_commu
                                )
                                communityList.add(item)
                            }
                        }
                        adapter.notifyDataSetChanged()
                    }

                    override fun onCancelled(error: DatabaseError) {}
                })
            }

            override fun onCancelled(error: DatabaseError) {}
        })
    }

    inner class CommunityAdapter(private val groupList: List<CommunityItem>) :
        RecyclerView.Adapter<CommunityAdapter.GroupViewHolder>() {

        inner class GroupViewHolder(val binding: ItemCommunityGroupBinding) :
            RecyclerView.ViewHolder(binding.root)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): GroupViewHolder {
            val binding = ItemCommunityGroupBinding.inflate(LayoutInflater.from(parent.context), parent, false)
            return GroupViewHolder(binding)
        }

        override fun onBindViewHolder(holder: GroupViewHolder, position: Int) {
            val item = groupList[position]
            holder.binding.tvGroupName.text = item.communityName
            holder.binding.tvLastMessage.text = item.lastMessage
            holder.binding.imgGroup.setImageResource(item.imageRes)

            holder.itemView.setOnClickListener {
                val intent = Intent(holder.itemView.context, ChatDetailActivity::class.java).apply {
                    putExtra("is_community", true)
                    putExtra("community_id", item.communityId)
                    putExtra("community_name", item.communityName)
                }
                holder.itemView.context.startActivity(intent)
            }
        }

        override fun getItemCount(): Int = groupList.size
    }
}