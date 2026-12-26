package io.github.xhr666.openclashlink.ssh

import android.app.KeyguardManager
import android.content.Context
import android.os.Build
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity

/**
 * Android System BiometricPrompt wrapper supporting:
 * - Priority Fingerprint / Face (BIOMETRIC_STRONG) with automatic fallback to Device PIN/Pattern/Password.
 * - API 26–29 and API 30+ compatibility.
 * - Never silently bypasses authentication when no lock screen / biometric is enrolled.
 */
object BiometricAuthHelper {

    fun checkAvailabilityError(ctx: Context): String? {
        if (Build.VERSION.SDK_INT >= 30) {
            val bm = BiometricManager.from(ctx)
            val allowed = BiometricManager.Authenticators.BIOMETRIC_STRONG or
                BiometricManager.Authenticators.DEVICE_CREDENTIAL
            return when (bm.canAuthenticate(allowed)) {
                BiometricManager.BIOMETRIC_SUCCESS -> null
                BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED ->
                    "请先在系统设置中录入指纹/面容或设置锁屏密码，SSH 操作需要生物识别或锁屏认证"
                BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE,
                BiometricManager.BIOMETRIC_ERROR_HW_UNAVAILABLE ->
                    "当前设备不支持生物识别且未检测到可用锁屏认证"
                else -> "系统安全认证暂不可用，请检查系统锁屏与指纹设置"
            }
        } else {
            val km = ctx.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
            return if (km != null && km.isDeviceSecure) null
            else "请先在系统设置中开启指纹或锁屏密码，SSH 操作需要系统安全认证"
        }
    }

    fun authenticate(
        activity: FragmentActivity,
        title: String,
        subtitle: String,
        description: String = "",
        purpose: BiometricPurpose,
        boundHostId: String,
        boundCommand: String = "",
        onSuccess: (BiometricAuthProof) -> Unit,
        onError: (String) -> Unit
    ) {
        val availErr = checkAvailabilityError(activity)
        if (availErr != null) {
            onError(availErr)
            return
        }

        val executor = ContextCompat.getMainExecutor(activity)
        val prompt = BiometricPrompt(
            activity,
            executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    super.onAuthenticationSucceeded(result)
                    onSuccess(
                        BiometricAuthProof(
                            purpose = purpose,
                            boundHostId = boundHostId,
                            boundCommand = boundCommand
                        )
                    )
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    super.onAuthenticationError(errorCode, errString)
                    val msg = when (errorCode) {
                        BiometricPrompt.ERROR_USER_CANCELED,
                        BiometricPrompt.ERROR_NEGATIVE_BUTTON,
                        BiometricPrompt.ERROR_CANCELED -> "已取消生物识别认证"
                        else -> "认证失败：$errString"
                    }
                    onError(msg)
                }

                override fun onAuthenticationFailed() {
                    super.onAuthenticationFailed()
                    // System sheet remains open for retry; no premature failure callback needed
                }
            }
        )

        val builder = BiometricPrompt.PromptInfo.Builder()
            .setTitle(title)
            .setSubtitle(subtitle)
            .setConfirmationRequired(false)
        if (description.isNotBlank()) {
            builder.setDescription(description)
        }
        if (Build.VERSION.SDK_INT >= 30) {
            builder.setAllowedAuthenticators(
                BiometricManager.Authenticators.BIOMETRIC_STRONG or
                    BiometricManager.Authenticators.DEVICE_CREDENTIAL
            )
        } else {
            @Suppress("DEPRECATION")
            builder.setDeviceCredentialAllowed(true)
        }

        try {
            prompt.authenticate(builder.build())
        } catch (e: Exception) {
            onError("无法调起系统生物识别认证：${e.message ?: e.javaClass.simpleName}")
        }
    }
}
