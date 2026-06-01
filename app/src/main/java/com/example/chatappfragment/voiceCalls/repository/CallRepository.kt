package com.example.chatappfragment.voiceCalls.repository

import com.example.chatappfragment.voiceCalls._bean.CallHistoryModel
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ValueEventListener
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class CallRepository @Inject constructor(
    private val firebaseDatabase: FirebaseDatabase
) {

    /**
     * Inserts a call log for both caller and receiver in Firebase Realtime Database under
     * call_history/{userId}/{callId}.
     */
    fun insertCallHistory(callerHistory: CallHistoryModel, receiverHistory: CallHistoryModel) {
        val historyRef = firebaseDatabase.getReference("call_history")
        
        // Write caller call history
        historyRef.child(callerHistory.callerId)
            .child(callerHistory.callId)
            .setValue(callerHistory)

        // Write receiver call history
        historyRef.child(receiverHistory.receiverId)
            .child(receiverHistory.callId)
            .setValue(receiverHistory)
    }

    /**
     * Listens to the call history of a user in real-time.
     */
    fun getCallHistory(userId: String): Flow<List<CallHistoryModel>> = callbackFlow {
        val ref = firebaseDatabase.getReference("call_history").child(userId)
        val listener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                val list = mutableListOf<CallHistoryModel>()
                for (child in snapshot.children) {
                    val model = child.getValue(CallHistoryModel::class.java)
                    if (model != null) {
                        list.add(model)
                    }
                }
                // Sort by startedAt descending so new calls show up at the top
                list.sortByDescending { it.startedAt }
                trySend(list)
            }

            override fun onCancelled(error: DatabaseError) {
                close(error.toException())
            }
        }
        ref.addValueEventListener(listener)
        awaitClose { ref.removeEventListener(listener) }
    }

    /**
     * Returns a Flow of paginated and/or filtered call history.
     */
    fun getCallHistoryPaginatedAndFiltered(
        userId: String,
        query: String,
        limit: Int
    ): Flow<List<CallHistoryModel>> {
        return getCallHistory(userId).map { list ->
            val filtered = if (query.trim().isEmpty()) {
                list
            } else {
                val lowercaseQuery = query.lowercase().trim()
                list.filter {
                    it.callerName.lowercase().contains(lowercaseQuery) ||
                            it.receiverName.lowercase().contains(lowercaseQuery)
                }
            }
            filtered.take(limit)
        }
    }
}
