package app.phone_usb_backup.crypto

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import app.phone_usb_backup.core.crypto.AgeIdentity
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.inject.Inject
import javax.inject.Singleton

/** Where this phone keeps its backup keys: the current one first, then the ones used before it. */
interface KeyBox {
    fun loadAll(): List<AgeIdentity>

    fun saveAll(keys: List<AgeIdentity>)

    fun clear()
}

/**
 * Keeps the backup's private key on this phone, encrypted with a key in the Android Keystore (it never leaves the
 * phone's secure hardware). So backups, checks, browsing and restoring here need no password; on a computer or a new
 * phone, the password opens the key file on the drive.
 *
 * Keys used before the current one are kept too (one per line, the current one first; see [Encryption]): a new key
 * never makes the copies encrypted with an earlier one impossible to open here.
 */
@Singleton
class KeyStoreBox @Inject constructor(@ApplicationContext context: Context) : KeyBox {
    private val file = File(context.filesDir, "backup-key.bin")

    @Volatile
    private var cached: List<AgeIdentity>? = null

    private fun key(): SecretKey {
        val store = KeyStore.getInstance(STORE).apply { load(null) }
        (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, STORE)
        gen.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return gen.generateKey()
    }

    @Synchronized
    override fun saveAll(keys: List<AgeIdentity>) {
        val cipher = Cipher.getInstance(TRANSFORM).apply { init(Cipher.ENCRYPT_MODE, key()) }
        val sealed = cipher.doFinal(keys.joinToString("\n").toByteArray())
        val tmp = File(file.path + ".tmp")
        tmp.writeBytes(byteArrayOf(cipher.iv.size.toByte()) + cipher.iv + sealed)
        if (!tmp.renameTo(file)) throw java.io.IOException("could not save the key")
        cached = keys
    }

    /** Empty when this phone has no key (never set up here, or app data was cleared). A key file from before keeps one line. */
    @Synchronized
    override fun loadAll(): List<AgeIdentity> {
        cached?.let { return it }
        if (!file.exists()) return emptyList()
        return runCatching {
            val bytes = file.readBytes()
            val ivLen = bytes[0].toInt()
            val cipher = Cipher.getInstance(TRANSFORM)
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes, 1, ivLen))
            String(cipher.doFinal(bytes, 1 + ivLen, bytes.size - 1 - ivLen)).lines().filter { it.isNotBlank() }.mapNotNull(AgeIdentity::parse)
        }.getOrNull().orEmpty().also { cached = it }
    }

    @Synchronized
    override fun clear() {
        cached = null
        file.delete()
    }

    private companion object {
        const val STORE = "AndroidKeyStore"
        const val ALIAS = "backup-key-box"
        const val TRANSFORM = "AES/GCM/NoPadding"
    }
}

@Module
@InstallIn(SingletonComponent::class)
abstract class KeyBoxModule {
    @Binds
    abstract fun keyBox(box: KeyStoreBox): KeyBox
}
