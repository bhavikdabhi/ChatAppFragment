package com.example.chatappfragment.Fragment

import android.os.Bundle
import androidx.fragment.app.Fragment
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.example.chatappfragment.DataClass.StatusModel
import com.example.chatappfragment.R
import com.example.chatappfragment.databinding.FragmentChatBinding
import com.example.chatappfragment.databinding.FragmentStatusBinding
import com.example.chatappfragment.databinding.ItemChatfilterBinding
import com.example.chatappfragment.databinding.ItemStatusBinding


class StatusFragment : Fragment() {

    private lateinit var binding: FragmentStatusBinding

    val dataList = listOf(
        StatusModel("Kartik", "Today, 10:30 AM", R.drawable.a, false),
        StatusModel("Riya", "Yesterday, 8:20 PM", R.drawable.b, true),
        StatusModel("Sagar", "Today, 09:00 AM", R.drawable.c, false)
    )

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View? {

        binding = FragmentStatusBinding.inflate(inflater, container, false)

        setupRecentStatus()
        setupViewedStatus()

        return binding.root
    }

    private fun setupRecentStatus() {
        val recentList = dataList.filter { !it.isViewed }

        binding.recyclerRecentStatus.layoutManager =
            LinearLayoutManager(requireContext(), LinearLayoutManager.VERTICAL, false)

        binding.recyclerRecentStatus.adapter = StatusAdapter(recentList)
    }

    private fun setupViewedStatus() {
        val viewedList = dataList.filter { it.isViewed }

        binding.recyclerViewedStatus.layoutManager =
            LinearLayoutManager(requireContext(), LinearLayoutManager.VERTICAL, false)

        binding.recyclerViewedStatus.adapter = StatusAdapter(viewedList)
    }

    inner class StatusAdapter(private val dataList: List<StatusModel>) :
        RecyclerView.Adapter<StatusAdapter.StatusViewHolder>() {

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): StatusViewHolder {
            val binding = ItemStatusBinding.inflate(LayoutInflater.from(parent.context), parent, false)
            return StatusViewHolder(binding)
        }

        override fun onBindViewHolder(holder: StatusViewHolder, position: Int) {
            val item = dataList[position]

            holder.binding.tvName.text = item.name
            holder.binding.tvTime.text = item.time
            holder.binding.imgProfile.setImageResource(item.image)

            if (item.isViewed) {
                holder.binding.statusRing.setBackgroundResource(R.drawable.status_ring_viewed)
            } else {
                holder.binding.statusRing.setBackgroundResource(R.drawable.status_ring)
            }
        }

        override fun getItemCount(): Int = dataList.size

        inner class StatusViewHolder(val binding: ItemStatusBinding) :
            RecyclerView.ViewHolder(binding.root)
    }

}