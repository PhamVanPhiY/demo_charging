package com.example.demecharging

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner

class EnhancedOverlayPermissionManager(
    private val activity: AppCompatActivity,
    private val onPermissionGranted: () -> Unit = {},
    private val onPermissionDenied: () -> Unit = {}
) {

    companion object {
        const val OVERLAY_PERMISSION_REQUEST_CODE = 1234

        // Kiểm tra xem có quyền overlay không
        fun hasOverlayPermission(context: Context): Boolean {
            return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                Settings.canDrawOverlays(context)
            } else {
                true // Android < 6.0 không cần quyền này
            }
        }
    }

    private var isWaitingForPermission = false
    private val handler = Handler(Looper.getMainLooper())
    private var permissionCheckRunnable: Runnable? = null

    // ActivityResultLauncher để xử lý kết quả từ Settings
    private val overlayPermissionLauncher: ActivityResultLauncher<Intent> =
        activity.registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            handleOverlayPermissionResult()
        }

    init {
        // Theo dõi lifecycle của activity để phát hiện onResume
        activity.lifecycle.addObserver(object : LifecycleEventObserver {
            override fun onStateChanged(source: LifecycleOwner, event: Lifecycle.Event) {
                when (event) {
                    Lifecycle.Event.ON_RESUME -> {
                        if (isWaitingForPermission) {
                            // Delay một chút để đảm bảo Settings đã đóng hoàn toàn
                            handler.postDelayed({
                                checkPermissionAfterResume()
                            }, 500)
                        }
                    }
                    Lifecycle.Event.ON_DESTROY -> {
                        cleanup()
                    }
                    else -> {}
                }
            }
        })
    }

    // Kiểm tra và yêu cầu quyền overlay
    fun checkAndRequestOverlayPermission(): Boolean {
        if (hasOverlayPermission(activity)) {
            onPermissionGranted()
            return true
        } else {
            showPermissionDialog()
            return false
        }
    }

    // Hiển thị dialog giải thích tại sao cần quyền này
    private fun showPermissionDialog() {
        AlertDialog.Builder(activity)
            .setTitle("🔧 Cần quyền hiển thị trên màn hình")
            .setMessage(
                "Ứng dụng cần quyền \"Hiển thị trên các ứng dụng khác\" để có thể " +
                        "hiển thị overlay sạc pin trên màn hình khóa.\n\n" +
                        "✅ Bạn sẽ được chuyển đến Settings để bật quyền này.\n" +
                        "✅ Ứng dụng sẽ tự động phát hiện khi bạn quay lại."
            )
            .setPositiveButton("🔄 Đi tới Settings") { _, _ ->
                requestOverlayPermission()
            }
            .setNegativeButton("❌ Hủy") { _, _ ->
                onPermissionDenied()
            }
            .setCancelable(false)
            .show()
    }

    // Mở Settings để người dùng cấp quyền
    private fun requestOverlayPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            isWaitingForPermission = true

            val intent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:${activity.packageName}")
            )

            try {
                // Khởi động permission checking loop
                startPermissionPolling()

                // Sử dụng ActivityResultLauncher
                overlayPermissionLauncher.launch(intent)
            } catch (e: Exception) {
                // Fallback: mở settings tổng quát nếu không mở được settings cụ thể
                try {
                    val fallbackIntent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                        data = Uri.parse("package:${activity.packageName}")
                    }
                    overlayPermissionLauncher.launch(fallbackIntent)
                } catch (ex: Exception) {
                    ex.printStackTrace()
                    isWaitingForPermission = false
                    onPermissionDenied()
                }
            }
        }
    }

    // Polling để kiểm tra quyền liên tục khi đang chờ
    private fun startPermissionPolling() {
        stopPermissionPolling()

        permissionCheckRunnable = object : Runnable {
            override fun run() {
                if (isWaitingForPermission) {
                    if (hasOverlayPermission(activity)) {
                        // Quyền đã được cấp!
                        isWaitingForPermission = false
                        handlePermissionGranted()
                    } else {
                        // Tiếp tục kiểm tra sau 1 giây
                        handler.postDelayed(this, 1000)
                    }
                }
            }
        }

        handler.postDelayed(permissionCheckRunnable!!, 1000)
    }

    private fun stopPermissionPolling() {
        permissionCheckRunnable?.let { runnable ->
            handler.removeCallbacks(runnable)
        }
        permissionCheckRunnable = null
    }

    // Xử lý khi phát hiện quyền được cấp
    private fun handlePermissionGranted() {
        showPermissionGrantedDialog()
        onPermissionGranted()
    }

    // Kiểm tra quyền khi activity resume
    private fun checkPermissionAfterResume() {
        if (isWaitingForPermission) {
            if (hasOverlayPermission(activity)) {
                isWaitingForPermission = false
                stopPermissionPolling()
                handlePermissionGranted()
            }
            // Nếu vẫn chưa có quyền thì tiếp tục chờ
        }
    }

    // Xử lý kết quả sau khi người dùng quay lại từ Settings (backup method)
    private fun handleOverlayPermissionResult() {
        handler.postDelayed({
            if (isWaitingForPermission) {
                if (hasOverlayPermission(activity)) {
                    isWaitingForPermission = false
                    stopPermissionPolling()
                    handlePermissionGranted()
                } else {
                    // Vẫn chưa có quyền, hiển thị dialog retry
                    showPermissionDeniedDialog()
                }
            }
        }, 300)
    }

    // Hiển thị thông báo khi quyền được cấp
    private fun showPermissionGrantedDialog() {
        AlertDialog.Builder(activity)
            .setTitle("🎉 Thành công!")
            .setMessage(
                "✅ Quyền hiển thị overlay đã được cấp!\n\n" +
                        "Bây giờ bạn có thể sử dụng đầy đủ tính năng overlay sạc pin.\n\n" +
                        "🔋 Khi cắm sạc, overlay sẽ tự động hiển thị."
            )
            .setPositiveButton("👍 Tuyệt vời!") { _, _ -> }
            .show()
    }

    // Hiển thị thông báo khi quyền bị từ chối
    private fun showPermissionDeniedDialog() {
        isWaitingForPermission = false
        stopPermissionPolling()

        AlertDialog.Builder(activity)
            .setTitle("⚠️ Quyền chưa được cấp")
            .setMessage(
                "Overlay sạc pin không thể hoạt động mà không có quyền này.\n\n" +
                        "📱 Bạn có thể:\n" +
                        "• Thử lại để mở Settings\n" +
                        "• Hoặc tự đi đến: Settings → Apps → ${activity.getString(activity.applicationInfo.labelRes)} → Display over other apps"
            )
            .setPositiveButton("🔄 Thử lại") { _, _ ->
                requestOverlayPermission()
            }
            .setNegativeButton("⏭️ Bỏ qua") { _, _ ->
                onPermissionDenied()
            }
            .show()
    }

    // Hiển thị dialog hướng dẫn chi tiết
    fun showDetailedInstructions() {
        val instructions = when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.R -> // Android 11+
                "1️⃣ Nhấn 'Đi tới Settings'\n" +
                        "2️⃣ Tìm ứng dụng '${activity.getString(activity.applicationInfo.labelRes)}'\n" +
                        "3️⃣ Bật tùy chọn 'Display over other apps'\n" +
                        "4️⃣ Ứng dụng sẽ tự động phát hiện và quay lại"

            Build.VERSION.SDK_INT >= Build.VERSION_CODES.M -> // Android 6.0+
                "1️⃣ Nhấn 'Đi tới Settings'\n" +
                        "2️⃣ Bật tùy chọn 'Permit drawing over other apps'\n" +
                        "3️⃣ Ứng dụng sẽ tự động phát hiện và quay lại"

            else -> "✅ Thiết bị của bạn không cần cài đặt quyền này."
        }

        AlertDialog.Builder(activity)
            .setTitle("📋 Hướng dẫn cấp quyền")
            .setMessage("Để bật quyền hiển thị overlay:\n\n$instructions\n\n⚡ Quá trình tự động, bạn không cần làm gì thêm!")
            .setPositiveButton("🚀 Bắt đầu") { _, _ ->
                requestOverlayPermission()
            }
            .setNegativeButton("🚫 Đóng") { _, _ -> }
            .show()
    }

    // Cleanup resources
    private fun cleanup() {
        isWaitingForPermission = false
        stopPermissionPolling()
    }
}

