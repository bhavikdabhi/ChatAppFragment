package com.example.chatappfragment.voiceCalls.audio

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothHeadset
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import androidx.core.content.ContextCompat
import android.content.pm.PackageManager
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AudioRoutingManager @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val TAG = "AudioRoutingManager"

    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private var bluetoothHeadset: BluetoothHeadset? = null
    private var bluetoothAdapter: BluetoothAdapter? = null

    enum class AudioRoute {
        EARPIECE,
        SPEAKER,
        BLUETOOTH
    }

    interface AudioRouteListener {
        fun onAudioRouteChanged(activeRoute: AudioRoute, availableRoutes: Set<AudioRoute>)
    }

    private val listeners = mutableSetOf<AudioRouteListener>()
    private var activeRoute = AudioRoute.EARPIECE
    private var savedAudioMode = AudioManager.MODE_NORMAL
    private var savedIsSpeakerphoneOn = false
    private var audioFocusRequest: AudioFocusRequest? = null

    private val bluetoothProfileListener = object : BluetoothProfile.ServiceListener {
        override fun onServiceConnected(profile: Int, proxy: BluetoothProfile?) {
            if (profile == BluetoothProfile.HEADSET) {
                bluetoothHeadset = proxy as BluetoothHeadset
                Log.d(TAG, "Bluetooth Headset service connected")
                updateAudioRouteState()
            }
        }

        override fun onServiceDisconnected(profile: Int) {
            if (profile == BluetoothProfile.HEADSET) {
                bluetoothHeadset = null
                Log.d(TAG, "Bluetooth Headset service disconnected")
                updateAudioRouteState()
            }
        }
    }

    private val bluetoothReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val action = intent?.action
            if (action == BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED) {
                val state = intent.getIntExtra(BluetoothProfile.EXTRA_STATE, BluetoothProfile.STATE_DISCONNECTED)
                Log.d(TAG, "Bluetooth connection state changed: $state")
                updateAudioRouteState()
                if (state == BluetoothProfile.STATE_DISCONNECTED && activeRoute == AudioRoute.BLUETOOTH) {
                    // Fallback to earpiece or speaker
                    setAudioRoute(AudioRoute.SPEAKER)
                } else if (state == BluetoothProfile.STATE_CONNECTED) {
                    // Auto route to bluetooth headset
                    setAudioRoute(AudioRoute.BLUETOOTH)
                }
            } else if (action == AudioManager.ACTION_SCO_AUDIO_STATE_UPDATED) {
                val state = intent.getIntExtra(AudioManager.EXTRA_SCO_AUDIO_STATE, AudioManager.SCO_AUDIO_STATE_DISCONNECTED)
                Log.d(TAG, "Bluetooth SCO audio state updated: $state")
            }
        }
    }

    init {
        try {
            val bluetoothManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
            bluetoothAdapter = bluetoothManager?.adapter
            
            // Register receiver for bluetooth headset connection changes
            val filter = IntentFilter().apply {
                addAction(BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED)
                addAction(AudioManager.ACTION_SCO_AUDIO_STATE_UPDATED)
            }
            ContextCompat.registerReceiver(context, bluetoothReceiver, filter, ContextCompat.RECEIVER_EXPORTED)

            val hasPermission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                ContextCompat.checkSelfPermission(context, android.Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
            } else {
                true
            }
            if (hasPermission) {
                bluetoothAdapter?.getProfileProxy(context, bluetoothProfileListener, BluetoothProfile.HEADSET)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error initializing bluetooth in AudioRoutingManager: ${e.message}")
        }
    }

    fun addListener(listener: AudioRouteListener) {
        listeners.add(listener)
        listener.onAudioRouteChanged(activeRoute, getAvailableRoutes())
    }

    fun removeListener(listener: AudioRouteListener) {
        listeners.remove(listener)
    }

    fun startAudioSession() {
        Log.d(TAG, "Starting audio session for communication")
        
        // Save state before modifying
        savedAudioMode = audioManager.mode
        savedIsSpeakerphoneOn = audioManager.isSpeakerphoneOn

        // Request Audio Focus
        requestAudioFocus()

        // Configure for voice call communication
        audioManager.mode = AudioManager.MODE_IN_COMMUNICATION

        // Auto route to bluetooth if connected, otherwise default to Earpiece
        if (isBluetoothHeadsetConnected()) {
            setAudioRoute(AudioRoute.BLUETOOTH)
        } else {
            setAudioRoute(AudioRoute.EARPIECE)
        }
    }

    fun stopAudioSession() {
        Log.d(TAG, "Stopping audio session")
        
        // Disable bluetooth SCO if active
        if (audioManager.isBluetoothScoOn) {
            audioManager.stopBluetoothSco()
            audioManager.isBluetoothScoOn = false
        }

        // Restore original audio settings
        audioManager.mode = savedAudioMode
        audioManager.isSpeakerphoneOn = savedIsSpeakerphoneOn

        // Abandon Audio Focus
        abandonAudioFocus()
    }

    fun setAudioRoute(route: AudioRoute) {
        Log.d(TAG, "Setting audio route to: $route")
        
        val available = getAvailableRoutes()
        if (!available.contains(route)) {
            Log.w(TAG, "Requested route $route is not available. Available routes: $available")
            return
        }

        when (route) {
            AudioRoute.SPEAKER -> {
                stopBluetoothSco()
                audioManager.isSpeakerphoneOn = true
                activeRoute = AudioRoute.SPEAKER
            }
            AudioRoute.EARPIECE -> {
                stopBluetoothSco()
                audioManager.isSpeakerphoneOn = false
                activeRoute = AudioRoute.EARPIECE
            }
            AudioRoute.BLUETOOTH -> {
                audioManager.isSpeakerphoneOn = false
                startBluetoothSco()
                activeRoute = AudioRoute.BLUETOOTH
            }
        }
        notifyRouteChanged()
    }

    fun getActiveRoute(): AudioRoute = activeRoute

    fun getAvailableRoutes(): Set<AudioRoute> {
        val routes = mutableSetOf(AudioRoute.SPEAKER, AudioRoute.EARPIECE)
        if (isBluetoothHeadsetConnected()) {
            routes.add(AudioRoute.BLUETOOTH)
        }
        return routes
    }

    private fun isBluetoothHeadsetConnected(): Boolean {
        val hasPermission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(context, android.Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
        if (!hasPermission) {
            Log.w(TAG, "BLUETOOTH_CONNECT permission not granted")
            return false
        }
        try {
            if (bluetoothHeadset == null && bluetoothAdapter != null) {
                bluetoothAdapter?.getProfileProxy(context, bluetoothProfileListener, BluetoothProfile.HEADSET)
            }
            bluetoothHeadset?.let { headset ->
                val devices = headset.connectedDevices
                return devices.isNotEmpty()
            }
            return bluetoothAdapter?.getProfileConnectionState(BluetoothProfile.HEADSET) == BluetoothProfile.STATE_CONNECTED
        } catch (e: SecurityException) {
            Log.e(TAG, "SecurityException in isBluetoothHeadsetConnected: ${e.message}")
            return false
        } catch (e: Exception) {
            Log.e(TAG, "Exception in isBluetoothHeadsetConnected: ${e.message}")
            return false
        }
    }

    private fun startBluetoothSco() {
        try {
            if (!audioManager.isBluetoothScoOn) {
                audioManager.startBluetoothSco()
                audioManager.isBluetoothScoOn = true
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error starting bluetooth SCO: ${e.message}")
        }
    }

    private fun stopBluetoothSco() {
        try {
            if (audioManager.isBluetoothScoOn) {
                audioManager.stopBluetoothSco()
                audioManager.isBluetoothScoOn = false
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error stopping bluetooth SCO: ${e.message}")
        }
    }

    private fun requestAudioFocus() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            audioFocusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                .setAudioAttributes(
                    android.media.AudioAttributes.Builder()
                        .setUsage(android.media.AudioAttributes.USAGE_VOICE_COMMUNICATION)
                        .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                .setOnAudioFocusChangeListener { focusChange ->
                    Log.d(TAG, "Audio focus changed: $focusChange")
                }
                .build()
            audioFocusRequest?.let { audioManager.requestAudioFocus(it) }
        } else {
            @Suppress("DEPRECATION")
            audioManager.requestAudioFocus(
                { focusChange -> Log.d(TAG, "Audio focus changed (legacy): $focusChange") },
                AudioManager.STREAM_VOICE_CALL,
                AudioManager.AUDIOFOCUS_GAIN_TRANSIENT
            )
        }
    }

    private fun abandonAudioFocus() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            audioFocusRequest?.let { audioManager.abandonAudioFocusRequest(it) }
        } else {
            @Suppress("DEPRECATION")
            audioManager.abandonAudioFocus { }
        }
    }

    private fun updateAudioRouteState() {
        notifyRouteChanged()
    }

    private fun notifyRouteChanged() {
        val available = getAvailableRoutes()
        listeners.forEach { it.onAudioRouteChanged(activeRoute, available) }
    }

    fun destroy() {
        try {
            context.unregisterReceiver(bluetoothReceiver)
        } catch (e: Exception) {
            Log.e(TAG, "Error unregistering bluetooth receiver: ${e.message}")
        }
        try {
            val hasPermission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                ContextCompat.checkSelfPermission(context, android.Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
            } else {
                true
            }
            if (hasPermission) {
                bluetoothAdapter?.closeProfileProxy(BluetoothProfile.HEADSET, bluetoothHeadset)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error closing bluetooth profile proxy: ${e.message}")
        }
    }
}
