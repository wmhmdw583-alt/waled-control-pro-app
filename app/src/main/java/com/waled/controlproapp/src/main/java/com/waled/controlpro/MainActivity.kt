package com.waled.controlpro

import android.Manifest
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat

class MainActivity : AppCompatActivity() {

    private val prefs by lazy { getSharedPreferences("waled_control_prefs", Context.MODE_PRIVATE) }
    private val handler = Handler(Looper.getMainLooper())
    private var timerRunnable: Runnable? = null

    private lateinit var rootContainer: LinearLayout
    private lateinit var statusBadge: TextView
    private lateinit var countdownText: TextView

    companion object {
        private const val REQ_NOTIFICATIONS = 1001
        private const val KEY_CODE = "license_code"
        private const val KEY_EXPIRES = "license_expires_at"
        private const val KEY_IS_ADMIN = "license_is_admin"
        private const val DEFAULT_ADMIN_CODE = "WALED-ADMIN-2026"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // ضبط اتجاه الواجهة من اليمين إلى اليسار (عربي)
        window.decorView.layoutDirection = View.LAYOUT_DIRECTION_RTL

        val scrollView = ScrollView(this).apply {
            setBackgroundColor(Color.parseColor("#0F172A"))
            isFillViewport = true
        }

        rootContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(48, 80, 48, 80)
        }

        scrollView.addView(rootContainer)
        setContentView(scrollView)

        requestNotificationPermissionIfNeeded()
        renderScreen()
    }

    override fun onResume() {
        super.onResume()
        if (hasValidLicense()) {
            renderActivatedScreen()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        stopTimer()
    }

    private fun renderScreen() {
        if (hasValidLicense()) {
            renderActivatedScreen()
        } else {
            renderActivationScreen()
        }
    }

    private fun hasValidLicense(): Boolean {
        val code = prefs.getString(KEY_CODE, null) ?: return false
        val expiresAt = prefs.getLong(KEY_EXPIRES, 0L)
        return code.isNotBlank() && expiresAt > System.currentTimeMillis()
    }

    private fun renderActivationScreen() {
        stopTimer()
        rootContainer.removeAllViews()

        val title = TextView(this).apply {
            text = "WALED CONTROL PRO"
            textSize = 26f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#38BDF8"))
            gravity = Gravity.CENTER
            setPadding(0, 40, 0, 12)
        }

        val subtitle = TextView(this).apply {
            text = "أدخل كود التفعيل أو كود الإدارة للمتابعة"
            textSize = 15f
            setTextColor(Color.parseColor("#94A3B8"))
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, 48)
        }

        val card = createCard().apply {
            orientation = LinearLayout.VERTICAL
            setPadding(40, 48, 40, 48)
        }

        val codeInput = EditText(this).apply {
            hint = "مثال: WALED-XXXX-XXXX"
            setHintTextColor(Color.parseColor("#64748B"))
            setTextColor(Color.WHITE)
            textSize = 16f
            gravity = Gravity.CENTER
            inputType = InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            background = createRoundedBg("#0F172A", "#334155", 20f)
            setPadding(32, 32, 32, 32)
        }

        val activateBtn = createButton("تفعيل الآن", "#0EA5E9").apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = 32 }
        }

        activateBtn.setOnClickListener {
            val entered = codeInput.text.toString().trim().uppercase()
            if (entered.length < 4) {
                Toast.makeText(this, "يرجى إدخال كود تفعيل صحيح", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }

            val isAdmin = entered == DEFAULT_ADMIN_CODE || entered.startsWith("ADMIN-")
            val durationMs = if (isAdmin) {
                365L * 24L * 60L * 60L * 1000L
            } else {
                24L * 60L * 60L * 1000L
            }

            prefs.edit()
                .putString(KEY_CODE, entered)
                .putLong(KEY_EXPIRES, System.currentTimeMillis() + durationMs)
                .putBoolean(KEY_IS_ADMIN, isAdmin)
                .apply()

            vibrateSuccess()
            Toast.makeText(
                this,
                if (isAdmin) "تم تفعيل وضع الإدارة بنجاح" else "تم تفعيل الاشتراك بنجاح",
                Toast.LENGTH_LONG
            ).show()

            renderActivatedScreen()
            if (isAdmin) {
                requestDeviceAdminPermission()
            }
        }

        card.addView(codeInput)
        card.addView(activateBtn)

        rootContainer.addView(title)
        rootContainer.addView(subtitle)
        rootContainer.addView(card)
    }

    private fun renderActivatedScreen() {
        stopTimer()
        rootContainer.removeAllViews()

        val code = prefs.getString(KEY_CODE, "") ?: ""
        val isAdmin = prefs.getBoolean(KEY_IS_ADMIN, false)
        val expiresAt = prefs.getLong(KEY_EXPIRES, 0L)
        val adminActive = isDeviceAdminActive()

        val checkIcon = TextView(this).apply {
            text = "✓"
            textSize = 48f
            setTextColor(Color.parseColor("#22C55E"))
            gravity = Gravity.CENTER
            background = createRoundedBg("#052E16", "#22C55E", 100f)
            layoutParams = LinearLayout.LayoutParams(160, 160).apply {
                bottomMargin = 24
            }
        }

        statusBadge = TextView(this).apply {
            text = if (isAdmin) "وضع الإدارة (أدمن) مفعّل" else "الاشتراك مفعّل"
            textSize = 22f
            setTypeface(null, Typeface.BOLD)
            setTextColor(if (isAdmin) Color.parseColor("#FACC15") else Color.parseColor("#22C55E"))
            gravity = Gravity.CENTER
        }

        val codeLabel = TextView(this).apply {
            text = "الكود: $code"
            textSize = 14f
            setTextColor(Color.parseColor("#CBD5E1"))
            gravity = Gravity.CENTER
            setPadding(0, 12, 0, 32)
        }

        val infoCard = createCard().apply {
            orientation = LinearLayout.VERTICAL
            setPadding(40, 40, 40, 40)
        }

        val timerTitle = TextView(this).apply {
            text = "الوقت المتبقي للصلاحية"
            textSize = 14f
            setTextColor(Color.parseColor("#94A3B8"))
            gravity = Gravity.CENTER
        }

        countdownText = TextView(this).apply {
            text = formatRemaining(expiresAt - System.currentTimeMillis())
            textSize = 20f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(0, 16, 0, 28)
        }

        val adminPermStatus = TextView(this).apply {
            text = if (adminActive) {
                "صلاحية مشرف الجهاز: مفعّلة ✓"
            } else {
                "صلاحية مشرف الجهاز: غير مفعّلة"
            }
            textSize = 14f
            setTextColor(
                if (adminActive) Color.parseColor("#22C55E") else Color.parseColor("#F97316")
            )
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, 24)
        }

        infoCard.addView(timerTitle)
        infoCard.addView(countdownText)
        infoCard.addView(adminPermStatus)

        if (!adminActive) {
            val enableAdminBtn = createButton("تفعيل صلاحية مشرف الجهاز", "#16A34A").apply {
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = 20 }
            }
            enableAdminBtn.setOnClickListener {
                requestDeviceAdminPermission()
            }
            infoCard.addView(enableAdminBtn)
        }

        val notifBtn = createButton("طلب صلاحية الإشعارات", "#334155").apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = 20 }
        }
        notifBtn.setOnClickListener {
            requestNotificationPermissionIfNeeded(forceToast = true)
        }
        infoCard.addView(notifBtn)

        val logoutBtn = createButton("تسجيل الخروج / تغيير الكود", "#DC2626").apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        logoutBtn.setOnClickListener {
            prefs.edit().clear().apply()
            renderActivationScreen()
        }
        infoCard.addView(logoutBtn)

        rootContainer.addView(checkIcon)
        rootContainer.addView(statusBadge)
        rootContainer.addView(codeLabel)
        rootContainer.addView(infoCard)

        startTimer(expiresAt)
    }

    private fun startTimer(expiresAt: Long) {
        timerRunnable = object : Runnable {
            override fun run() {
                val remaining = expiresAt - System.currentTimeMillis()
                if (remaining <= 0L) {
                    prefs.edit().clear().apply()
                    renderActivationScreen()
                } else {
                    countdownText.text = formatRemaining(remaining)
                    handler.postDelayed(this, 1000L)
                }
            }
        }
        handler.post(timerRunnable!!)
    }

    private fun stopTimer() {
        timerRunnable?.let { handler.removeCallbacks(it) }
        timerRunnable = null
    }

    private fun formatRemaining(ms: Long): String {
        val totalSeconds = (ms / 1000L).coerceAtLeast(0L)
        val days = totalSeconds / 86400
        val hours = (totalSeconds % 86400) / 3600
        val minutes = (totalSeconds % 3600) / 60
        val seconds = totalSeconds % 60
        return if (days > 0) {
            String.format("%d يوم  |  %02d:%02d:%02d", days, hours, minutes, seconds)
        } else {
            String.format("%02d:%02d:%02d", hours, minutes, seconds)
        }
    }

    private fun isDeviceAdminActive(): Boolean {
        val dpm = getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
        val component = ComponentName(this, WaledDeviceAdminReceiver::class.java)
        return dpm.isAdminActive(component)
    }

    private fun requestDeviceAdminPermission() {
        val dpm = getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
        val component = ComponentName(this, WaledDeviceAdminReceiver::class.java)
        if (!dpm.isAdminActive(component)) {
            val intent = Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN).apply {
                putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, component)
                putExtra(
                    DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                    "تفعيل صلاحيات المشرف لتشغيل ميزات الإدارة والتحكم في WALED CONTROL PRO."
                )
            }
            startActivity(intent)
        } else {
            Toast.makeText(this, "صلاحية مشرف الجهاز مفعّلة بالفعل", Toast.LENGTH_SHORT).show()
        }
    }

    private fun requestNotificationPermissionIfNeeded(forceToast: Boolean = false) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                ActivityCompat.requestPermissions(
                    this,
                    arrayOf(Manifest.permission.POST_NOTIFICATIONS),
                    REQ_NOTIFICATIONS
                )
            } else if (forceToast) {
                Toast.makeText(this, "صلاحية الإشعارات مفعّلة بالفعل", Toast.LENGTH_SHORT).show()
            }
        } else if (forceToast) {
            Toast.makeText(this, "الإشعارات مفعّلة تلقائياً على هذا الإصدار", Toast.LENGTH_SHORT).show()
        }
    }

    private fun vibrateSuccess() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
                vm.defaultVibrator.vibrate(
                    VibrationEffect.createOneShot(120, VibrationEffect.DEFAULT_AMPLITUDE)
                )
            } else {
                @Suppress("DEPRECATION")
                val v = getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    v.vibrate(VibrationEffect.createOneShot(120, VibrationEffect.DEFAULT_AMPLITUDE))
                } else {
                    @Suppress("DEPRECATION")
                    v.vibrate(120)
                }
            }
        } catch (_: Exception) {
        }
    }

    private fun createCard(): LinearLayout {
        return LinearLayout(this).apply {
            background = createRoundedBg("#1E293B", "#334155", 28f)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
    }

    private fun createButton(label: String, bgHex: String): Button {
        return Button(this).apply {
            text = label
            textSize = 15f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            isAllCaps = false
            background = createRoundedBg(bgHex, bgHex, 20f)
            setPadding(24, 28, 24, 28)
        }
    }

    private fun createRoundedBg(fillHex: String, strokeHex: String, radius: Float): GradientDrawable {
        return GradientDrawable().apply {
            setColor(Color.parseColor(fillHex))
            setStroke(2, Color.parseColor(strokeHex))
            cornerRadius = radius
        }
    }
}
