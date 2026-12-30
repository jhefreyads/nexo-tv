package com.conreo.couchytv.data

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.net.URLEncoder
import java.util.regex.Pattern

@Serializable
data class StreamingTitle(
    val title: String = "",
    @SerialName("tmdbId") val tmdbId: String? = null,
    @SerialName("showType") val showType: String = "",
    val overview: String = "",
    @SerialName("imageSet") val imageSet: StreamingImageSet? = null,
    @SerialName("streamingOptions") val streamingOptions: Map<String, List<StreamingOption>> = emptyMap(),
    @kotlinx.serialization.Transient val tmdbPopularity: Double = 0.0,
    @kotlinx.serialization.Transient val tmdbReleaseDate: String? = null,
)

@Serializable
data class StreamingImageSet(
    val horizontalPoster: StreamingImage? = null,
    val verticalPoster: StreamingImage? = null,
    val horizontalBackdrop: StreamingImage? = null,
)

@Serializable
data class StreamingImage(
    val w1080: String? = null,
    val w720: String? = null,
    val w600: String? = null,
    val w480: String? = null,
    val w360: String? = null,
)

@Serializable
private data class TmdbDetails(
    val title: String? = null,
    val name: String? = null,
    val overview: String? = null,
    @SerialName("backdrop_path") val backdropPath: String? = null,
    @SerialName("poster_path") val posterPath: String? = null,
    val popularity: Double = 0.0,
)

@Serializable
private data class TmdbListResponse(val results: List<TmdbListItem> = emptyList())

@Serializable
private data class TmdbListItem(
    val id: Int = 0,
    val title: String? = null,
    val name: String? = null,
    val overview: String = "",
    @SerialName("backdrop_path") val backdropPath: String? = null,
    @SerialName("poster_path") val posterPath: String? = null,
    @SerialName("media_type") val mediaType: String? = null,
    val popularity: Double = 0.0,
    @SerialName("release_date") val releaseDate: String? = null,
    @SerialName("first_air_date") val firstAirDate: String? = null,
)

@Serializable
data class StreamingOption(
    val service: StreamingService? = null,
    val link: String? = null,
    val type: String? = null,
)

@Serializable
data class StreamingService(val id: String = "", val name: String = "")

@Serializable
private data class SearchResponse(val shows: List<StreamingTitle> = emptyList())

@Serializable
private data class CachedTitles(val savedAt: Long, val shows: List<StreamingTitle>)

/** Small, cancellable client for the real Streaming Availability API. */
object StreamingRepository {
    private const val TAG = "CouchyCatalog"
    private val json = Json { ignoreUnknownKeys = true }
    private const val CACHE_TTL_MS = 24L * 60L * 60L * 1000L
    private const val CACHE_PREFS = "streaming_catalog_cache_v8"
    private val searchCache = mutableMapOf<String, Pair<Long, List<StreamingTitle>>>()
    private val suggestionCache = mutableMapOf<String, Pair<Long, List<String>>>()

    // Provider IDs returned by TMDB for the Brazilian catalog. The aliases let the
    // launcher use the app label/package while TMDB remains the source of truth.
    private val tmdbProvidersBr = mapOf(
        "netflix" to 8, "prime" to 119, "apple" to 350, "disney" to 337,
        "hbo" to 1899, "plutotv" to 300, "looke" to 47, "paramount" to 531,
        "globoplay" to 307, "clarovideo" to 167, "clarotv" to 484,
        "oldflix" to 499, "crunchyroll" to 283, "plex" to 538, "mubi" to 11,
        "mercadoplay" to 2302, "universalplus" to 1889, "telecine" to 2156,
        "filmelier" to 2356, "lionsgate" to 2358, "runtime" to 1875,
        "univer" to 1860, "gospelplay" to 477, "libreflix" to 544,
        "revry" to 473, "moviesaints" to 562, "cultpix" to 692,
        "docsville" to 475, "wow" to 546, "dekoo" to 444, "curiosity" to 190,
        "sunnxt" to 309, "magellantv" to 551, "filmzie" to 559,
        "broadwayhd" to 554, "hoichoi" to 315, "belasartes" to 447,
        "eventive" to 677, "netmovies" to 19, "docalliance" to 569,
        "boxbrasil" to 2488, "mgmplus" to 2141, "sonyone" to 2161,
        "adrenalinapura" to 2106, "reservaimovision" to 1920,
        "curtaon" to 2159, "cindie" to 2167, "discoverykids" to 2768,
        "gloob" to 2780, "tvbrasilplay" to 2696, "multishow" to 2774,
        "cartoonnetwork" to 2329, "lente curta" to 2789,
    )

    /** True only for services that have a catalog provider configured for Brazil. */
    fun hasCatalog(service: String): Boolean = service in tmdbProvidersBr || service == "youtube"

    /** Returns the last saved catalog without touching the network. */
    fun cachedTitles(context: Context, service: String): List<StreamingTitle>? {
        val prefs = context.getSharedPreferences(CACHE_PREFS, Context.MODE_PRIVATE)
        return prefs.getString("titles_$service", null)?.let {
            runCatching { json.decodeFromString<CachedTitles>(it).shows }.getOrNull()
        }
    }

    /** Combined Brazil catalog used by the launcher's first "Todos" stream card. */
    suspend fun combinedTopTitles(
        context: Context,
        apiKey: String,
        services: List<String>,
        tmdbToken: String,
    ): List<StreamingTitle> = withContext(Dispatchers.IO) {
        val prefs = context.getSharedPreferences(CACHE_PREFS, Context.MODE_PRIVATE)
        val cacheKey = "titles_all"
        val cached = prefs.getString(cacheKey, null)?.let {
            runCatching { json.decodeFromString<CachedTitles>(it) }.getOrNull()
        }
        val now = System.currentTimeMillis()
        if (cached != null && now - cached.savedAt < CACHE_TTL_MS) return@withContext cached.shows
        if (apiKey.isBlank() || tmdbToken.isBlank()) return@withContext cached?.shows.orEmpty()
        val providers = services.mapNotNull { tmdbProvidersBr[it] }.distinct()
        if (providers.isEmpty()) return@withContext emptyList()
        val providerQuery = providers.joinToString("|")
        coroutineScope {
            val movies = async { fetchTmdbList(tmdbToken, "movie", providerQuery) }
            val series = async { fetchTmdbList(tmdbToken, "tv", providerQuery) }
            val candidates = (movies.await() + series.await())
                .distinctBy { it.tmdbId }
                .sortedByDescending(::rankingScore)
                .take(16)
            val fresh = candidates.map { async { enrichWithAllStreamingLinks(it, apiKey) } }
                .awaitAll()
                .filter { it.streamingOptions.isNotEmpty() }
                .take(12)
            if (fresh.isNotEmpty()) {
                prefs.edit().putString(cacheKey, json.encodeToString(CachedTitles(now, fresh))).apply()
                fresh
            } else cached?.shows.orEmpty()
        }
    }

    suspend fun topTitles(context: Context, apiKey: String, service: String, tmdbToken: String): List<StreamingTitle> = withContext(Dispatchers.IO) {
        val prefs = context.getSharedPreferences(CACHE_PREFS, Context.MODE_PRIVATE)
        val cacheKey = "titles_$service"
        val cached = cachedTitles(context, service)?.let { shows ->
            prefs.getString(cacheKey, null)?.let { raw ->
                runCatching { json.decodeFromString<CachedTitles>(raw) }.getOrNull()
            } ?: CachedTitles(0L, shows)
        }
        val now = System.currentTimeMillis()
        if (cached != null && now - cached.savedAt < CACHE_TTL_MS) return@withContext cached.shows
        if (service == "youtube") {
            val fresh = fetchYoutubeTrending().take(10)
            if (fresh.isNotEmpty()) {
                prefs.edit().putString(cacheKey, json.encodeToString(CachedTitles(now, fresh))).apply()
                return@withContext fresh
            }
            return@withContext cached?.shows.orEmpty()
        }
        if (apiKey.isBlank()) return@withContext emptyList()
        coroutineScope {
            val fresh = tmdbTopTitles(tmdbToken, apiKey, service).ifEmpty {
                val movies = async { fetch(apiKey, service, "movie") }
                val series = async { fetch(apiKey, service, "series") }
                (movies.await() + series.await()).take(10).map { enrichWithTmdb(it, tmdbToken) }
            }.take(10)
            if (fresh.isNotEmpty()) {
                prefs.edit().putString(cacheKey, json.encodeToString(CachedTitles(now, fresh))).apply()
                fresh
            } else {
                // Keep the last successful result visible if the API is temporarily unavailable.
                cached?.shows.orEmpty()
            }
        }
    }

    /** YouTube's public web page exposes a localized feed without a Data API key. */
    private fun fetchYoutubeTrending(): List<StreamingTitle> {
        val pageConnection = (URL("https://www.youtube.com/feed/trending?hl=pt-BR&gl=BR")
            .openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 8_000
            readTimeout = 12_000
            setRequestProperty("Accept-Language", "pt-BR,pt;q=0.9")
            setRequestProperty("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/120 Safari/537.36")
        }
        return try {
            if (pageConnection.responseCode !in 200..299) return emptyList()
            val page = pageConnection.inputStream.bufferedReader().use { it.readText() }
            val marker = "var ytInitialData = "
            val start = page.indexOf(marker)
            if (start < 0) return emptyList()
            val jsonStart = start + marker.length
            val jsonEnd = page.indexOf(";</script>", jsonStart)
            Log.d(TAG, "YouTube page len=${page.length} start=$start end=$jsonEnd")
            if (jsonEnd <= jsonStart) return emptyList()
            val root = json.parseToJsonElement(page.substring(jsonStart, jsonEnd))
            val videos = mutableListOf<StreamingTitle>()
            collectYoutubeVideos(root, videos)
            val direct = videos.distinctBy { it.tmdbId }
            Log.d(TAG, "YouTube page videos=${direct.size}")
            if (direct.isNotEmpty()) direct else parseYoutubeVideoBlocks(page).ifEmpty { fetchYoutubeSearchPage() }
        } catch (e: Exception) {
            Log.w(TAG, "YouTube catalog failed: ${e.javaClass.simpleName}")
            emptyList()
        } finally {
            pageConnection.disconnect()
        }
    }

    /** The Trending tab was removed from some YouTube web clients. Search results
     * are the reliable public fallback and remain localized to Brazil. */
    private fun fetchYoutubeSearchPage(): List<StreamingTitle> {
        val query = URLEncoder.encode("em alta Brasil", Charsets.UTF_8.name())
        val connection = (URL("https://www.youtube.com/results?search_query=$query&hl=pt-BR&gl=BR")
            .openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 8_000
            readTimeout = 12_000
            setRequestProperty("Accept-Language", "pt-BR,pt;q=0.9")
            setRequestProperty("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/120 Safari/537.36")
        }
        return try {
            if (connection.responseCode !in 200..299) return emptyList()
            val page = connection.inputStream.bufferedReader().use { it.readText() }
            val marker = "var ytInitialData = "
            val start = page.indexOf(marker)
            val jsonStart = start + marker.length
            val jsonEnd = page.indexOf(";</script>", jsonStart)
            if (start < 0 || jsonEnd <= jsonStart) return emptyList()
            val root = json.parseToJsonElement(page.substring(jsonStart, jsonEnd))
            val videos = mutableListOf<StreamingTitle>()
            collectYoutubeVideos(root, videos)
            val result = videos.distinctBy { it.tmdbId }.take(10)
            Log.d(TAG, "YouTube fallback videos=${result.size}")
            result.ifEmpty { parseYoutubeVideoBlocks(page) }
        } catch (e: Exception) {
            Log.w(TAG, "YouTube fallback failed: ${e.javaClass.simpleName}")
            emptyList()
        } finally {
            connection.disconnect()
        }
    }

    private fun parseYoutubeVideoBlocks(page: String): List<StreamingTitle> {
        val pattern = Pattern.compile(
            """\"videoRenderer\":\{"videoId":"([^"]+)".*?"title":\{"runs":\[\{"text":"(.*?)""",
            Pattern.DOTALL,
        )
        val matcher = pattern.matcher(page)
        val output = mutableListOf<StreamingTitle>()
        while (matcher.find() && output.size < 10) {
            val id = matcher.group(1)
            val title = matcher.group(2)
                .replace("\\u0026", "&")
                .replace("\\\"", "\"")
                .trim()
            if (id.isNotBlank() && title.isNotBlank()) {
                val image = "https://i.ytimg.com/vi/$id/hqdefault.jpg"
                output += StreamingTitle(
                    title = title,
                    tmdbId = "youtube/$id",
                    showType = "video",
                    imageSet = StreamingImageSet(
                        horizontalPoster = StreamingImage(w720 = image),
                        horizontalBackdrop = StreamingImage(w720 = image),
                    ),
                    streamingOptions = mapOf("youtube" to listOf(
                        StreamingOption(
                            service = StreamingService("youtube", "YouTube"),
                            link = "https://www.youtube.com/watch?v=$id",
                            type = "free",
                        ),
                    )),
                )
            }
        }
        Log.d(TAG, "YouTube raw parser videos=${output.size}")
        return output.distinctBy { it.tmdbId }
    }

    private fun collectYoutubeVideos(element: JsonElement, output: MutableList<StreamingTitle>) {
        when (element) {
            is JsonObject -> {
                val renderer = element["videoRenderer"]?.jsonObject
                if (renderer != null) {
                    val id = renderer["videoId"]?.jsonPrimitive?.contentOrNull
                    val title = renderer["title"]?.jsonObject?.let(::youtubeText).orEmpty()
                    val image = renderer["thumbnail"]?.jsonObject?.get("thumbnails")?.jsonArray
                        ?.lastOrNull()?.jsonObject?.get("url")?.jsonPrimitive?.contentOrNull
                    if (!id.isNullOrBlank() && title.isNotBlank()) {
                        output += StreamingTitle(
                            title = title,
                            tmdbId = "youtube/$id",
                            showType = "video",
                            imageSet = StreamingImageSet(
                                horizontalPoster = image?.let { StreamingImage(w720 = it) },
                                horizontalBackdrop = image?.let { StreamingImage(w720 = it) },
                            ),
                            streamingOptions = mapOf(
                                "youtube" to listOf(
                                    StreamingOption(
                                        service = StreamingService("youtube", "YouTube"),
                                        link = "https://www.youtube.com/watch?v=$id",
                                        type = "free",
                                    )
                                )
                            ),
                        )
                    }
                }
                element.values.forEach { collectYoutubeVideos(it, output) }
            }
            else -> if (element is kotlinx.serialization.json.JsonArray) element.forEach { collectYoutubeVideos(it, output) }
        }
    }

    private fun youtubeText(element: JsonObject): String =
        element["simpleText"]?.jsonPrimitive?.contentOrNull
            ?: element["runs"]?.jsonArray?.joinToString("") {
                it.jsonObject["text"]?.jsonPrimitive?.contentOrNull.orEmpty()
            }.orEmpty()

    suspend fun searchTitles(apiKey: String, tmdbToken: String, query: String): List<StreamingTitle> = withContext(Dispatchers.IO) {
        val clean = query.trim()
        if (clean.length < 2) return@withContext emptyList()
        val cacheKey = clean.lowercase(Locale.ROOT)
        val now = System.currentTimeMillis()
        synchronized(searchCache) {
            searchCache[cacheKey]?.takeIf { now - it.first < 6L * 60L * 60L * 1000L }?.let { return@withContext it.second }
        }
        // This endpoint expects RFC 3986 spaces (%20), not form-encoded '+'.
        val result = if (apiKey.isNotBlank()) searchAvailability(apiKey, clean) else emptyList()
        val tmdbResult = if (result.isNotEmpty()) result else searchTmdb(tmdbToken, clean)
        val enriched = if (apiKey.isNotBlank()) {
            coroutineScope { tmdbResult.map { async { enrichWithAllStreamingLinks(it, apiKey) } }.awaitAll() }
        } else tmdbResult
        synchronized(searchCache) { searchCache[cacheKey] = now to enriched }
        enriched
    }

    suspend fun suggestTitles(tmdbToken: String, query: String): List<String> = withContext(Dispatchers.IO) {
        val clean = query.trim()
        if (clean.length < 2 || tmdbToken.isBlank()) return@withContext emptyList()
        val key = clean.lowercase(Locale.ROOT)
        val now = System.currentTimeMillis()
        synchronized(suggestionCache) {
            suggestionCache[key]?.takeIf { now - it.first < 30L * 60L * 1000L }?.let { return@withContext it.second }
        }
        val suggestions = searchTmdb(tmdbToken, clean)
            .map { it.title.trim() }
            .filter { it.isNotBlank() }
            .distinctBy { it.lowercase(Locale.ROOT) }
            .take(6)
        synchronized(suggestionCache) { suggestionCache[key] = now to suggestions }
        suggestions
    }

    private fun searchAvailability(apiKey: String, clean: String): List<StreamingTitle> {
        val encoded = URLEncoder.encode(clean, "UTF-8").replace("+", "%20")
        val url = "https://api.movieofthenight.com/v4/shows/search/title" +
            "?title=$encoded&country=br&output_language=pt&series_granularity=show"
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 8_000
            readTimeout = 12_000
            setRequestProperty("X-API-Key", apiKey)
            setRequestProperty("Accept", "application/json")
        }
        return try {
            if (connection.responseCode !in 200..299) return emptyList()
            val raw = connection.inputStream.bufferedReader().use { it.readText() }
            runCatching { json.decodeFromString<List<StreamingTitle>>(raw) }
                .getOrElse { json.decodeFromString<SearchResponse>(raw).shows }
                .take(20)
        } catch (e: Exception) {
            Log.w(TAG, "availability search failed: ${e.javaClass.simpleName}")
            emptyList()
        } finally {
            connection.disconnect()
        }
    }

    private fun searchTmdb(token: String, clean: String): List<StreamingTitle> {
        if (token.isBlank()) return emptyList()
        val encoded = URLEncoder.encode(clean, "UTF-8").replace("+", "%20")
        val url = "https://api.themoviedb.org/3/search/multi?query=$encoded&language=pt-BR&region=BR&page=1"
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 8_000
            readTimeout = 12_000
            setRequestProperty("Authorization", "Bearer $token")
            setRequestProperty("Accept", "application/json")
        }
        return try {
            if (connection.responseCode !in 200..299) return emptyList()
            val response = connection.inputStream.bufferedReader().use {
                json.decodeFromString<TmdbListResponse>(it.readText())
            }
            response.results.filter { it.mediaType == "movie" || it.mediaType == "tv" }.take(20).map { item ->
                val kind = if (item.mediaType == "tv") "tv" else "movie"
                val base = "https://image.tmdb.org/t/p/w780"
                StreamingTitle(
                    title = item.title ?: item.name.orEmpty(),
                    tmdbId = "$kind/${item.id}",
                    showType = if (kind == "tv") "series" else "movie",
                    overview = item.overview,
                    imageSet = StreamingImageSet(
                        horizontalBackdrop = item.backdropPath?.let { StreamingImage(w720 = base + it) },
                        horizontalPoster = item.posterPath?.let { StreamingImage(w720 = base + it) },
                    ),
                )
            }
        } catch (e: Exception) {
            Log.w(TAG, "TMDB search failed: ${e.javaClass.simpleName}")
            emptyList()
        } finally {
            connection.disconnect()
        }
    }

    private fun enrichWithAllStreamingLinks(title: StreamingTitle, apiKey: String): StreamingTitle {
        val tmdbId = title.tmdbId ?: return title
        val connection = (URL("https://api.movieofthenight.com/v4/shows/$tmdbId?country=br&series_granularity=show")
            .openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 8_000
            readTimeout = 12_000
            setRequestProperty("X-API-Key", apiKey)
            setRequestProperty("Accept", "application/json")
        }
        return try {
            if (connection.responseCode !in 200..299) return title
            val details = connection.inputStream.bufferedReader().use { json.decodeFromString<StreamingTitle>(it.readText()) }
            title.copy(streamingOptions = details.streamingOptions)
        } catch (_: Exception) {
            title
        } finally {
            connection.disconnect()
        }
    }

    private suspend fun tmdbTopTitles(token: String, apiKey: String, service: String): List<StreamingTitle> {
        if (token.isBlank()) return emptyList()
        val provider = tmdbProvidersBr[service]
            ?: return emptyList()
        val movies = fetchTmdbList(token, "movie", provider)
            .sortedByDescending(::rankingScore)
            .take(5)
        val series = fetchTmdbList(token, "tv", provider)
            .sortedByDescending(::rankingScore)
            .take(5)

        // Balance the row instead of letting one type occupy all ten positions.
        val balanced = buildList {
            val max = maxOf(movies.size, series.size)
            for (index in 0 until max) {
                movies.getOrNull(index)?.let(::add)
                series.getOrNull(index)?.let(::add)
            }
        }.take(10)

        // TMDB IDs identify the title, but not the internal Netflix/Prime/etc. page.
        // Resolve the provider-specific deep link through Streaming Availability and cache it.
        return coroutineScope {
            balanced.map { title ->
                async { enrichWithStreamingLinks(title, apiKey, service) }
            }.awaitAll()
        }
    }

    private fun enrichWithStreamingLinks(title: StreamingTitle, apiKey: String, service: String): StreamingTitle {
        val tmdbId = title.tmdbId ?: return title
        val connection = (URL("https://api.movieofthenight.com/v4/shows/$tmdbId?country=br&series_granularity=show")
            .openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 8_000
            readTimeout = 12_000
            setRequestProperty("X-API-Key", apiKey)
            setRequestProperty("Accept", "application/json")
        }
        return try {
            if (connection.responseCode !in 200..299) return title
            val details = connection.inputStream.bufferedReader().use { json.decodeFromString<StreamingTitle>(it.readText()) }
            val options = details.streamingOptions.filterValues { entries ->
                entries.any { it.service?.id == service && !it.link.isNullOrBlank() }
            }
            title.copy(streamingOptions = options)
        } catch (e: Exception) {
            Log.w(TAG, "deep link lookup failed for $tmdbId: ${e.javaClass.simpleName}")
            title
        } finally {
            connection.disconnect()
        }
    }

    private fun rankingScore(title: StreamingTitle): Double {
        val popularity = (kotlin.math.ln(1.0 + title.tmdbPopularity) / kotlin.math.ln(301.0))
            .coerceIn(0.0, 1.0)
        val ageDays = title.tmdbReleaseDate?.let(::ageInDays) ?: 1825L
        val recency = kotlin.math.exp(-ageDays.toDouble() / 730.0)
        return popularity * 0.65 + recency * 0.35
    }

    private fun ageInDays(date: String): Long = runCatching {
        val parsed = SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(date)?.time ?: return@runCatching 1825L
        ((System.currentTimeMillis() - parsed) / 86_400_000L).coerceAtLeast(0L)
    }.getOrDefault(1825L)

    private fun fetchTmdbList(token: String, kind: String, provider: Int): List<StreamingTitle> {
        return fetchTmdbList(token, kind, provider.toString())
    }

    private fun fetchTmdbList(token: String, kind: String, provider: String): List<StreamingTitle> {
        val minDate = Calendar.getInstance().apply { add(Calendar.YEAR, -5) }
            .let { SimpleDateFormat("yyyy-MM-dd", Locale.US).format(it.time) }
        val dateFilter = if (kind == "tv") "&first_air_date.gte=$minDate" else "&primary_release_date.gte=$minDate"
        val url = "https://api.themoviedb.org/3/discover/$kind" +
            "?watch_region=BR&with_watch_providers=$provider&with_watch_monetization_types=flatrate" +
            "&sort_by=popularity.desc&language=pt-BR&page=1$dateFilter"
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 8_000
            readTimeout = 12_000
            setRequestProperty("Authorization", "Bearer $token")
            setRequestProperty("Accept", "application/json")
        }
        return try {
            if (connection.responseCode !in 200..299) return emptyList()
            val response = connection.inputStream.bufferedReader().use { json.decodeFromString<TmdbListResponse>(it.readText()) }
            response.results.map { item ->
                // TMDB supports w780; w720 returns HTTP 400 and leaves the cards blank.
                val base = "https://image.tmdb.org/t/p/w780"
                StreamingTitle(
                    title = item.title ?: item.name.orEmpty(),
                    tmdbId = "$kind/${item.id}",
                    showType = if (kind == "tv") "series" else "movie",
                    overview = item.overview,
                    imageSet = StreamingImageSet(
                        horizontalBackdrop = item.backdropPath?.let { StreamingImage(w720 = base + it) },
                        horizontalPoster = item.posterPath?.let { StreamingImage(w720 = base + it) },
                    ),
                    tmdbPopularity = item.popularity,
                    tmdbReleaseDate = item.releaseDate ?: item.firstAirDate,
                )
            }
        } catch (_: Exception) {
            emptyList()
        } finally {
            connection.disconnect()
        }
    }

    private fun enrichWithTmdb(title: StreamingTitle, token: String): StreamingTitle {
        if (token.isBlank() || title.tmdbId.isNullOrBlank()) return title
        val parts = title.tmdbId.split('/', limit = 2)
        if (parts.size != 2) return title
        val kind = if (parts[0] == "tv") "tv" else "movie"
        val connection = (URL("https://api.themoviedb.org/3/$kind/${parts[1]}?language=pt-BR&region=BR")
            .openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 8_000
            readTimeout = 12_000
            setRequestProperty("Authorization", "Bearer $token")
            setRequestProperty("Accept", "application/json")
        }
        return try {
            if (connection.responseCode !in 200..299) return title
            val details = connection.inputStream.bufferedReader().use { json.decodeFromString<TmdbDetails>(it.readText()) }
            val base = "https://image.tmdb.org/t/p/w780"
            val currentImages = title.imageSet
            val image = currentImages?.copy(
                horizontalBackdrop = details.backdropPath?.let { StreamingImage(w720 = base + it) } ?: currentImages.horizontalBackdrop,
                horizontalPoster = details.posterPath?.let { StreamingImage(w720 = base + it) } ?: currentImages.horizontalPoster,
            )
            title.copy(
                title = details.title ?: details.name ?: title.title,
                overview = details.overview?.takeIf { it.isNotBlank() } ?: title.overview,
                imageSet = image,
            )
        } catch (_: Exception) {
            title
        } finally {
            connection.disconnect()
        }
    }

    private fun fetch(apiKey: String, service: String, type: String): List<StreamingTitle> {
        // Restrict to the service's subscription catalog. This prevents Prime rent/buy,
        // channel add-ons, and unrelated availability options from mixing into each row.
        val query = "country=br&catalogs=$service.subscription&order_by=popularity_1week" +
            "&order_direction=desc&show_type=$type&limit=5"
        val connection = (URL("https://api.movieofthenight.com/v4/shows/search/filters?$query")
            .openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 8_000
            readTimeout = 12_000
            setRequestProperty("X-API-Key", apiKey)
            setRequestProperty("Accept", "application/json")
        }
        return try {
            if (connection.responseCode !in 200..299) {
                Log.w(TAG, "catalog=$service type=$type http=${connection.responseCode}")
                emptyList()
            }
            else connection.inputStream.bufferedReader().use { reader ->
                json.decodeFromString<SearchResponse>(reader.readText()).shows
            }
        } catch (e: Exception) {
            Log.w(TAG, "catalog=$service type=$type request failed: ${e.javaClass.simpleName}")
            emptyList()
        } finally {
            connection.disconnect()
        }
    }
}
