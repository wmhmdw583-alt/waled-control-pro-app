package com.waled.controlpro

import android.content.Context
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
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class SavedLicense(
    val code: String,
    val expiresAtMs: Long
)

class LicensePrefs(context: Context) {
    private val prefs = context.getSharedPreferences("waled_license_prefs", Context.MODE_PRIVATE)

    fun save(code: String, expiresAtMs: Long) {
        prefs.edit()
            .putString("code", code.trim())
            .putLong("expires_at_ms", expiresAtMs)
            .apply()
    }

    fun load(): SavedLicense? {
        val code = prefs.getString("code", null) ?: return null
        val expiresAt = prefs.getLong("expires_at_ms", 0L)
        if (expiresAt <= 0L) return null
        return SavedLicense(code, expiresAt)
    }

    fun isActive(nowMs: Long = System.currentTimeMillis()): Boolean {
        val license = load() ?: return false
        return nowMs < license.expiresAtMs
    }

    fun clear() {
        prefs.edit().clear().apply()
    }
}

class MainActivity : AppCompatActivity() {

    private val handler = Handler(Looper.getMainLooper())
    private var countdownRunnable: Runnable? = null
    private lateinit var licensePrefs: LicensePrefs
    private lateinit var rootContainer: FrameLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        window.decorView.layoutDirection = View.LAYOUT_DIRECTION_RTL
        licensePrefs = LicensePrefs(this)

        rootContainer = FrameLayout(this).apply {
            setBackgroundColor(Color.parseColor("#0B0F14"))
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        setContentView(rootContainer)

        if (licensePrefs.isActive()) {
            showActivatedScreen(licensePrefs.load()!!)
        } else {
            showActivationScreen()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        stopCountdown()
    }

    private fun showActivationScreen() {
        stopCountdown()
        rootContainer.removeAllViews()

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(56, 72, 56, 72)
        }

        val title = TextView(this).apply {
            text = "تفعيل الاشتراك"
            textSize = 24f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
        }

        val subtitle = TextView(this).apply {
            text = "أدخل رمز التفعيل للمتابعة"
            textSize = 14f
            setTextColor(Color.parseColor("#94A3B8"))
            gravity = Gravity.CENTER
            setPadding(0, 12, 0, 36)
        }

        val codeInput = EditText(this).apply {
            hint = "رمز التفعيل"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
            setTextColor(Color.WHITE)
            setHintTextColor(Color.parseColor("#64748B"))
            textSize = 17f
            gravity = Gravity.CENTER
            setPadding(32, 32, 32, 32)
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#131B24"))
                cornerRadius = 28f
                setStroke(3, Color.parseColor("#253242"))
            }
        }

        val errorText = TextView(this).apply {
            text = ""
            textSize = 13f
            setTextColor(Color.parseColor("#F87171"))
            gravity = Gravity.CENTER
            visibility = View.GONE
            setPadding(0, 16, 0, 0)
        }

        val activateBtn = Button(this).apply {
            text = "تفعيل"
            textSize = 17f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.parseColor("#062012"))
            setPadding(0, 28, 0, 28)
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#22C55E"))
                cornerRadius = 28f
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = 32
            }
        }

        activateBtn.setOnClickListener {
            val code = codeInput.text?.toString()?.trim().orEmpty()
            if (code.length < 4) {
                errorText.text = "يرجى إدخال رمز تفعيل صحيح"
                errorText.visibility = View.VISIBLE
                return@setOnClickListener
            }

            errorText.visibility = View.GONE
            activateBtn.isEnabled = false
            activateBtn.text = "جاري التحقق..."

            val expiresAtMs = System.currentTimeMillis() + 24L * 60L * 60L * 1000L
            licensePrefs.save(code, expiresAtMs)

            showSuccessCheckScreen(SavedLicense(code, expiresAtMs))
        }

        card.addView(title)
        card.addView(subtitle)
        card.addView(codeInput)
        card.addView(errorText)
        card.addView(activateBtn)

        rootContainer.addView(
            card,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )
    }

    private fun showSuccessCheckScreen(license: SavedLicense) {
        stopCountdown()
        rootContainer.removeAllViews()

        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(56, 72, 56, 72)
        }

        val checkBadge = TextView(this).apply {
            text = "✓"
            textSize = 54f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            val size = 210
            layoutParams = LinearLayout.LayoutParams(size, size)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#16A34A"))
            }
        }

        val msg = TextView(this).apply {
            text = "تم التفعيل بنجاح"
            textSize = 24f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(0, 36, 0, 0)
        }

        box.addView(checkBadge)
        box.addView(msg)
        rootContainer.addView(box)

        triggerSuccessVibration()

        handler.postDelayed({
            if (!isFinishing && !isDestroyed) {
                showActivatedScreen(license)
            }
        }, 1600L)
    }

    private fun showActivatedScreen(license: SavedLicense) {
        stopCountdown()
        rootContainer.removeAllViews()

        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(56, 72, 56, 72)
        }

        val statusTitle = TextView(this).apply {
            text = "الاشتراك مفعّل"
            textSize = 24f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.parseColor("#4ADE80"))
            gravity = Gravity.CENTER
        }

        val codeView = TextView(this).apply {
            text = "الرمز: ${license.code}"
            textSize = 15f
            setTextColor(Color.parseColor("#CBD5E1"))
            gravity = Gravity.CENTER
            setPadding(0, 18, 0, 28)
        }

        val expiryDateView = TextView(this).apply {
            text = "ينتهي في: ${formatDate(license.expiresAtMs)}"
            textSize = 16f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, 14)
        }

        val remainingView = TextView(this).apply {
            textSize = 18f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.parseColor("#F8FAFC"))
            gravity = Gravity.CENTER
        }

        box.addView(statusTitle)
        box.addView(codeView)
        box.addView(expiryDateView)
        box.addView(remainingView)

        rootContainer.addView(box)

        val runnable = object : Runnable {
            override fun run() {
                val now = System.currentTimeMillis()
                if (now >= license.expiresAtMs) {
                    licensePrefs.clear()
                    showActivationScreen()
                    return
                }
                remainingView.text = formatRemaining(license.expiresAtMs, now)
                handler.postDelayed(this, 30_000L)
            }
        }
        countdownRunnable = runnable
        handler.post(runnable)
    }

    private fun triggerSuccessVibration() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val manager = getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
                manager.defaultVibrator.vibrate(
                    VibrationEffect.createOneShot(180L, VibrationEffect.DEFAULT_AMPLITUDE)
                )
            } else {
                @Suppress("DEPRECATION")
                val vibrator = getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    vibrator.vibrate(
                        VibrationEffect.createOneShot(180L, VibrationEffect.DEFAULT_AMPLITUDE)
                    )
                } else {
                    @Suppress("DEPRECATION")
                    vibrator.vibrate(180L)
                }
            }
        } catch (_: Exception) {
        }
    }

    private fun stopCountdown() {
        countdownRunnable?.let { handler.removeCallbacks(it) }
        countdownRunnable = null
    }

    private fun formatRemaining(expiresAtMs: Long, nowMs: Long): String {
        val diff = (expiresAtMs - nowMs).coerceAtLeast(0L)
        val totalMinutes = diff / 60_000L
        val hours = totalMinutes / 60L
        val minutes = totalMinutes % 60L
        return "المتبقي: $hours ساعة و $minutes دقيقة"
    }

    private fun formatDate(epochMs: Long): String {
        val sdf = SimpleDateFormat("yyyy/MM/dd - HH:mm", Locale("ar"))
        return sdf.format(Date(epochMs))
    }
}
