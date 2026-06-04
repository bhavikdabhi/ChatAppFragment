package com.example.chatappfragment.personalChat.adapter

import android.content.Context
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.example.chatappfragment.personalChat._bean.Message
import com.example.chatappfragment.R
import com.example.chatappfragment.databinding.ItemReceivedFileBinding
import com.example.chatappfragment.databinding.ItemSentFileBinding
import com.google.firebase.auth.FirebaseAuth
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MessageAdapter(
    val context: Context,
    private var messageList: List<Message>,
    private val currentUserUniqueId: String
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

    fun updateList(newList: List<Message>) {
        messageList = newList
        notifyDataSetChanged()
    }

    private val ITEM_SENT = 1
    private val ITEM_RECEIVE = 2

    inner class SentViewHolder(val binding: ItemSentFileBinding) : RecyclerView.ViewHolder(binding.root)
    inner class ReceiverViewHolder(val binding: ItemReceivedFileBinding) : RecyclerView.ViewHolder(binding.root)

    override fun getItemViewType(position: Int): Int {
        val senderId = messageList[position].senderId
        return if (senderId == currentUserUniqueId || (currentUserUniqueId.isEmpty() && senderId == FirebaseAuth.getInstance().currentUser?.uid)) {
            ITEM_SENT
        } else {
            ITEM_RECEIVE
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        return if (viewType == ITEM_SENT) {
            val binding = ItemSentFileBinding.inflate(LayoutInflater.from(context), parent, false)
            SentViewHolder(binding)
        } else {
            val binding = ItemReceivedFileBinding.inflate(LayoutInflater.from(context), parent, false)
            ReceiverViewHolder(binding)
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        val message = messageList[position]
        val timeFormat = SimpleDateFormat("hh:mm a", Locale.getDefault())
        val time = timeFormat.format(Date(message.timestamp))

        if (holder is SentViewHolder) {
            val b = holder.binding
            b.tvSentTime.text = time
            b.tvSentMessage.text = message.message
            b.tvSentMessage.visibility = if (message.message.isEmpty() && message.type != "text") View.GONE else View.VISIBLE

            b.ivReadStatus.setColorFilter(
                if (message.read) context.getColor(R.color.whatsapp_green) else context.getColor(R.color.wa_search_hint)
            )


            // Reset visibility
            b.ivSentImage.visibility = View.GONE
            b.rlVideo.visibility = View.GONE
            b.llDocInfo.visibility = View.GONE

            when (message.type) {
                "image" -> {
                    b.ivSentImage.visibility = View.VISIBLE
                    Glide.with(context).load(message.fileUrl).placeholder(R.drawable.a).into(b.ivSentImage)
                }
                "video" -> {
                    b.rlVideo.visibility = View.VISIBLE
                }
                "doc" -> {
                    b.llDocInfo.visibility = View.VISIBLE
                    b.tvFileName.text = message.fileName
                }
            }

        } else if (holder is ReceiverViewHolder) {
            val b = holder.binding
            b.tvReceivedTime.text = time
            b.tvReceivedMessage.text = message.message
            b.tvReceivedMessage.visibility = if (message.message.isEmpty() && message.type != "text") View.GONE else View.VISIBLE

            if (message.senderName.isNotEmpty()) {
                b.tvSenderName.visibility = View.VISIBLE
                b.tvSenderName.text = message.senderName
            } else {
                b.tvSenderName.visibility = View.GONE
            }

            // Reset visibility
            b.ivReceivedImage.visibility = View.GONE
            b.rlVideo.visibility = View.GONE
            b.llDocInfo.visibility = View.GONE

            when (message.type) {
                "image" -> {
                    b.ivReceivedImage.visibility = View.VISIBLE
                    Glide.with(context).load(message.fileUrl).placeholder(R.drawable.a).into(b.ivReceivedImage)
                }
                "video" -> {
                    b.rlVideo.visibility = View.VISIBLE
                }
                "doc" -> {
                    b.llDocInfo.visibility = View.VISIBLE
                    b.tvFileName.text = message.fileName
                }
            }
        }
    }

    override fun getItemCount(): Int = messageList.size
}