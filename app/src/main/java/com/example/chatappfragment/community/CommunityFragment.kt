package com.example.chatappfragment.community

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.example.chatappfragment.community._bean.CommunityGroup
import com.example.chatappfragment.R
import com.example.chatappfragment.databinding.FragmentCommunityBinding
import com.example.chatappfragment.databinding.ItemCommunityGroupBinding

class CommunityFragment : Fragment() {

    private lateinit var binding: FragmentCommunityBinding
    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View? {
        binding = FragmentCommunityBinding.inflate(inflater, container, false)

        setupRecycler()
        return binding.root
    }

    private fun setupRecycler() {

        val list = listOf(
            CommunityGroup("Family Group", "Mom: Dinner ready!", R.drawable.a),
            CommunityGroup("College Friends", "Raju: Send notes", R.drawable.b),
            CommunityGroup("Office Team", "Boss: Meeting at 4 PM", R.drawable.c),
            CommunityGroup("Cricket Community", "Kartik: Match today?", R.drawable.d)
        )

        val adapter = CommunityAdapter(list)
        binding.recyclerCommunityGroups.layoutManager =
            LinearLayoutManager(requireContext(), LinearLayoutManager.VERTICAL, false)

        binding.recyclerCommunityGroups.adapter = adapter
    }

    inner class CommunityAdapter(private val groupList: List<CommunityGroup>) :
        RecyclerView.Adapter<CommunityAdapter.GroupViewHolder>() {

        inner class GroupViewHolder(val binding: ItemCommunityGroupBinding) :
            RecyclerView.ViewHolder(binding.root)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): GroupViewHolder {
            val binding = ItemCommunityGroupBinding.inflate(LayoutInflater.from(parent.context), parent, false)
            return GroupViewHolder(binding)
        }

        override fun onBindViewHolder(holder: GroupViewHolder, position: Int) {
            val item = groupList[position]
            holder.binding.tvGroupName.text = item.groupName
            holder.binding.tvLastMessage.text = item.lastMessage
            holder.binding.imgGroup.setImageResource(item.image)
        }

        override fun getItemCount(): Int = groupList.size
    }

}