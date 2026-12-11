package com.nottik.app.utils

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import io.flutter.plugin.common.MethodChannel

/** UI privacy lock backed exclusively by Android's authenticators; never stores a PIN. */
class PrivacyLock(private val activity: Activity) {
    companion object { const val REQUEST = 4182 }
    private val prefs = activity.getSharedPreferences("nottik_privacy", Context.MODE_PRIVATE)
    private val keyguard = requireNotNull(activity.getSystemService(KeyguardManager::class.java))
    private var overlay: LinearLayout? = null
    private var underlying: View? = null
    private var priorAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
    private var unlocked = false
    private var pending: ((Boolean) -> Unit)? = null
    private var signal: CancellationSignal? = null
    private var resumed = false
    val enabled: Boolean get() = prefs.getBoolean("lock_enabled", false)
    val canAccess: Boolean get() = !enabled || unlocked
    private val fa: Boolean get() = activity.getSharedPreferences("FlutterSharedPreferences", Context.MODE_PRIVATE).getString("flutter.locale", "fa") == "fa"

    fun onResume() {
        resumed = true
        if (!canAccess) show()
    }

    fun onPause() {
        resumed = false
        if (enabled) {
            unlocked = false
            show()
        }
    }

    fun change(value: Boolean, result: MethodChannel.Result) {
        if (value == enabled) { result.success(enabled); return }
        if (!canAccess) { result.error("locked", "Unlock NotTik first", null); return }
        authenticate { ok ->
            if (!ok) result.error("cancelled", "Authentication cancelled or unavailable", null)
            else if (!prefs.edit().putBoolean("lock_enabled", value).commit())
                result.error("storage", "Cannot save lock preference", null)
            else {
                unlocked = resumed
                if (canAccess) { hide(); DataGuard.unlocked() } else show()
                result.success(enabled)
            }
        }
    }

    private fun show() {
        if (overlay != null || activity.isFinishing || activity.isDestroyed) return
        val root = activity.window.decorView as? ViewGroup ?: return
        underlying = root.findViewById(android.R.id.content)
        priorAccessibility = underlying?.importantForAccessibility ?: View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
        underlying?.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        val panel = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(Color.rgb(17, 24, 39))
            isClickable = true
            isFocusableInTouchMode = true
            setPadding(32, 32, 32, 32)
        }
        panel.addView(TextView(activity).apply {
            text = if (fa) "NotTik قفل است" else "NotTik is locked"
            textSize = 24f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
        })
        panel.addView(Button(activity).apply {
            text = if (fa) "باز کردن با قفل دستگاه" else "Unlock with device security"
            setOnClickListener {
                authenticate { ok ->
                    if (ok) { unlocked = true; hide(); DataGuard.unlocked() }
                }
            }
        })
        panel.addView(TextView(activity).apply {
            text = if (fa) "اگر قفل دستگاه حذف شده، آن را در تنظیمات اندروید فعال کنید." else
                "If device security was removed, set it up again in Android Settings."
            textSize = 14f
            gravity = Gravity.CENTER
            setTextColor(Color.LTGRAY)
        })
        root.addView(panel, ViewGroup.LayoutParams(-1, -1))
        overlay = panel
        panel.requestFocus()
    }

    private fun hide() {
        overlay?.let { (it.parent as? ViewGroup)?.removeView(it) }
        overlay = null
        underlying?.importantForAccessibility = priorAccessibility
        underlying = null
    }

    @Suppress("DEPRECATION")
    private fun authenticate(done: (Boolean) -> Unit) {
        if (pending != null || !keyguard.isDeviceSecure) { done(false); return }
        pending = done
        try {
            if (Build.VERSION.SDK_INT >= 30) {
                val cancel = CancellationSignal()
                signal = cancel
                val prompt = BiometricPrompt.Builder(activity)
                    .setTitle(if (fa) "تأیید هویت NotTik" else "Authenticate NotTik")
                    .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG or
                        BiometricManager.Authenticators.DEVICE_CREDENTIAL)
                    .build()
                prompt.authenticate(cancel, activity.mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = finish(true)
                    override fun onAuthenticationError(errorCode: Int, errString: CharSequence) = finish(false)
                })
            } else {
                val intent = keyguard.createConfirmDeviceCredentialIntent("NotTik", null)
                    ?: error("No device credential")
                activity.startActivityForResult(intent, REQUEST)
            }
        } catch (_: Exception) { finish(false) }
    }

    fun onActivityResult(requestCode: Int, resultCode: Int): Boolean {
        if (requestCode != REQUEST) return false
        finish(resultCode == Activity.RESULT_OK)
        return true
    }

    private fun finish(ok: Boolean) {
        val callback = pending ?: return
        pending = null
        signal = null
        callback(ok)
    }

    fun destroy() {
        signal?.cancel()
        finish(false)
        hide()
    }
}
