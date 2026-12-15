package io.github.buildinprogresstech.expenses

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import io.github.buildinprogresstech.expenses.core.GeminiFailure
import io.github.buildinprogresstech.expenses.core.GeminiModelInfo
import io.github.buildinprogresstech.expenses.core.TokenUsage
import io.github.buildinprogresstech.expenses.core.geminiFailure
import io.github.buildinprogresstech.expenses.core.pickableModels
import io.github.buildinprogresstech.expenses.core.usageOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.io.IOException
import java.security.KeyStore
import java.util.Base64
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** One secret string kept on the phone (the Gemini API key). */
interface SecretStore {
    fun get(): String?
    fun set(value: String?)
}

/**
 * Keeps the secret encrypted (AES-256-GCM) with a key that never leaves the Android Keystore. The ciphertext is in
 * noBackupFilesDir; if the Keystore key is lost (e.g. data moved to another phone) the secret reads as unset.
 */
class KeystoreSecret(context: Context, private val alias: String = "gemini-api-key") : SecretStore {
    private val file = File(context.noBackupFilesDir, "$alias.enc")

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(alias, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return gen.generateKey()
    }

    @Synchronized
    override fun get(): String? {
        if (!file.exists()) return null
        return runCatching {
            val (iv, data) = file.readText().split(':').map { Base64.getDecoder().decode(it) }
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, iv))
            String(c.doFinal(data), Charsets.UTF_8)
        }.getOrNull()?.ifBlank { null }
    }

    @Synchronized
    override fun set(value: String?) {
        val v = value?.trim().orEmpty()
        if (v.isEmpty()) { file.delete(); return }
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key())
        val enc = Base64.getEncoder()
        val tmp = File(file.path + ".tmp")
        tmp.writeText(enc.encodeToString(c.iv) + ":" + enc.encodeToString(c.doFinal(v.toByteArray(Charsets.UTF_8))))
        tmp.renameTo(file)
    }
}

/**
 * Calls the Gemini API (generateContent) with the user's own key, sent in the x-goog-api-key header.
 * [baseUrl] is replaced by a MockWebServer in tests.
 */
class GeminiClient(
    private val key: () -> String?,
    private val baseUrl: String = "https://generativelanguage.googleapis.com",
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .writeTimeout(120, TimeUnit.SECONDS)
        .build(),
    private val usage: UsageSink = UsageSink.None,
) {
    /**
     * Told about every answer Gemini gives to a generateContent call (never about network errors or key checks),
     * also when the caller is cancelled after the answer arrived.
     */
    fun interface UsageSink {
        /** [tokens] only for a 200. It must not throw into the read (failures are swallowed, cancellation is not). */
        suspend fun record(model: String, httpCode: Int, tokens: TokenUsage?)

        companion object { val None = UsageSink { _, _, _ -> } }
    }

    sealed interface Answer {
        data class Ok(val body: String) : Answer
        data class Failed(val failure: GeminiFailure) : Answer
    }

    private fun url(path: String) = baseUrl.trimEnd('/') + "/v1beta/" + path

    /** Network problems throw IOException; everything Gemini answers is an [Answer]. */
    @Throws(IOException::class)
    suspend fun generate(model: String, body: JsonObject): Answer {
        val k = key()?.trim().orEmpty()
        if (k.isEmpty()) return Answer.Failed(GeminiFailure.Key(NO_KEY))
        val request = Request.Builder()
            .url(url("models/$model:generateContent"))
            .header("x-goog-api-key", k)
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .build()
        val (code, text) = withContext(Dispatchers.IO) {
            val (c, t) = client.newCall(request).execute().use { it.code to it.body.string() }
            // Gemini answered, so it is counted even if the read was cancelled while we waited.
            withContext(NonCancellable) {
                try {
                    usage.record(model, c, if (c == 200) usageOf(t) else null)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                }
            }
            c to t
        }
        return if (code in 200..299) Answer.Ok(text) else Answer.Failed(geminiFailure(code, text))
    }

    /** The Flash models this key can use, newest first. Network problems throw IOException; a refusal comes back as the failure. */
    @Throws(IOException::class)
    fun models(): ModelList {
        val k = key()?.trim().orEmpty()
        if (k.isEmpty()) return ModelList.Failed(GeminiFailure.Key(NO_KEY))
        val request = Request.Builder().url(url("models?pageSize=1000")).header("x-goog-api-key", k).get().build()
        client.newCall(request).execute().use { r ->
            val text = r.body.string()
            return if (r.isSuccessful) ModelList.Ok(pickableModels(text)) else ModelList.Failed(geminiFailure(r.code, text))
        }
    }

    sealed interface ModelList {
        data class Ok(val models: List<GeminiModelInfo>) : ModelList
        data class Failed(val failure: GeminiFailure) : ModelList
    }

    /** Checks a key by listing one model. Null = the key works. */
    @Throws(IOException::class)
    fun check(candidate: String): GeminiFailure? {
        val request = Request.Builder().url(url("models?pageSize=1")).header("x-goog-api-key", candidate.trim()).get().build()
        client.newCall(request).execute().use { r -> return if (r.isSuccessful) null else geminiFailure(r.code, r.body.string()) }
    }

    companion object {
        const val NO_KEY = "No Gemini API key yet: add yours in Settings"
    }
}
