package com.example.demecharging

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity

class OverlayPermissionManager(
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

    // ActivityResultLauncher để xử lý kết quả từ Settings
    private val overlayPermissionLauncher: ActivityResultLauncher<Intent> =
        activity.registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            handleOverlayPermissionResult()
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
            .setTitle("Cần quyền hiển thị trên màn hình")
            .setMessage(
                "Ứng dụng cần quyền \"Hiển thị trên các ứng dụng khác\" để có thể " +
                        "hiển thị overlay sạc pin trên màn hình khóa.\n\n" +
                        "Vui lòng bật quyền này trong cài đặt."
            )
            .setPositiveButton("Đi tới Cài đặt") { _, _ ->
                requestOverlayPermission()
            }
            .setNegativeButton("Hủy") { _, _ ->
                onPermissionDenied()
            }
            .setCancelable(false)
            .show()
    }

    // Mở Settings để người dùng cấp quyền
    private fun requestOverlayPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val intent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:${activity.packageName}")
            )

            try {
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
                    onPermissionDenied()
                }
            }
        }
    }

    // Xử lý kết quả sau khi người dùng quay lại từ Settings
    private fun handleOverlayPermissionResult() {
        if (hasOverlayPermission(activity)) {
            showPermissionGrantedDialog()
            onPermissionGranted()
        } else {
            showPermissionDeniedDialog()
            onPermissionDenied()
        }
    }

    // Hiển thị thông báo khi quyền được cấp
    private fun showPermissionGrantedDialog() {
        AlertDialog.Builder(activity)
            .setTitle("Thành công!")
            .setMessage("Quyền hiển thị overlay đã được cấp. Bây giờ bạn có thể sử dụng tính năng overlay sạc pin.")
            .setPositiveButton("OK") { _, _ -> }
            .show()
    }

    // Hiển thị thông báo khi quyền bị từ chối
    private fun showPermissionDeniedDialog() {
        AlertDialog.Builder(activity)
            .setTitle("Quyền bị từ chối")
            .setMessage(
                "Không thể sử dụng tính năng overlay sạc pin mà không có quyền này.\n\n" +
                        "Bạn có thể thử lại bằng cách bật quyền trong Cài đặt > Ứng dụng > " +
                        "${activity.getString(activity.applicationInfo.labelRes)} > Hiển thị trên các ứng dụng khác"
            )
            .setPositiveButton("Thử lại") { _, _ ->
                checkAndRequestOverlayPermission()
            }
            .setNegativeButton("Bỏ qua") { _, _ ->
                onPermissionDenied()
            }
            .show()
    }

    // Hiển thị dialog hướng dẫn chi tiết
    fun showDetailedInstructions() {
        val instructions = when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.R -> // Android 11+
                "1. Nhấn 'Đi tới Cài đặt'\n" +
                        "2. Tìm ứng dụng '${activity.getString(activity.applicationInfo.labelRes)}'\n" +
                        "3. Bật tùy chọn 'Display over other apps'\n" +
                        "4. Quay lại ứng dụng"

            Build.VERSION.SDK_INT >= Build.VERSION_CODES.M -> // Android 6.0+
                "1. Nhấn 'Đi tới Cài đặt'\n" +
                        "2. Bật tùy chọn 'Permit drawing over other apps'\n" +
                        "3. Quay lại ứng dụng"

            else -> "Thiết bị của bạn không cần cài đặt quyền này."
        }

        AlertDialog.Builder(activity)
            .setTitle("Hướng dẫn cấp quyền")
            .setMessage("Để bật quyền hiển thị overlay:\n\n$instructions")
            .setPositiveButton("Đi tới Cài đặt") { _, _ ->
                requestOverlayPermission()
            }
            .setNegativeButton("Đóng") { _, _ -> }
            .show()
    }
}

// Extension functions để dễ sử dụng
fun AppCompatActivity.checkOverlayPermission(
    onGranted: () -> Unit = {},
    onDenied: () -> Unit = {}
): Boolean {
    val manager = OverlayPermissionManager(this, onGranted, onDenied)
    return manager.checkAndRequestOverlayPermission()
}

fun Context.hasOverlayPermission(): Boolean {
    return OverlayPermissionManager.hasOverlayPermission(this)
}