package com.example.chatappfragment.voiceCalls.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.chatappfragment.voiceCalls._bean.CallHistoryModel
import com.example.chatappfragment.voiceCalls.repository.CallRepository
import com.google.firebase.auth.FirebaseAuth
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.*
import javax.inject.Inject

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class CallHistoryViewModel @Inject constructor(
    private val callRepository: CallRepository,
    private val firebaseAuth: FirebaseAuth
) : ViewModel() {

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> get() = _searchQuery

    private val _limit = MutableStateFlow(15) // default page size is 15 logs
    val limit: StateFlow<Int> get() = _limit

    val callHistoryList: StateFlow<List<CallHistoryModel>> = combine(_searchQuery, _limit) { query, limit ->
        Pair(query, limit)
    }.flatMapLatest { (query, limit) ->
        val currentUserId = firebaseAuth.currentUser?.uid ?: ""
        callRepository.getCallHistoryPaginatedAndFiltered(currentUserId, query, limit)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    fun setSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun loadNextPage() {
        _limit.value += 15
    }

    fun resetPagination() {
        _limit.value = 15
    }
}
