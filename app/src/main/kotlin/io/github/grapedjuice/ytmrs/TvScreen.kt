package io.github.grapedjuice.ytmrs

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import io.github.grapedjuice.ytmrs.innertube.ShelfKind
import io.github.grapedjuice.ytmrs.innertube.Track
import io.github.grapedjuice.ytmrs.innertube.coverUrl
import io.github.grapedjuice.ytmrs.player.PlayerController
import io.github.grapedjuice.ytmrs.ui.AccountState
import io.github.grapedjuice.ytmrs.ui.AppModel
import io.github.grapedjuice.ytmrs.ui.Filtered
import io.github.grapedjuice.ytmrs.ui.Load
import io.github.grapedjuice.ytmrs.ui.SearchFilter
import kotlinx.coroutines.delay

private val Coral = Color(0xFFFF756A)
private val Panel = Color(0xFF282632)
private val Ink = Color(0xFF14121A)
private val Mist = Color(0xFFC4BFCA)
private val Soft = RoundedCornerShape(12.dp)
private enum class Page(val label: Int) {
    Home(R.string.tv_home), Search(R.string.tv_search), History(R.string.tv_history),
    Likes(R.string.tv_likes), Queue(R.string.tv_queue), Account(R.string.tv_account)
}

@Composable
internal fun TvScreen(model: AppModel, player: PlayerController) {
    var page by rememberSaveable { mutableStateOf(Page.Home) }
    val start = remember { FocusRequester() }
    val menu = remember { FocusRequester() }
    var inMenu by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { start.requestFocus() }
    BackHandler(!inMenu || page != Page.Home) {
        if (inMenu) {
            page = Page.Home
            start.requestFocus()
        } else menu.requestFocus()
    }
    MaterialTheme(colorScheme = darkColorScheme(primary = Coral)) {
        Column(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(Color(0xFF361F29), Ink, Color(0xFF191B29))))
            .padding(horizontal = 38.dp, vertical = 23.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Row(Modifier.onFocusChanged { inMenu = it.hasFocus }.focusRequester(menu)
                .then(Modifier.focusGroup()), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Aeri", Modifier.padding(end = 14.dp), color = Coral, fontSize = 29.sp, fontWeight = FontWeight.Black)
                Page.entries.forEach { tab ->
                    TvButton(stringResource(tab.label), if (tab == Page.Home) Modifier.focusRequester(start) else Modifier,
                        page == tab) { page = tab }
                }
            }
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(28.dp)) {
                Column(Modifier.weight(1.3f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    key(page) { Browse(page, model, player) }
                }
                NowPlaying(player, Modifier.weight(1f).fillMaxHeight())
            }
        }
    }
}

@Composable
private fun Browse(page: Page, model: AppModel, player: PlayerController) {
    val account by model.account.state.collectAsState()
    when (page) {
        Page.Home -> when (val feed = model.home.collectAsState().value) {
            is Load.Ready -> {
                val songs = remember(feed) {
                    feed.value.shelves.flatMap { (it.kind as? ShelfKind.Songs)?.tracks.orEmpty() }.distinctBy { it.id }
                }
                if (songs.isEmpty()) TvButton(stringResource(R.string.tv_refresh)) { model.loadHome() }
                Songs(songs, player)
            }
            is Load.Failed -> Retry(feed.message) { model.loadHome() }
            Load.Loading -> CircularProgressIndicator()
        }
        Page.History -> Songs(model.library.history.collectAsState().value, player)
        Page.Search -> Search(model, player)
        Page.Likes -> {
            if (account is AccountState.SignedIn) {
                val library by model.library.remote.collectAsState()
                when (val liked = library.liked) {
                    is Load.Ready -> Songs(liked.value, player)
                    is Load.Failed -> Retry(liked.message) { model.library.retryFailed() }
                    Load.Loading -> CircularProgressIndicator()
                }
            } else SignIn()
        }
        Page.Queue -> {
            val queue by player.queue.collectAsState()
            val rows = (queue.played + listOfNotNull(queue.current) + queue.user + queue.rest).filterNot { it.hidden }
            if (rows.isEmpty()) Empty()
            LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                itemsIndexed(rows) { _, item ->
                    TrackRow(item.title, item.artist, item.artwork, item.index == queue.current?.index) {
                        player.skipTo(item.index)
                    }
                }
            }
        }
        Page.Account -> when (account) {
            AccountState.Loading -> CircularProgressIndicator()
            AccountState.SignedOut -> SignIn()
            is AccountState.SignedIn -> {
                var confirm by remember { mutableStateOf(false) }
                TvButton(stringResource(R.string.tv_logout)) { confirm = true }
                if (confirm) AlertDialog(
                    onDismissRequest = { confirm = false },
                    title = { Text(stringResource(R.string.tv_logout)) },
                    confirmButton = { TvButton(stringResource(android.R.string.ok)) { confirm = false; model.account.signOut() } },
                    dismissButton = { TvButton(stringResource(android.R.string.cancel)) { confirm = false } }
                )
            }
        }
    }
}

@Composable
private fun SignIn() {
    val context = LocalContext.current
    TvButton(stringResource(R.string.tv_login)) {
        context.startActivity(SignInActivity.intent(context, SignInSite.YouTube))
    }
}

@Composable
private fun Search(model: AppModel, player: PlayerController) {
    var query by rememberSaveable { mutableStateOf(model.searched.value.orEmpty()) }
    val keyboard = LocalSoftwareKeyboardController.current
    val submit = remember { FocusRequester() }
    fun search() {
        keyboard?.hide()
        submit.requestFocus()
        if (query.isNotBlank()) {
            model.search(query)
            model.setFilter(SearchFilter.Songs)
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(query, { query = it }, Modifier.weight(1f), singleLine = true,
            placeholder = { Text(stringResource(R.string.tv_hint)) },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { search() }))
        TvButton(stringResource(R.string.tv_search), Modifier.focusRequester(submit)) { search() }
    }
    val filtered by model.filtered.collectAsState()
    val tracks = filtered as? Filtered.Tracks ?: return
    key(tracks) {
        when (val result = tracks.source.state.collectAsState().value) {
            Load.Loading -> CircularProgressIndicator()
            is Load.Failed -> Retry(result.message) { model.retrySearch() }
            is Load.Ready -> Songs(result.value.items, player) {
                if (result.value.token != null && !result.value.busy) tracks.source.more()
            }
        }
    }
}

@Composable
private fun Songs(songs: List<Track>, player: PlayerController, more: (() -> Unit)? = null) {
    val state by player.state.collectAsState()
    if (songs.isEmpty()) Empty()
    LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        itemsIndexed(songs) { index, song ->
            if (more != null && index == songs.lastIndex) LaunchedEffect(songs.size) { more() }
            TrackRow(song.title, song.artistLine, coverUrl(song.thumbs, 160), song.id == state.mediaId) {
                player.play(songs, index)
            }
        }
    }
}

@Composable
private fun Empty() {
    Text(stringResource(R.string.tv_empty), color = Mist, fontSize = 18.sp)
}

@Composable
private fun Retry(message: Int, retry: () -> Unit) {
    Text(stringResource(message), color = Mist)
    TvButton(stringResource(R.string.tv_refresh), click = retry)
}

@Composable
private fun TrackRow(title: String, artist: String, art: String?, active: Boolean, click: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().clip(Soft).background(if (focused) Color.White else Panel)
        .onFocusChanged { focused = it.isFocused }.clickable(onClick = click).padding(9.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        AsyncImage(art, null, Modifier.size(49.dp).clip(Soft).background(Ink), contentScale = ContentScale.Crop)
        Column(Modifier.weight(1f)) {
            Line(title, if (focused) Ink else Color.White, 18)
            Line(artist, if (focused) Panel else Mist, 15)
        }
        if (active) Text("▶", color = Coral)
    }
}

@Composable
private fun Line(value: String, color: Color, size: Int) {
    Text(value, color = color, fontSize = size.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun TvButton(label: String, modifier: Modifier = Modifier, selected: Boolean = false, click: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Text(label, modifier.clip(Soft).background(if (focused) Color.White else if (selected) Coral else Panel)
        .onFocusChanged { focused = it.isFocused }.clickable(onClick = click).padding(horizontal = 12.dp, vertical = 11.dp),
        color = if (focused || selected) Ink else Color.White, fontWeight = FontWeight.Bold, maxLines = 1, fontSize = 16.sp)
}

@Composable
private fun NowPlaying(player: PlayerController, modifier: Modifier) {
    val state by player.state.collectAsState()
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.weight(1f).aspectRatio(1f).clip(RoundedCornerShape(20.dp)).background(Panel),
            contentAlignment = Alignment.Center) {
            Text("Aeri", color = Coral, fontSize = 42.sp, fontWeight = FontWeight.Black)
            AsyncImage(state.artworkUri, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            if (state.buffering) CircularProgressIndicator()
        }
        Line(state.title ?: stringResource(R.string.tv_pick), Color.White, 22)
        Line(state.artist.orEmpty(), Mist, 16)
        if (state.mediaId != null) {
            Progress(player, state.durationMs, state.mediaId)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TvButton("◀◀") { player.previousSong() }
                TvButton(stringResource(if (state.playWhenReady) R.string.tv_pause else R.string.tv_play), selected = true) {
                    player.togglePlayPause()
                }
                TvButton("▶▶") { player.next() }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TvButton("−10") { player.seekTo((player.positionMs() - 10000).coerceAtLeast(0)) }
                TvButton(stringResource(R.string.tv_shuffle), selected = state.shuffle) { player.toggleShuffle() }
                TvButton("+10") {
                    if (state.durationMs > 0) player.seekTo((player.positionMs() + 10000).coerceAtMost(state.durationMs))
                }
            }
        }
    }
}

@Composable
private fun Progress(player: PlayerController, duration: Long, id: String?) {
    val position by produceState(0L, id) {
        while (true) {
            value = player.positionMs().coerceAtLeast(0)
            delay(500)
        }
    }
    fun time(ms: Long) = (ms / 60000).toString() + ":" + (ms / 1000 % 60).toString().padStart(2, '0')
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Line(time(position), Mist, 14)
        LinearProgressIndicator(progress = { if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f },
            modifier = Modifier.weight(1f))
        Line(if (duration > 0) time(duration) else "--:--", Mist, 14)
    }
}
