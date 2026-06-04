package com.example.chatappfragment.voiceCalls.repository

import com.example.chatappfragment.voiceCalls._bean.CallHistoryModel
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.DatabaseReference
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
     * calls/{callId} and indexes them under user_calls/{userId}/{callId}.
     */
    fun insertCallHistory(callerHistory: CallHistoryModel, receiverHistory: CallHistoryModel) {
        val callsRef = firebaseDatabase.getReference("calls")
        val userCallsRef = firebaseDatabase.getReference("user_calls")
        val usersRef = firebaseDatabase.getReference("Users")
        
        // Write call details
        callsRef.child(callerHistory.callId).setValue(callerHistory)

        val callerId = callerHistory.callerId
        val receiverId = receiverHistory.receiverId

        fun writeIndices(callerUnique: String, receiverUnique: String) {
            userCallsRef.child(callerUnique).child(callerHistory.callId).setValue(callerHistory.startedAt)
            userCallsRef.child(receiverUnique).child(receiverHistory.callId).setValue(receiverHistory.startedAt)
        }

        if (callerHistory.callerUniqueId.isNotEmpty() && receiverHistory.receiverUniqueId.isNotEmpty()) {
            writeIndices(callerHistory.callerUniqueId, receiverHistory.receiverUniqueId)
        } else {
            // Retrieve caller uniqueId
            usersRef.child(callerId).child("uniqueId").addListenerForSingleValueEvent(object : ValueEventListener {
                override fun onDataChange(callerSnap: DataSnapshot) {
                    val callerUnique = callerSnap.value?.toString() ?: callerId
                    // Retrieve receiver uniqueId
                    usersRef.child(receiverId).child("uniqueId").addListenerForSingleValueEvent(object : ValueEventListener {
                        override fun onDataChange(receiverSnap: DataSnapshot) {
                            val receiverUnique = receiverSnap.value?.toString() ?: receiverId
                            writeIndices(callerUnique, receiverUnique)
                        }
                        override fun onCancelled(error: DatabaseError) {
                            writeIndices(callerUnique, receiverId)
                        }
                    })
                }
                override fun onCancelled(error: DatabaseError) {
                    writeIndices(callerId, receiverId)
                }
            })
        }
    }

    /**
     * Listens to the call history of a user in real-time.
     */
    fun getCallHistory(userId: String): Flow<List<CallHistoryModel>> = callbackFlow {
        val database = FirebaseDatabase.getInstance()
        val usersRef = database.getReference("Users")
        val callsRef = database.getReference("calls")
        
        var userCallsRef: DatabaseReference? = null
        var listener: ValueEventListener? = null

        usersRef.child(userId).child("uniqueId").addListenerForSingleValueEvent(object : ValueEventListener {
            override fun onDataChange(userSnap: DataSnapshot) {
                val uniqueId = userSnap.value?.toString() ?: userId
                val ref = database.getReference("user_calls").child(uniqueId)
                userCallsRef = ref

                val lst = object : ValueEventListener {
                    override fun onDataChange(snapshot: DataSnapshot) {
                        val list = mutableListOf<CallHistoryModel>()
                        val childrenCount = snapshot.childrenCount
                        if (childrenCount == 0L) {
                            trySend(emptyList())
                            return
                        }
                        
                        var loadedCount = 0L
                        for (child in snapshot.children) {
                            val callId = child.key ?: continue
                            callsRef.child(callId).addListenerForSingleValueEvent(object : ValueEventListener {
                                override fun onDataChange(callSnapshot: DataSnapshot) {
                                    val model = callSnapshot.getValue(CallHistoryModel::class.java)
                                    if (model != null) {
                                        list.add(model)
                                    }
                                    loadedCount++
                                    if (loadedCount >= childrenCount) {
                                        list.sortByDescending { it.startedAt }
                                        trySend(list)
                                    }
                                }

                                override fun onCancelled(error: DatabaseError) {
                                    loadedCount++
                                    if (loadedCount >= childrenCount) {
                                        list.sortByDescending { it.startedAt }
                                        trySend(list)
                                    }
                                }
                            })
                        }
                    }

                    override fun onCancelled(error: DatabaseError) {
                        close(error.toException())
                    }
                }
                listener = lst
                ref.addValueEventListener(lst)
            }

            override fun onCancelled(error: DatabaseError) {
                trySend(emptyList())
            }
        })

        awaitClose {
            val ref = userCallsRef
            val lst = listener
            if (ref != null && lst != null) {
                ref.removeEventListener(lst)
            }
        }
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
