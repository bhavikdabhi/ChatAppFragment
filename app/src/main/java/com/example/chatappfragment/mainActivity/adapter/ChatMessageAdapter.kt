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
import com.example.chatappfragment.databinding.ItemChatmessageBinding

class ChatMessageAdapter(private val dataList: MutableList<ChatMessage>) :
    RecyclerView.Adapter<ChatMessageAdapter.ViewHolderClass>() {

    inner class ViewHolderClass(val binding: ItemChatmessageBinding) :
        RecyclerView.ViewHolder(binding.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolderClass {
        val binding = ItemChatmessageBinding.inflate(
            LayoutInflater.from(parent.context), parent, false
        )
        return ViewHolderClass(binding)
    }

    override fun onBindViewHolder(holder: ViewHolderClass, position: Int) {
        val item = dataList[position]
        val context = holder.itemView.context

        holder.binding.tvName.text = item.name
        holder.binding.tvMessage.text = item.message
        holder.binding.tvTime.text = item.time
        holder.binding.imgProfile.setImageResource(item.imageUrl)

        if (item.isFavourite) {
            holder.binding.imgFavourite.visibility = View.VISIBLE
        } else {
            holder.binding.imgFavourite.visibility = View.GONE
        }

        // Logic for Unread Count Badge
        if (item.unreadCount > 0) {
            holder.binding.tvUnreadCount.visibility = View.VISIBLE
            holder.binding.tvUnreadCount.text = item.unreadCount.toString()
            holder.binding.tvTime.setTextColor(ContextCompat.getColor(context, R.color.whatsapp_green))
        } else {
            holder.binding.tvUnreadCount.visibility = View.GONE
            holder.binding.tvTime.setTextColor(ContextCompat.getColor(context, R.color.wa_text_secondary))
        }

        // Optional: Show ticks for the last message if sent by current user
        // Note: You might need to add 'lastMessageSenderId' to ChatMessage for better accuracy
        // For now, let's just handle the badge as requested using unreadCount.

        holder.itemView.setOnClickListener {
            val intent = Intent(context, ChatDetailActivity::class.java)
            intent.putExtra("receiver_id", item.uid)
            intent.putExtra("receiver_name", item.name)
            intent.putExtra("receiver_unique_id", item.uniqueId)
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