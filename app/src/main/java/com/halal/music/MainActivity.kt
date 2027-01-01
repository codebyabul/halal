package com.halal.music

import android.content.ComponentName
import android.content.Context
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.*
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import kotlinx.coroutines.*
import org.json.*

private val Green = Color(0xFF1DB954)
private val Dark = darkColorScheme(primary = Green, onPrimary = Color.Black, background = Color(0xFF121212),
    surface = Color(0xFF121212), surfaceVariant = Color(0xFF282828), secondaryContainer = Color(0xFF282828))
private val Light = lightColorScheme(primary = Green, onPrimary = Color.Black, background = Color.White,
    surface = Color.White, surfaceVariant = Color(0xFFF0F0F0), secondaryContainer = Color(0xFFE6E6E6))

class MainActivity : ComponentActivity() {
    private var player by mutableStateOf<MediaController?>(null)

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val future = MediaController.Builder(this, SessionToken(this, ComponentName(this, PlayerService::class.java))).buildAsync()
        future.addListener({ if (!future.isCancelled) player = future.get() }, mainExecutor)
        val prefs = getSharedPreferences("halal", Context.MODE_PRIVATE)
        setContent {
            var dark by remember { mutableStateOf(prefs.getBoolean("dark", true)) }
            MaterialTheme(if (dark) Dark else Light) {
                Surface(Modifier.fillMaxSize()) {
                    App(player, dark) { dark = !dark; prefs.edit().putBoolean("dark", dark).apply() }
                }
            }
        }
    }

    override fun onDestroy() { player?.release(); super.onDestroy() }
}

@Composable
fun App(player: MediaController?, dark: Boolean, toggle: () -> Unit) {
    val ctx = LocalContext.current
    val prefs = remember { ctx.getSharedPreferences("halal", Context.MODE_PRIVATE) }
    val scope = rememberCoroutineScope()
    var tab by remember { mutableIntStateOf(0) }
    var query by remember { mutableStateOf("") }
    var reciters by remember { mutableStateOf(listOf<Reciter>()) }
    var albums by remember { mutableStateOf(listOf<Album>()) }
    var names by remember { mutableStateOf(mapOf<Int, String>()) }
    var open by remember { mutableStateOf<Pair<String, List<Track>>?>(null) }
    var liked by remember { mutableStateOf(load(prefs.getString("liked", "[]")!!)) }
    var loading by remember { mutableStateOf(false) }
    var full by remember { mutableStateOf(false) }
    var retry by remember { mutableIntStateOf(0) }

    fun <T> fetch(block: () -> T, done: (T) -> Unit) = scope.launch {
        loading = true
        runCatching { withContext(Dispatchers.IO) { block() } }.onSuccess(done)
            .onFailure { Toast.makeText(ctx, "Load nahi hua. Internet check karke Retry dabayein.", Toast.LENGTH_LONG).show() }
        loading = false
    }
    LaunchedEffect(retry) {
        fetch({ Api.surahNames() to Api.reciters() }) { names = it.first; reciters = it.second }
        fetch({ Api.nasheedAlbums() }) { albums = it }
    }
    fun like(t: Track) {
        liked = if (t in liked) liked - t else liked + t
        prefs.edit().putString("liked", JSONArray(liked.map { JSONArray(listOf(it.title, it.artist, it.url)) }).toString()).apply()
    }
    fun play(list: List<Track>, i: Int) = player?.run {
        setMediaItems(list.map {
            MediaItem.Builder().setMediaId(it.url)
                .setMediaMetadata(MediaMetadata.Builder().setTitle(it.title).setArtist(it.artist).build()).build()
        }, i, 0L)
        prepare(); play()
    }

    // player state, refreshed twice a second
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(player) { while (true) { tick++; delay(500) } }
    val now = tick.let { player?.currentMediaItem }
    val playing = tick.let { player?.isPlaying == true }
    val current = now?.let { Track(it.mediaMetadata.title.toString(), it.mediaMetadata.artist.toString(), it.mediaId) }
    fun playPause() { player?.run { if (isPlaying) pause() else { prepare(); play() } } }

    BackHandler(full || open != null) { if (full) full = false else open = null }

    if (full && current != null && player != null) {
        val dur = tick.let { player.duration.coerceAtLeast(1L) }
        var drag by remember { mutableStateOf<Float?>(null) }
        Column(Modifier.fillMaxSize().padding(24.dp), Arrangement.Center, Alignment.CenterHorizontally) {
            Btn(Icons.Default.KeyboardArrowDown) { full = false }
            Icon(Icons.Default.GraphicEq, null, Modifier.size(220.dp), tint = Green)
            Text(current.title, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Text(current.artist)
            Slider(drag ?: (player.currentPosition.toFloat() / dur).coerceIn(0f, 1f), { drag = it },
                onValueChangeFinished = { player.seekTo((drag!! * dur).toLong()); drag = null })
            Text("${time(player.currentPosition)} / ${time(dur)}")
            Row(verticalAlignment = Alignment.CenterVertically) {
                Btn(Icons.Default.Shuffle, player.shuffleModeEnabled) { player.shuffleModeEnabled = !player.shuffleModeEnabled }
                Btn(Icons.Default.SkipPrevious) { player.seekToPrevious() }
                FilledIconButton({ playPause() }, Modifier.size(72.dp)) { Icon(if (playing) Icons.Default.Pause else Icons.Default.PlayArrow, "Play") }
                Btn(Icons.Default.SkipNext) { player.seekToNext() }
                Btn(Icons.Default.Repeat, player.repeatMode != Player.REPEAT_MODE_OFF) {
                    player.repeatMode = (player.repeatMode + 1) % 3
                }
            }
            Btn(if (current in liked) Icons.Default.Favorite else Icons.Default.FavoriteBorder, current in liked) { like(current) }
        }
        return
    }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(open?.first ?: "Halal Music", Modifier.weight(1f), fontSize = 24.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            Btn(Icons.Default.Refresh) { retry++ }
            Btn(if (dark) Icons.Default.LightMode else Icons.Default.DarkMode) { toggle() }
        }
        OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            placeholder = { Text("Search") }, singleLine = true)
        if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
        fun match(s: String) = s.contains(query, true)
        val tracks = open?.second ?: if (tab == 2) liked else null
        LazyColumn(Modifier.weight(1f)) {
            if (tracks != null) {
                val shown = tracks.filter { match(it.title) || match(it.artist) }
                items(shown) { t ->
                    ListItem({ Text(t.title, color = if (t.url == current?.url) Green else Color.Unspecified) },
                        Modifier.clickable { play(shown, shown.indexOf(t)) }, supportingContent = { Text(t.artist) },
                        trailingContent = { Btn(if (t in liked) Icons.Default.Favorite else Icons.Default.FavoriteBorder, t in liked) { like(t) } })
                }
            } else if (tab == 0) items(reciters.filter { match(it.name) }) { r ->
                ListItem({ Text(r.name) }, Modifier.clickable { query = ""; open = r.name to Api.tracks(r, names) })
            } else items(albums.filter { match(it.title) }) { a ->
                ListItem({ Text(a.title) }, Modifier.clickable { fetch({ Api.albumTracks(a) }) { query = ""; open = a.title to it } })
            }
        }
        if (current != null) Surface(color = MaterialTheme.colorScheme.surfaceVariant) {
            ListItem({ Text(current.title, maxLines = 1) }, Modifier.clickable { full = true },
                supportingContent = { Text(current.artist, maxLines = 1) },
                trailingContent = { Btn(if (playing) Icons.Default.Pause else Icons.Default.PlayArrow) { playPause() } })
        }
        NavigationBar {
            listOf("Quran" to Icons.Default.MenuBook, "Nasheed" to Icons.Default.MusicNote, "Liked" to Icons.Default.Favorite)
                .forEachIndexed { i, (label, icon) ->
                    NavigationBarItem(tab == i, { tab = i; open = null; query = "" }, { Icon(icon, label) }, label = { Text(label) })
                }
        }
    }
}

@Composable
fun Btn(icon: ImageVector, active: Boolean = false, onClick: () -> Unit) =
    IconButton(onClick) { Icon(icon, null, tint = if (active) Green else LocalContentColor.current) }

fun time(ms: Long) = "%d:%02d".format(ms / 60000, ms / 1000 % 60)
fun load(s: String) = JSONArray(s).let { a ->
    (0 until a.length()).map { a.getJSONArray(it).run { Track(getString(0), getString(1), getString(2)) } }
}
