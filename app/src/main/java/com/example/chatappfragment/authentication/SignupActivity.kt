package com.example.chatappfragment.authentication

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.example.chatappfragment.mainActivity.MainActivity
import com.example.chatappfragment.databinding.ActivitySignupBinding
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.DatabaseReference
import com.google.firebase.database.ValueEventListener
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError

class SignupActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySignupBinding
    private lateinit var auth: FirebaseAuth

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySignupBinding.inflate(layoutInflater)
        setContentView(binding.root)

        auth = FirebaseAuth.getInstance()

        binding.btnSignup.setOnClickListener {
            val name = binding.etName.text.toString()
            val mobile = binding.etMobile.text.toString()
            val email = binding.etEmail.text.toString()
            val password = binding.etPassword.text.toString()

            if (name.isEmpty() || email.isEmpty() || password.isEmpty() || mobile.isEmpty()) {
                Toast.makeText(this, "Please fill all fields", Toast.LENGTH_SHORT).show()
            } else {
                auth.createUserWithEmailAndPassword(email, password)
                    .addOnCompleteListener { task ->
                        if (task.isSuccessful) {
                            val uid = auth.currentUser?.uid
                            saveUserToDatabase(name, mobile, email, uid!!)
                        } else {
                            Toast.makeText(this, "Error: ${task.exception?.message}", Toast.LENGTH_SHORT).show()
                        }
                    }
            }
        }

        binding.tvLoginLink.setOnClickListener {
            startActivity(Intent(this, LoginActivity::class.java))
        }
    }

    private fun saveUserToDatabase(name: String, mobile: String, email: String, uid: String) {
        val database = FirebaseDatabase.getInstance().getReference("Users")
        val uniqueIdsRef = FirebaseDatabase.getInstance().getReference("unique_ids")

        generateUniqueId(uniqueIdsRef) { uniqueId ->
            val userMap = mapOf(
                "name" to name,
                "mobile" to mobile,
                "email" to email,
                "uid" to uid,
                "uniqueId" to uniqueId,
                "imageUrl" to ""
            )

            database.child(uid).setValue(userMap).addOnSuccessListener {
                uniqueIdsRef.child(uniqueId).setValue(mapOf("uid" to uid, "isOnline" to "true")).addOnSuccessListener {
                    val intent = Intent(this, MainActivity::class.java)
                    intent.flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
                    startActivity(intent)
                    finish()
                }
            }
        }
    }

    private fun generateUniqueId(
        uniqueIdsRef: DatabaseReference,
        onComplete: (String) -> Unit
    ) {
        val uniqueId = "_" + (10000000..99999999).random().toString()
        uniqueIdsRef.child(uniqueId).addListenerForSingleValueEvent(object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                if (snapshot.exists()) {
                    generateUniqueId(uniqueIdsRef, onComplete)
                } else {
                    onComplete(uniqueId)
                }
            }

            override fun onCancelled(error: DatabaseError) {
                onComplete(uniqueId)
            }
        })
    }
}