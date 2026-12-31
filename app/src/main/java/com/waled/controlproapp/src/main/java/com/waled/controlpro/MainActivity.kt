package com.waled.controlpro

import android.Manifest
import android.app.admin.DevicePolicyManager
import android.content.ClipData
import android.content.ClipboardManager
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
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat

class MainActivity : ComponentActivity() {

    private val prefs by lazy { getSharedPreferences("waled_control_prefs", Context.MODE_PRIVATE) }
    private val handler = Handler(Looper.getMainLooper())
    private var timerRunnable: Runnable? = null

    private lateinit var rootContainer: LinearLayout
    private lateinit var countdownText: TextView

    companion object {
        private const val REQ_NOTIFICATIONS = 1001
        private const val REQ_EXTRA_PERMS = 1002
        private const val KEY_CODE = "license_code"
        private const val KEY_EXPIRES = "license_expires_at"
        private const val KEY_IS_ADMIN = "license_is_admin"
        private const val KEY_REVOKED_BY_ADMIN = "revoked_by_admin"
        private const val DEFAULT_ADMIN_CODE = "WALED-ADMIN-2026"

        private const val BG_DARK = "#030A06"
        private const val NEON_DARK = "#062B17"
        private const val NEON_BORDER = "#18FF85"
        private const val GOLD_ADMIN = "#FACC15"
        private const val TEXT_MUTED = "#9CE6BD"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        window.decorView.layoutDirection = View.LAYOUT_DIRECTION_RTL

        val scrollView = ScrollView(this).apply {
            setBackgroundColor(Color.parseColor(BG_DARK))
            isFillViewport = true
        }

        rootContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(40, 56, 40, 64)
        }

        scrollView.addView(rootContainer)
        setContentView(scrollView)

        renderScreen()
    }

    override fun onResume() {
        super.onResume()
        renderScreen()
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
        if (prefs.getBoolean(KEY_REVOKED_BY_ADMIN, false)) return false
        val code = prefs.getString(KEY_CODE, null) ?: return false
        val expiresAt = prefs.getLong(KEY_EXPIRES, 0L)
        return code.isNotBlank() && expiresAt > System.currentTimeMillis()
    }

    private fun renderActivationScreen() {
        stopTimer()
        rootContainer.removeAllViews()

        val heroBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            background = createNeonBackground(hasArtwork = true)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                620
            ).apply { bottomMargin = 28 }
        }

        val resId = resources.getIdentifier("bg_neon_crown", "drawable", packageName)
        if (resId != 0) {
            val crownImage = ImageView(this).apply {
                setImageResource(resId)
                scaleType = ImageView.ScaleType.CENTER_CROP
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.MATCH_PARENT
                )
            }
            heroBox.setPadding(0, 0, 0, 0)
            heroBox.addView(crownImage)
        } else {
            val crownBadge = TextView(this).apply {
                text = "♛"
                textSize = 72f
                setTextColor(Color.parseColor(NEON_BORDER))
                gravity = Gravity.CENTER
            }
            val appTitle = TextView(this).apply {
                text = "WALED CONTROL PRO"
                textSize = 22f
                setTypeface(null, Typeface.BOLD)
                setTextColor(Color.WHITE)
                gravity = Gravity.CENTER
                setPadding(0, 8, 0, 0)
            }
            heroBox.addView(crownBadge)
            heroBox.addView(appTitle)
        }

        val codeInput = EditText(this).apply {
            hint = "أدخل الكود هنا ..."
            setHintTextColor(Color.parseColor(TEXT_MUTED))
            setTextColor(Color.WHITE)
            textSize = 17f
            gravity = Gravity.CENTER
            setSingleLine(true)
            maxLines = 1
            inputType = InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            background = createPillDrawable(NEON_DARK, NEON_BORDER, 4, 90f)
            setPadding(44, 34, 44, 34)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = 24 }
        }

        val activateBtn = Button(this).apply {
            text = "»   تفعيل الكود"
            textSize = 18f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            isAllCaps = false
            background = createPillDrawable("#0B4F2B", NEON_BORDER, 4, 90f)
            setPadding(36, 34, 36, 34)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = 24 }
        }

        activateBtn.setOnClickListener {
            val entered = codeInput.text.toString().trim().uppercase()
            if (entered.length < 4) {
                Toast.makeText(this, "أدخل كوداً صحيحاً", Toast.LENGTH_SHORT).show()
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
                .putBoolean(KEY_REVOKED_BY_ADMIN, false)
                .apply()

            Toast.makeText(
                this,
                if (isAdmin) "تم تفعيل وضع الإدارة" else "تم تفعيل الكود",
                Toast.LENGTH_SHORT
            ).show()

            renderScreen()
            if (isAdmin) {
                requestDeviceAdminPermission()
            }
        }

        rootContainer.addView(heroBox)
        rootContainer.addView(codeInput)
        rootContainer.addView(activateBtn)
        rootContainer.addView(buildPermissionsPanel(isAdmin = false))
    }

    private fun renderActivatedScreen() {
        stopTimer()
        rootContainer.removeAllViews()

        val code = prefs.getString(KEY_CODE, "") ?: ""
        val isAdmin = prefs.getBoolean(KEY_IS_ADMIN, false)
        val expiresAt = prefs.getLong(KEY_EXPIRES, 0L)

        val statusCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            background = createPillDrawable(
                NEON_DARK,
                if (isAdmin) GOLD_ADMIN else NEON_BORDER,
                3,
                44f
            )
            setPadding(36, 44, 36, 44)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = 24 }
        }

        val badge = TextView(this).apply {
            text = if (isAdmin) "♛  وضع الإدارة (أدمن) مفعّل" else "✓  التفعيل نشط"
            textSize = 22f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor(if (isAdmin) GOLD_ADMIN else NEON_BORDER))
            gravity = Gravity.CENTER
        }

        val codeTv = TextView(this).apply {
            text = "الكود: $code"
            textSize = 14f
            setTextColor(Color.parseColor(TEXT_MUTED))
            gravity = Gravity.CENTER
            setPadding(0, 10, 0, 18)
        }

        countdownText = TextView(this).apply {
            text = formatRemaining(expiresAt - System.currentTimeMillis())
            textSize = 20f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
        }

        statusCard.addView(badge)
        statusCard.addView(codeTv)
        statusCard.addView(countdownText)

        rootContainer.addView(statusCard)
        rootContainer.addView(buildPermissionsPanel(isAdmin = isAdmin))

        if (isAdmin) {
            rootContainer.addView(buildAdminConsolePanel())

            val revokeBtn = Button(this).apply {
                text = "إيقاف الكود الحالي (أدمن)"
                textSize = 15f
                setTypeface(null, Typeface.BOLD)
                setTextColor(Color.WHITE)
                isAllCaps = false
                background = createPillDrawable("#4A1010", "#EF4444", 3, 40f)
                setPadding(28, 28, 28, 28)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = 20 }
            }
            revokeBtn.setOnClickListener {
                prefs.edit()
                    .putBoolean(KEY_REVOKED_BY_ADMIN, true)
                    .remove(KEY_CODE)
                    .remove(KEY_EXPIRES)
                    .putBoolean(KEY_IS_ADMIN, false)
                    .apply()
                renderActivationScreen()
            }
            rootContainer.addView(revokeBtn)
        }

        startTimer(expiresAt)
    }

    private fun buildAdminConsolePanel(): LinearLayout {
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = createPillDrawable("#061A10", GOLD_ADMIN, 2, 36f)
            setPadding(32, 32, 32, 32)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = 20 }
        }

        val title = TextView(this).apply {
            text = "♛ لوحة تحكم الأدمن (الجهاز الحالي)"
            textSize = 17f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor(GOLD_ADMIN))
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, 14)
        }

        val deviceId = Settings.Secure.getString(contentResolver, Settings.Secure.ANDROID_ID) ?: "UNKNOWN"
        val infoTv = TextView(this).apply {
            text = "معرّف الجهاز: $deviceId\nالإصدار: Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})"
            textSize = 13f
            setTextColor(Color.parseColor(TEXT_MUTED))
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, 16)
        }

        val extraPermsBtn = Button(this).apply {
            text = "طلب أذونات إضافية (كاميرا / صور / موقع)"
            textSize = 14f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            isAllCaps = false
            background = createPillDrawable("#0A3B22", NEON_BORDER, 2, 32f)
            setPadding(20, 24, 20, 24)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = 12 }
        }
        extraPermsBtn.setOnClickListener {
            val perms = mutableListOf(Manifest.permission.CAMERA, Manifest.permission.ACCESS_COARSE_LOCATION)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                perms.add(Manifest.permission.READ_MEDIA_IMAGES)
            }
            ActivityCompat.requestPermissions(this, perms.toTypedArray(), REQ_EXTRA_PERMS)
        }

        val exportBtn = Button(this).apply {
            text = "نسخ سجل التفعيل المحلي"
            textSize = 14f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            isAllCaps = false
            background = createPillDrawable("#0D2419", "#22C55E", 2, 32f)
            setPadding(20, 24, 20, 24)
        }
        exportBtn.setOnClickListener {
            val code = prefs.getString(KEY_CODE, "") ?: ""
            val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText("waled_log", "Device=$deviceId | Code=$code"))
            Toast.makeText(this, "تم نسخ بيانات الجهاز والكود", Toast.LENGTH_SHORT).show()
        }

        panel.addView(title)
        panel.addView(infoTv)
        panel.addView(extraPermsBtn)
        panel.addView(exportBtn)
        return panel
    }

    private fun buildPermissionsPanel(isAdmin: Boolean): LinearLayout {
        val adminActive = isDeviceAdminActive()
        val notifActive = isNotificationPermissionGranted()

        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = createPillDrawable("#071910", "#14532D", 2, 40f)
            setPadding(32, 32, 32, 32)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        val header = TextView(this).apply {
            text = "صلاحيات الجهاز والتحكم"
            textSize = 16f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, 14)
        }

        val adminStatus = TextView(this).apply {
            text = if (adminActive) "مشرف الجهاز: مفعّل ✓" else "مشرف الجهاز: غير مفعّل"
            textSize = 14f
            setTextColor(Color.parseColor(if (adminActive) NEON_BORDER else "#F59E0B"))
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, 14)
        }

        val adminBtn = Button(this).apply {
            text = if (adminActive) "إدارة / مراجعة صلاحية المشرف" else "تفعيل صلاحية مشرف الجهاز"
            textSize = 15f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            isAllCaps = false
            background = createPillDrawable("#0A3B22", NEON_BORDER, 3, 40f)
            setPadding(24, 28, 24, 28)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = 16 }
        }
        adminBtn.setOnClickListener {
            requestDeviceAdminPermission()
        }

        val notifBtn = Button(this).apply {
            text = if (notifActive) "الإشعارات مفعّلة ✓" else "طلب صلاحية الإشعارات"
            textSize = 15f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            isAllCaps = false
            background = createPillDrawable("#0D2419", "#22C55E", 2, 40f)
            setPadding(24, 26, 24, 26)
        }
        notifBtn.setOnClickListener {
            requestNotificationPermissionIfNeeded(forceToast = true)
        }

        panel.addView(header)
        panel.addView(adminStatus)
        panel.addView(adminBtn)
        panel.addView(notifBtn)

        if (isAdmin) {
            val modeInfo = TextView(this).apply {
                text = "وضع الأدمن نشط: الكود محمي من الإزالة المباشرة"
                textSize = 13f
                setTextColor(Color.parseColor(GOLD_ADMIN))
                gravity = Gravity.CENTER
                setPadding(0, 16, 0, 0)
            }
            panel.addView(modeInfo)
        }

        return panel
    }

    private fun startTimer(expiresAt: Long) {
        timerRunnable = object : Runnable {
            override fun run() {
                val remaining = expiresAt - System.currentTimeMillis()
                if (remaining <= 0L) {
                    prefs.edit().remove(KEY_CODE).remove(KEY_EXPIRES).putBoolean(KEY_IS_ADMIN, false).apply()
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
                    "اختر تفعيل صلاحية المشرف لإدارة الجهاز في WALED CONTROL PRO."
                )
            }
            startActivity(intent)
        } else {
            try {
                startActivity(Intent(Settings.ACTION_SECURITY_SETTINGS))
            } catch (_: Exception) {
                Toast.makeText(this, "صلاحية مشرف الجهاز مفعّلة", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun isNotificationPermissionGranted(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
    }

    private fun requestNotificationPermissionIfNeeded(forceToast: Boolean = false) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (!isNotificationPermissionGranted()) {
                ActivityCompat.requestPermissions(
                    this,
                    arrayOf(Manifest.permission.POST_NOTIFICATIONS),
                    REQ_NOTIFICATIONS
                )
            } else if (forceToast) {
                Toast.makeText(this, "صلاحية الإشعارات مفعّلة", Toast.LENGTH_SHORT).show()
            }
        } else if (forceToast) {
            Toast.makeText(this, "الإشعارات مفعّلة تلقائياً", Toast.LENGTH_SHORT).show()
        }
    }

    private fun createNeonBackground(hasArtwork: Boolean): GradientDrawable {
        return GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(
                Color.parseColor("#04190E"),
                Color.parseColor("#020B06"),
                Color.parseColor(BG_DARK)
            )
        ).apply {
            cornerRadius = 40f
            if (!hasArtwork) {
                setStroke(3, Color.parseColor(NEON_BORDER))
            }
        }
    }

    private fun createPillDrawable(
        fillHex: String,
        strokeHex: String,
        strokeWidth: Int,
        radius: Float
    ): GradientDrawable {
        return GradientDrawable().apply {
            setColor(Color.parseColor(fillHex))
            setStroke(strokeWidth, Color.parseColor(strokeHex))
            cornerRadius = radius
        }
    }
}
