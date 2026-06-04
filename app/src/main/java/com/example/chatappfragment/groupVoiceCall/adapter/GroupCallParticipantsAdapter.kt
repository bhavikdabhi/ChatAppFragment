package com.example.chatappfragment.groupVoiceCall.adapter

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.RecyclerView
import com.example.chatappfragment.R
import com.example.chatappfragment.databinding.ItemGroupCallParticipantBinding
import com.example.chatappfragment.groupVoiceCall._bean.GroupCallParticipant

class GroupCallParticipantsAdapter : RecyclerView.Adapter<GroupCallParticipantsAdapter.ParticipantViewHolder>() {

    private var participantsList = emptyList<GroupCallParticipant>()

    inner class ParticipantViewHolder(val binding: ItemGroupCallParticipantBinding) :
        RecyclerView.ViewHolder(binding.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ParticipantViewHolder {
        val binding = ItemGroupCallParticipantBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return ParticipantViewHolder(binding)
    }

    override fun onBindViewHolder(holder: ParticipantViewHolder, position: Int) {
        val participant = participantsList[position]
        val binding = holder.binding
        val context = holder.itemView.context

        // Dynamically adjust item layout height based on participant count
        val parentHeight = (holder.itemView.parent as? View)?.height ?: 0
        val layoutParams = holder.itemView.layoutParams
        val density = context.resources.displayMetrics.density

        fun applyHeight(heightVal: Int) {
            if (layoutParams.height != heightVal) {
                layoutParams.height = heightVal
                holder.itemView.layoutParams = layoutParams
            }
        }

        when (participantsList.size) {
            1 -> {
                if (parentHeight > 0) {
                    applyHeight(parentHeight - (16 * density).toInt())
                } else {
                    applyHeight(ViewGroup.LayoutParams.MATCH_PARENT)
                    holder.itemView.post {
                        val h = (holder.itemView.parent as? View)?.height ?: 0
                        if (h > 0) applyHeight(h - (16 * density).toInt())
                    }
                }
            }
            2 -> {
                if (parentHeight > 0) {
                    applyHeight((parentHeight / 2) - (16 * density).toInt())
                } else {
                    applyHeight((180 * density).toInt())
                    holder.itemView.post {
                        val h = (holder.itemView.parent as? View)?.height ?: 0
                        if (h > 0) applyHeight((h / 2) - (16 * density).toInt())
                    }
                }
            }
            else -> {
                // Fixed height for grid mode (3 or more users)
                applyHeight((140 * density).toInt())
            }
        }

        // Name
        binding.tvParticipantName.text = participant.name

        // Avatar (Default placeholder)
        binding.imgAvatar.setImageResource(R.drawable.profileicon)

        // Status text mapping
        binding.tvParticipantStatus.text = when (participant.status) {
            "ringing" -> "Ringing..."
            "connecting" -> "Connecting..."
            "connected" -> {
                if (participant.isSpeaking) "Speaking" else if (participant.isMuted) "Muted" else "Connected"
            }
            "left" -> "Left"
            "declined" -> "Declined"
            else -> participant.status
        }

        // Mute state icon overlay
        if (participant.status == "connected" && participant.isMuted) {
            binding.ivMutedStatus.visibility = View.VISIBLE
        } else {
            binding.ivMutedStatus.visibility = View.GONE
        }

        // Active Speaker Border & Dot Highlight (WhatsApp feature)
        if (participant.status == "connected" && participant.isSpeaking) {
            binding.viewSpeakingIndicator.visibility = View.VISIBLE
            val strokeWidthPx = (3 * context.resources.displayMetrics.density).toInt()
            binding.cardParticipant.strokeWidth = strokeWidthPx
        } else {
            binding.viewSpeakingIndicator.visibility = View.INVISIBLE
            binding.cardParticipant.strokeWidth = 0
        }
    }

    override fun getItemCount(): Int = participantsList.size

    fun updateList(newList: List<GroupCallParticipant>) {
        val diffCallback = object : DiffUtil.Callback() {
            override fun getOldListSize(): Int = participantsList.size
            override fun getNewListSize(): Int = newList.size

            override fun areItemsTheSame(oldItemPosition: Int, newItemPosition: Int): Boolean {
                return participantsList[oldItemPosition].uniqueId == newList[newItemPosition].uniqueId
            }

            override fun areContentsTheSame(oldItemPosition: Int, newItemPosition: Int): Boolean {
                return participantsList[oldItemPosition] == newList[newItemPosition]
            }
        }
        val diffResult = DiffUtil.calculateDiff(diffCallback)
        participantsList = newList
        diffResult.dispatchUpdatesTo(this)
    }
}