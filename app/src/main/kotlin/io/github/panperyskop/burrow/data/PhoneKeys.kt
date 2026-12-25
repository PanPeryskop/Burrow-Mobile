package io.github.panperyskop.burrow.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.security.keystore.StrongBoxUnavailableException
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

class PhoneKeys(context: Context) {
    private val folder = File(context.noBackupFilesDir, "keys").apply { mkdirs() }

    fun get(id: String): ByteArray? {
        val sealed = file(id).takeIf(File::exists)?.readBytes() ?: return null
        val cipher = Cipher.getInstance(CIPHER)
        cipher.init(Cipher.DECRYPT_MODE, wrapper(), GCMParameterSpec(TAG_BITS, sealed, 0, NONCE))
        cipher.updateAAD(id.toByteArray())
        return cipher.doFinal(sealed, NONCE, sealed.size - NONCE)
    }

    fun set(id: String, key: ByteArray) {
        val cipher = Cipher.getInstance(CIPHER)
        cipher.init(Cipher.ENCRYPT_MODE, wrapper())
        cipher.updateAAD(id.toByteArray())
        val sealed = cipher.iv + cipher.doFinal(key)
        val part = File(folder, "${name(id)}.part")
        part.writeBytes(sealed)
        check(part.renameTo(file(id))) { "The key could not be saved" }
    }

    fun remove(id: String) {
        file(id).delete()
    }

    private fun file(id: String) = File(folder, name(id))

    private fun name(id: String) = id.map { if (it.isLetterOrDigit() || it == '-') it else '_' }.joinToString("")

    private fun wrapper(): SecretKey {
        val store = KeyStore.getInstance(PROVIDER).apply { load(null) }
        (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        return try {
            make(strong = true)
        } catch (_: StrongBoxUnavailableException) {
            make(strong = false)
        }
    }

    private fun make(strong: Boolean): SecretKey {
        val spec = KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setIsStrongBoxBacked(strong)
            .build()
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER).apply { init(spec) }.generateKey()
    }

    private companion object {
        const val PROVIDER = "AndroidKeyStore"
        const val ALIAS = "burrow-vault"
        const val CIPHER = "AES/GCM/NoPadding"
        const val NONCE = 12
        const val TAG_BITS = 128
    }
}
