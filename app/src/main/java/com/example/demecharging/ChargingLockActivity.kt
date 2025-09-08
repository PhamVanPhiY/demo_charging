package com.example.demecharging

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.WindowManager
import android.view.animation.LinearInterpolator
import android.widget.ImageView
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.bumptech.glide.Glide

class ChargingLockActivity : Activity() {

    private lateinit var batteryReceiver: BroadcastReceiver
    private var chargingAnimation: ObjectAnimator? = null
    private var batteryLevel = 0
    private var isCharging = false

    // Views
    private lateinit var chargingGif: ImageView

    private lateinit var rootView: View

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Thiết lập để hiển thị trên lock screen
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                        WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON or
                        WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD
            )
        }

        // Thiết lập full screen
        window.addFlags(
            WindowManager.LayoutParams.FLAG_FULLSCREEN or
                    WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
        )

        setContentView(R.layout.charging_overlay_layout)

        initViews()
        setupBatteryReceiver()
        registerBatteryReceiver()
        getBatteryInfo()
        updateBatteryDisplay()
        loadChargingGif() // Load GIF thay vì animation

        // Cho phép đóng bằng cách chạm vào màn hình
        rootView.setOnClickListener {
            finishAndRemoveTask()
        }
    }

    private fun initViews() {
        rootView = findViewById(R.id.charging_overlay_root)
        chargingGif = findViewById(R.id.charging_gif)
    }

    private fun loadChargingGif() {
        try {
            chargingGif.visibility = View.VISIBLE

            // Sử dụng Glide để load GIF từ drawable
            Glide.with(this)
                .asGif()    
                .load(R.drawable.test) // GIF trong drawable
                .into(chargingGif)

            // Animation cho text "Đang sạc..."

        } catch (e: Exception) {
            e.printStackTrace()
            // Fallback về icon tĩnh nếu không load được GIF
            chargingGif.visibility = View.GONE
        }
    }

    private fun setupBatteryReceiver() {
        batteryReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                when (intent?.action) {
                    Intent.ACTION_BATTERY_CHANGED -> {
                        handleBatteryChanged(intent)
                    }
                    Intent.ACTION_POWER_DISCONNECTED -> {
                        // Đóng activity khi rút sạc
                        finishAndRemoveTask()
                    }
                }
            }
        }
    }

    private fun registerBatteryReceiver() {
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_BATTERY_CHANGED)
            addAction(Intent.ACTION_POWER_DISCONNECTED)
        }

        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(batteryReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(batteryReceiver, filter)
        }
    }

    private fun handleBatteryChanged(intent: Intent) {
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
        val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)

        if (level >= 0 && scale > 0) {
            batteryLevel = (level * 100 / scale)
        }

        isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
                status == BatteryManager.BATTERY_STATUS_FULL

        // Đóng activity nếu không còn sạc
        if (!isCharging) {
            finishAndRemoveTask()
        } else {
            updateBatteryDisplay()
        }
    }

    private fun getBatteryInfo() {
        val batteryIntent = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        batteryIntent?.let { handleBatteryChanged(it) }
    }

    private fun updateBatteryDisplay() {
        try {
            // Cập nhật thanh pin
            val progress = batteryLevel.toFloat() / 100f
            // Thay đổi màu sắc dựa trên mức pin
            val color = when {
                batteryLevel <= 20 -> ContextCompat.getColor(this, android.R.color.holo_red_light)
                batteryLevel <= 50 -> ContextCompat.getColor(this, android.R.color.holo_orange_light)
                else -> ContextCompat.getColor(this, android.R.color.holo_green_light)
            }

        } catch (e: Exception) {
            e.printStackTrace()
        }
    }



    private fun stopChargingAnimation() {
        try {
            chargingAnimation?.cancel()
            chargingAnimation = null
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        try {
            unregisterReceiver(batteryReceiver)
        } catch (e: Exception) {
            e.printStackTrace()
        }
        stopChargingAnimation()

        // Clear Glide để giải phóng memory
        try {
            Glide.with(this).clear(chargingGif)
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    override fun onBackPressed() {
        // Ngăn người dùng quay lại bằng nút back
        finishAndRemoveTask()
    }
}