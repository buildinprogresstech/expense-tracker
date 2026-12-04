package io.github.buildinprogresstech.expenses

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Gives a Google access token with the drive.file scope; throws IOException when the user must sign in again. */
fun interface DriveTokens {
    suspend fun token(): String
}

/**
 * Backups in a folder of the user's Google Drive, over Drive's REST API with the narrow `drive.file` scope (the
 * app only sees files and folders it made itself). The folder is found by name or made on first use. Names are
 * unique in practice (they carry a timestamp); an upload with an existing name adds another file.
 * [baseUrl] is replaced by a MockWebServer in tests.
 */
class DriveBackupTarget(
    private val tokens: DriveTokens,
    private val baseUrl: String = "https://www.googleapis.com",
    private val folderName: String = FOLDER,
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .build(),
) : BackupTarget {
    private val json = Json { ignoreUnknownKeys = true }
    @Volatile private var folderId: String? = null
    private val folderLock = kotlinx.coroutines.sync.Mutex()

    private fun api(path: String): HttpUrl.Builder = (baseUrl.trimEnd('/') + path).toHttpUrl().newBuilder()

    private suspend fun call(request: Request.Builder): String = withContext(Dispatchers.IO) {
        val r = request.header("Authorization", "Bearer ${tokens.token()}").build()
        client.newCall(r).execute().use { resp ->
            val text = resp.body.string()
            if (!resp.isSuccessful) throw IOException("Google Drive said ${resp.code}: ${errorMessage(text)}")
            text
        }
    }

    private fun errorMessage(body: String): String = runCatching {
        json.parseToJsonElement(body).jsonObject["error"]?.jsonObject?.get("message")?.jsonPrimitive?.contentOrNull
    }.getOrNull() ?: body.take(200)

    private fun q(s: String) = s.replace("\\", "\\\\").replace("'", "\\'")

    private suspend fun files(query: String): List<JsonObject> {
        val out = mutableListOf<JsonObject>()
        var page: String? = null
        do {
            val url = api("/drive/v3/files").addQueryParameter("q", query)
                .addQueryParameter("fields", "nextPageToken,files(id,name)")
                .addQueryParameter("pageSize", "100")
                .apply { page?.let { addQueryParameter("pageToken", it) } }
                .build()
            val body = json.parseToJsonElement(call(Request.Builder().url(url).get())).jsonObject
            out += (body["files"] as? JsonArray).orEmpty().map { it.jsonObject }
            page = body["nextPageToken"]?.jsonPrimitive?.contentOrNull
        } while (page != null)
        return out
    }

    private suspend fun folder(): String {
        folderId?.let { return it }
        return folderLock.withLock { folderId ?: findOrMakeFolder().also { folderId = it } }
    }

    private suspend fun findOrMakeFolder(): String {
        val found = files("mimeType = '$FOLDER_MIME' and name = '${q(folderName)}' and trashed = false")
            .firstOrNull()?.get("id")?.jsonPrimitive?.contentOrNull
        val id = found ?: run {
            val meta = buildJsonObject { put("name", folderName); put("mimeType", FOLDER_MIME) }
            val req = Request.Builder().url(api("/drive/v3/files").addQueryParameter("fields", "id").build())
                .post(meta.toString().toRequestBody(JSON))
            json.parseToJsonElement(call(req)).jsonObject["id"]!!.jsonPrimitive.content
        }
        return id
    }

    private suspend fun inFolder(): List<JsonObject> = files("'${q(folder())}' in parents and trashed = false")

    private suspend fun idOf(name: String): String =
        inFolder().firstOrNull { it["name"]?.jsonPrimitive?.contentOrNull == name }?.get("id")?.jsonPrimitive?.contentOrNull
            ?: throw IOException("$name isn't in the Google Drive backup folder")

    override suspend fun list(): List<String> = inFolder().mapNotNull { it["name"]?.jsonPrimitive?.contentOrNull }

    override suspend fun upload(name: String, bytes: ByteArray) {
        val meta = buildJsonObject {
            put("name", name)
            put("parents", JsonArray(listOf(kotlinx.serialization.json.JsonPrimitive(folder()))))
        }
        val body = MultipartBody.Builder().setType("multipart/related".toMediaType())
            .addPart(meta.toString().toRequestBody(JSON))
            .addPart(bytes.toRequestBody("application/gzip".toMediaType()))
            .build()
        val url = api("/upload/drive/v3/files").addQueryParameter("uploadType", "multipart").addQueryParameter("fields", "id").build()
        call(Request.Builder().url(url).post(body))
    }

    override suspend fun download(name: String): ByteArray = withContext(Dispatchers.IO) {
        val url = api("/drive/v3/files/${idOf(name)}").addQueryParameter("alt", "media").build()
        val r = Request.Builder().url(url).get().header("Authorization", "Bearer ${tokens.token()}").build()
        client.newCall(r).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("Google Drive said ${resp.code}: ${errorMessage(resp.body.string())}")
            resp.body.bytes()
        }
    }

    override suspend fun delete(name: String) {
        val url = api("/drive/v3/files/${idOf(name)}").build()
        call(Request.Builder().url(url).delete())
    }

    companion object {
        const val FOLDER = "Expenses backups"
        const val SCOPE = "https://www.googleapis.com/auth/drive.file"
        private const val FOLDER_MIME = "application/vnd.google-apps.folder"
        private val JSON = "application/json; charset=UTF-8".toMediaType()
    }
}
