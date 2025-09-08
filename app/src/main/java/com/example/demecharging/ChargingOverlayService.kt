package com.example.demecharging

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.PixelFormat
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.WindowManager
import android.view.animation.LinearInterpolator
import android.widget.ImageView
import android.widget.TextView
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.bumptech.glide.Glide

class ChargingOverlayService : Service() {

    companion object {
        var isRunning = false
        private const val NOTIFICATION_ID = 1001
        private const val CHANNEL_ID = "ChargingOverlayChannel"
    }

    private lateinit var windowManager: WindowManager
    private var overlayView: View? = null
    private lateinit var batteryReceiver: BroadcastReceiver
    private var chargingAnimation: ObjectAnimator? = null
    private var batteryLevel = 0
    private var isCharging = false
    private lateinit var powerManager: PowerManager
    private var wakeLock: PowerManager.WakeLock? = null

    // Views

    private lateinit var chargingGif: ImageView


    override fun onCreate() {
        super.onCreate()
        isRunning = true

        // Kiểm tra quyền ngay khi tạo service
        if (!EnhancedOverlayPermissionManager.hasOverlayPermission(this)) {
            showPermissionRequiredNotification()
            stopSelf()
            return
        }

        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager
        createNotificationChannel()
        setupBatteryReceiver()
        registerBatteryReceiver()
        startPermissionWatcher() // Bắt đầu theo dõi quyền

        // Bắt đầu service như foreground service
        startForeground(NOTIFICATION_ID, createNotification())
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        getBatteryInfo()
        // Trả về START_STICKY để service tự động khởi động lại nếu bị kill
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Charging Overlay Service",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Dịch vụ hiển thị overlay khi sạc pin"
                setShowBadge(false)
            }

            val notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            notificationManager.createNotificationChannel(channel)
        }
    }

    private fun createNotification(): Notification {
        val intent = Intent(this, MainActivity::class.java)
        val pendingIntent = PendingIntent.getActivity(
            this, 0, intent,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            } else {
                PendingIntent.FLAG_UPDATE_CURRENT
            }
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Charging Overlay Service")
            .setContentText("Dịch vụ hiển thị overlay khi sạc pin đang chạy")
            .setSmallIcon(android.R.drawable.ic_lock_power_off)
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setShowWhen(false)
            .build()
    }

    private fun setupBatteryReceiver() {
        batteryReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                when (intent?.action) {
                    Intent.ACTION_BATTERY_CHANGED -> {
                        handleBatteryChanged(intent)
                    }
                    Intent.ACTION_POWER_CONNECTED -> {
                        isCharging = true
                        // Delay một chút để đảm bảo hệ thống đã xử lý xong việc cắm sạc
                        Handler(Looper.getMainLooper()).postDelayed({
                            showChargingOverlay()
                        }, 500)
                    }
                    Intent.ACTION_POWER_DISCONNECTED -> {
                        isCharging = false
                        hideChargingOverlay()
                        releaseWakeLock()
                    }
                    Intent.ACTION_SCREEN_ON -> {
                        // Kiểm tra lại trạng thái sạc khi màn hình bật
                        getBatteryInfo()
                        if (isCharging) {
                            Handler(Looper.getMainLooper()).postDelayed({
                                showChargingOverlay()
                            }, 300)
                        }
                    }
                    Intent.ACTION_SCREEN_OFF -> {
                        // Giữ overlay nếu đang sạc, chỉ ẩn khi không sạc
                        if (!isCharging) {
                            hideChargingOverlay()
                        }
                    }
                }
            }
        }
    }

    private fun registerBatteryReceiver() {
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_BATTERY_CHANGED)
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_POWER_DISCONNECTED)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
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

        val wasCharging = isCharging
        isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
                status == BatteryManager.BATTERY_STATUS_FULL

        // Chỉ hiển thị overlay khi bắt đầu sạc
        if (isCharging && !wasCharging) {
            Handler(Looper.getMainLooper()).postDelayed({
                showChargingOverlay()
            }, 500)
        } else if (!isCharging && wasCharging) {
            hideChargingOverlay()
            releaseWakeLock()
        }

        // Cập nhật thông tin pin nếu overlay đang hiển thị
        if (overlayView?.visibility == View.VISIBLE) {
            updateBatteryDisplay()
        }
    }

    private fun getBatteryInfo() {
        val batteryIntent = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        batteryIntent?.let { handleBatteryChanged(it) }
    }

    private fun acquireWakeLock() {
        try {
            wakeLock?.let {
                if (it.isHeld) {
                    it.release()
                }
            }

            wakeLock = powerManager.newWakeLock(
                PowerManager.FULL_WAKE_LOCK or
                        PowerManager.ACQUIRE_CAUSES_WAKEUP or
                        PowerManager.ON_AFTER_RELEASE,
                "ChargingOverlay:WakeLock"
            )
            wakeLock?.acquire(10 * 60 * 1000L) // 10 phút
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private fun releaseWakeLock() {
        try {
            wakeLock?.let {
                if (it.isHeld) {
                    it.release()
                }
            }
            wakeLock = null
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private fun showChargingOverlay() {
        // Kiểm tra quyền overlay trước khi hiển thị
        if (!EnhancedOverlayPermissionManager.hasOverlayPermission(this)) {
            // Nếu không có quyền, gửi notification và dừng service
            showPermissionRequiredNotification()
            stopSelf() // Tự động dừng service nếu không có quyền
            return
        }

        try {
            // Khởi động Activity hiển thị trên lock screen
            val intent = Intent(this, ChargingLockActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP or
                        Intent.FLAG_ACTIVITY_NO_HISTORY)
            }
            startActivity(intent)
        } catch (e: Exception) {
            e.printStackTrace()
            // Fallback to overlay method if activity fails
            showChargingOverlayFallback()
        }
    }

    private fun showChargingOverlayFallback() {
        // Kiểm tra quyền overlay
        if (!EnhancedOverlayPermissionManager.hasOverlayPermission(this)) {
            showPermissionRequiredNotification()
            stopSelf()
            return
        }

        if (overlayView != null) {
            hideChargingOverlay()
        }

        try {
            // Bật màn hình và giữ wake lock
            acquireWakeLock()

            val inflater = getSystemService(Context.LAYOUT_INFLATER_SERVICE) as LayoutInflater
            overlayView = inflater.inflate(R.layout.charging_overlay_layout, null)

            // Khởi tạo views
            chargingGif = overlayView!!.findViewById(R.id.charging_gif)

            val layoutParams = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                } else {
                    @Suppress("DEPRECATION")
                    WindowManager.LayoutParams.TYPE_SYSTEM_OVERLAY
                },
                WindowManager.LayoutParams.FLAG_FULLSCREEN or
                        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                        WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or
                        WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD or
                        WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                        WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON or
                        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                PixelFormat.TRANSLUCENT
            )

            layoutParams.gravity = Gravity.CENTER

            // Thêm trình xử lý sự kiện chạm để ẩn overlay
            overlayView?.setOnClickListener {
                hideChargingOverlay()
                releaseWakeLock()
            }

            windowManager.addView(overlayView, layoutParams)
            updateBatteryDisplay()
            loadChargingGif() // Sử dụng GIF thay vì animation

            // Tự động ẩn overlay sau 10 giây nếu không có tương tác
            Handler(Looper.getMainLooper()).postDelayed({
                if (overlayView != null && overlayView?.visibility == View.VISIBLE) {
                    hideChargingOverlay()
                    releaseWakeLock()
                }
            }, 10000)

        } catch (e: Exception) {
            e.printStackTrace()
            releaseWakeLock()
            showPermissionRequiredNotification()
            stopSelf()
        }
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

    private fun showPermissionRequiredNotification() {
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("request_permission", true) // Extra để MainActivity biết cần yêu cầu quyền
        }

        val pendingIntent = PendingIntent.getActivity(
            this, 0, intent,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            } else {
                PendingIntent.FLAG_UPDATE_CURRENT
            }
        )

        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("❌ Cần cấp quyền Overlay")
            .setContentText("Nhấn để cấp quyền hiển thị overlay cho ứng dụng")
            .setSmallIcon(android.R.drawable.ic_dialog_alert)
            .setContentIntent(pendingIntent)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setColor(ContextCompat.getColor(this, android.R.color.holo_orange_light))
            .build()

        val notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        notificationManager.notify(NOTIFICATION_ID + 1, notification)
    }

    private fun startPermissionWatcher() {
        val handler = Handler(Looper.getMainLooper())
        val permissionCheckRunnable = object : Runnable {
            override fun run() {
                if (!EnhancedOverlayPermissionManager.hasOverlayPermission(this@ChargingOverlayService)) {
                    // Nếu mất quyền, hiển thị notification và dừng service
                    showPermissionLostNotification()
                    stopSelf()
                } else {
                    // Tiếp tục kiểm tra sau 1 phút
                    handler.postDelayed(this, 60000)
                }
            }
        }

        // Bắt đầu kiểm tra sau 1 phút
        handler.postDelayed(permissionCheckRunnable, 60000)
    }

    // Thêm method kiểm tra định kỳ quyền overlay
    private fun startPermissionCheckTimer() {
        val handler = Handler(Looper.getMainLooper())
        val checkPermissionRunnable = object : Runnable {
            override fun run() {
                if (!OverlayPermissionManager.hasOverlayPermission(this@ChargingOverlayService)) {
                    // Nếu mất quyền, tự động dừng service
                    stopSelf()
                } else {
                    // Tiếp tục kiểm tra sau 30 giây
                    handler.postDelayed(this, 30000)
                }
            }
        }

        // Bắt đầu kiểm tra sau 30 giây
        handler.postDelayed(checkPermissionRunnable, 30000)
    }

    private fun showPermissionLostNotification() {
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("permission_lost", true)
        }

        val pendingIntent = PendingIntent.getActivity(
            this, 0, intent,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            } else {
                PendingIntent.FLAG_UPDATE_CURRENT
            }
        )

        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("⚠️ Quyền Overlay đã bị thu hồi")
            .setContentText("Service đã dừng. Nhấn để cấp lại quyền.")
            .setSmallIcon(android.R.drawable.ic_dialog_alert)
            .setContentIntent(pendingIntent)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setColor(ContextCompat.getColor(this, android.R.color.holo_red_light))
            .build()

        val notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        notificationManager.notify(NOTIFICATION_ID + 2, notification)
    }

    private fun hideChargingOverlay() {
        try {
            overlayView?.let { view ->
                stopChargingAnimation()

                // Clear Glide để giải phóng memory
                try {
                    Glide.with(this).clear(chargingGif)
                } catch (e: Exception) {
                    e.printStackTrace()
                }

                if (view.parent != null) {
                    windowManager.removeView(view)
                }
                overlayView = null
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private fun updateBatteryDisplay() {
        try {
            if (overlayView == null) return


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
        isRunning = false
        try {
            unregisterReceiver(batteryReceiver)
        } catch (e: Exception) {
            e.printStackTrace()
        }
        hideChargingOverlay()
        stopChargingAnimation()
        releaseWakeLock()
    }

    override fun onTaskRemoved(intent: Intent?) {
        super.onTaskRemoved(intent)
        // Khởi động lại service khi task bị remove
        val restartServiceIntent = Intent(applicationContext, ChargingOverlayService::class.java)
        startService(restartServiceIntent)
    }
}