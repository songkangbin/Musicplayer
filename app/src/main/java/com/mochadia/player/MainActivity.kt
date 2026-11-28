package com.mochadia.player

import android.Manifest
import android.content.ComponentName
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.style.TextAlign
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {
    private val controller = mutableStateOf<MediaController?>(null)
    private val songs = mutableStateOf<List<MediaItem>>(emptyList())

    private val permLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { loadSongs() }

    private fun audioPerm() =
        if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO
        else Manifest.permission.READ_EXTERNAL_STORAGE

    private fun loadSongs() {
        if (ContextCompat.checkSelfPermission(this, audioPerm()) == PackageManager.PERMISSION_GRANTED)
            songs.value = MusicRepository.load(this)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val perms = mutableListOf(audioPerm())
        if (Build.VERSION.SDK_INT >= 33) perms += Manifest.permission.POST_NOTIFICATIONS
        permLauncher.launch(perms.toTypedArray())
        loadSongs()

        val token = SessionToken(this, ComponentName(this, PlaybackService::class.java))
        val future = MediaController.Builder(this, token).buildAsync()
        future.addListener({ controller.value = future.get() }, ContextCompat.getMainExecutor(this))

        setContent { AppTheme { Screen(controller.value, songs.value) } }
    }

    override fun onDestroy() {
        controller.value?.release()
        super.onDestroy()
    }
}

private val Bg = Color(0xFFFAF7F2)
private val Panel = Color(0xFFFFFFFF)
private val Ink = Color(0xFF1B1B1B)
private val Sub = Color(0xFF5E5A54)
private val Primary = Color(0xFF0B5C8A)
private val Line = Color(0xFFD9D4CC)

@Composable
fun AppTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = lightColorScheme(primary = Primary, background = Bg, surface = Bg, onSurface = Ink),
        content = content
    )
}

private fun fmt(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return "%d:%02d".format(s / 60, s % 60)
}

private fun artistOf(m: MediaItem?): String =
    m?.mediaMetadata?.artist?.toString()?.takeIf { it != "<unknown>" } ?: ""

@Composable
fun Screen(player: MediaController?, songs: List<MediaItem>) {
    var currentId by remember { mutableStateOf<String?>(null) }
    var title by remember { mutableStateOf("") }
    var artist by remember { mutableStateOf("") }
    var playing by remember { mutableStateOf(false) }
    var shuffle by remember { mutableStateOf(false) }
    var repeat by remember { mutableIntStateOf(Player.REPEAT_MODE_OFF) }
    var pos by remember { mutableLongStateOf(0L) }
    var dur by remember { mutableLongStateOf(0L) }
    var dragging by remember { mutableStateOf<Float?>(null) }
    var query by remember { mutableStateOf("") }

    DisposableEffect(player) {
        player?.let {
            playing = it.isPlaying; shuffle = it.shuffleModeEnabled; repeat = it.repeatMode
            it.currentMediaItem?.let { m ->
                currentId = m.mediaId; title = m.mediaMetadata.title?.toString() ?: ""; artist = artistOf(m)
            }
        }
        val l = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) { playing = isPlaying }
            override fun onMediaItemTransition(item: MediaItem?, reason: Int) {
                currentId = item?.mediaId
                title = item?.mediaMetadata?.title?.toString() ?: ""
                artist = artistOf(item)
            }
            override fun onShuffleModeEnabledChanged(enabled: Boolean) { shuffle = enabled }
            override fun onRepeatModeChanged(mode: Int) { repeat = mode }
        }
        player?.addListener(l)
        onDispose { player?.removeListener(l) }
    }
    LaunchedEffect(player) {
        while (true) {
            player?.let { pos = it.currentPosition; dur = it.duration.coerceAtLeast(0) }
            delay(500)
        }
    }

    val shown = remember(songs, query) {
        if (query.isBlank()) songs else songs.filter {
            (it.mediaMetadata.title?.toString() ?: "").contains(query, true) ||
                artistOf(it).contains(query, true)
        }
    }

    Surface(color = Bg, modifier = Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().imePadding()) {
            Text(
                "내 음악", fontSize = 34.sp, fontWeight = FontWeight.Bold, color = Ink,
                modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 24.dp, bottom = 12.dp)
            )
            OutlinedTextField(
                value = query, onValueChange = { query = it },
                placeholder = { Text("곡 이름 검색", fontSize = 20.sp) },
                textStyle = androidx.compose.ui.text.TextStyle(fontSize = 20.sp),
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp)
            )
            Spacer(Modifier.height(8.dp))
            HorizontalDivider(color = Line)

            if (shown.isEmpty()) {
                Box(Modifier.weight(1f).fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                    Text(
                        if (songs.isEmpty()) "음악 파일이 없거나\n접근 권한이 필요해요" else "검색 결과가 없어요",
                        fontSize = 24.sp, color = Sub, textAlign = TextAlign.Center
                    )
                }
            } else LazyColumn(Modifier.weight(1f)) {
                itemsIndexed(shown) { i, s ->
                    val selected = s.mediaId == currentId
                    Column(
                        Modifier.fillMaxWidth().heightIn(min = 76.dp)
                            .clickable { player?.apply { setMediaItems(shown, i, 0L); prepare(); play() } }
                            .padding(horizontal = 20.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.Center
                    ) {
                        Text(
                            s.mediaMetadata.title?.toString() ?: "", fontSize = 22.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                            color = if (selected) Primary else Ink, maxLines = 2, overflow = TextOverflow.Ellipsis
                        )
                        val a = artistOf(s)
                        if (a.isNotEmpty()) Text(a, fontSize = 16.sp, color = Sub, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    HorizontalDivider(color = Line)
                }
            }

            if (title.isNotEmpty()) {
                HorizontalDivider(color = Line, thickness = 2.dp)
                Column(Modifier.fillMaxWidth().background(Panel).padding(horizontal = 20.dp, vertical = 14.dp)) {
                    Text(title, fontSize = 24.sp, fontWeight = FontWeight.Bold, color = Ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (artist.isNotEmpty()) Text(artist, fontSize = 17.sp, color = Sub, maxLines = 1)
                    Slider(
                        value = dragging ?: if (dur > 0) pos.toFloat() / dur else 0f,
                        onValueChange = { dragging = it },
                        onValueChangeFinished = { dragging?.let { player?.seekTo((it * dur).toLong()) }; dragging = null },
                        colors = SliderDefaults.colors(thumbColor = Primary, activeTrackColor = Primary, inactiveTrackColor = Line)
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(fmt(dragging?.let { (it * dur).toLong() } ?: pos), fontSize = 18.sp, color = Sub)
                        Text(fmt(dur), fontSize = 18.sp, color = Sub)
                    }
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = { player?.seekToPrevious() }, modifier = Modifier.size(80.dp)) {
                            Icon(Icons.Default.SkipPrevious, "이전 곡", Modifier.size(52.dp), tint = Ink)
                        }
                        FilledIconButton(
                            onClick = { if (playing) player?.pause() else player?.play() },
                            modifier = Modifier.size(96.dp),
                            colors = IconButtonDefaults.filledIconButtonColors(containerColor = Primary)
                        ) {
                            Icon(
                                if (playing) Icons.Default.Pause else Icons.Default.PlayArrow,
                                if (playing) "일시정지" else "재생", Modifier.size(60.dp), tint = Color.White
                            )
                        }
                        IconButton(onClick = { player?.seekToNext() }, modifier = Modifier.size(80.dp)) {
                            Icon(Icons.Default.SkipNext, "다음 곡", Modifier.size(52.dp), tint = Ink)
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        OutlinedButton(
                            onClick = { player?.seekTo((player.currentPosition - 10_000).coerceAtLeast(0)) },
                            modifier = Modifier.weight(1f).height(56.dp)
                        ) { Text("◀ 10초 뒤로", fontSize = 18.sp) }
                        OutlinedButton(
                            onClick = { player?.let { it.seekTo((it.currentPosition + 10_000).coerceAtMost(if (dur > 0) dur else Long.MAX_VALUE)) } },
                            modifier = Modifier.weight(1f).height(56.dp)
                        ) { Text("10초 앞으로 ▶", fontSize = 18.sp) }
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        OutlinedButton(
                            onClick = { player?.shuffleModeEnabled = !shuffle },
                            modifier = Modifier.weight(1f).height(56.dp)
                        ) { Text(if (shuffle) "섞기: 켜짐" else "섞기: 꺼짐", fontSize = 18.sp, fontWeight = if (shuffle) FontWeight.Bold else FontWeight.Normal) }
                        OutlinedButton(
                            onClick = {
                                player?.repeatMode = when (repeat) {
                                    Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
                                    Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
                                    else -> Player.REPEAT_MODE_OFF
                                }
                            },
                            modifier = Modifier.weight(1f).height(56.dp)
                        ) {
                            Text(
                                when (repeat) { Player.REPEAT_MODE_ALL -> "반복: 전체"; Player.REPEAT_MODE_ONE -> "반복: 한 곡"; else -> "반복: 끔" },
                                fontSize = 18.sp, fontWeight = if (repeat != Player.REPEAT_MODE_OFF) FontWeight.Bold else FontWeight.Normal
                            )
                        }
                    }
                }
            }
        }
    }
}
