package com.inboxbrain.app.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.room.Room
import com.inboxbrain.app.data.db.InboxDb
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.spec.GCMParameterSpec

object DbFactory {
    private const val PREFS = "inboxbrain_sec"
    private const val WRAPPED_KEY = "dbk_wrapped"
    private const val KS_ALIAS = "inboxbrain_db_key"

    fun open(ctx: Context): InboxDb {
        System.loadLibrary("sqlcipher")
        val pass = passphrase(ctx)
        return Room.databaseBuilder(ctx, InboxDb::class.java, "inboxbrain.db")
            .openHelperFactory(SupportOpenHelperFactory(pass))
            .fallbackToDestructiveMigration() // pre-release: doi schema thi tao lai DB
            .build()
    }

    // Passphrase DB random 32B, bọc bằng AES-GCM key trong AndroidKeyStore.
    // Không setUserAuthenticationRequired -> insert được cả khi máy đang khóa.
    private fun passphrase(ctx: Context): ByteArray {
        val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        if (!ks.containsAlias(KS_ALIAS)) {
            val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
            gen.init(
                KeyGenParameterSpec.Builder(
                    KS_ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
                )
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build()
            )
            gen.generateKey()
        }
        val key = (ks.getEntry(KS_ALIAS, null) as KeyStore.SecretKeyEntry).secretKey

        val stored = prefs.getString(WRAPPED_KEY, null)
        return if (stored != null) {
            val raw = Base64.decode(stored, Base64.NO_WRAP)
            val c = Cipher.getInstance("AES/GCM/NoPadding", "AndroidKeyStore")
            c.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, raw.copyOfRange(0, 12)))
            c.doFinal(raw.copyOfRange(12, raw.size))
        } else {
            val pass = ByteArray(32).also { SecureRandom().nextBytes(it) }
            val c = Cipher.getInstance("AES/GCM/NoPadding", "AndroidKeyStore")
            c.init(Cipher.ENCRYPT_MODE, key)
            val wrapped = c.iv + c.doFinal(pass)
            prefs.edit()
                .putString(WRAPPED_KEY, Base64.encodeToString(wrapped, Base64.NO_WRAP))
                .apply()
            pass
        }
    }
}
