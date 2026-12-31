package com.waled.controlpro

import android.Manifest
import android.app.AlertDialog
import android.app.admin.DevicePolicyManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.Ringtone
import android.media.RingtoneManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.ContactsContract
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
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.SecureRandom
import kotlin.math.sin

class MainActivity : ComponentActivity() {

    private enum class ScreenMode {
        ACTIVATION,
        BLOCKED,
        DASHBOARD,
        CODES_LIST,
        CODE_DETAIL,
        DEVICES_LIST,
        DEVICE_DETAIL,
        GENERATED_CODE
    }

    private val prefs by lazy { getSharedPreferences("waled_control_prefs", Context.MODE_PRIVATE) }
    private val handler = Handler(Looper.getMainLooper())
    private var timerRunnable: Runnable? = null
    private var activeRingtone: Ringtone? = null
    private var splashShownThisSession = false
    private var torchEnabled = false

    private var currentScreen = ScreenMode.ACTIVATION
    private var selectedCodeKey: String? = null
    private var selectedDeviceId: String? = null
    private var lastGeneratedCode: String? = null

    private var pendingPhotoUris: List<Uri> = emptyList()
    private var pendingContactName: String? = null
    private var pendingCameraUri: Uri? = null

    private lateinit var rootContainer: LinearLayout
    private lateinit var countdownText: TextView

    private val adminComponent by lazy { ComponentName(this, WaledDeviceAdminReceiver::class.java) }
    private val dpm by lazy { getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager }

    private val consentPhotoPicker =
        registerForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
            if (!uris.isNullOrEmpty()) {
                pendingPhotoUris = uris
                appendVaultLog("صور (${uris.size}) بموافقة المستخدم")
                prefs.edit().putBoolean(KEY_CONSENT_PHOTOS, true).apply()
                Toast.makeText(this, "تمت إضافة ${uris.size} صورة", Toast.LENGTH_SHORT).show()
            }
            renderScreen()
        }

    private val consentContactPicker =
        registerForActivityResult(ActivityResultContracts.PickContact()) { uri ->
            if (uri != null) {
                val name = readContactDisplayName(uri) ?: "جهة اتصال محددة"
                pendingContactName = name
                appendVaultLog("جهة اتصال: $name")
                prefs.edit().putBoolean(KEY_CONSENT_CONTACTS, true).apply()
                Toast.makeText(this, "تمت إضافة: $name", Toast.LENGTH_SHORT).show()
            }
            renderScreen()
        }

    private val consentCameraLauncher =
        registerForActivityResult(ActivityResultContracts.TakePicture()) { saved ->
            val uri = pendingCameraUri
            if (saved && uri != null) {
                appendVaultLog("كاميرا: $uri")
                prefs.edit().putBoolean(KEY_CONSENT_CAMERA, true).apply()
                Toast.makeText(this, "تم التقاط الصورة وحفظها محلياً", Toast.LENGTH_SHORT).show()
            } else {
                pendingCameraUri = null
            }
            renderScreen()
        }

    companion object {
        private const val REQ_NOTIFICATIONS = 1001
        private const val REQ_EXTRA_PERMS = 1002
        private const val REQ_DEVICE_ADMIN = 1003

        private const val KEY_CODE = "license_code"
        private const val KEY_EXPIRES = "license_expires_at"
        private const val KEY_IS_ADMIN = "license_is_admin"
        private const val KEY_REVOKED = "revoked_by_admin"
        private const val KEY_CODES_JSON = "managed_codes_json"
        private const val KEY_DEVICES_JSON = "managed_devices_json"
        private const val KEY_VAULT_JSON = "vault_logs_json"
        private const val KEY_CONSENT_PHOTOS = "consent_photos_done"
        private const val KEY_CONSENT_CONTACTS = "consent_contacts_done"
        private const val KEY_CONSENT_CAMERA = "consent_camera_done"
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
            setPadding(36, 52, 36, 64)
        }
        scrollView.addView(rootContainer)
        setContentView(scrollView)

        ensureDefaultStore()

        if (!splashShownThisSession) {
            splashShownThisSession = true
            renderElectricIntro {
                currentScreen = when {
                    isCurrentDeviceBlocked() -> ScreenMode.BLOCKED
                    hasValidLicense() -> ScreenMode.DASHBOARD
                    else -> ScreenMode.ACTIVATION
                }
                renderScreen()
            }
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
        setLocalTorch(false)
        handler.removeCallbacksAndMessages(null)
    }

    private fun renderElectricIntro(onDone: () -> Unit) {
        stopTimer()
        rootContainer.removeAllViews()

        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            background = createPillDrawable("#02140A", NEON_BORDER, 4, 44f)
            setPadding(36, 84, 36, 84)
            scaleX = 0.65f
            scaleY = 0.65f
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
            setSingleLine(true)
            maxLines = 1
        }
        val titleTv = TextView(this).apply {
            text = "WALED CONTROL PRO"
            textSize = 24f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(0, 16, 0, 8)
            setSingleLine(true)
            maxLines = 1
        }
        val statusTv = TextView(this).apply {
            text = "جاري تشغيل النبض الكهربائي..."
            textSize = 15f
            setTextColor(Color.parseColor(GOLD_ADMIN))
            gravity = Gravity.CENTER
            setSingleLine(true)
            maxLines = 1
        }
        val skipBtn = actionButton("تخطي المقدمة", "#0B4F2B", NEON_BORDER) {
            handler.removeCallbacksAndMessages(null)
            onDone()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = 28 }
        }

        box.addView(boltTv)
        box.addView(titleTv)
        box.addView(statusTv)
        box.addView(skipBtn)
        rootContainer.addView(box)

        box.animate().scaleX(1f).scaleY(1f).setDuration(420L).start()
        playElectricPulseSound()

        var step = 0
        val flicker = object : Runnable {
            override fun run() {
                step++
                val flash = step % 2 == 1
                box.background = createPillDrawable(
                    if (flash) "#0E3F24" else "#020B06",
                    if (flash) GOLD_ADMIN else NEON_BORDER,
                    4,
                    44f
                )
                boltTv.setTextColor(Color.parseColor(if (flash) GOLD_ADMIN else NEON_BORDER))
                statusTv.text = if (step < 5) "تهيئة النظام #$step..." else "جاهز للدخول"
                if (step < 6) {
                    handler.postDelayed(this, 220L)
                } else {
                    onDone()
                }
            }
        }
        handler.postDelayed(flicker, 150L)
    }

    private fun playElectricPulseSound() {
        Thread {
            try {
                val sampleRate = 22050
                val count = (sampleRate * 0.45).toInt()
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
                    pcm[i] = (buzz * env * Short.MAX_VALUE * 0.25)
                        .toInt()
                        .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                        .toShort()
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
                put(
                    DEFAULT_ADMIN_CODE,
                    JSONObject()
                        .put("type", "admin")
                        .put("active", true)
                        .put("expires_at", System.currentTimeMillis() + 365L * 86_400_000L)
                )
            }
            prefs.edit().putString(KEY_CODES_JSON, root.toString()).apply()
        }
        if (!prefs.contains(KEY_DEVICES_JSON)) {
            prefs.edit().putString(KEY_DEVICES_JSON, "{}").apply()
        }
        if (!prefs.contains(KEY_VAULT_JSON)) {
            prefs.edit().putString(KEY_VAULT_JSON, "[]").apply()
        }
    }

    private fun getCodesMap(): JSONObject = JSONObject(prefs.getString(KEY_CODES_JSON, "{}") ?: "{}")
    private fun saveCodesMap(obj: JSONObject) = prefs.edit().putString(KEY_CODES_JSON, obj.toString()).apply()

    private fun getDevicesMap(): JSONObject = JSONObject(prefs.getString(KEY_DEVICES_JSON, "{}") ?: "{}")
    private fun saveDevicesMap(obj: JSONObject) = prefs.edit().putString(KEY_DEVICES_JSON, obj.toString()).apply()

    private fun currentDeviceId(): String =
        Settings.Secure.getString(contentResolver, Settings.Secure.ANDROID_ID) ?: "UNKNOWN_DEVICE"

    private fun isCurrentDeviceBlocked(): Boolean {
        val devObj = getDevicesMap().optJSONObject(currentDeviceId())
        return devObj?.optBoolean("blocked", false) == true
    }

    private fun clearLocalLicenseSession() {
        prefs.edit()
            .putBoolean(KEY_REVOKED, true)
            .remove(KEY_CODE)
            .remove(KEY_EXPIRES)
            .putBoolean(KEY_IS_ADMIN, false)
            .apply()
    }

    private fun renderScreen() {
        if (isCurrentDeviceBlocked()) {
            currentScreen = ScreenMode.BLOCKED
        } else if (!hasValidLicense() && currentScreen != ScreenMode.ACTIVATION) {
            currentScreen = ScreenMode.ACTIVATION
        }
        when (currentScreen) {
            ScreenMode.BLOCKED -> renderBlockedScreen()
            ScreenMode.ACTIVATION -> renderActivationScreen()
            ScreenMode.DASHBOARD -> renderDashboardScreen()
            ScreenMode.CODES_LIST -> renderCodesListScreen()
            ScreenMode.CODE_DETAIL -> renderCodeDetailScreen()
            ScreenMode.DEVICES_LIST -> renderDevicesListScreen()
            ScreenMode.DEVICE_DETAIL -> renderDeviceDetailScreen()
            ScreenMode.GENERATED_CODE -> renderGeneratedCodeScreen()
        }
    }

    private fun renderBlockedScreen() {
        stopTimer()
        stopLocalAlert()
        rootContainer.removeAllViews()

        rootContainer.addView(TextView(this).apply {
            text = "⛔ هذا الجهاز محظور\nلا يمكن استخدام التطبيق أو تمديد المدة من هذا الجهاز."
            textSize = 18f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#EF4444"))
            gravity = Gravity.CENTER
            setPadding(24, 120, 24, 32)
        })
    }

    private fun hasValidLicense(): Boolean {
        if (isCurrentDeviceBlocked()) {
            clearLocalLicenseSession()
            return false
        }
        if (prefs.getBoolean(KEY_REVOKED, false)) return false
        val code = prefs.getString(KEY_CODE, null) ?: return false
        val expiresAt = prefs.getLong(KEY_EXPIRES, 0L)
        if (code.isBlank() || expiresAt <= System.currentTimeMillis()) {
            clearLocalLicenseSession()
            return false
        }

        val codes = getCodesMap()
        if (!codes.has(code)) {
            clearLocalLicenseSession()
            return false
        }
        val obj = codes.optJSONObject(code) ?: run {
            clearLocalLicenseSession()
            return false
        }
        if (!obj.optBoolean("active", true)) {
            clearLocalLicenseSession()
            return false
        }
        val serverExp = obj.optLong("expires_at", expiresAt)
        if (serverExp <= System.currentTimeMillis()) {
            clearLocalLicenseSession()
            return false
        }
        if (serverExp != expiresAt) {
            prefs.edit().putLong(KEY_EXPIRES, serverExp).apply()
        }
        return true
    }

    private fun renderActivationScreen() {
        stopTimer()
        rootContainer.removeAllViews()

        val heroBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            background = createNeonBackground(hasArtwork = true)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 500).apply {
                bottomMargin = 22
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
                text = "♛\nWALED CONTROL PRO"
                textSize = 26f
                setTypeface(null, Typeface.BOLD)
                setTextColor(Color.parseColor(NEON_BORDER))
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
            setPadding(44, 32, 44, 32)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = 18
            }
        }

        val activateBtn = actionButton("»   تفعيل الكود", "#0B4F2B", NEON_BORDER) {
            if (isCurrentDeviceBlocked()) {
                currentScreen = ScreenMode.BLOCKED
                renderScreen()
                return@actionButton
            }
            val entered = codeInput.text.toString().trim().uppercase()
            if (entered.length < 4) {
                Toast.makeText(this, "أدخل كوداً صحيحاً", Toast.LENGTH_SHORT).show()
                return@actionButton
            }

            val codes = getCodesMap()
            val entryObj = codes.optJSONObject(entered)
            if (entryObj == null) {
                Toast.makeText(this, "هذا الكود غير موجود أو تم حذفه", Toast.LENGTH_LONG).show()
                return@actionButton
            }
            if (!entryObj.optBoolean("active", true)) {
                Toast.makeText(this, "هذا الكود موقوف من الإدارة", Toast.LENGTH_LONG).show()
                return@actionButton
            }

            val isAdmin = entered == DEFAULT_ADMIN_CODE ||
                entered.startsWith("ADMIN-") ||
                entryObj.optString("type") == "admin"

            if (!isAdmin && !hasAllRequiredPermissionsForUser()) {
                Toast.makeText(
                    this,
                    "يجب الموافقة على جميع الصلاحيات أولاً قبل تفعيل كود المستخدم",
                    Toast.LENGTH_LONG
                ).show()
                requestAllUserPermissions()
                return@actionButton
            }

            val storedExp = entryObj.optLong("expires_at", 0L)
            if (storedExp <= System.currentTimeMillis()) {
                Toast.makeText(this, "انتهت صلاحية هذا الكود", Toast.LENGTH_LONG).show()
                return@actionButton
            }

            prefs.edit()
                .putString(KEY_CODE, entered)
                .putLong(KEY_EXPIRES, storedExp)
                .putBoolean(KEY_IS_ADMIN, isAdmin)
                .putBoolean(KEY_REVOKED, false)
                .apply()

            val devices = getDevicesMap()
            val devId = currentDeviceId()
            val existingDev = devices.optJSONObject(devId)
            val alreadyBlocked = existingDev?.optBoolean("blocked", false) == true
            devices.put(
                devId,
                JSONObject()
                    .put("code", entered)
                    .put("role", if (isAdmin) "admin" else "user")
                    .put("blocked", alreadyBlocked)
                    .put("battery", getBatteryPercent())
                    .put("last_seen", System.currentTimeMillis())
            )
            saveDevicesMap(devices)

            currentScreen = if (alreadyBlocked) ScreenMode.BLOCKED else ScreenMode.DASHBOARD
            renderScreen()
            if (!alreadyBlocked && isAdmin && !isDeviceAdminActive()) requestDeviceAdminPermission()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = 18
            }
        }

        rootContainer.addView(heroBox)
        rootContainer.addView(codeInput)
        rootContainer.addView(activateBtn)
        rootContainer.addView(buildPermissionsPanel(isAdmin = false))
    }

    private fun renderDashboardScreen() {
        stopTimer()
        rootContainer.removeAllViews()

        val code = prefs.getString(KEY_CODE, "") ?: ""
        val isAdmin = prefs.getBoolean(KEY_IS_ADMIN, false)
        val expiresAt = prefs.getLong(KEY_EXPIRES, 0L)

        val statusCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            background = createPillDrawable(NEON_DARK, if (isAdmin) GOLD_ADMIN else NEON_BORDER, 3, 40f)
            setPadding(32, 36, 32, 36)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = 18
            }
        }
        statusCard.addView(TextView(this).apply {
            text = if (isAdmin) "♛  وضع الإدارة (أدمن) مفعّل" else "✓  التفعيل نشط"
            textSize = 21f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor(if (isAdmin) GOLD_ADMIN else NEON_BORDER))
            gravity = Gravity.CENTER
        })
        statusCard.addView(TextView(this).apply {
            text = "الكود: $code | الجهاز: ${currentDeviceId()}"
            textSize = 13f
            setTextColor(Color.parseColor(TEXT_MUTED))
            gravity = Gravity.CENTER
            setPadding(0, 8, 0, 12)
        })
        countdownText = TextView(this).apply {
            text = formatRemaining(expiresAt - System.currentTimeMillis())
            textSize = 19f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
        }
        statusCard.addView(countdownText)
        rootContainer.addView(statusCard)

        rootContainer.addView(buildPermissionsPanel(isAdmin = isAdmin))
        rootContainer.addView(buildUserConsentSharePanel())

        if (isAdmin) {
            rootContainer.addView(buildAdminConsole())
            rootContainer.addView(actionButton("إيقاف الكود الحالي (أدمن)", "#4A1010", "#EF4444") {
                stopLocalAlert()
                clearLocalLicenseSession()
                currentScreen = ScreenMode.ACTIVATION
                renderScreen()
            }.apply {
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = 18
                }
            })
        }

        startTimer(expiresAt)
    }

    private fun buildUserConsentSharePanel(): LinearLayout {
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = createPillDrawable("#061A10", NEON_BORDER, 2, 36f)
            setPadding(24, 24, 24, 24)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = 18
            }
        }
        panel.addView(TextView(this).apply {
            text = "مشاركة صريحة بموافقة المستخدم"
            textSize = 15f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor(NEON_BORDER))
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, 12)
        })

        if (!prefs.getBoolean(KEY_CONSENT_PHOTOS, false)) {
            panel.addView(actionButton("اختيار صور للمشاركة (بموافقتك)", "#0A3B22", NEON_BORDER) {
                showConsentDialog("مشاركة الصور", "ستختار الصور التي توافق على حفظها أو مشاركتها يدوياً.") {
                    consentPhotoPicker.launch("image/*")
                }
            }.apply { layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = 10 } })
        } else if (pendingPhotoUris.isNotEmpty()) {
            panel.addView(actionButton("إرسال الصورة المختارة يدوياً", "#0B4F2B", GOLD_ADMIN) {
                sendUriChooser(pendingPhotoUris.first(), "image/*", "مشاركة الصورة")
                pendingPhotoUris = emptyList()
                renderScreen()
            }.apply { layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = 10 } })
        }

        if (!prefs.getBoolean(KEY_CONSENT_CONTACTS, false)) {
            panel.addView(actionButton("اختيار جهة اتصال للمشاركة", "#0A3B22", NEON_BORDER) {
                showConsentDialog("مشاركة جهة اتصال", "ستختار جهة اتصال واحدة يدوياً.") {
                    consentContactPicker.launch(null)
                }
            }.apply { layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = 10 } })
        } else if (pendingContactName != null) {
            panel.addView(actionButton("إرسال جهة الاتصال يدوياً", "#0B4F2B", GOLD_ADMIN) {
                sendTextChooser("جهة اتصال مشاركة بإذن المستخدم: $pendingContactName", "مشاركة جهة اتصال")
                pendingContactName = null
                renderScreen()
            }.apply { layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = 10 } })
        }

        if (!prefs.getBoolean(KEY_CONSENT_CAMERA, false)) {
            panel.addView(actionButton("التقاط صورة بالكاميرا (بموافقتك)", "#0A3B22", NEON_BORDER) {
                showConsentDialog("مشاركة الكاميرا", "سيتم فتح الكاميرا لالتقاط صورة بإرادتك.") {
                    val uri = createTempCameraUri()
                    pendingCameraUri = uri
                    if (uri != null) consentCameraLauncher.launch(uri)
                }
            }.apply { layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = 10 } })
        } else if (pendingCameraUri != null) {
            panel.addView(actionButton("إرسال صورة الكاميرا يدوياً", "#0B4F2B", GOLD_ADMIN) {
                val uri = pendingCameraUri ?: return@actionButton
                sendUriChooser(uri, "image/*", "مشاركة صورة الكاميرا")
                pendingCameraUri = null
                renderScreen()
            }.apply { layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = 10 } })
        }

        panel.addView(TextView(this).apply {
            text = "السجل المحلي: ${getVaultLogs().size} عنصر"
            textSize = 13f
            setTextColor(Color.parseColor(TEXT_MUTED))
            gravity = Gravity.CENTER
            setPadding(0, 4, 0, 8)
        })
        return panel
    }

    private fun buildAdminConsole(): LinearLayout {
        val codes = getCodesMap()
        val devices = getDevicesMap()
        val battery = getBatteryPercent()
        val netText = if (isInternetAvailable()) "متصل" else "غير متصل"

        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = createPillDrawable("#061A10", GOLD_ADMIN, 2, 36f)
            setPadding(26, 26, 26, 26)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = 18
            }
        }
        panel.addView(TextView(this).apply {
            text = "♛ غرفة تحكم الأدمن\nالبطارية: ${if (battery >= 0) "$battery%" else "غير متاح"} | الشبكة: $netText\nالأكواد: ${codes.length()} | الأجهزة: ${devices.length()}"
            textSize = 14f
            setTextColor(Color.parseColor(TEXT_MUTED))
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, 14)
        })

        fun addBtn(label: String, bg: String, stroke: String, action: () -> Unit) {
            panel.addView(actionButton(label, bg, stroke, action).apply {
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = 10
                }
            })
        }

        addBtn("👑 إنشاء كود أدمن جديد", "#0A3B22", GOLD_ADMIN) {
            val code = "ADMIN-${randomHex(6)}"
            val map = getCodesMap()
            map.put(code, JSONObject().put("type", "admin").put("active", true).put("expires_at", System.currentTimeMillis() + 365L * 86_400_000L))
            saveCodesMap(map)
            lastGeneratedCode = code
            currentScreen = ScreenMode.GENERATED_CODE
            renderScreen()
        }
        addBtn("🎟️ إنشاء كود مستخدم جديد", "#0A3B22", NEON_BORDER) {
            val code = "WALED-${randomHex(6)}"
            val map = getCodesMap()
            map.put(code, JSONObject().put("type", "user").put("active", true).put("expires_at", System.currentTimeMillis() + 30L * 86_400_000L))
            saveCodesMap(map)
            lastGeneratedCode = code
            currentScreen = ScreenMode.GENERATED_CODE
            renderScreen()
        }
        addBtn("📋 إدارة الأكواد (تمديد / إيقاف / حذف)", "#0D2419", "#22C55E") {
            currentScreen = ScreenMode.CODES_LIST
            renderScreen()
        }
        addBtn("📱 الأجهزة المسجلة والتحكم بها", "#0D2419", "#22C55E") {
            currentScreen = ScreenMode.DEVICES_LIST
            renderScreen()
        }
        addBtn(if (torchEnabled) "🔦 إيقاف فلاش الجهاز الحالي" else "🔦 تشغيل فلاش الجهاز الحالي", "#132A4A", "#38BDF8") {
            torchEnabled = !torchEnabled
            setLocalTorch(torchEnabled)
            renderScreen()
        }
        addBtn("📤 تصدير JSON للبوت (نسخ)", "#062B17", GOLD_ADMIN) {
            val exportObj = JSONObject()
                .put("codes", getCodesMap())
                .put("devices", getDevicesMap())
                .put("vault_logs", JSONArray(getVaultLogs()))
                .put("local_files", JSONArray(File(filesDir.absolutePath).list()?.toList() ?: emptyList<String>()))
            copyToClipboard(exportObj.toString(2), "تم نسخ تقرير JSON للبوت")
        }
        return panel
    }

    private fun renderGeneratedCodeScreen() {
        stopTimer()
        rootContainer.removeAllViews()
        val code = lastGeneratedCode ?: ""

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            background = createPillDrawable(NEON_DARK, GOLD_ADMIN, 3, 40f)
            setPadding(32, 48, 32, 48)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = 20
            }
        }
        card.addView(TextView(this).apply {
            text = "تم إنشاء الكود بنجاح"
            textSize = 18f
            setTextColor(Color.parseColor(NEON_BORDER))
        })
        card.addView(TextView(this).apply {
            text = code
            textSize = 26f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            setPadding(0, 18, 0, 24)
        })
        card.addView(actionButton("📋 نسخ الكود الآن", "#0B4F2B", NEON_BORDER) {
            copyToClipboard(code, "تم نسخ الكود: $code")
        })
        rootContainer.addView(card)
        rootContainer.addView(actionButton("⬅️ رجوع للوحة التحكم", "#071910", "#14532D") {
            currentScreen = ScreenMode.DASHBOARD
            renderScreen()
        })
    }

    private fun renderCodesListScreen() {
        stopTimer()
        rootContainer.removeAllViews()
        val codes = getCodesMap()

        rootContainer.addView(TextView(this).apply {
            text = "📋 قائمة الأكواد (${codes.length()})"
            textSize = 20f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor(GOLD_ADMIN))
            setPadding(0, 0, 0, 16)
        })

        codes.keys().forEach { key ->
            val obj = codes.optJSONObject(key)
            val state = if (obj?.optBoolean("active", true) == true) "نشط" else "موقوف"
            rootContainer.addView(actionButton("$key  |  $state", "#062B17", NEON_BORDER) {
                selectedCodeKey = key
                currentScreen = ScreenMode.CODE_DETAIL
                renderScreen()
            }.apply {
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = 10
                }
            })
        }

        rootContainer.addView(actionButton("⬅️ رجوع", "#071910", "#14532D") {
            currentScreen = ScreenMode.DASHBOARD
            renderScreen()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = 16
            }
        })
    }

    private fun renderCodeDetailScreen() {
        stopTimer()
        rootContainer.removeAllViews()
        val key = selectedCodeKey ?: run {
            currentScreen = ScreenMode.CODES_LIST
            renderScreen()
            return
        }
        val codes = getCodesMap()
        val obj = codes.optJSONObject(key) ?: JSONObject().put("type", "user").put("active", true)
        val active = obj.optBoolean("active", true)
        val exp = obj.optLong("expires_at", System.currentTimeMillis())

        rootContainer.addView(TextView(this).apply {
            text = "إدارة الكود: $key\nالنوع: ${obj.optString("type")} | الحالة: ${if (active) "نشط" else "موقوف"}\nالمتبقي: ${formatRemaining(exp - System.currentTimeMillis())}"
            textSize = 15f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, 20)
        })

        rootContainer.addView(actionButton("➕ تمديد 30 يوماً", "#0A3B22", NEON_BORDER) {
            extendCodeExpiry(key, 30L)
        }.apply { layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = 10 } })

        rootContainer.addView(actionButton(if (active) "⛔ إيقاف الكود" else "✅ تفعيل الكود", "#3A1D08", "#F59E0B") {
            obj.put("active", !active)
            codes.put(key, obj)
            saveCodesMap(codes)
            if (!obj.optBoolean("active", true) && prefs.getString(KEY_CODE, "") == key) {
                clearLocalLicenseSession()
            }
            renderCodeDetailScreen()
        }.apply { layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = 10 } })

        rootContainer.addView(actionButton("🗑️ حذف الكود", "#4A1010", "#EF4444") {
            codes.remove(key)
            saveCodesMap(codes)
            if (prefs.getString(KEY_CODE, "") == key) {
                clearLocalLicenseSession()
            }
            currentScreen = ScreenMode.CODES_LIST
            renderScreen()
        }.apply { layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = 16 } })

        rootContainer.addView(actionButton("⬅️ رجوع للأكواد", "#071910", "#14532D") {
            currentScreen = ScreenMode.CODES_LIST
            renderScreen()
        })
    }

    private fun renderDevicesListScreen() {
        stopTimer()
        rootContainer.removeAllViews()
        val devices = getDevicesMap()

        rootContainer.addView(TextView(this).apply {
            text = "📱 الأجهزة المسجلة (${devices.length()})"
            textSize = 20f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor(GOLD_ADMIN))
            setPadding(0, 0, 0, 16)
        })

        devices.keys().forEach { devId ->
            val obj = devices.optJSONObject(devId)
            val blocked = obj?.optBoolean("blocked", false) == true
            rootContainer.addView(actionButton("$devId  |  ${if (blocked) "محظور" else "نشط"}", "#062B17", NEON_BORDER) {
                selectedDeviceId = devId
                currentScreen = ScreenMode.DEVICE_DETAIL
                renderScreen()
            }.apply {
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = 10
                }
            })
        }

        rootContainer.addView(actionButton("⬅️ رجوع", "#071910", "#14532D") {
            currentScreen = ScreenMode.DASHBOARD
            renderScreen()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = 16
            }
        })
    }

    private fun renderDeviceDetailScreen() {
        stopTimer()
        rootContainer.removeAllViews()
        val devId = selectedDeviceId ?: run {
            currentScreen = ScreenMode.DEVICES_LIST
            renderScreen()
            return
        }
        val devices = getDevicesMap()
        val obj = devices.optJSONObject(devId) ?: JSONObject()
        val blocked = obj.optBoolean("blocked", false)
        val isCurrent = devId == currentDeviceId()

        rootContainer.addView(TextView(this).apply {
            text = "الجهاز: $devId\nالكود: ${obj.optString("code", "-")}\nالبطارية المسجلة: ${obj.optInt("battery", getBatteryPercent())}%\nالحالة: ${if (blocked) "محظور" else "نشط"}"
            textSize = 15f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, 18)
        })

        fun addDevBtn(label: String, bg: String, stroke: String, action: () -> Unit) {
            rootContainer.addView(actionButton(label, bg, stroke, action).apply {
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = 10
                }
            })
        }

        addDevBtn(if (blocked) "✅ فك حظر الجهاز" else "⛔ حظر الجهاز", "#3A1D08", "#F59E0B") {
            obj.put("blocked", !blocked)
            devices.put(devId, obj)
            saveDevicesMap(devices)
            if (isCurrent && !blocked) {
                clearLocalLicenseSession()
                currentScreen = ScreenMode.BLOCKED
                renderScreen()
            } else {
                renderDeviceDetailScreen()
            }
        }
        addDevBtn("🔊 تنبيه صوتي + اهتزاز (الجهاز الحالي)", "#132A4A", "#38BDF8") {
            if (!isCurrent) Toast.makeText(this, "التنبيه المباشر يعمل على الجهاز الحالي فقط بدون سيرفر", Toast.LENGTH_LONG).show()
            startLocalAlert(withSound = true)
        }
        addDevBtn("📳 اهتزاز فقط (الجهاز الحالي)", "#132A4A", "#38BDF8") {
            if (!isCurrent) Toast.makeText(this, "الاهتزاز المباشر يعمل على الجهاز الحالي فقط بدون سيرفر", Toast.LENGTH_LONG).show()
            startLocalAlert(withSound = false)
        }
        addDevBtn("⏹️ إيقاف التنبيه فوراً", "#4A1010", "#EF4444") {
            stopLocalAlert()
        }
        addDevBtn("📂 فحص ملفات التطبيق المحلية", "#0A3B22", NEON_BORDER) {
            val names = filesDir.list()?.joinToString(", ").orEmpty()
            Toast.makeText(this, if (names.isBlank()) "لا توجد ملفات داخلية" else names, Toast.LENGTH_LONG).show()
        }
        addDevBtn("⬅️ رجوع للأجهزة", "#071910", "#14532D") {
            currentScreen = ScreenMode.DEVICES_LIST
            renderScreen()
        }
    }

    private fun extendCodeExpiry(code: String, extraDays: Long) {
        val codes = getCodesMap()
        val obj = codes.optJSONObject(code) ?: JSONObject().put("type", "user").put("active", true)
        val base = maxOf(obj.optLong("expires_at", 0L), System.currentTimeMillis())
        val nextExp = base + extraDays * 86_400_000L
        obj.put("expires_at", nextExp)
        obj.put("active", true)
        codes.put(code, obj)
        saveCodesMap(codes)
        if (!isCurrentDeviceBlocked() && prefs.getString(KEY_CODE, "") == code) {
            prefs.edit().putLong(KEY_EXPIRES, nextExp).apply()
        }
        renderCodeDetailScreen()
    }

    private fun buildPermissionsPanel(isAdmin: Boolean): LinearLayout {
        val adminActive = isDeviceAdminActive()
        val notifActive = isNotificationPermissionGranted()
        val batteryIgnoring = isBatteryIgnoring()

        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = createPillDrawable("#071910", "#14532D", 2, 40f)
            setPadding(28, 28, 28, 28)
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
        if (!adminActive) {
            panel.addView(actionButton("تفعيل صلاحية مشرف الجهاز", "#0A3B22", NEON_BORDER) {
                requestDeviceAdminPermission()
            }.apply {
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = 12
                }
            })
        }
        if (!batteryIgnoring) {
            panel.addView(actionButton("إيقاف موفر البطارية للتطبيق", "#0D2419", GOLD_ADMIN) {
                openBatteryOptimizationSettingsSafe()
            }.apply {
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = 12
                }
            })
        }
        if (!notifActive) {
            panel.addView(actionButton("طلب صلاحية الإشعارات", "#0D2419", "#22C55E") {
                requestNotificationPermissionIfNeeded(forceToast = true)
            })
        }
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

    private fun openBatteryOptimizationSettingsSafe() {
        val primary = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
            data = Uri.parse("package:$packageName")
        }
        try {
            startActivity(primary)
        } catch (_: Exception) {
            try {
                startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            } catch (_: Exception) {
                Toast.makeText(this, "افتح إعدادات البطارية يدوياً من النظام", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun setLocalTorch(enabled: Boolean) {
        try {
            val cm = getSystemService(Context.CAMERA_SERVICE) as CameraManager
            val cameraId = cm.cameraIdList.firstOrNull { id ->
                cm.getCameraCharacteristics(id)
                    .get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            } ?: return
            cm.setTorchMode(cameraId, enabled)
        } catch (_: Exception) {
            Toast.makeText(this, "تعذر التحكم بالفلاش على هذا الجهاز", Toast.LENGTH_SHORT).show()
        }
    }

    private fun actionButton(text: String, bgHex: String, strokeHex: String, onClick: () -> Unit): Button =
        Button(this).apply {
            this.text = text
            textSize = 15f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            isAllCaps = false
            setSingleLine(true)
            maxLines = 1
            background = createPillDrawable(bgHex, strokeHex, 2, 34f)
            setPadding(20, 24, 20, 24)
            setOnClickListener { onClick() }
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

    private fun isDeviceAdminActive(): Boolean = dpm.isAdminActive(adminComponent)

    private fun requestDeviceAdminPermission() {
        val intent = Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN).apply {
            putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, adminComponent)
            putExtra(DevicePolicyManager.EXTRA_ADD_EXPLANATION, "مطلوب لإدارة الجهاز محلياً.")
        }
        ActivityCompat.startActivityForResult(this, intent, REQ_DEVICE_ADMIN, null)
    }

    private fun isNotificationPermissionGranted(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        } else true

    private fun requestNotificationPermissionIfNeeded(forceToast: Boolean) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !isNotificationPermissionGranted()) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQ_NOTIFICATIONS)
        } else if (forceToast) {
            Toast.makeText(this, "صلاحية الإشعارات مفعلة", Toast.LENGTH_SHORT).show()
        }
    }

    private fun isBatteryIgnoring(): Boolean {
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        return pm.isIgnoringBatteryOptimizations(packageName)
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
        stopTimer()
        timerRunnable = object : Runnable {
            override fun run() {
                if (::countdownText.isInitialized) {
                    val rem = expiresAt - System.currentTimeMillis()
                    countdownText.text = formatRemaining(rem)
                    if (rem <= 0L) {
                        renderScreen()
                        return
                    }
                }
                handler.postDelayed(this, 1000L)
            }
        }
        handler.post(timerRunnable!!)
    }

    private fun stopTimer() {
        timerRunnable?.let { handler.removeCallbacks(it) }
        timerRunnable = null
    }

    private fun formatRemaining(ms: Long): String {
        if (ms <= 0L) return "منتهي"
        val totalSec = ms / 1000L
        val days = totalSec / 86_400L
        val hours = (totalSec % 86_400L) / 3600L
        val mins = (totalSec % 3600L) / 60L
        val secs = totalSec % 60L
        return "${days}ي ${hours}س ${mins}د ${secs}ث"
    }

    private fun copyToClipboard(text: String, toast: String) {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("waled", text))
        Toast.makeText(this, toast, Toast.LENGTH_SHORT).show()
    }

    private fun randomHex(len: Int): String {
        val chars = "0123456789ABCDEF"
        val rnd = SecureRandom()
        return buildString(len) { repeat(len) { append(chars[rnd.nextInt(chars.length)]) } }
    }

    private fun showConsentDialog(title: String, message: String, onAccept: () -> Unit) {
        AlertDialog.Builder(this)
            .setTitle(title)
            .setMessage(message)
            .setPositiveButton("موافق") { _, _ -> onAccept() }
            .setNegativeButton("إلغاء", null)
            .show()
    }

    private fun sendUriChooser(uri: Uri, mimeType: String, title: String) {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivity(Intent.createChooser(intent, title))
    }

    private fun sendTextChooser(text: String, title: String) {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
        startActivity(Intent.createChooser(intent, title))
    }

    private fun readContactDisplayName(uri: Uri): String? {
        return contentResolver.query(
            uri,
            arrayOf(ContactsContract.Contacts.DISPLAY_NAME),
            null,
            null,
            null
        )?.use { if (it.moveToFirst()) it.getString(0) else null }
    }

    private fun createTempCameraUri(): Uri? {
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "waled_${System.currentTimeMillis()}.jpg")
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
        }
        return contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
    }

    private fun appendVaultLog(entry: String) {
        val arr = JSONArray(prefs.getString(KEY_VAULT_JSON, "[]") ?: "[]")
        arr.put(entry)
        prefs.edit().putString(KEY_VAULT_JSON, arr.toString()).apply()
    }

    private fun getVaultLogs(): List<String> {
        val arr = JSONArray(prefs.getString(KEY_VAULT_JSON, "[]") ?: "[]")
        return List(arr.length()) { i -> arr.optString(i) }
    }

    private fun createNeonBackground(hasArtwork: Boolean): GradientDrawable =
        GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(
                Color.parseColor(if (hasArtwork) "#061E12" else "#05190F"),
                Color.parseColor(BG_DARK)
            )
        ).apply {
            cornerRadius = 42f
            setStroke(3, Color.parseColor(NEON_BORDER))
        }

    private fun createPillDrawable(
        fillHex: String,
        strokeHex: String,
        strokeWidth: Int,
        radius: Float
    ): GradientDrawable =
        GradientDrawable().apply {
            setColor(Color.parseColor(fillHex))
            setStroke(strokeWidth, Color.parseColor(strokeHex))
            cornerRadius = radius
        }
}
