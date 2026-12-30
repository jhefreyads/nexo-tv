package com.conreo.couchytv.data

import android.content.Context
import android.graphics.BitmapFactory
import android.util.Base64
import android.util.Log
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

/** Reads the games published by the user's paired Sunshine host. */
object SunshineRepository {
    private const val TAG = "SunshineRepository"
    private const val CACHE_DIR = "sunshine-gamecache"

    suspend fun load(
        context: Context,
        host: String,
        username: String,
        password: String,
    ): List<AppEntry> = withContext(Dispatchers.IO) {
        val normalized = normalizeHost(host)
        if (normalized.isBlank() || username.isBlank() || password.isBlank()) return@withContext emptyList()

        val response = request(normalized, username, password, "/api/apps") ?: return@withContext emptyList()
        val apps = runCatching { JSONObject(response).optJSONArray("apps") ?: JSONArray() }
            .getOrElse { return@withContext emptyList() }
        val cache = File(context.filesDir, CACHE_DIR).apply { mkdirs() }
        val output = mutableListOf<AppEntry>()

        for (index in 0 until apps.length()) {
            val item = apps.optJSONObject(index) ?: continue
            val name = item.optString("name").trim()
            if (name.isBlank() || name.equals("Desktop", ignoreCase = true)) continue
            if (name.equals("Steam Big Picture", ignoreCase = true)) continue

            val id = stableId(name)
            val coverFile = File(cache, "$id.img")
            if (!coverFile.exists() || coverFile.length() < 1024) {
                downloadCover(normalized, username, password, index, coverFile)
            }
            val image = runCatching { BitmapFactory.decodeFile(coverFile.absolutePath)?.asImageBitmap() }.getOrNull()
            val sunshineId = item.optString("id").trim()
            output += AppEntry(
                // Keep the Sunshine numeric ID next to the stable slug so the
                // launcher can invoke Moonlight's direct-launch trampoline.
                pkg = "${GameCatalog.PREFIX}${sunshineId.ifBlank { "-" }}::$id",
                label = name,
                banner = image,
                icon = null,
                autoCategory = "games",
                tile = Color(0xFF182235),
                stamp = 0L,
                firstInstall = 0L,
            )
        }
        Log.d(TAG, "Sunshine games=${output.size}")
        output
    }

    private fun request(host: String, user: String, password: String, path: String): String? {
        val connection = open(host, path, user, password) ?: return null
        return try {
            if (connection.responseCode !in 200..299) {
                Log.w(TAG, "Sunshine request $path returned ${connection.responseCode}")
                null
            } else connection.inputStream.bufferedReader().use { it.readText() }
        } catch (e: Exception) {
            Log.w(TAG, "Sunshine request failed: ${e.javaClass.simpleName}")
            null
        } finally {
            connection.disconnect()
        }
    }

    private fun downloadCover(host: String, user: String, password: String, index: Int, target: File) {
        val connection = open(host, "/api/covers/$index", user, password) ?: return
        try {
            if (connection.responseCode in 200..299) {
                connection.inputStream.use { input -> target.outputStream().use { output -> input.copyTo(output) } }
            }
        } catch (e: Exception) {
            target.delete()
            Log.d(TAG, "Cover $index unavailable: ${e.javaClass.simpleName}")
        } finally {
            connection.disconnect()
        }
    }

    private fun open(host: String, path: String, user: String, password: String): HttpURLConnection? {
        return try {
            val connection = URL("https://$host$path").openConnection() as HttpsURLConnection
            // Sunshine uses a self-signed certificate on the local network. This trust
            // scope is limited to this explicitly configured Sunshine connection.
            val trustAll = arrayOf<TrustManager>(object : X509TrustManager {
                override fun getAcceptedIssuers() = emptyArray<java.security.cert.X509Certificate>()
                override fun checkClientTrusted(chain: Array<java.security.cert.X509Certificate>, authType: String) = Unit
                override fun checkServerTrusted(chain: Array<java.security.cert.X509Certificate>, authType: String) = Unit
            })
            val ssl = SSLContext.getInstance("TLS").apply { init(null, trustAll, java.security.SecureRandom()) }
            connection.sslSocketFactory = ssl.socketFactory
            connection.hostnameVerifier = HostnameVerifier { _, _ -> true }
            connection.connectTimeout = 5_000
            connection.readTimeout = 10_000
            connection.requestMethod = "GET"
            val auth = Base64.encodeToString("$user:$password".toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
            connection.setRequestProperty("Authorization", "Basic $auth")
            connection.setRequestProperty("Accept", "application/json, image/*")
            connection
        } catch (e: Exception) {
            Log.w(TAG, "Unable to open Sunshine connection: ${e.javaClass.simpleName}")
            null
        }
    }

    private fun normalizeHost(value: String): String = value.trim()
        .removePrefix("https://")
        .removePrefix("http://")
        .trimEnd('/')

    private fun stableId(name: String): String = name.lowercase()
        .replace(Regex("[^a-z0-9]+"), "-")
        .trim('-')
        .ifBlank { name.hashCode().toString() }
}
