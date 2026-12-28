package app.glidetv.home

import android.content.Context
import android.os.Build
import android.security.KeyPairGeneratorSpec
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.io.File
import java.math.BigInteger
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.util.Calendar
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.spec.GCMParameterSpec
import javax.security.auth.x500.X500Principal

/** Private, non-backed-up file. Key material for decryption stays in Android Keystore. */
internal object PixabayKey {
    private const val STORE = "AndroidKeyStore"
    private const val ALIAS = "glide_pixabay"
    private fun file(context: Context) = AtomicFile(File(context.noBackupFilesDir, "pixabay.bin"))
    fun configured(context: Context) = file(context).baseFile.isFile
    private fun store() = KeyStore.getInstance(STORE).apply { load(null) }

    @Suppress("DEPRECATION")
    private fun encrypt(context: Context, bytes: ByteArray): ByteArray {
        val store = store()
        if (Build.VERSION.SDK_INT >= 23) {
            if (!store.containsAlias(ALIAS) || store.isCertificateEntry(ALIAS) || store.getCertificate(ALIAS) != null) {
                KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, STORE).apply {
                    init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                        .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                        .setKeySize(256).build())
                    generateKey()
                }
            }
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, store.getKey(ALIAS, null))
            check(cipher.iv.size == 12)
            return byteArrayOf(1) + cipher.iv + cipher.doFinal(bytes)
        }
        // Android 5 Keystore supports key pairs but not AES keys.
        if (!store.containsAlias(ALIAS)) {
            val start = Calendar.getInstance()
            val end = Calendar.getInstance().apply { add(Calendar.YEAR, 30) }
            KeyPairGenerator.getInstance("RSA", STORE).apply {
                initialize(KeyPairGeneratorSpec.Builder(context).setAlias(ALIAS).setKeySize(2048)
                    .setSubject(X500Principal("CN=Glide TV")).setSerialNumber(BigInteger.ONE)
                    .setStartDate(start.time).setEndDate(end.time).build())
                generateKeyPair()
            }
        }
        val cipher = Cipher.getInstance("RSA/ECB/PKCS1Padding")
        cipher.init(Cipher.ENCRYPT_MODE, store.getCertificate(ALIAS).publicKey)
        return byteArrayOf(0) + cipher.doFinal(bytes)
    }

    @Synchronized fun save(context: Context, value: String) {
        require(Pixabay.keyPattern.matches(value))
        val bytes = encrypt(context, value.toByteArray())
        val target = file(context)
        val output = target.startWrite()
        try {
            output.write(bytes)
            target.finishWrite(output)
        } catch (e: Exception) { target.failWrite(output); throw e }
    }

    @Synchronized fun read(context: Context): String? = runCatching {
        val bytes = file(context).readFully()
        val key = store().getKey(ALIAS, null)
        val plain = if (bytes[0] == 1.toByte()) {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, bytes, 1, 12))
            cipher.doFinal(bytes, 13, bytes.size - 13)
        } else {
            val cipher = Cipher.getInstance("RSA/ECB/PKCS1Padding")
            cipher.init(Cipher.DECRYPT_MODE, key)
            cipher.doFinal(bytes, 1, bytes.size - 1)
        }
        String(plain, Charsets.UTF_8).takeIf(Pixabay.keyPattern::matches)
    }.getOrNull()

    @Synchronized fun remove(context: Context) {
        file(context).delete()
        store().deleteEntry(ALIAS)
    }
}
