package com.example.chatappfragment.Activity

import android.graphics.Color
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.example.chatappfragment.R
import com.example.chatappfragment.databinding.ActivityReceiverProfileBinding
import com.google.android.material.appbar.AppBarLayout
import androidx.core.view.WindowCompat
import android.animation.ArgbEvaluator
import kotlin.math.abs

class ReceiverProfileActivity : AppCompatActivity() {

    private lateinit var binding: ActivityReceiverProfileBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityReceiverProfileBinding.inflate(layoutInflater)
        setContentView(binding.root)

        // Setup Toolbar
        setSupportActionBar(binding.toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        supportActionBar?.setDisplayShowTitleEnabled(false) // We use our own title
        binding.toolbar.setNavigationOnClickListener { onBackPressedDispatcher.onBackPressed() }

        val receiverName = intent.getStringExtra("receiver_name") ?: "User Name"
        binding.tvName.text = receiverName
        binding.tvNameSmall.text = receiverName

        setupAnimation()
        setupDummyData()
    }

    @Suppress("DEPRECATION")
    private fun setupAnimation() {
        // WhatsApp style collapsing animation logic
        binding.appBarLayout.addOnOffsetChangedListener(AppBarLayout.OnOffsetChangedListener { appBarLayout, verticalOffset ->
            val totalScrollRange = appBarLayout.totalScrollRange
            val percentage = abs(verticalOffset).toFloat() / totalScrollRange.toFloat()

            // 1. Crossfade between large profile info and small profile info in toolbar
            // When percentage is close to 1, we show the small one, hide the large one
            
            // Large items fade out faster (e.g. at 50% scroll)
            val largeAlpha = 1f - (percentage * 2f).coerceIn(0f, 1f)
            binding.profileInfoContainer.alpha = largeAlpha
            // Disable clicks if invisible
            binding.profileInfoContainer.visibility = if (largeAlpha > 0) View.VISIBLE else View.INVISIBLE
            
            // Small items fade in near the end (e.g. from 80% to 100% scroll)
            val smallAlpha = ((percentage - 0.8f) * 5f).coerceIn(0f, 1f)
            binding.collapsedProfileLayout.alpha = smallAlpha

            // 2. Parallax scaling/translating for the image (optional addition for extra smoothness)
            // The CoordinatorLayout parallax handles the position, we just scale it down slightly before it fades out
            val scale = 1f - (percentage * 0.5f).coerceIn(0f, 0.5f)
            binding.ivProfile.scaleX = scale
            binding.ivProfile.scaleY = scale

            // 3. Update Status Bar Color based on collapse state
            val expandedColor = getColor(R.color.wa_search_bg)
            val collapsedColor = getColor(R.color.whatsapp_green)
            
            // Smoothly interpolate between the expanded color and collapsed color
            val argbEvaluator = ArgbEvaluator()
            val color = argbEvaluator.evaluate(percentage, expandedColor, collapsedColor) as Int
            window.statusBarColor = color

            // Change status bar text color (dark icons for light bg, light icons for dark bg)
            val windowInsetsController = WindowCompat.getInsetsController(window, window.decorView)
            if (percentage > 0.5f) {
                // Closer to whatsapp_green (Dark Background) -> Light Icons
                windowInsetsController.isAppearanceLightStatusBars = false
            } else {
                // Closer to wa_search_bg (Light Background) -> Dark Icons
                windowInsetsController.isAppearanceLightStatusBars = true
            }
        })
    }

    private fun setupDummyData() {
        // Setup Media RecyclerView
        binding.rvMedia.layoutManager = LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false)
        binding.rvMedia.adapter = MediaAdapter(listOf(1, 2, 3, 4, 5))

        // Setup Common Groups RecyclerView
        binding.rvCommonGroups.layoutManager = LinearLayoutManager(this)
        binding.rvCommonGroups.adapter = CommonGroupsAdapter(listOf("Family Group", "Friends Hangout"))
    }

    // --- Simple Inner Adapters for Dummy Data ---
    
    inner class MediaAdapter(private val items: List<Int>) : RecyclerView.Adapter<MediaAdapter.ViewHolder>() {
        inner class ViewHolder(view: View) : RecyclerView.ViewHolder(view)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
            val view = LayoutInflater.from(parent.context).inflate(R.layout.item_media_preview, parent, false)
            return ViewHolder(view)
        }

        override fun onBindViewHolder(holder: ViewHolder, position: Int) {
            // Set dummy colors or images here
        }

        override fun getItemCount() = items.size
    }

    inner class CommonGroupsAdapter(private val groups: List<String>) : RecyclerView.Adapter<CommonGroupsAdapter.ViewHolder>() {
        inner class ViewHolder(view: View) : RecyclerView.ViewHolder(view) {
            val tvName: TextView = view.findViewById(R.id.tvGroupName)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
            val view = LayoutInflater.from(parent.context).inflate(R.layout.item_common_group_profile, parent, false)
            return ViewHolder(view)
        }

        override fun onBindViewHolder(holder: ViewHolder, position: Int) {
            holder.tvName.text = groups[position]
        }

        override fun getItemCount() = groups.size
    }
}
