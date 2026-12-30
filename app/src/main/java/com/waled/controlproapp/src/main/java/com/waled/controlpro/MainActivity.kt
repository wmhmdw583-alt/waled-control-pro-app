package com.waled.controlpro

import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity() {

    private lateinit var dpm: DevicePolicyManager
    private lateinit var adminComponent: ComponentName

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        dpm = getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
        adminComponent = ComponentName(this, WaledDeviceAdminReceiver::class.java)

        val keyInput = EditText(this).apply {
            hint = "مفتاح الترخيص"
            setText("WALED-TEST-001")
        }
        val btnAdmin = Button(this).apply { text = "1. تفعيل مشرف الجهاز" }
        val btnActivate = Button(this).apply { text = "2. تفعيل الجهاز على السحابة" }
        val btnReport = Button(this).apply { text = "3. إرسال تقرير الجهاز" }
        val statusText = TextView(this).apply {
            text = "جاهز للبدء"
            setPadding(0, 24, 0, 0)
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(36, 60, 36, 36)
            addView(keyInput)
            addView(btnAdmin)
            addView(btnActivate)
            addView(btnReport)
            addView(statusText)
        }
        setContentView(root)

        btnAdmin.setOnClickListener {
            val intent = Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN).apply {
                putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, adminComponent)
                putExtra(
                    DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                    "مطلوب لتفعيل إدارة الجهاز لـ WALED CONTROL PRO بموافقتك."
                )
            }
            startActivity(intent)
        }

        btnActivate.setOnClickListener {
            val licenseKey = keyInput.text.toString().trim()
            val deviceId = getAndroidDeviceId()
            statusText.text = "جاري التفعيل..."
            Thread {
                val (code, body) = ApiClient.activateDevice(licenseKey, deviceId)
                runOnUiThread { statusText.text = "Activate ($code): $body" }
            }.start()
        }

        btnReport.setOnClickListener {
            val deviceId = getAndroidDeviceId()
            val battery = getBatteryPercent()
            val adminActive = dpm.isAdminActive(adminComponent)
            statusText.text = "جاري إرسال التقرير..."
            Thread {
                val (code, body) = ApiClient.sendReport(
                    deviceId = deviceId,
                    model = Build.MODEL ?: "",
                    androidVersion = Build.VERSION.RELEASE ?: "",
                    battery = battery,
                    adminActive = adminActive
                )
                runOnUiThread { statusText.text = "Report ($code): $body" }
            }.start()
        }
    }

    private fun getAndroidDeviceId(): String {
        return Settings.Secure.getString(contentResolver, Settings.Secure.ANDROID_ID)
            ?: "android-device"
    }

    private fun getBatteryPercent(): Int {
        val intent = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        return if (level >= 0 && scale > 0) (level * 100) / scale else -1
    }
}
