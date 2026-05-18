package com.example.chatappfragment.Adapter

import android.graphics.Color
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.example.chatappfragment.DataClass.CallModel
import com.example.chatappfragment.R
import com.example.chatappfragment.databinding.ItemCallViewBinding

class CallsAdapter(private val list: ArrayList<CallModel>) :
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

        b.imgUser.setImageResource(data.userImage)
        b.tvUserName.text = data.userName
        b.tvCallTime.text = data.callTime

        when (data.callType) {
            "incoming", "outgoing" -> {
                b.ivCallType.setImageResource(R.drawable.icon_call)
                b.ivCallType.setColorFilter(holder.itemView.context.getColor(R.color.whatsapp_green))
            }
            "missed" -> {
                b.ivCallType.setImageResource(R.drawable.icon_call)
                b.ivCallType.setColorFilter(Color.RED)
            }
        }
    }

    override fun getItemCount(): Int = list.size
}
