package com.inboxbrain.app.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.room.Room
import androidx.room.RoomDatabase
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
            .setJournalMode(RoomDatabase.JournalMode.WRITE_AHEAD_LOGGING)
            .addMigrations(object : androidx.room.migration.Migration(6, 7) {
                override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                    db.execSQL("CREATE TABLE IF NOT EXISTS sale_index (msg_id INTEGER NOT NULL PRIMARY KEY, kind TEXT NOT NULL)")
                    db.execSQL("CREATE TABLE IF NOT EXISTS blocked_sources (platform TEXT NOT NULL, name TEXT NOT NULL, PRIMARY KEY(platform, name))")
                }
            })
            .build()
    }

    // Passphrase DB random 32B, boc bang AES-GCM key trong AndroidKeyStore.
    // KHONG truyen ten provider vao Cipher.getInstance: tren One UI, provider
    // AndroidKeyStore khong dang ky AES/GCM/NoPadding (no o
    // AndroidKeyStoreBCWorkaround provider duoc chon ngam).
    private fun passphrase(ctx: Context): ByteArray {
        val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

        if (!ks.containsAlias(KS_ALIAS)) {
            generateKey()
        }
        val key = try {
            (ks.getEntry(KS_ALIAS, null) as KeyStore.SecretKeyEntry).secretKey
        } catch (e: Exception) {
            // Khoa loi/khong dung duoc -> tao lai (DB cu cu ma hoa bang pass cu
            // se khong mo duoc -> xoa file DB de tao lai sach se)
            generateKey()
            (ks.getEntry(KS_ALIAS, null) as KeyStore.SecretKeyEntry).secretKey
        }

        val stored = prefs.getString(WRAPPED_KEY, null)
        return if (stored != null) {
            try {
                unwrap(key, stored)
            } catch (e: Exception) {
                // Key moi / prefs khac bo -> phai xoa DB cu va sinh pass moi
                ctx.getDatabasePath("inboxbrain.db").delete()
                ctx.getDatabasePath("inboxbrain.db-shm").delete()
                ctx.getDatabasePath("inboxbrain.db-wal").delete()
                generateKey()
                val newKey = (ks.getEntry(KS_ALIAS, null) as KeyStore.SecretKeyEntry).secretKey
                newPassphrase(newKey, prefs)
            }
        } else {
            newPassphrase(key, prefs)
        }
    }

    private fun unwrap(key: javax.crypto.SecretKey, stored: String): ByteArray {
        val raw = Base64.decode(stored, Base64.NO_WRAP)
        // iv 12 byte dau, cipher text phia sau
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, raw.copyOfRange(0, 12)))
        return c.doFinal(raw.copyOfRange(12, raw.size))
    }

    private fun newPassphrase(key: javax.crypto.SecretKey, prefs: android.content.SharedPreferences): ByteArray {
        val pass = ByteArray(32).also { SecureRandom().nextBytes(it) }
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key)
        val wrapped = c.iv + c.doFinal(pass)
        prefs.edit()
            .putString(WRAPPED_KEY, Base64.encodeToString(wrapped, Base64.NO_WRAP))
            .apply()
        return pass
    }

    private fun generateKey() {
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
}
