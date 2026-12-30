package com.conreo.couchytv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.tv.material3.Button
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.conreo.couchytv.Actions
import com.conreo.couchytv.data.LauncherConfig
import com.conreo.couchytv.data.AppEntry
import com.conreo.couchytv.data.GameCatalog
import com.conreo.couchytv.data.StreamingRepository
import com.conreo.couchytv.data.StreamingTitle
import kotlinx.coroutines.delay

@Composable
fun SearchOverlay(
    config: LauncherConfig,
    initialQuery: String = "",
    onDismiss: () -> Unit,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val keyboard = LocalSoftwareKeyboardController.current
    val queryFocus = remember { FocusRequester() }
    var query by remember { mutableStateOf("") }
    var submitted by remember { mutableStateOf("") }
    var suggestions by remember { mutableStateOf<List<String>>(emptyList()) }
    var results by remember { mutableStateOf<List<StreamingTitle>>(emptyList()) }
    var gameResults by remember { mutableStateOf<List<AppEntry>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        delay(250)
        repeat(4) {
            withFrameNanos { }
            queryFocus.requestFocus()
        }
        keyboard?.show()
    }
    LaunchedEffect(initialQuery) {
        if (initialQuery.isNotBlank()) {
            query = initialQuery
            submitted = initialQuery.trim()
        }
    }
    LaunchedEffect(query) {
        val clean = query.trim()
        if (clean.length < 2) {
            submitted = ""
            suggestions = emptyList()
            results = emptyList()
        } else {
            delay(180)
            suggestions = StreamingRepository.suggestTitles(config.tmdbReadToken, clean)
            delay(170)
            submitted = clean
        }
    }
    LaunchedEffect(submitted) {
        if (submitted.length < 2) return@LaunchedEffect
        loading = true
        results = StreamingRepository.searchTitles(config.streamingApiKey, config.tmdbReadToken, submitted)
        val games = GameCatalog.loadFromSunshine(
            context,
            config.sunshineHost,
            config.sunshineUsername,
            config.sunshinePassword,
        )
        gameResults = games.filter { it.label.contains(submitted, ignoreCase = true) }
        loading = false
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.88f))
            .onPreviewKeyEvent {
                if (it.type == KeyEventType.KeyUp && (it.key == Key.Back || it.key == Key.Escape)) {
                    onDismiss()
                    true
                } else false
            },
    ) {
        Column(
            Modifier
                .align(Alignment.TopStart)
                .padding(start = 54.dp, top = 38.dp, end = 54.dp)
                .fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Text("Pesquisar filmes, séries e jogos", style = MaterialTheme.typography.headlineSmall, color = Color.White)
                Text("ESC para fechar", color = Color.White.copy(alpha = 0.55f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                BasicTextField(
                    value = query,
                    onValueChange = { query = it },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.titleLarge.copy(color = Color.White),
                    modifier = Modifier
                        .weight(1f)
                        .height(58.dp)
                        .background(Color.White.copy(alpha = 0.14f), RoundedCornerShape(12.dp))
                        .padding(horizontal = 18.dp, vertical = 15.dp)
                        .focusRequester(queryFocus)
                        .onPreviewKeyEvent {
                            if (it.type == KeyEventType.KeyUp && (it.key == Key.Enter || it.key == Key.NumPadEnter)) {
                                submitted = query.trim()
                                true
                            } else false
                        },
                    decorationBox = { inner ->
                        if (query.isEmpty()) Text("Digite o nome do filme, série ou jogo", color = Color.White.copy(alpha = 0.45f))
                        inner()
                    },
                )
                Button(onClick = { submitted = query.trim() }) { Text("Buscar") }
            }
            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (suggestions.isNotEmpty()) {
                    item(key = "suggestions") {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Sugestões", color = Color.White.copy(alpha = 0.7f))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                suggestions.forEach { suggestion ->
                                    Surface(
                                        onClick = { query = suggestion; submitted = suggestion },
                                        shape = androidx.tv.material3.ClickableSurfaceDefaults.shape(RoundedCornerShape(8.dp)),
                                        colors = androidx.tv.material3.ClickableSurfaceDefaults.colors(
                                            containerColor = Color.White.copy(alpha = 0.14f),
                                            focusedContainerColor = MaterialTheme.colorScheme.primary,
                                        ),
                                    ) {
                                        Text(suggestion, color = Color.White, modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp), maxLines = 1)
                                    }
                                }
                            }
                        }
                    }
                }
                if (loading) {
                    item(key = "loading") { Text("Buscando disponibilidade no Brasil…", color = Color.White.copy(alpha = 0.75f)) }
                }
                if (!loading && submitted.isNotEmpty() && results.isEmpty()) {
                    item(key = "empty") { Text("Nenhum título encontrado.", color = Color.White.copy(alpha = 0.75f)) }
                }
                items(results, key = { it.tmdbId ?: it.title }) { title ->
                    SearchResultCard(title) { link -> Actions.openLink(context, link) }
                }
                if (gameResults.isNotEmpty()) {
                    item(key = "games-heading") {
                        Text("Jogos disponíveis", color = Color.White.copy(alpha = 0.82f), style = MaterialTheme.typography.titleMedium)
                    }
                    items(gameResults, key = { it.pkg }) { game ->
                        SearchGameCard(game) { Actions.launchMoonlightGame(context, game, config.sunshinePcName) }
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchGameCard(game: AppEntry, onOpen: () -> Unit) {
    val primary = MaterialTheme.colorScheme.primary
    var focused by remember { mutableStateOf(false) }
    Surface(
        onClick = onOpen,
        shape = androidx.tv.material3.ClickableSurfaceDefaults.shape(RoundedCornerShape(12.dp)),
        colors = androidx.tv.material3.ClickableSurfaceDefaults.colors(
            containerColor = Color.White.copy(alpha = 0.1f),
            focusedContainerColor = Color.White.copy(alpha = 0.18f),
        ),
        modifier = Modifier
            .fillMaxWidth()
            .height(150.dp)
            .onFocusChanged { focused = it.hasFocus }
            .border(
                width = if (focused) 4.dp else 1.dp,
                color = if (focused) primary else Color.White.copy(alpha = 0.16f),
                shape = RoundedCornerShape(12.dp),
            ),
    ) {
        Row(
            Modifier.padding(10.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                shape = RoundedCornerShape(9.dp),
                colors = androidx.tv.material3.SurfaceDefaults.colors(containerColor = Color.Black.copy(alpha = 0.25f)),
                modifier = Modifier.width(210.dp).height(130.dp),
            ) {
                if (game.banner != null) {
                    androidx.compose.foundation.Image(
                        bitmap = game.banner,
                        contentDescription = null,
                        contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(game.label, style = MaterialTheme.typography.titleLarge, color = Color.White, maxLines = 2)
                Text("Jogo · Sunshine / Moonlight", color = Color.White.copy(alpha = 0.68f))
                Text("Enter para jogar", color = primary)
            }
        }
    }
}

@Composable
private fun SearchResultCard(title: StreamingTitle, onOpen: (String) -> Unit) {
    val primary = MaterialTheme.colorScheme.primary
    var cardFocused by remember { mutableStateOf(false) }
    val options = title.streamingOptions.values.flatten()
        .filter { !it.link.isNullOrBlank() && (it.type.isNullOrBlank() || it.type == "subscription" || it.type == "free") }
        .distinctBy { it.service?.id }
    val posterUrl = title.imageSet?.horizontalPoster?.w720
        ?: title.imageSet?.horizontalBackdrop?.w720
        ?: title.imageSet?.horizontalPoster?.w600
        ?: title.imageSet?.horizontalBackdrop?.w600
    Surface(
        shape = RoundedCornerShape(12.dp),
        colors = androidx.tv.material3.SurfaceDefaults.colors(containerColor = Color.White.copy(alpha = 0.1f)),
        modifier = Modifier
            .fillMaxWidth()
            .height(218.dp)
            .onFocusChanged { cardFocused = it.hasFocus }
            .border(
                width = if (cardFocused) 4.dp else 1.dp,
                color = if (cardFocused) primary else Color.White.copy(alpha = 0.16f),
                shape = RoundedCornerShape(12.dp),
            )
            .focusGroup()
            .then(
                if (options.isEmpty()) {
                    Modifier
                        .focusable()
                        .onPreviewKeyEvent {
                            if (it.type == KeyEventType.KeyUp &&
                                (it.key == Key.Enter || it.key == Key.NumPadEnter || it.key == Key.DirectionCenter)
                            ) true else false
                        }
                } else Modifier
            ),
    ) {
        Row(
            Modifier.padding(10.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                shape = RoundedCornerShape(9.dp),
                colors = androidx.tv.material3.SurfaceDefaults.colors(containerColor = Color.Black.copy(alpha = 0.25f)),
                modifier = Modifier.width(142.dp).height(198.dp),
            ) {
                RemoteCatalogImage(posterUrl)
            }
            Column(
                Modifier.weight(1f).padding(vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Text(title.title, style = MaterialTheme.typography.titleLarge, color = Color.White, maxLines = 2)
                Text(if (title.showType == "series") "Série" else "Filme", color = Color.White.copy(alpha = 0.62f))
                if (!title.overview.isNullOrBlank()) {
                    Text(
                        title.overview,
                        color = Color.White.copy(alpha = 0.72f),
                        maxLines = 3,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Text("Assistir em:", color = Color.White.copy(alpha = 0.72f), style = MaterialTheme.typography.labelLarge)
                if (options.isEmpty()) {
                    Text("Disponibilidade não informada", color = Color.White.copy(alpha = 0.55f))
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        options.take(5).forEach { option ->
                            Surface(
                                onClick = { option.link?.let(onOpen) },
                                shape = androidx.tv.material3.ClickableSurfaceDefaults.shape(RoundedCornerShape(8.dp)),
                                colors = androidx.tv.material3.ClickableSurfaceDefaults.colors(
                                    containerColor = Color.White.copy(alpha = 0.16f),
                                    focusedContainerColor = primary,
                                ),
                                modifier = Modifier.width(126.dp),
                            ) {
                                Text(option.service?.name ?: "Abrir", modifier = Modifier.padding(10.dp), color = Color.White, maxLines = 1)
                            }
                        }
                    }
                }
            }
        }
    }
}
