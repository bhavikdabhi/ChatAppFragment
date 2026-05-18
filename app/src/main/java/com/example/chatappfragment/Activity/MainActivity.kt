package com.example.chatappfragment.Activity

import android.content.Intent
import android.os.Bundle
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.fragment.app.Fragment
import com.example.chatappfragment.Fragment.CallFragment
import com.example.chatappfragment.Fragment.ChatFragment
import com.example.chatappfragment.Fragment.CommunityFragment
import com.example.chatappfragment.Fragment.StatusFragment
import com.example.chatappfragment.R
import com.example.chatappfragment.databinding.ActivityMainBinding
import com.google.firebase.auth.FirebaseAuth


class MainActivity : AppCompatActivity() {

    private lateinit var binding : ActivityMainBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)


        val auth = FirebaseAuth.getInstance()
        if (auth.currentUser == null) {
            startActivity(Intent(this, LoginActivity::class.java))
            finish()
            return
        }

        replaceFragment(ChatFragment())

        binding.bottomNavigationView.setOnItemSelectedListener { menuItem ->
            when(menuItem.itemId){
                R.id.BottomChat -> {
                    replaceFragment(ChatFragment())
                    true
                }
                R.id.BottomStatus -> {
                    replaceFragment(StatusFragment())
                    true
                }
                R.id.BottomCommu -> {
                    replaceFragment(CommunityFragment())
                    true
                }
                R.id.BottomCall -> {
                    replaceFragment(CallFragment())
                    true
                }
                else -> false
            }
        }

    }
    private fun replaceFragment(fragment: Fragment){
        supportFragmentManager.beginTransaction().replace(R.id.fragment_container, fragment).commit()

    }
}