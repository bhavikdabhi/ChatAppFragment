package com.example.chatappfragment.voiceCalls.adapter

import android.content.Intent
import android.graphics.Color
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.example.chatappfragment.R
import com.example.chatappfragment.databinding.ItemCallViewBinding
import com.example.chatappfragment.voiceCalls.VoiceCallActivity
import com.example.chatappfragment.groupVoiceCall.GroupVoiceCallActivity
import com.example.chatappfragment.voiceCalls._bean.CallHistoryModel
import com.google.firebase.auth.FirebaseAuth
import java.text.SimpleDateFormat
import java.util.*

class CallsAdapter(private val list: ArrayList<CallHistoryModel>) :
    RecyclerView.Adapter<CallsAdapter.CallViewHolder>() {

    inner class CallViewHolder(val binding: ItemCallViewBinding) :
        RecyclerView.ViewHolder(binding.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): CallViewHolder {
        val binding = ItemCallViewBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return CallViewHolder(binding)
    }

    override fun onBindViewHolder(holder: CallViewHolder, position: Int) {
        val data = list[position]
        val b = holder.binding
        val context = holder.itemView.context
 
        val currentUserId = FirebaseAuth.getInstance().currentUser?.uid ?: ""
        val isOutgoing = data.callerId == currentUserId
        val isGroupCall = data.callType == "group_voice"
 
        // Display caller or receiver name depending on call direction
        val displayName = if (isGroupCall) data.receiverName else (if (isOutgoing) data.receiverName else data.callerName)
        val otherUserId = if (isOutgoing) data.receiverId else data.callerId
 
        b.tvUserName.text = displayName
        b.tvCallTime.text = formatTimestamp(data.startedAt)
 
        // Bind default profile avatar
        if (isGroupCall) {
            b.imgUser.setImageResource(R.drawable.icon_commu)
        } else {
            b.imgUser.setImageResource(R.drawable.profileicon)
        }
 
        // Set call type and color filter dynamically based on direction and status
        val resolvedType = if (isOutgoing) {
            "outgoing"
        } else {
            if (data.status == "missed" || data.status == "rejected" || data.status == "cancelled") {
                "missed"
            } else {
                "incoming"
            }
        }
 
        when (resolvedType) {
            "incoming" -> {
                b.ivCallType.setImageResource(R.drawable.icon_call)
                b.ivCallType.setColorFilter(context.getColor(R.color.whatsapp_green))
            }
            "outgoing" -> {
                b.ivCallType.setImageResource(R.drawable.icon_call)
                b.ivCallType.setColorFilter(Color.GRAY)
            }
            "missed" -> {
                b.ivCallType.setImageResource(R.drawable.icon_call)
                b.ivCallType.setColorFilter(Color.RED)
            }
            else -> {
                b.ivCallType.setImageResource(R.drawable.icon_call)
                b.ivCallType.setColorFilter(Color.GRAY)
            }
        }
 
        // Click on redial/call button to trigger quick call back
        b.ivCallBtn.setOnClickListener {
            if (isGroupCall) {
                val intent = Intent(context, GroupVoiceCallActivity::class.java).apply {
                    putExtra("group_id", data.receiverId)
                    putExtra("group_name", data.receiverName)
                }
                context.startActivity(intent)
            } else {
                val intent = Intent(context, VoiceCallActivity::class.java).apply {
                    putExtra("is_outgoing", true)
                    putExtra("receiver_id", otherUserId)
                    putExtra("receiver_name", displayName)
                }
                context.startActivity(intent)
            }
        }
    }

    override fun getItemCount(): Int = list.size

    fun updateList(newList: List<CallHistoryModel>) {
        list.clear()
        list.addAll(newList)
        notifyDataSetChanged()
    }

    private fun formatTimestamp(timestamp: Long): String {
        val date = Date(timestamp)
        val format = SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.getDefault())
        return format.format(date)
    }
}
