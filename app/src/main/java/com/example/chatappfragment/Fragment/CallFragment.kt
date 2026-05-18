package com.example.chatappfragment.Fragment

import android.os.Bundle
import androidx.fragment.app.Fragment
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.LinearLayoutManager
import com.example.chatappfragment.Adapter.CallsAdapter
import com.example.chatappfragment.DataClass.CallModel
import com.example.chatappfragment.R
import com.example.chatappfragment.databinding.FragmentCallBinding

class CallFragment : Fragment() {

    private var _binding: FragmentCallBinding? = null
    private val binding get() = _binding!!

    private lateinit var adapter: CallsAdapter
    private val callList = ArrayList<CallModel>()

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {

        _binding = FragmentCallBinding.inflate(inflater, container, false)

        binding.recyclerCalls.layoutManager = LinearLayoutManager(requireContext())

        setDummyData()

        adapter = CallsAdapter(callList)
        binding.recyclerCalls.adapter = adapter



        return binding.root
    }


    private fun setDummyData() {
        callList.add(CallModel("Mom", "Today, 9:42 AM", "incoming", R.drawable.profileicon))
        callList.add(CallModel("Rohit", "Yesterday, 8:22 PM", "missed", R.drawable.profileicon))
        callList.add(CallModel("Neha", "2 days ago, 7:10 PM", "outgoing", R.drawable.profileicon))
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
