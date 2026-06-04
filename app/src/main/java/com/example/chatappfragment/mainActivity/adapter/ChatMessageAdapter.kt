package com.example.chatappfragment.mainActivity.adapter

import android.content.Intent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import com.example.chatappfragment.mainActivity._bean.ChatMessage
import com.example.chatappfragment.personalChat.ChatDetailActivity
import com.example.chatappfragment.R
import com.example.chatappfragment.databinding.ItemChatPersonalBinding
import com.example.chatappfragment.databinding.ItemChatGroupBinding
import com.example.chatappfragment.databinding.ItemChatCommunityBinding

class ChatMessageAdapter(private val dataList: MutableList<ChatMessage>) :
    RecyclerView.Adapter<RecyclerView.ViewHolder>() {

    companion object {
        private const val VIEW_TYPE_PERSONAL = 0
        private const val VIEW_TYPE_GROUP = 1
        private const val VIEW_TYPE_COMMUNITY = 2
    }

    inner class PersonalViewHolder(val binding: ItemChatPersonalBinding) :
        RecyclerView.ViewHolder(binding.root)

    inner class GroupViewHolder(val binding: ItemChatGroupBinding) :
        RecyclerView.ViewHolder(binding.root)

    inner class CommunityViewHolder(val binding: ItemChatCommunityBinding) :
        RecyclerView.ViewHolder(binding.root)

    override fun getItemViewType(position: Int): Int {
        val item = dataList[position]
        return when (item.isChat) {
            "Group" -> VIEW_TYPE_GROUP
            "Community" -> VIEW_TYPE_COMMUNITY
            else -> VIEW_TYPE_PERSONAL
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return when (viewType) {
            VIEW_TYPE_GROUP -> {
                val binding = ItemChatGroupBinding.inflate(inflater, parent, false)
                GroupViewHolder(binding)
            }
            VIEW_TYPE_COMMUNITY -> {
                val binding = ItemChatCommunityBinding.inflate(inflater, parent, false)
                CommunityViewHolder(binding)
            }
            else -> {
                val binding = ItemChatPersonalBinding.inflate(inflater, parent, false)
                PersonalViewHolder(binding)
            }
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        val item = dataList[position]
        val context = holder.itemView.context

        when (holder) {
            is PersonalViewHolder -> {
                holder.binding.tvName.text = item.name
                holder.binding.tvMessage.text = item.message
                holder.binding.tvTime.text = item.time
                holder.binding.imgProfile.setImageResource(item.imageUrl)

                if (item.isFavourite) {
                    holder.binding.imgFavourite.visibility = View.VISIBLE
                } else {
                    holder.binding.imgFavourite.visibility = View.GONE
                }

                if (item.unreadCount > 0) {
                    holder.binding.tvUnreadCount.visibility = View.VISIBLE
                    holder.binding.tvUnreadCount.text = item.unreadCount.toString()
                    holder.binding.tvTime.setTextColor(ContextCompat.getColor(context, R.color.whatsapp_green))
                } else {
                    holder.binding.tvUnreadCount.visibility = View.GONE
                    holder.binding.tvTime.setTextColor(ContextCompat.getColor(context, R.color.wa_text_secondary))
                }
            }
            is GroupViewHolder -> {
                holder.binding.tvName.text = item.name
                holder.binding.tvMessage.text = item.message
                holder.binding.tvTime.text = item.time
                holder.binding.imgProfile.setImageResource(item.imageUrl)

                if (item.isFavourite) {
                    holder.binding.imgFavourite.visibility = View.VISIBLE
                } else {
                    holder.binding.imgFavourite.visibility = View.GONE
                }

                if (item.unreadCount > 0) {
                    holder.binding.tvUnreadCount.visibility = View.VISIBLE
                    holder.binding.tvUnreadCount.text = item.unreadCount.toString()
                    holder.binding.tvTime.setTextColor(ContextCompat.getColor(context, R.color.whatsapp_green))
                } else {
                    holder.binding.tvUnreadCount.visibility = View.GONE
                    holder.binding.tvTime.setTextColor(ContextCompat.getColor(context, R.color.wa_text_secondary))
                }
            }
            is CommunityViewHolder -> {
                holder.binding.tvName.text = item.name
                holder.binding.tvMessage.text = item.message
                holder.binding.tvTime.text = item.time
                holder.binding.imgProfile.setImageResource(item.imageUrl)

                if (item.isFavourite) {
                    holder.binding.imgFavourite.visibility = View.VISIBLE
                } else {
                    holder.binding.imgFavourite.visibility = View.GONE
                }

                if (item.unreadCount > 0) {
                    holder.binding.tvUnreadCount.visibility = View.VISIBLE
                    holder.binding.tvUnreadCount.text = item.unreadCount.toString()
                    holder.binding.tvTime.setTextColor(ContextCompat.getColor(context, R.color.whatsapp_green))
                } else {
                    holder.binding.tvUnreadCount.visibility = View.GONE
                    holder.binding.tvTime.setTextColor(ContextCompat.getColor(context, R.color.wa_text_secondary))
                }
            }
        }

        holder.itemView.setOnClickListener {
            val intent = Intent(context, ChatDetailActivity::class.java)
            when (item.isChat) {
                "Group" -> {
                    intent.putExtra("is_group", true)
                    intent.putExtra("group_id", item.uid)
                    intent.putExtra("group_name", item.name)
                }
                "Community" -> {
                    intent.putExtra("is_community", true)
                    intent.putExtra("community_id", item.uid)
                    intent.putExtra("community_name", item.name)
                }
                else -> {
                    intent.putExtra("receiver_id", item.uid)
                    intent.putExtra("receiver_name", item.name)
                    intent.putExtra("receiver_unique_id", item.uniqueId)
                }
            }
            context.startActivity(intent)
        }
    }

    override fun getItemCount(): Int = dataList.size

    fun updateList(newList: List<ChatMessage>) {
        dataList.clear()
        dataList.addAll(newList)
        notifyDataSetChanged()
    }
}