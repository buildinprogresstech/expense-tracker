package io.github.buildinprogresstech.expenses

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

/**
 * App settings, kept in the app's private files/config.json.
 * Transitional: serverUrl/apiKey point at the old webhook backend and go away when storage moves on-device
 * (Room) and receipts are read with the user's own Gemini key.
 */
@Serializable
data class Config(
    val serverUrl: String = "",
    val apiKey: String = "",
)

val json = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
}

class ConfigStore(context: Context) {
    private val dir = context.filesDir
    private val file = File(dir, "config.json")

    @Synchronized
    fun load(): Config =
        runCatching { json.decodeFromString(Config.serializer(), file.readText()) }.getOrDefault(Config())

    @Synchronized
    fun update(change: (Config) -> Config): Config {
        val next = change(load())
        val tmp = File(dir, "config.json.tmp")
        tmp.writeText(json.encodeToString(Config.serializer(), next))
        tmp.renameTo(file)
        return next
    }
}
