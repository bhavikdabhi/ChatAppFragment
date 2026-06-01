package com.example.chatappfragment.voiceCalls

import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.example.chatappfragment.databinding.FragmentCallBinding
import com.example.chatappfragment.voiceCalls.adapter.CallsAdapter
import com.example.chatappfragment.voiceCalls._bean.CallHistoryModel
import com.example.chatappfragment.voiceCalls.viewmodel.CallHistoryViewModel
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import com.example.chatappfragment.utils.startPulseAnimation
import com.example.chatappfragment.utils.stopPulseAnimation

@AndroidEntryPoint
class CallHistoryFragment : Fragment() {

    private var _binding: FragmentCallBinding? = null
    private val binding get() = _binding!!

    private val viewModel: CallHistoryViewModel by viewModels()
    private lateinit var adapter: CallsAdapter
    private val callList = ArrayList<CallHistoryModel>()

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentCallBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        binding.layoutSkeleton.startPulseAnimation()

        setupRecyclerView()
        setupSearch()
        observeViewModel()
    }

    private fun setupRecyclerView() {
        val layoutManager = LinearLayoutManager(requireContext())
        binding.recyclerCalls.layoutManager = layoutManager

        adapter = CallsAdapter(callList)
        binding.recyclerCalls.adapter = adapter

        // Setup Scroll Listener for Pagination
        binding.recyclerCalls.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                super.onScrolled(recyclerView, dx, dy)
                
                val visibleItemCount = layoutManager.childCount
                val totalItemCount = layoutManager.itemCount
                val firstVisibleItemPosition = layoutManager.findFirstVisibleItemPosition()

                // Trigger pagination when reaching near the bottom of the list
                if ((visibleItemCount + firstVisibleItemPosition) >= totalItemCount && firstVisibleItemPosition >= 0) {
                    viewModel.loadNextPage()
                }
            }
        })
    }

    private fun setupSearch() {
        // Toggle search bar visibility when clicking search icon
        binding.ivSearch.setOnClickListener {
            if (binding.searchLayout.visibility == View.VISIBLE) {
                hideSearch()
            } else {
                binding.searchLayout.visibility = View.VISIBLE
                binding.etSearchCall.requestFocus()
            }
        }

        binding.btnCloseSearch.setOnClickListener {
            hideSearch()
        }

        binding.etSearchCall.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                viewModel.setSearchQuery(s.toString())
            }
            override fun afterTextChanged(s: Editable?) {}
        })
    }

    private fun hideSearch() {
        binding.searchLayout.visibility = View.GONE
        binding.etSearchCall.text.clear()
        viewModel.setSearchQuery("")
        viewModel.resetPagination()
    }

    private fun observeViewModel() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.callHistoryList.collect { list ->
                    binding.layoutSkeleton.stopPulseAnimation()
                    binding.layoutSkeleton.visibility = View.GONE
                    binding.recyclerCalls.visibility = View.VISIBLE
                    adapter.updateList(list)
                }
            }
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}