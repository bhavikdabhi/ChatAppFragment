package com.example.chatappfragment.mainActivity.adapter

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.example.chatappfragment.mainActivity._bean.ChatMessage
import com.example.chatappfragment.databinding.ItemSelectMemberBinding

class SelectMembersAdapter(
    private var userList: List<ChatMessage>,
    private val onSelectionChanged: (Set<String>) -> Unit
) : RecyclerView.Adapter<SelectMembersAdapter.MemberViewHolder>() {

    private val selectedUserIds = HashSet<String>()

    inner class MemberViewHolder(val binding: ItemSelectMemberBinding) :
        RecyclerView.ViewHolder(binding.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): MemberViewHolder {
        val binding = ItemSelectMemberBinding.inflate(
            LayoutInflater.from(parent.context), parent, false
        )
        return MemberViewHolder(binding)
    }

    override fun onBindViewHolder(holder: MemberViewHolder, position: Int) {
        val user = userList[position]
        val binding = holder.binding

        binding.tvName.text = user.name
        binding.tvMobile.text = user.message // In SelectUserActivity we populated message with mobile

        // Set checked status
        binding.cbSelect.isChecked = selectedUserIds.contains(user.uid)

        holder.itemView.setOnClickListener {
            if (selectedUserIds.contains(user.uid)) {
                selectedUserIds.remove(user.uid)
            } else {
                selectedUserIds.add(user.uid)
            }
            binding.cbSelect.isChecked = selectedUserIds.contains(user.uid)
            onSelectionChanged(selectedUserIds)
        }
    }

    override fun getItemCount(): Int = userList.size

    fun getSelectedUserIds(): Set<String> = selectedUserIds

    fun updateList(newList: List<ChatMessage>) {
        userList = newList
        notifyDataSetChanged()
    }
}
