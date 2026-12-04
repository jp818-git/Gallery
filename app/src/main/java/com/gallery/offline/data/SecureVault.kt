package com.gallery.offline.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.DocumentsContract
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.LruCache
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.security.KeyStore
import java.security.MessageDigest
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.CipherInputStream
import javax.crypto.CipherOutputStream
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

data class MoveResult(val moved: Int, val failed: List<String>)

/**
 * Encrypted app-private storage (AES-256-GCM, key held in Android Keystore).
 * Files: filesDir/secure/<id>.enc  = 12-byte IV + ciphertext(+tag). The index is encrypted too.
 */
class SecureVault(ctx: Context) {
    private val dir = File(ctx.filesDir, "secure").apply { mkdirs() }
    private val indexFile = File(dir, "index.bin")
    private val cache = LruCache<String, Bitmap>(48)
    private val lock = Any()
    private val cr = ctx.contentResolver

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256).build()
        )
        return gen.generateKey()
    }

    /** Encrypts [input] into [out]; returns SHA-256 (hex) of the plaintext. */
    private fun encrypt(input: InputStream, out: File): String {
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key()) }
        val md = MessageDigest.getInstance("SHA-256")
        FileOutputStream(out).use { fo ->
            fo.write(c.iv)
            CipherOutputStream(fo, c).use { co ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    md.update(buf, 0, n); co.write(buf, 0, n)
                }
            }
        }
        return hex(md.digest())
    }

    private fun decrypt(file: File): InputStream {
        val fi = FileInputStream(file)
        try {
            val iv = ByteArray(12)
            var read = 0
            while (read < 12) { val n = fi.read(iv, read, 12 - read); if (n < 0) throw IOException("short file"); read += n }
            val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, iv)) }
            return CipherInputStream(fi, c)
        } catch (e: Exception) { fi.close(); throw e }
    }

    private fun sha(input: InputStream): String {
        val md = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(64 * 1024)
        input.use { while (true) { val n = it.read(buf); if (n < 0) break; md.update(buf, 0, n) } }
        return hex(md.digest())
    }

    private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }
    private fun file(id: String) = File(dir, "$id.enc")

    // ---- index ---------------------------------------------------------------------------
    private fun readIndex(): MutableList<SecureEntry> {
        if (!indexFile.exists()) return mutableListOf()
        val arr = JSONArray(String(decrypt(indexFile).use { it.readBytes() }))
        return MutableList(arr.length()) {
            val o = arr.getJSONObject(it)
            SecureEntry(o.getString("id"), o.getString("name"), o.getString("mime"), o.getLong("size"),
                o.getLong("added"), o.getString("parent"), o.getString("path"), o.getString("sha"))
        }
    }

    private fun writeIndex(list: List<SecureEntry>) {
        val arr = JSONArray()
        list.forEach {
            arr.put(JSONObject().put("id", it.id).put("name", it.name).put("mime", it.mime).put("size", it.size)
                .put("added", it.added).put("parent", it.parentUri).put("path", it.folderPath).put("sha", it.sha))
        }
        val tmp = File(dir, "index.tmp")
        encrypt(ByteArrayInputStream(arr.toString().toByteArray()), tmp)
        if (!tmp.renameTo(indexFile)) throw IOException("index write failed")
    }

    fun list(): List<SecureEntry> = synchronized(lock) {
        try { readIndex().sortedByDescending { it.added } } catch (_: Exception) { emptyList() }
    }

    // ---- operations ----------------------------------------------------------------------
    /**
     * Encrypt -> decrypt & verify hash -> record in index -> ONLY THEN delete the original.
     * Any failure leaves the original untouched and removes the partial encrypted copy.
     */
    fun moveToVault(files: List<MediaFile>, deleteOriginal: (MediaFile) -> Boolean): MoveResult = synchronized(lock) {
        var moved = 0
        val failed = mutableListOf<String>()
        for (f in files) {
            val id = UUID.randomUUID().toString()
            val enc = file(id)
            var indexed = false
            try {
                val hash = (cr.openInputStream(f.uri) ?: throw IOException("cannot open")).use { encrypt(it, enc) }
                if (sha(decrypt(enc)) != hash) throw IOException("verification failed")
                val idx = readIndex()
                idx += SecureEntry(id, f.name, f.mime, f.size, System.currentTimeMillis(), f.parentUri.toString(), f.folderPath, hash)
                writeIndex(idx); indexed = true
                if (!deleteOriginal(f)) throw IOException("original could not be deleted")
                moved++
            } catch (_: Exception) {
                if (indexed) runCatching { writeIndex(readIndex().filter { it.id != id }) }
                enc.delete()
                failed += f.name
            }
        }
        MoveResult(moved, failed)
    }

    /** Returns null on success, otherwise a user-facing error. */
    fun restore(e: SecureEntry): String? = synchronized(lock) {
        var created: Uri? = null
        try {
            created = DocumentsContract.createDocument(cr, Uri.parse(e.parentUri), e.mime, e.name)
                ?: return@synchronized "Original folder is not available"
            (cr.openOutputStream(created, "w") ?: throw IOException()).use { o -> decrypt(file(e.id)).use { it.copyTo(o) } }
            if (sha(cr.openInputStream(created) ?: throw IOException()) != e.sha) {
                DocumentsContract.deleteDocument(cr, created)
                return@synchronized "Restored copy failed verification; item kept in Secure Folder"
            }
            writeIndex(readIndex().filter { it.id != e.id })
            file(e.id).delete()
            null
        } catch (_: Exception) {
            created?.let { runCatching { DocumentsContract.deleteDocument(cr, it) } }
            "Original folder is not available"
        }
    }

    fun deletePermanently(e: SecureEntry): Boolean = synchronized(lock) {
        try { writeIndex(readIndex().filter { it.id != e.id }); file(e.id).delete(); true } catch (_: Exception) { false }
    }

    fun bitmap(e: SecureEntry, max: Int): Bitmap? {
        val ck = "${e.id}:$max"
        cache.get(ck)?.let { return it }
        return try {
            val bytes = decrypt(file(e.id)).use { it.readBytes() }
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
            var s = 1
            while (o.outWidth / (s * 2) >= max && o.outHeight / (s * 2) >= max) s *= 2
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = s })
                ?.also { cache.put(ck, it) }
        } catch (_: Exception) { null }
    }

    private companion object { const val ALIAS = "gallery_secure_key" }
}
