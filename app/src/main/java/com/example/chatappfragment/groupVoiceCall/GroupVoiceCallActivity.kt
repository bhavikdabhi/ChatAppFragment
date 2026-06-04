package com.example.chatappfragment.groupVoiceCall

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Bundle
import android.util.Log
import android.view.View
import android.widget.Toast
import androidx.activity.viewModels
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.GridLayoutManager
import com.example.chatappfragment.R
import com.example.chatappfragment.databinding.ActivityGroupVoiceCallBinding
import com.example.chatappfragment.groupVoiceCall.adapter.GroupCallParticipantsAdapter
import com.example.chatappfragment.voiceCalls.audio.AudioRoutingManager
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import javax.inject.Inject

@AndroidEntryPoint
class GroupVoiceCallActivity : AppCompatActivity() {
    private val TAG = "GroupVoiceCallActivity"
    private val RECORD_AUDIO_PERMISSION_REQUEST = 303

    private lateinit var binding: ActivityGroupVoiceCallBinding
    private val viewModel: GroupVoiceCallViewModel by viewModels()
    private lateinit var adapter: GroupCallParticipantsAdapter

    @Inject
    lateinit var audioRoutingManager: AudioRoutingManager

    private val serviceReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                GroupCallForegroundService.ACTION_STATE_CHANGED -> {
                    val muted = intent.getBooleanExtra(GroupCallForegroundService.EXTRA_MUTED, false)
                    
                    if (muted != viewModel.isMuted.value) {
                        viewModel.toggleMute()
                    }
                    val speaker = intent.getBooleanExtra(GroupCallForegroundService.EXTRA_SPEAKER, false)
                    val route = if (speaker) AudioRoutingManager.AudioRoute.SPEAKER else AudioRoutingManager.AudioRoute.EARPIECE
                    viewModel.toggleSpeaker(route)
                }
                GroupCallForegroundService.ACTION_FINISH_CALL -> {
                    Log.d(TAG, "Finish call broadcast received from service")
                    finishCall()
                }
            }
        }
    }

    private val audioRouteListener = object : AudioRoutingManager.AudioRouteListener {
        override fun onAudioRouteChanged(
            activeRoute: AudioRoutingManager.AudioRoute,
            availableRoutes: Set<AudioRoutingManager.AudioRoute>
        ) {
            updateAudioRouteIcon(activeRoute)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityGroupVoiceCallBinding.inflate(layoutInflater)
        setContentView(binding.root)

        val filter = IntentFilter().apply {
            addAction(GroupCallForegroundService.ACTION_STATE_CHANGED)
            addAction(GroupCallForegroundService.ACTION_FINISH_CALL)
        }
        ContextCompat.registerReceiver(this, serviceReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)

        setupRecyclerView()

        if (checkAudioPermission()) {
            setupCallFlow()
        } else {
            requestAudioPermission()
        }
    }

    private fun setupRecyclerView() {
        adapter = GroupCallParticipantsAdapter()
        binding.rvParticipants.layoutManager = GridLayoutManager(this, 2)
        binding.rvParticipants.adapter = adapter
    }

    private fun checkAudioPermission(): Boolean {
        val audioGranted = ContextCompat.checkSelfPermission(
            this,
            android.Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED

        val bluetoothGranted = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(
                this,
                android.Manifest.permission.BLUETOOTH_CONNECT
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }

        return audioGranted && bluetoothGranted
    }

    private fun requestAudioPermission() {
        val permissions = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
            arrayOf(
                android.Manifest.permission.RECORD_AUDIO,
                android.Manifest.permission.BLUETOOTH_CONNECT
            )
        } else {
            arrayOf(android.Manifest.permission.RECORD_AUDIO)
        }
        ActivityCompat.requestPermissions(
            this,
            permissions,
            RECORD_AUDIO_PERMISSION_REQUEST
        )
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == RECORD_AUDIO_PERMISSION_REQUEST) {
            val audioIndex = permissions.indexOf(android.Manifest.permission.RECORD_AUDIO)
            if (audioIndex != -1 && grantResults.size > audioIndex && grantResults[audioIndex] == PackageManager.PERMISSION_GRANTED) {
                setupCallFlow()
            } else {
                Toast.makeText(this, "Microphone permission required for calling", Toast.LENGTH_LONG).show()
                finish()
            }
        }
    }

    private fun setupCallFlow() {
        val groupId = intent.getStringExtra("group_id") ?: ""
        val groupName = intent.getStringExtra("group_name") ?: "Group Call"
        val groupCallId = intent.getStringExtra("group_call_id")
        val callerId = intent.getStringExtra("caller_id") ?: ""
        val callerName = intent.getStringExtra("caller_name") ?: ""
        
        binding.tvGroupName.text = groupName
        viewModel.joinGroupCall(groupId, groupName, groupCallId, callerId, callerName)

        // Start Ongoing Call Foreground Service for Group Call
        GroupCallForegroundService.start(this, groupName, viewModel.groupId)

        audioRoutingManager.addListener(audioRouteListener)

        setupUIListeners()
        observeViewModel()
    }

    private fun setupUIListeners() {
        binding.btnEndCall.setOnClickListener {
            viewModel.endCall()
            finishCall()
        }

        binding.btnMute.setOnClickListener {
            viewModel.toggleMute()
        }

        binding.btnSpeaker.setOnClickListener {
            val currentRoute = audioRoutingManager.getActiveRoute()
            if (currentRoute == AudioRoutingManager.AudioRoute.SPEAKER) {
                audioRoutingManager.setAudioRoute(AudioRoutingManager.AudioRoute.EARPIECE)
                viewModel.toggleSpeaker(AudioRoutingManager.AudioRoute.EARPIECE)
            } else {
                audioRoutingManager.setAudioRoute(AudioRoutingManager.AudioRoute.SPEAKER)
                viewModel.toggleSpeaker(AudioRoutingManager.AudioRoute.SPEAKER)
            }
        }

        binding.btnAudioRoute.setOnClickListener {
            showAudioRouteSelector()
        }
    }

    private fun observeViewModel() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    viewModel.callState.collect { state ->
                        updateCallStateUI(state)
                    }
                }
                launch {
                    viewModel.duration.collect { seconds ->
                        binding.tvDuration.text = formatDuration(seconds)
                    }
                }
                launch {
                    viewModel.isMuted.collect { muted ->
                        if (muted) {
                            binding.btnMute.setBackgroundTintList(ContextCompat.getColorStateList(this@GroupVoiceCallActivity, R.color.white))
                            binding.btnMute.setColorFilter(ContextCompat.getColor(this@GroupVoiceCallActivity, R.color.black))
                            binding.btnMute.setImageResource(R.drawable.ic_mic_off)
                        } else {
                            binding.btnMute.setBackgroundTintList(ContextCompat.getColorStateList(this@GroupVoiceCallActivity, R.color.wa_bottom_bar_bg))
                            binding.btnMute.setColorFilter(ContextCompat.getColor(this@GroupVoiceCallActivity, R.color.white))
                            binding.btnMute.setImageResource(R.drawable.ic_mic_on)
                        }
                    }
                }
                launch {
                    viewModel.isSpeakerOn.collect { speakerOn ->
                        if (speakerOn) {
                            binding.btnSpeaker.setBackgroundTintList(ContextCompat.getColorStateList(this@GroupVoiceCallActivity, R.color.white))
                            binding.btnSpeaker.setColorFilter(ContextCompat.getColor(this@GroupVoiceCallActivity, R.color.black))
                            binding.btnSpeaker.setImageResource(R.drawable.ic_speaker_on)
                        } else {
                            binding.btnSpeaker.setBackgroundTintList(ContextCompat.getColorStateList(this@GroupVoiceCallActivity, R.color.wa_bottom_bar_bg))
                            binding.btnSpeaker.setColorFilter(ContextCompat.getColor(this@GroupVoiceCallActivity, R.color.white))
                            binding.btnSpeaker.setImageResource(R.drawable.ic_speaker_off)
                        }
                    }
                }
                launch {
                    viewModel.participants.collect { list ->
                        adapter.updateList(list)
                        val layoutManager = binding.rvParticipants.layoutManager as? GridLayoutManager
                        if (layoutManager != null) {
                            val targetSpan = if (list.size <= 2) 1 else 2
                            if (layoutManager.spanCount != targetSpan) {
                                layoutManager.spanCount = targetSpan
                                adapter.notifyDataSetChanged()
                            }
                        }
                    }
                }
            }
        }
    }

    private fun updateCallStateUI(state: String) {
        binding.tvCallState.text = when (state) {
            "connecting" -> "Connecting..."
            "ringing" -> "Ringing..."
            "connected" -> {
                binding.tvDuration.visibility = View.VISIBLE
                "Active Call"
            }
            "ended" -> {
                finishCall()
                "Call Ended"
            }
            else -> state
        }
    }

    private fun showAudioRouteSelector() {
        val routes = audioRoutingManager.getAvailableRoutes().toList()
        val routeNames = routes.map {
            when (it) {
                AudioRoutingManager.AudioRoute.SPEAKER -> "Speaker"
                AudioRoutingManager.AudioRoute.EARPIECE -> "Earpiece"
                AudioRoutingManager.AudioRoute.BLUETOOTH -> "Bluetooth Headset"
            }
        }.toTypedArray()

        AlertDialog.Builder(this)
            .setTitle("Select Audio Output")
            .setItems(routeNames) { _, which ->
                val selectedRoute = routes[which]
                audioRoutingManager.setAudioRoute(selectedRoute)
                viewModel.toggleSpeaker(selectedRoute)
            }
            .show()
    }

    private fun updateAudioRouteIcon(activeRoute: AudioRoutingManager.AudioRoute) {
        val iconRes = when (activeRoute) {
            AudioRoutingManager.AudioRoute.SPEAKER -> R.drawable.ic_speaker_on
            AudioRoutingManager.AudioRoute.EARPIECE -> R.drawable.ic_speaker_off
            AudioRoutingManager.AudioRoute.BLUETOOTH -> R.drawable.ic_audio_route
        }
        binding.btnAudioRoute.setImageResource(iconRes)
    }

    private fun formatDuration(seconds: Long): String {
        val minutes = seconds / 60
        val remainingSeconds = seconds % 60
        return String.format("%02d:%02d", minutes, remainingSeconds)
    }

    private fun finishCall() {
        audioRoutingManager.removeListener(audioRouteListener)
        GroupCallForegroundService.stop(this)
        finish()
    }

    override fun onDestroy() {
        try {
            unregisterReceiver(serviceReceiver)
        } catch (e: Exception) {}
        audioRoutingManager.removeListener(audioRouteListener)
        super.onDestroy()
    }
}
