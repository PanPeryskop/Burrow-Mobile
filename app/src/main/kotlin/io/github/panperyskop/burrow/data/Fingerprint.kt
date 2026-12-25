package io.github.panperyskop.burrow.data

import android.app.Activity
import android.content.Context
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlin.coroutines.resume

class Fingerprint(context: Context) {
    private val file = File(context.noBackupFilesDir, "keys/password").apply { parentFile?.mkdirs() }

    val ready: Boolean get() = file.exists()

    fun forget() {
        file.delete()
        quietly { KeyStore.getInstance(PROVIDER).apply { load(null) }.deleteEntry(ALIAS) }
    }

    suspend fun remember(activity: Activity, password: String): Boolean {
        forget()
        val cipher = Cipher.getInstance(CIPHER).apply { init(Cipher.ENCRYPT_MODE, make()) }
        val open = ask(activity, "Unlock with your fingerprint", "Confirm it once, so Burrow can use it next time.", cipher) ?: return false
        file.writeBytes(open.iv + open.doFinal(password.toByteArray()))
        return true
    }

    suspend fun password(activity: Activity): String? {
        val sealed = file.readBytes()
        val key = KeyStore.getInstance(PROVIDER).apply { load(null) }.getKey(ALIAS, null) as? SecretKey
        if (key == null) {
            forget()
            return null
        }
        val cipher = Cipher.getInstance(CIPHER)
        try {
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, sealed, 0, NONCE))
        } catch (_: KeyPermanentlyInvalidatedException) {
            forget()
            return null
        }
        val open = ask(activity, "Unlock Burrow", null, cipher) ?: return null
        return String(open.doFinal(sealed, NONCE, sealed.size - NONCE))
    }

    private fun make(): SecretKey {
        val builder = KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setUserAuthenticationRequired(true)
            .setInvalidatedByBiometricEnrollment(true)
        if (Build.VERSION.SDK_INT >= 30) builder.setUserAuthenticationParameters(0, KeyProperties.AUTH_BIOMETRIC_STRONG)
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER).apply { init(builder.build()) }.generateKey()
    }

    private suspend fun ask(activity: Activity, title: String, text: String?, cipher: Cipher): Cipher? = suspendCancellableCoroutine { wait ->
        val stop = CancellationSignal()
        wait.invokeOnCancellation { stop.cancel() }
        val builder = BiometricPrompt.Builder(activity).setTitle(title)
        text?.let(builder::setDescription)
        builder.setNegativeButton("Use password", activity.mainExecutor) { _, _ -> if (wait.isActive) wait.resume(null) }
        if (Build.VERSION.SDK_INT >= 30) builder.setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
        builder.build().authenticate(BiometricPrompt.CryptoObject(cipher), stop, activity.mainExecutor, reply { ok -> if (wait.isActive) wait.resume(ok?.cryptoObject?.cipher) })
    }

    companion object {
        private const val PROVIDER = "AndroidKeyStore"
        private const val ALIAS = "burrow-password"
        private const val CIPHER = "AES/GCM/NoPadding"
        private const val NONCE = 12

        fun possible(context: Context): Boolean {
            val manager = context.getSystemService(BiometricManager::class.java) ?: return false
            @Suppress("DEPRECATION")
            val answer = if (Build.VERSION.SDK_INT >= 30) manager.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG) else manager.canAuthenticate()
            return answer == BiometricManager.BIOMETRIC_SUCCESS
        }

        fun lockPossible(context: Context): Boolean =
            context.getSystemService(android.app.KeyguardManager::class.java)?.isDeviceSecure == true

        suspend fun owner(activity: Activity): Boolean = suspendCancellableCoroutine { wait ->
            val stop = CancellationSignal()
            wait.invokeOnCancellation { stop.cancel() }
            val builder = BiometricPrompt.Builder(activity).setTitle("Unlock Burrow")
            if (Build.VERSION.SDK_INT >= 30) {
                builder.setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL)
            } else {
                @Suppress("DEPRECATION")
                builder.setDeviceCredentialAllowed(true)
            }
            builder.build().authenticate(stop, activity.mainExecutor, reply { ok -> if (wait.isActive) wait.resume(ok != null) })
        }

        private fun reply(done: (BiometricPrompt.AuthenticationResult?) -> Unit) = object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = done(result)

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence?) = done(null)
        }
    }
}
