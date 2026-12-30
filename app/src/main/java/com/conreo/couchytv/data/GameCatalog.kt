package com.conreo.couchytv.data

import android.content.Context
import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/** Games published by Sunshine/Moonlight on the paired PC. */
object GameCatalog {
    const val PREFIX = "__sunshine_game__"

    private data class Game(val id: String, val name: String, val cover: String)

    // The list mirrors the games currently published in Sunshine. Covers are
    // cached on the TV, so changing focus never downloads them again.
    private val games = listOf(
        Game("730", "Counter-Strike 2", "https://cdn.cloudflare.steamstatic.com/steam/apps/730/header.jpg"),
        Game("728880", "Overcooked! 2", "https://cdn.cloudflare.steamstatic.com/steam/apps/728880/header.jpg"),
        Game("1599660", "Sackboy: Uma Grande Aventura", "https://cdn.cloudflare.steamstatic.com/steam/apps/1599660/header.jpg"),
        Game("it-takes-two", "It Takes Two", "https://cdn.cloudflare.steamstatic.com/steam/apps/1426210/header.jpg"),
        Game("split-fiction", "Split Fiction", "https://cdn.cloudflare.steamstatic.com/steam/apps/2001120/header.jpg"),
    )

    suspend fun load(context: Context): List<AppEntry> = withContext(Dispatchers.IO) {
        val cache = File(context.filesDir, "gamecache").apply { mkdirs() }
        games.map { game ->
            val file = File(cache, "${game.id}.jpg")
            runCatching {
                if (!file.exists() || file.length() < 1024) {
                    val conn = URL(game.cover).openConnection() as HttpURLConnection
                    conn.connectTimeout = 10_000
                    conn.readTimeout = 15_000
                    conn.instanceFollowRedirects = true
                    conn.inputStream.use { input -> file.outputStream().use { output -> input.copyTo(output) } }
                    conn.disconnect()
                }
                BitmapFactory.decodeFile(file.absolutePath)?.asImageBitmap()
            }.getOrNull().let { image ->
                AppEntry(
                    pkg = "$PREFIX${game.id}",
                    label = game.name,
                    banner = image,
                    icon = null,
                    autoCategory = "games",
                    tile = Color(0xFF182235),
                    stamp = 0L,
                    firstInstall = 0L,
                )
            }
        }
    }

    suspend fun loadFromSunshine(
        context: Context,
        host: String,
        username: String,
        password: String,
    ): List<AppEntry> = SunshineRepository.load(context, host, username, password)
}
