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

        setContent { MaterialTheme { Screen(controller.value, songs.value) } }
    }

    override fun onDestroy() {
        controller.value?.release()
        super.onDestroy()
    }
}

@Composable
fun Screen(player: MediaController?, songs: List<MediaItem>) {
    var title by remember { mutableStateOf("") }
    var playing by remember { mutableStateOf(false) }
    var pos by remember { mutableStateOf(0L) }
    var dur by remember { mutableStateOf(0L) }

    DisposableEffect(player) {
        val l = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) { playing = isPlaying }
            override fun onMediaItemTransition(item: MediaItem?, reason: Int) {
                title = item?.mediaMetadata?.title?.toString() ?: ""
            }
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

    Scaffold(
        bottomBar = {
            if (title.isNotEmpty()) Surface(tonalElevation = 3.dp) {
                Column(Modifier.padding(12.dp).navigationBarsPadding()) {
                    Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                    Slider(
                        value = if (dur > 0) pos.toFloat() / dur else 0f,
                        onValueChange = { player?.seekTo((it * dur).toLong()) }
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { player?.seekToPrevious() }) { Icon(Icons.Default.SkipPrevious, "이전") }
                        IconButton(onClick = { if (playing) player?.pause() else player?.play() }) {
                            Icon(if (playing) Icons.Default.Pause else Icons.Default.PlayArrow, "재생/일시정지")
                        }
                        IconButton(onClick = { player?.seekToNext() }) { Icon(Icons.Default.SkipNext, "다음") }
                    }
                }
            }
        }
    ) { pad ->
        if (songs.isEmpty()) Box(Modifier.fillMaxSize().padding(pad), contentAlignment = Alignment.Center) {
            Text("음악 파일이 없거나 권한이 필요해요")
        } else LazyColumn(Modifier.padding(pad).statusBarsPadding()) {
            itemsIndexed(songs) { i, s ->
                ListItem(
                    headlineContent = { Text(s.mediaMetadata.title?.toString() ?: "", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    supportingContent = { Text(s.mediaMetadata.artist?.toString() ?: "") },
                    modifier = Modifier.clickable {
                        player?.apply { setMediaItems(songs, i, 0L); prepare(); play() }
                    }
                )
            }
        }
    }
}
