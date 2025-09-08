package com.example.demecharging

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

class MainActivity : AppCompatActivity() {

    private lateinit var overlayPermissionManager: EnhancedOverlayPermissionManager
    private lateinit var statusText: TextView
    private lateinit var permissionBtn: Button
    private lateinit var startServiceBtn: Button
    private lateinit var stopServiceBtn: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.activity_main)

        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main)) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom)
            insets
        }

        initViews()
        setupOverlayPermissionManager()
        setupUI()
        checkOverlayPermission()

        // Xử lý intent từ notification
        handleNotificationIntent()

        // Tự động khởi động service nếu có quyền
        if (hasOverlayPermission() && getAutoStartPreference()) {
            startChargingService()
        }
    }

    private fun initViews() {
        statusText = findViewById(R.id.status_text)
        permissionBtn = findViewById(R.id.permission_btn)
        startServiceBtn = findViewById(R.id.start_service_btn)
        stopServiceBtn = findViewById(R.id.stop_service_btn)
    }

    private fun setupOverlayPermissionManager() {
        overlayPermissionManager = EnhancedOverlayPermissionManager(
            activity = this,
            onPermissionGranted = {
                updateUI()
                // Tự động start service sau khi được cấp quyền (nếu auto start được bật)
                if (getAutoStartPreference()) {
                    startChargingService()
                }
                Toast.makeText(this, "✅ Quyền đã được cấp! Service sẽ tự động khởi động.", Toast.LENGTH_LONG).show()
            },
            onPermissionDenied = {
                updateUI()
                // Dừng service nếu không có quyền
                if (ChargingOverlayService.isRunning) {
                    stopChargingService()
                }
                Toast.makeText(this, "❌ Cần quyền overlay để sử dụng tính năng này", Toast.LENGTH_LONG).show()
            }
        )
    }

    private fun setupUI() {
        permissionBtn.setOnClickListener {
            overlayPermissionManager.checkAndRequestOverlayPermission()
        }

        startServiceBtn.setOnClickListener {
            if (hasOverlayPermission()) {
                startChargingService()
            } else {
                Toast.makeText(this, "⚠️ Cần cấp quyền trước khi khởi động service", Toast.LENGTH_LONG).show()
                overlayPermissionManager.checkAndRequestOverlayPermission()
            }
        }

        stopServiceBtn.setOnClickListener {
            stopChargingService()
        }

        updateUI()
    }

    private fun updateUI() {
        updateServiceStatus()
        updatePermissionStatus()
    }

    private fun updateServiceStatus() {
        val isServiceRunning = ChargingOverlayService.isRunning
        val hasPermission = hasOverlayPermission()

        statusText.text = when {
            isServiceRunning && hasPermission ->
                "🟢 Dịch vụ đang chạy\nSẽ hiển thị overlay khi cắm sạc"

            !isServiceRunning && hasPermission ->
                "⚪ Dịch vụ đã sẵn sàng\nNhấn 'Khởi động' để bật"

            !hasPermission ->
                "🔴 Cần cấp quyền overlay\nĐể sử dụng tính năng"

            else ->
                "❓ Trạng thái không xác định"
        }

        // Cập nhật trạng thái buttons
        startServiceBtn.isEnabled = !isServiceRunning && hasPermission
        stopServiceBtn.isEnabled = isServiceRunning
    }

    private fun updatePermissionStatus() {
        val hasPermission = hasOverlayPermission()

        if (hasPermission) {
            permissionBtn.text = "✅ Quyền đã được cấp"
            permissionBtn.isEnabled = true // Vẫn cho phép click để xem thông tin
            permissionBtn.setOnClickListener {
                Toast.makeText(this, "Quyền overlay đã được cấp. Bạn có thể sử dụng đầy đủ tính năng!", Toast.LENGTH_SHORT).show()
            }
        } else {
            permissionBtn.text = "⚙️ Cấp quyền hiển thị overlay"
            permissionBtn.isEnabled = true
            permissionBtn.setOnClickListener {
                overlayPermissionManager.checkAndRequestOverlayPermission()
            }
        }
    }

    private fun saveAutoStartPreference(autoStart: Boolean) {
        val sharedPref = getSharedPreferences("charging_overlay_prefs", MODE_PRIVATE)
        with(sharedPref.edit()) {
            putBoolean("auto_start", autoStart)
            apply()
        }
    }

    private fun getAutoStartPreference(): Boolean {
        val sharedPref = getSharedPreferences("charging_overlay_prefs", MODE_PRIVATE)
        return sharedPref.getBoolean("auto_start", true) // Default is true
    }

    private fun hasOverlayPermission(): Boolean {
        return EnhancedOverlayPermissionManager.hasOverlayPermission(this)
    }

    private fun requestOverlayPermission() {
        // Deprecated - sử dụng overlayPermissionManager thay thế
        overlayPermissionManager.checkAndRequestOverlayPermission()
    }

    private fun checkOverlayPermission() {
        updatePermissionStatus()
    }

    private fun startChargingService() {
        // Kiểm tra quyền một lần nữa trước khi start
        if (!hasOverlayPermission()) {
            Toast.makeText(this, "❌ Không thể khởi động: thiếu quyền overlay", Toast.LENGTH_LONG).show()
            overlayPermissionManager.checkAndRequestOverlayPermission()
            return
        }

        try {
            val intent = Intent(this, ChargingOverlayService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(intent)
            } else {
                startService(intent)
            }
            updateUI()
            Toast.makeText(this, "🚀 Dịch vụ đã khởi động thành công!", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Toast.makeText(this, "❌ Lỗi khởi động dịch vụ: ${e.message}", Toast.LENGTH_LONG).show()
            e.printStackTrace()
        }
    }

    private fun stopChargingService() {
        try {
            val intent = Intent(this, ChargingOverlayService::class.java)
            stopService(intent)
            updateUI()
            Toast.makeText(this, "⏹️ Dịch vụ đã dừng", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Toast.makeText(this, "❌ Lỗi dừng dịch vụ: ${e.message}", Toast.LENGTH_LONG).show()
            e.printStackTrace()
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 1000) {
            // Vẫn giữ để tương thích với code cũ
            updateUI()

            // Tự động khởi động service nếu có quyền và auto start được bật
            if (hasOverlayPermission() && getAutoStartPreference() && !ChargingOverlayService.isRunning) {
                startChargingService()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // Cập nhật UI khi quay lại từ Settings
        updateUI()

        // Kiểm tra nếu service bị kill khi không có app
        if (hasOverlayPermission() && getAutoStartPreference() && !ChargingOverlayService.isRunning) {
            // Tự động restart service nếu cần
            startChargingService()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        // Cleanup nếu cần
    }

    private fun handleNotificationIntent() {
        val requestPermission = intent.getBooleanExtra("request_permission", false)
        val permissionLost = intent.getBooleanExtra("permission_lost", false)

        if (requestPermission || permissionLost) {
            // Hiển thị toast thông báo
            val message = if (permissionLost) {
                "⚠️ Quyền overlay đã bị thu hồi. Service đã dừng."
            } else {
                "🔔 Cần cấp quyền overlay để sử dụng tính năng."
            }

            Toast.makeText(this, message, Toast.LENGTH_LONG).show()

            // Tự động mở dialog xin quyền sau 1 giây
            statusText.postDelayed({
                if (!hasOverlayPermission()) {
                    overlayPermissionManager.checkAndRequestOverlayPermission()
                }
            }, 1000)
        }
    }
}