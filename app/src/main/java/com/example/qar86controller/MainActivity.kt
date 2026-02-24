package com.example.qar86controller

import android.annotation.SuppressLint
import android.bluetooth.*
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {

    private var bluetoothAdapter: BluetoothAdapter? = null
    private var hidDeviceProfile: BluetoothHidDevice? = null
    private var activeDevice: BluetoothDevice? = null
    private var isConnected = false // Tracks if we are currently linked

    private val PERMISSION_REQUEST_CODE = 101

    // HID Descriptor for a standard mouse
    private val mouseHidDescriptor = byteArrayOf(
        0x05.toByte(), 0x01.toByte(), 0x09.toByte(), 0x02.toByte(), 0xA1.toByte(), 0x01.toByte(),
        0x09.toByte(), 0x01.toByte(), 0xA1.toByte(), 0x00.toByte(), 0x05.toByte(), 0x09.toByte(),
        0x19.toByte(), 0x01.toByte(), 0x29.toByte(), 0x03.toByte(), 0x15.toByte(), 0x00.toByte(),
        0x25.toByte(), 0x01.toByte(), 0x95.toByte(), 0x03.toByte(), 0x75.toByte(), 0x01.toByte(),
        0x81.toByte(), 0x02.toByte(), 0x95.toByte(), 0x01.toByte(), 0x75.toByte(), 0x05.toByte(),
        0x81.toByte(), 0x03.toByte(), 0x05.toByte(), 0x01.toByte(), 0x09.toByte(), 0x30.toByte(),
        0x09.toByte(), 0x31.toByte(), 0x15.toByte(), 0x81.toByte(), 0x25.toByte(), 0x7F.toByte(),
        0x75.toByte(), 0x08.toByte(), 0x95.toByte(), 0x02.toByte(), 0x81.toByte(), 0x06.toByte(),
        0x09.toByte(), 0x38.toByte(), 0x15.toByte(), 0x81.toByte(), 0x25.toByte(), 0x7F.toByte(),
        0x75.toByte(), 0x08.toByte(), 0x95.toByte(), 0x01.toByte(), 0x81.toByte(), 0x06.toByte(),
        0xC0.toByte(), 0xC0.toByte()
    )

    @SuppressLint("ClickableViewAccessibility")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        checkAndRequestPermissions()
        setContentView(R.layout.activity_main)

        // Immersive Mode
        window.decorView.systemUiVisibility = (android.view.View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                or android.view.View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                or android.view.View.SYSTEM_UI_FLAG_FULLSCREEN)

        val btnConnect = findViewById<Button>(R.id.btnConnect)
        val tvStatus = findViewById<TextView>(R.id.tvStatus)
        val trackpad = findViewById<android.view.View>(R.id.trackpadView)

        val bluetoothManager = getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
        bluetoothAdapter = bluetoothManager.adapter
        bluetoothAdapter?.getProfileProxy(this, profileListener, BluetoothProfile.HID_DEVICE)

        // --- BUTTON TOGGLE LOGIC ---
        btnConnect.setOnClickListener {
            if (!isConnected) {
                tvStatus.text = "Attempting Handshake..."
                connectToPairedDevice()
            } else {
                tvStatus.text = "Disconnecting..."
                activeDevice?.let { device ->
                    hidDeviceProfile?.disconnect(device)
                }
            }
        }

        // --- TRACKPAD LOGIC ---
        var previousX = 0f
        var previousY = 0f
        var isMoving = false

        trackpad.setOnTouchListener { _, event ->
            when (event.action) {
                android.view.MotionEvent.ACTION_DOWN -> {
                    previousX = event.x
                    previousY = event.y
                    isMoving = false
                }
                android.view.MotionEvent.ACTION_MOVE -> {
                    val dx = ((event.x - previousX) * 0.8f).toInt().coerceIn(-127, 127).toByte()
                    val dy = ((event.y - previousY) * 0.8f).toInt().coerceIn(-127, 127).toByte()

                    if (Math.abs(dx.toInt()) > 1 || Math.abs(dy.toInt()) > 1) isMoving = true

                    sendMouseReport(0x00, dx, dy)
                    previousX = event.x
                    previousY = event.y
                }
                android.view.MotionEvent.ACTION_UP -> {
                    if (!isMoving) {
                        trackpad.performHapticFeedback(android.view.HapticFeedbackConstants.CONTEXT_CLICK)
                        sendMouseReport(0x01, 0, 0)
                        trackpad.postDelayed({ sendMouseReport(0x00, 0, 0) }, 50)
                    }
                }
            }
            true
        }
    }

    private val profileListener = object : BluetoothProfile.ServiceListener {
        override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
            hidDeviceProfile = proxy as BluetoothHidDevice
            registerApp()
        }
        override fun onServiceDisconnected(profile: Int) {
            hidDeviceProfile = null
        }
    }

    @SuppressLint("MissingPermission")
    private fun registerApp() {
        val sdp = BluetoothHidDeviceAppSdpSettings("QAR86 Remote", "Mouse", "Eddy", BluetoothHidDevice.SUBCLASS1_MOUSE, mouseHidDescriptor)
        hidDeviceProfile?.registerApp(sdp, null, null, Executors.newSingleThreadExecutor(), object : BluetoothHidDevice.Callback() {
            override fun onAppStatusChanged(pluggedDevice: BluetoothDevice?, registered: Boolean) {
                runOnUiThread {
                    val tvStatus = findViewById<TextView>(R.id.tvStatus)
                    tvStatus.text = if (registered) "Ready: Tap Connect" else "HID Fail: Restart BT"
                    tvStatus.setTextColor(if (registered) android.graphics.Color.GREEN else android.graphics.Color.RED)
                }
            }

            override fun onConnectionStateChanged(device: BluetoothDevice?, state: Int) {
                runOnUiThread {
                    val tvStatus = findViewById<TextView>(R.id.tvStatus)
                    val btnConnect = findViewById<Button>(R.id.btnConnect)

                    if (state == BluetoothProfile.STATE_CONNECTED) {
                        isConnected = true
                        activeDevice = device
                        tvStatus.text = "CONNECTED TO MONITOR"
                        tvStatus.setTextColor(android.graphics.Color.CYAN)

                        // Change Button UI for Disconnect
                        btnConnect.text = "Disconnect from QAR86"
                        btnConnect.backgroundTintList = android.content.res.ColorStateList.valueOf(android.graphics.Color.DKGRAY)
                    } else if (state == BluetoothProfile.STATE_DISCONNECTED) {
                        isConnected = false
                        activeDevice = null
                        tvStatus.text = "Ready: Tap Connect"
                        tvStatus.setTextColor(android.graphics.Color.GREEN)

                        // Change Button UI back to Connect
                        btnConnect.text = "Connect to QAR86"
                        btnConnect.backgroundTintList = android.content.res.ColorStateList.valueOf(android.graphics.Color.parseColor("#FF4081"))
                    }
                }
            }
        })
    }

    @SuppressLint("MissingPermission")
    private fun connectToPairedDevice() {
        val paired = bluetoothAdapter?.bondedDevices
        paired?.forEach { device ->
            if (device.name?.contains("RAON", ignoreCase = true) == true ||
                device.name?.contains("QAR86", ignoreCase = true) == true) {
                activeDevice = device
                hidDeviceProfile?.connect(device)
                return
            }
        }
        findViewById<TextView>(R.id.tvStatus).text = "No 'RAON' device found in Bluetooth list"
    }

    @SuppressLint("MissingPermission")
    private fun sendMouseReport(buttons: Byte, dx: Byte, dy: Byte) {
        if (activeDevice != null && hidDeviceProfile != null) {
            hidDeviceProfile?.sendReport(activeDevice, 0, byteArrayOf(buttons, dx, dy, 0x00))
        }
    }
    private fun checkAndRequestPermissions() {
        val perms = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            arrayOf(android.Manifest.permission.BLUETOOTH_SCAN, android.Manifest.permission.BLUETOOTH_CONNECT, android.Manifest.permission.BLUETOOTH_ADVERTISE)
        } else {
            arrayOf(android.Manifest.permission.ACCESS_FINE_LOCATION)
        }
        val missing = perms.filter { ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isNotEmpty()) ActivityCompat.requestPermissions(this, missing.toTypedArray(), PERMISSION_REQUEST_CODE)
    }
}