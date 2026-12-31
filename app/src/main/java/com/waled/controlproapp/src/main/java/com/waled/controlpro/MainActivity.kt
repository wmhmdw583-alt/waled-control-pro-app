package com.waled.controlpro

import android.Manifest
import android.app.admin.DevicePolicyManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.Ringtone
import android.media.RingtoneManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.MediaStore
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
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.SecureRandom
import kotlin.math.sin

class MainActivity : ComponentActivity() {

    private val prefs by lazy { getSharedPreferences("waled_control_prefs", Context.MODE_PRIVATE) }
    private val handler = Handler(Looper.getMainLooper())
    private var timerRunnable: Runnable? = null
    private var activeRingtone: Ringtone? = null
    private var splashShownThisSession = false

    private lateinit var rootContainer: LinearLayout
    private lateinit var countdownText: TextView

    companion object {
        private const val REQ_NOTIFICATIONS = 1001
        private const val REQ_EXTRA_PERMS = 1002
        private const val KEY_CODE = "license_code"
        private const val KEY_EXPIRES = "license_expires_at"
        private const val KEY_IS_ADMIN = "license_is_admin"
        private const val KEY_REVOKED = "revoked_by_admin"
        private const val KEY_CODES_JSON = "managed_codes_json"
        private const val KEY_DEVICES_JSON = "managed_devices_json"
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

        ensureDefaultStore()

        if (!splashShownThisSession) {
            splashShownThisSession = true
            renderElectricIntro { renderScreen() }
        } else {
            renderScreen()
        }
    }

    override fun onResume() {
        super.onResume()
        if (splashShownThisSession && rootContainer.childCount > 0) {
            renderScreen()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        stopTimer()
        stopLocalAlert()
    }

    private fun renderElectricIntro(onDone: () -> Unit) {
        stopTimer()
        rootContainer.removeAllViews()

        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            background = createPillDrawable("#02140A", NEON_BORDER, 4, 44f)
            setPadding(36, 90, 36, 90)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = 120 }
        }

        val boltTv = TextView(this).apply {
            text = "⚡ ♛ ⚡"
            textSize = 48f
            setTextColor(Color.parseColor(NEON_BORDER))
            gravity = Gravity.CENTER
        }
        val titleTv = TextView(this).apply {
            text = "WALED CONTROL PRO"
            textSize = 24f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(0, 18, 0, 8)
        }
        val statusTv = TextView(this).apply {
            text = "جاري تهيئة النظام الكهربائي..."
            textSize = 15f
            setTextColor(Color.parseColor(GOLD_ADMIN))
            gravity = Gravity.CENTER
        }
        val skipBtn = Button(this).apply {
            text = "تخطي المقدمة"
            textSize = 14f
            setTextColor(Color.WHITE)
            isAllCaps = false
            background = createPillDrawable("#0B4F2B", NEON_BORDER, 2, 30f)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = 32 }
            setOnClickListener {
                handler.removeCallbacksAndMessages(null)
                onDone()
            }
        }

        box.addView(boltTv)
        box.addView(titleTv)
        box.addView(statusTv)
        box.addView(skipBtn)
        rootContainer.addView(box)

        playElectricPulseSound()

        var step = 0
        val flicker = object : Runnable {
            override fun run() {
                step++
                val isFlash = step % 2 == 1
                box.setBackgroundColor(Color.parseColor(if (isFlash) "#0E3F24" else "#020B06"))
                boltTv.setTextColor(Color.parseColor(if (isFlash) GOLD_ADMIN else NEON_BORDER))
                statusTv.text = if (step < 4) "نبض كهربائي #$step..." else "اكتمال التهيئة"
                if (step < 6) {
                    handler.postDelayed(this, 180L)
                } else {
                    onDone()
                }
            }
        }
        handler.post(flicker)
    }

    private fun playElectricPulseSound() {
        Thread {
            try {
                val sampleRate = 22050
                val durationSec = 0.45
                val count = (sampleRate * durationSec).toInt()
                val track = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(sampleRate)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build()
                    )
                    .setBufferSizeInBytes(count * 2)
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .build()

                val pcm = ShortArray(count)
                for (i in 0 until count) {
                    val t = i.toDouble() / sampleRate
                    val buzz = sin(2.0 * Math.PI * 140.0 * t) + 0.5 * sin(2.0 * Math.PI * 420.0 * t)
                    val env = 1.0 - (i.toDouble() / count)
                    pcm[i] = (buzz * env * Short.MAX_VALUE * 0.25).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
                }
                track.write(pcm, 0, pcm.size)
                track.play()
                Thread.sleep(500)
                track.release()
            } catch (_: Exception) {
            }
        }.start()
    }

    private fun ensureDefaultStore() {
        if (!prefs.contains(KEY_CODES_JSON)) {
            val root = JSONObject().apply {
                put(DEFAULT_ADMIN_CODE, JSONObject().put("type", "admin").put("active", true))
            }
            prefs.edit().putString(KEY_CODES_JSON, root.toString()).apply()
        }
        if (!prefs.contains(KEY_DEVICES_JSON)) {
            prefs.edit().putString(KEY_DEVICES_JSON, "{}").apply()
        }
    }

    private fun getCodesMap(): JSONObject = JSONObject(prefs.getString(KEY_CODES_JSON, "{}") ?: "{}")
    private fun saveCodesMap(obj: JSONObject) = prefs.edit().putString(KEY_CODES_JSON, obj.toString()).apply()

    private fun getDevicesMap(): JSONObject = JSONObject(prefs.getString(KEY_DEVICES_JSON, "{}") ?: "{}")
    private fun saveDevicesMap(obj: JSONObject) = prefs.edit().putString(KEY_DEVICES_JSON, obj.toString()).apply()

    private fun currentDeviceId(): String =
        Settings.Secure.getString(contentResolver, Settings.Secure.ANDROID_ID) ?: "UNKNOWN_DEVICE"

    private fun renderScreen() {
        if (hasValidLicense()) {
            renderActivatedScreen()
        } else {
            renderActivationScreen()
        }
    }

    private fun hasValidLicense(): Boolean {
        if (prefs.getBoolean(KEY_REVOKED, false)) return false
        val code = prefs.getString(KEY_CODE, null) ?: return false
        val expiresAt = prefs.getLong(KEY_EXPIRES, 0L)
        if (code.isBlank() || expiresAt <= System.currentTimeMillis()) return false

        val codes = getCodesMap()
        if (codes.has(code)) {
            val active = codes.optJSONObject(code)?.optBoolean("active", true) ?: true
            if (!active) return false
        }
        val devices = getDevicesMap()
        val devObj = devices.optJSONObject(currentDeviceId())
        if (devObj != null && devObj.optBoolean("blocked", false)) return false
        return true
    }

    private fun renderActivationScreen() {
        stopTimer()
        rootContainer.removeAllViews()

        val heroBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            background = createNeonBackground(hasArtwork = true)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 540).apply {
                bottomMargin = 24
            }
        }
        val resId = resources.getIdentifier("bg_neon_crown", "drawable", packageName)
        if (resId != 0) {
            heroBox.addView(ImageView(this).apply {
                setImageResource(resId)
                scaleType = ImageView.ScaleType.CENTER_CROP
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.MATCH_PARENT
                )
            })
        } else {
            heroBox.addView(TextView(this).apply {
                text = "♛"
                textSize = 68f
                setTextColor(Color.parseColor(NEON_BORDER))
                gravity = Gravity.CENTER
            })
            heroBox.addView(TextView(this).apply {
                text = "WALED CONTROL PRO"
                textSize = 22f
                setTypeface(null, Typeface.BOLD)
                setTextColor(Color.WHITE)
                gravity = Gravity.CENTER
            })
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
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = 20
            }
        }

        val activateBtn = Button(this).apply {
            text = "»   تفعيل الكود"
            textSize = 18f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            isAllCaps = false
            background = createPillDrawable("#0B4F2B", NEON_BORDER, 4, 90f)
            setPadding(36, 34, 36, 34)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = 20
            }
        }

        activateBtn.setOnClickListener {
            val entered = codeInput.text.toString().trim().uppercase()
            if (entered.length < 4) {
                Toast.makeText(this, "أدخل كوداً صحيحاً", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }

            val codes = getCodesMap()
            val entryObj = codes.optJSONObject(entered)
            if (entryObj != null && !entryObj.optBoolean("active", true)) {
                Toast.makeText(this, "هذا الكود موقوف من الإدارة", Toast.LENGTH_LONG).show()
                return@setOnClickListener
            }

            val isAdmin = entered == DEFAULT_ADMIN_CODE || entered.startsWith("ADMIN-") || entryObj?.optString("type") == "admin"

            if (!isAdmin && !hasAllRequiredPermissionsForUser()) {
                Toast.makeText(this, "يجب الموافقة على جميع الصلاحيات أولاً قبل تفعيل كود المستخدم", Toast.LENGTH_LONG).show()
                requestAllUserPermissions()
                return@setOnClickListener
            }

            val durationMs = if (isAdmin) 365L * 86400_000L else 30L * 86400_000L
            prefs.edit()
                .putString(KEY_CODE, entered)
                .putLong(KEY_EXPIRES, System.currentTimeMillis() + durationMs)
                .putBoolean(KEY_IS_ADMIN, isAdmin)
                .putBoolean(KEY_REVOKED, false)
                .apply()

            val devices = getDevicesMap()
            val devId = currentDeviceId()
            devices.put(
                devId,
                JSONObject()
                    .put("code", entered)
                    .put("role", if (isAdmin) "admin" else "user")
                    .put("blocked", false)
                    .put("last_seen", System.currentTimeMillis())
            )
            saveDevicesMap(devices)

            renderScreen()
            if (isAdmin && !isDeviceAdminActive()) requestDeviceAdminPermission()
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
            background = createPillDrawable(NEON_DARK, if (isAdmin) GOLD_ADMIN else NEON_BORDER, 3, 44f)
            setPadding(36, 40, 36, 40)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = 20
            }
        }
        statusCard.addView(TextView(this).apply {
            text = if (isAdmin) "♛  وضع الإدارة (أدمن) مفعّل" else "✓  التفعيل نشط"
            textSize = 22f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor(if (isAdmin) GOLD_ADMIN else NEON_BORDER))
            gravity = Gravity.CENTER
        })
        statusCard.addView(TextView(this).apply {
            text = "الكود: $code | الجهاز: ${currentDeviceId()}"
            textSize = 13f
            setTextColor(Color.parseColor(TEXT_MUTED))
            gravity = Gravity.CENTER
            setPadding(0, 8, 0, 14)
        })
        countdownText = TextView(this).apply {
            text = formatRemaining(expiresAt - System.currentTimeMillis())
            textSize = 20f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
        }
        statusCard.addView(countdownText)
        rootContainer.addView(statusCard)
        rootContainer.addView(buildPermissionsPanel(isAdmin = isAdmin))

        if (isAdmin) {
            rootContainer.addView(buildAdminFullConsole())
            rootContainer.addView(Button(this).apply {
                text = "إيقاف الكود الحالي (أدمن)"
                textSize = 15f
                setTypeface(null, Typeface.BOLD)
                setTextColor(Color.WHITE)
                isAllCaps = false
                background = createPillDrawable("#4A1010", "#EF4444", 3, 40f)
                setPadding(28, 26, 28, 26)
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = 18
                }
                setOnClickListener {
                    stopLocalAlert()
                    prefs.edit().putBoolean(KEY_REVOKED, true).remove(KEY_CODE).remove(KEY_EXPIRES).putBoolean(KEY_IS_ADMIN, false).apply()
                    renderActivationScreen()
                }
            })
        }

        startTimer(expiresAt)
    }

    private fun buildAdminFullConsole(): LinearLayout {
        val codes = getCodesMap()
        val devices = getDevicesMap()
        val battery = getBatteryPercent()
        val netText = if (isInternetAvailable()) "متصل" else "غير متصل"

        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = createPillDrawable("#061A10", GOLD_ADMIN, 2, 36f)
            setPadding(28, 28, 28, 28)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = 18
            }
        }

        val infoTv = TextView(this).apply {
            text = "♛ غرفة تحكم الأدمن الكاملة\n" +
                "البطارية: ${if (battery >= 0) "$battery%" else "غير متاح"} | الإنترنت: $netText\n" +
                "عدد الأكواد: ${codes.length()} | الأجهزة المسجلة: ${devices.length()}"
            textSize = 14f
            setTextColor(Color.parseColor(TEXT_MUTED))
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, 16)
        }
        panel.addView(infoTv)

        fun addAction(label: String, bg: String, stroke: String, action: () -> Unit) {
            panel.addView(Button(this).apply {
                text = label
                textSize = 14f
                setTypeface(null, Typeface.BOLD)
                setTextColor(Color.WHITE)
                isAllCaps = false
                background = createPillDrawable(bg, stroke, 2, 30f)
                setPadding(18, 22, 18, 22)
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = 10
                }
                setOnClickListener { action() }
            })
        }

        addAction("👑 إنشاء كود أدمن جديد", "#0A3B22", GOLD_ADMIN) {
            val newCode = "ADMIN-${randomHex(6)}"
            val map = getCodesMap()
            map.put(newCode, JSONObject().put("type", "admin").put("active", true))
            saveCodesMap(map)
            copyToClipboard(newCode, "تم نسخ كود الأدمن: $newCode")
            renderActivatedScreen()
        }

        addAction("🎟️ إنشاء كود مستخدم جديد", "#0A3B22", NEON_BORDER) {
            val newCode = "WALED-${randomHex(6)}"
            val map = getCodesMap()
            map.put(newCode, JSONObject().put("type", "user").put("active", true))
            saveCodesMap(map)
            copyToClipboard(newCode, "تم نسخ كود المستخدم: $newCode")
            renderActivatedScreen()
        }

        addAction("📋 عرض / نسخ كل الأكواد", "#0D2419", "#22C55E") {
            val summary = buildCodesSummary(getCodesMap())
            copyToClipboard(summary, "تم نسخ قائمة الأكواد")
            Toast.makeText(this, summary, Toast.LENGTH_LONG).show()
        }

        addAction("📱 عرض الأجهزة المسجلة", "#0D2419", "#22C55E") {
            val summary = buildDevicesSummary(getDevicesMap())
            copyToClipboard(summary, "تم نسخ قائمة الأجهزة")
            Toast.makeText(this, summary, Toast.LENGTH_LONG).show()
        }

        addAction("⛔ تبديل حالة إيقاف الجهاز الحالي", "#3A1D08", "#F59E0B") {
            val map = getDevicesMap()
            val devId = currentDeviceId()
            val cur = map.optJSONObject(devId) ?: JSONObject().put("code", prefs.getString(KEY_CODE, "")).put("blocked", false)
            val nextBlocked = !cur.optBoolean("blocked", false)
            cur.put("blocked", nextBlocked)
            map.put(devId, cur)
            saveDevicesMap(map)
            Toast.makeText(this, if (nextBlocked) "تم حظر الجهاز محلياً" else "تم فك حظر الجهاز", Toast.LENGTH_SHORT).show()
        }

        addAction("🖼️ فتح معرض الصور المحلي", "#0A3B22", NEON_BORDER) {
            startActivity(Intent(Intent.ACTION_PICK, MediaStore.Images.Media.EXTERNAL_CONTENT_URI))
        }

        addAction("📂 فحص مجلد ملفات التطبيق المحلي", "#0A3B22", NEON_BORDER) {
            val files = filesDir.listFiles()?.joinToString(", ") { it.name }.orEmpty()
            Toast.makeText(this, if (files.isBlank()) "لا توجد ملفات داخلية" else "الملفات: $files", Toast.LENGTH_LONG).show()
        }

        addAction("🔊 تشغيل تنبيه صوتي + اهتزاز مستمر", "#132A4A", "#38BDF8") {
            startLocalAlert(withSound = true)
        }

        addAction("📳 تشغيل اهتزاز مستمر فقط", "#132A4A", "#38BDF8") {
            startLocalAlert(withSound = false)
        }

        addAction("⏹️ إيقاف التنبيه والاهتزاز فوراً", "#4A1010", "#EF4444") {
            stopLocalAlert()
            Toast.makeText(this, "تم إيقاف التنبيه", Toast.LENGTH_SHORT).show()
        }

        addAction("📤 تصدير JSON للبوت (نسخ)", "#062B17", GOLD_ADMIN) {
            val exportObj = JSONObject()
                .put("codes", getCodesMap())
                .put("devices", getDevicesMap())
                .put("local_files", JSONArray(File(filesDir.absolutePath).list()?.toList() ?: emptyList<String>()))
            copyToClipboard(exportObj.toString(2), "تم نسخ تقرير JSON للمزامنة مع البوت")
        }

        return panel
    }

    private fun buildCodesSummary(map: JSONObject): String {
        if (map.length() == 0) return "لا توجد أكواد"
        val sb = StringBuilder()
        map.keys().forEach { k ->
            val obj = map.optJSONObject(k)
            val status = if (obj?.optBoolean("active", true) == true) "نشط" else "موقوف"
            sb.append("$k (${obj?.optString("type")} - $status)\n")
        }
        return sb.toString().trim()
    }

    private fun buildDevicesSummary(map: JSONObject): String {
        if (map.length() == 0) return "لا توجد أجهزة مسجلة"
        val sb = StringBuilder()
        map.keys().forEach { id ->
            val obj = map.optJSONObject(id)
            val state = if (obj?.optBoolean("blocked", false) == true) "محظور" else "نشط"
            sb.append("$id | ${obj?.optString("code")} | $state\n")
        }
        return sb.toString().trim()
    }

    private fun randomHex(len: Int): String {
        val rnd = SecureRandom()
        return (1..len).joinToString("") { rnd.nextInt(16).toString(16).uppercase() }
    }

    private fun copyToClipboard(text: String, toast: String) {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("waled_pro", text))
        Toast.makeText(this, toast, Toast.LENGTH_SHORT).show()
    }

    private fun buildPermissionsPanel(isAdmin: Boolean): LinearLayout {
        val adminActive = isDeviceAdminActive()
        val notifActive = isNotificationPermissionGranted()

        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = createPillDrawable("#071910", "#14532D", 2, 40f)
            setPadding(30, 30, 30, 30)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        }
        panel.addView(TextView(this).apply {
            text = "صلاحيات الجهاز والتحكم"
            textSize = 16f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, 12)
        })
        panel.addView(TextView(this).apply {
            text = if (adminActive) "مشرف الجهاز: مفعّل ✓" else "مشرف الجهاز: غير مفعّل"
            textSize = 14f
            setTextColor(Color.parseColor(if (adminActive) NEON_BORDER else "#F59E0B"))
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, 12)
        })
        panel.addView(Button(this).apply {
            text = if (adminActive) "إدارة / مراجعة صلاحية المشرف" else "تفعيل صلاحية مشرف الجهاز"
            textSize = 15f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            isAllCaps = false
            background = createPillDrawable("#0A3B22", NEON_BORDER, 3, 40f)
            setPadding(24, 26, 24, 26)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = 14
            }
            setOnClickListener { requestDeviceAdminPermission() }
        })
        panel.addView(Button(this).apply {
            text = if (notifActive) "الإشعارات مفعّلة ✓" else "طلب صلاحية الإشعارات"
            textSize = 15f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            isAllCaps = false
            background = createPillDrawable("#0D2419", "#22C55E", 2, 40f)
            setPadding(24, 24, 24, 24)
            setOnClickListener { requestNotificationPermissionIfNeeded(forceToast = true) }
        })
        if (isAdmin) {
            panel.addView(TextView(this).apply {
                text = "وضع الأدمن نشط: الكود محمي من الإزالة المباشرة"
                textSize = 13f
                setTextColor(Color.parseColor(GOLD_ADMIN))
                gravity = Gravity.CENTER
                setPadding(0, 14, 0, 0)
            })
        }
        return panel
    }

    private fun hasAllRequiredPermissionsForUser(): Boolean {
        val adminOk = isDeviceAdminActive()
        val notifOk = isNotificationPermissionGranted()
        val camOk = ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        val locOk = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val mediaOk = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(this, Manifest.permission.READ_MEDIA_IMAGES) == PackageManager.PERMISSION_GRANTED
        } else true
        return adminOk && notifOk && camOk && locOk && mediaOk
    }

    private fun requestAllUserPermissions() {
        if (!isDeviceAdminActive()) {
            requestDeviceAdminPermission()
            return
        }
        val list = mutableListOf(Manifest.permission.CAMERA, Manifest.permission.ACCESS_COARSE_LOCATION)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            list.add(Manifest.permission.POST_NOTIFICATIONS)
            list.add(Manifest.permission.READ_MEDIA_IMAGES)
        }
        ActivityCompat.requestPermissions(this, list.toTypedArray(), REQ_EXTRA_PERMS)
    }

    private fun getBatteryPercent(): Int {
        val intent = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        return if (level >= 0 && scale > 0) (level * 100) / scale else -1
    }

    private fun isInternetAvailable(): Boolean {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val net = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(net) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    private fun startLocalAlert(withSound: Boolean) {
        stopLocalAlert()
        val pattern = longArrayOf(0, 600, 300, 600, 300)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val vm = getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
            vm.defaultVibrator.vibrate(VibrationEffect.createWaveform(pattern, 0))
        } else {
            @Suppress("DEPRECATION")
            val v = getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
            @Suppress("DEPRECATION")
            v.vibrate(pattern, 0)
        }
        if (withSound) {
            val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            activeRingtone = RingtoneManager.getRingtone(applicationContext, uri)?.apply {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) isLooping = true
                play()
            }
        }
        Toast.makeText(this, "التنبيه نشط — اضغط إيقاف التنبيه لإنهائه", Toast.LENGTH_SHORT).show()
    }

    private fun stopLocalAlert() {
        activeRingtone?.stop()
        activeRingtone = null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val vm = getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
            vm.defaultVibrator.cancel()
        } else {
            @Suppress("DEPRECATION")
            val v = getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
            @Suppress("DEPRECATION")
            v.cancel()
        }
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
        val total = (ms / 1000L).coerceAtLeast(0L)
        val days = total / 86400
        val h = (total % 86400) / 3600
        val m = (total % 3600) / 60
        val s = total % 60
        return if (days > 0) String.format("%d يوم  |  %02d:%02d:%02d", days, h, m, s)
        else String.format("%02d:%02d:%02d", h, m, s)
    }

    private fun isDeviceAdminActive(): Boolean {
        val dpm = getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
        return dpm.isAdminActive(ComponentName(this, WaledDeviceAdminReceiver::class.java))
    }

    private fun requestDeviceAdminPermission() {
        val dpm = getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
        val component = ComponentName(this, WaledDeviceAdminReceiver::class.java)
        if (!dpm.isAdminActive(component)) {
            startActivity(Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN).apply {
                putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, component)
                putExtra(DevicePolicyManager.EXTRA_ADD_EXPLANATION, "تفعيل صلاحية المشرف لإدارة WALED CONTROL PRO.")
            })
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
        return ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
    }

    private fun requestNotificationPermissionIfNeeded(forceToast: Boolean = false) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (!isNotificationPermissionGranted()) {
                ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQ_NOTIFICATIONS)
            } else if (forceToast) {
                Toast.makeText(this, "صلاحية الإشعارات مفعّلة", Toast.LENGTH_SHORT).show()
            }
        } else if (forceToast) {
            Toast.makeText(this, "الإشعارات مفعّلة تلقائياً", Toast.LENGTH_SHORT).show()
        }
    }

    private fun createNeonBackground(hasArtwork: Boolean): GradientDrawable =
        GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(Color.parseColor("#04190E"), Color.parseColor("#020B06"), Color.parseColor(BG_DARK))
        ).apply {
            cornerRadius = 40f
            if (!hasArtwork) setStroke(3, Color.parseColor(NEON_BORDER))
        }

    private fun createPillDrawable(fillHex: String, strokeHex: String, strokeWidth: Int, radius: Float): GradientDrawable =
        GradientDrawable().apply {
            setColor(Color.parseColor(fillHex))
            setStroke(strokeWidth, Color.parseColor(strokeHex))
            cornerRadius = radius
        }
}
