package com.veyra.app

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.database.Cursor
import android.webkit.URLUtil
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.UUID

private val Navy = Color(0xFF071426)
private val Panel = Color(0xFF10243D)
private val Blue = Color(0xFF55A7FF)
private val Ink = Color(0xFFEAF2FF)
private val Muted = Color(0xFF9EB0C8)

data class Episode(
    val id: String, val title: String, val season: Int, val number: Int,
    val uri: String, val watched: Boolean = false, val position: Long = 0L
)
data class MediaTitle(
    val id: String, val name: String, val kind: String, val overview: String,
    val episodes: List<Episode>, val localUri: String = ""
)
data class DownloadEntry(val id: Long, val title: String, val fileName: String)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { VeyraApp(this) }
    }
}

private enum class Page { HOME, DOWNLOADS, LIBRARY }

private fun readTitles(context: Context): List<MediaTitle> = runCatching {
    val array = JSONArray(context.getSharedPreferences("veyra", 0).getString("titles", "[]"))
    (0 until array.length()).map { i ->
        val o = array.getJSONObject(i)
        val epArray = o.optJSONArray("episodes") ?: JSONArray()
        val eps = (0 until epArray.length()).map { j ->
            val e = epArray.getJSONObject(j)
            Episode(e.optString("id"), e.optString("title"), e.optInt("season", 1),
                e.optInt("number", 1), e.optString("uri"), e.optBoolean("watched"),
                e.optLong("position"))
        }
        MediaTitle(o.optString("id"), o.optString("name"), o.optString("kind"),
            o.optString("overview"), eps, o.optString("localUri"))
    }
}.getOrDefault(emptyList())

private fun writeTitles(context: Context, titles: List<MediaTitle>) {
    val array = JSONArray()
    titles.forEach { t ->
        val eps = JSONArray()
        t.episodes.forEach { e ->
            eps.put(JSONObject().put("id", e.id).put("title", e.title).put("season", e.season)
                .put("number", e.number).put("uri", e.uri).put("watched", e.watched)
                .put("position", e.position))
        }
        array.put(JSONObject().put("id", t.id).put("name", t.name).put("kind", t.kind)
            .put("overview", t.overview).put("episodes", eps).put("localUri", t.localUri))
    }
    context.getSharedPreferences("veyra", 0).edit().putString("titles", array.toString()).apply()
}

private fun readDownloads(context: Context): List<DownloadEntry> = runCatching {
    val a = JSONArray(context.getSharedPreferences("veyra", 0).getString("downloads", "[]"))
    (0 until a.length()).map { i ->
        val o = a.getJSONObject(i)
        DownloadEntry(o.getLong("id"), o.optString("title"), o.optString("fileName"))
    }
}.getOrDefault(emptyList())

private fun writeDownloads(context: Context, rows: List<DownloadEntry>) {
    val a = JSONArray()
    rows.forEach { a.put(JSONObject().put("id", it.id).put("title", it.title).put("fileName", it.fileName)) }
    context.getSharedPreferences("veyra", 0).edit().putString("downloads", a.toString()).apply()
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun VeyraApp(context: Context) {
    val titles = remember { mutableStateListOf<MediaTitle>().apply { addAll(readTitles(context)) } }
    val downloads = remember { mutableStateListOf<DownloadEntry>().apply { addAll(readDownloads(context)) } }
    var page by remember { mutableStateOf(Page.HOME) }
    var downloadRefresh by remember { mutableIntStateOf(0) }
    var query by remember { mutableStateOf("") }

    LaunchedEffect(page, downloads.size) {
        if (page == Page.DOWNLOADS) {
            while (true) {
                kotlinx.coroutines.delay(1000)
                downloadRefresh++
            }
        }
    }
    var message by remember { mutableStateOf("Добавляй свои файлы или прямые ссылки на доступный контент.") }
    var selectedId by remember { mutableStateOf<String?>(null) }
    var playerTitle by remember { mutableStateOf<String?>(null) }
    var playerEpisode by remember { mutableStateOf<String?>(null) }
    var playerUri by remember { mutableStateOf<String?>(null) }
    var titleDialog by remember { mutableStateOf(false) }
    var episodeDialog by remember { mutableStateOf(false) }
    var searchDialog by remember { mutableStateOf(false) }
    var searchLoading by remember { mutableStateOf(false) }
    var results by remember { mutableStateOf<List<Triple<String, String, String>>>(emptyList()) }
    var titleName by remember { mutableStateOf("") }
    var titleKind by remember { mutableStateOf("Сериал") }
    var overview by remember { mutableStateOf("") }
    var episodeName by remember { mutableStateOf("") }
    var seasonText by remember { mutableStateOf("1") }
    var numberText by remember { mutableStateOf("1") }
    var episodeUrl by remember { mutableStateOf("") }

    fun persist() = writeTitles(context, titles.toList())

    fun enqueueDownload(name: String, source: String) {
        val uri = runCatching { Uri.parse(source.trim()) }.getOrNull()
        if (uri == null || uri.scheme != "https" || uri.host.isNullOrBlank()) {
            message = "Для скачивания нужна корректная прямая HTTPS-ссылка."
            return
        }
        runCatching {
            val originalName = URLUtil.guessFileName(source, null, null).ifBlank { "veyra-video.mp4" }
            val dot = originalName.lastIndexOf('.')
            val file = if (dot > 0) originalName.substring(0, dot) + "_" + UUID.randomUUID().toString().take(6) + originalName.substring(dot)
                else originalName + "_" + UUID.randomUUID().toString().take(6)
            val request = DownloadManager.Request(uri).setTitle(name).setDescription("VEYRA")
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                .setDestinationInExternalFilesDir(context, Environment.DIRECTORY_MOVIES, file)
            val id = (context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager).enqueue(request)
            downloads.add(DownloadEntry(id, name, file))
            writeDownloads(context, downloads.toList())
            message = "Загрузка добавлена: $file"
        }.onFailure { message = "Ошибка загрузки: ${it.message}" }
    }

    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val item = MediaTitle(UUID.randomUUID().toString(),
                uri.lastPathSegment?.substringAfterLast('/') ?: "Локальное видео",
                "Локальный файл", "Файл с устройства", emptyList(), uri.toString())
            titles.add(item); persist()
            message = "Файл добавлен в библиотеку."
        }
    }

    fun onlineSearch(term: String) {
        if (term.isBlank()) return
        searchLoading = true
        searchDialog = true
        results = emptyList()
        Thread {
            val data = runCatching {
                val encoded = URLEncoder.encode(term, "UTF-8")
                val connection = URL("https://api.jikan.moe/v4/anime?q=$encoded&limit=15")
                    .openConnection() as HttpURLConnection
                connection.connectTimeout = 10000
                connection.readTimeout = 10000
                val body = connection.inputStream.bufferedReader().use { it.readText() }
                connection.disconnect()
                val array = JSONObject(body).optJSONArray("data") ?: JSONArray()
                (0 until array.length()).map { i ->
                    val o = array.getJSONObject(i)
                    Triple(o.optString("title"), o.optString("synopsis"),
                        o.optJSONObject("images")?.optJSONObject("jpg")?.optString("image_url") ?: "")
                }
            }.getOrDefault(emptyList())
            android.os.Handler(context.mainLooper).post {
                results = data
                searchLoading = false
            }
        }.start()
    }

    MaterialTheme(colorScheme = darkColorScheme(primary = Blue, background = Navy,
        surface = Panel, onBackground = Ink, onSurface = Ink, secondary = Muted)) {
        if (playerUri != null) {
            VideoPlayer(playerUri!!, titles.firstOrNull { it.id == playerTitle },
                titles.firstOrNull { it.id == playerTitle }?.episodes?.firstOrNull { it.id == playerEpisode },
                onClose = { playerUri = null; playerTitle = null; playerEpisode = null },
                onProgress = { position ->
                    val ti = titles.indexOfFirst { it.id == playerTitle }
                    if (ti >= 0 && playerEpisode != null) {
                        val t = titles[ti]
                        titles[ti] = t.copy(episodes = t.episodes.map {
                            if (it.id == playerEpisode) it.copy(position = position) else it
                        })
                        persist()
                    }
                },
                onEnded = {
                    val ti = titles.indexOfFirst { it.id == playerTitle }
                    val t = titles.getOrNull(ti)
                    val ep = t?.episodes?.firstOrNull { it.id == playerEpisode }
                    if (ti >= 0 && t != null && ep != null) {
                        titles[ti] = t.copy(episodes = t.episodes.map {
                            if (it.id == ep.id) it.copy(watched = true, position = 0L) else it
                        })
                        persist()
                        val sorted = t.episodes.sortedWith(compareBy<Episode> { it.season }.thenBy { it.number })
                        val next = sorted.getOrNull(sorted.indexOfFirst { it.id == ep.id } + 1)
                        if (next != null && next.uri.isNotBlank()) {
                            playerEpisode = next.id
                            playerUri = next.uri
                        } else {
                            playerUri = null; playerEpisode = null; playerTitle = null
                            message = "Серия отмечена просмотренной. Следующих серий с источником нет."
                        }
                    } else { playerUri = null; playerTitle = null }
                })
        } else {
            Scaffold(
                containerColor = Navy,
                topBar = {
                    TopAppBar(
                        title = { Text("VEYRA", fontWeight = FontWeight.Black, letterSpacing = 3.sp) },
                        actions = { IconButton(onClick = { filePicker.launch(arrayOf("video/*")) }) {
                            Icon(Icons.Default.FolderOpen, "Импорт файла")
                        } },
                        colors = TopAppBarDefaults.topAppBarColors(containerColor = Navy, titleContentColor = Ink)
                    )
                },
                bottomBar = {
                    NavigationBar(containerColor = Panel) {
                        NavigationBarItem(page == Page.HOME, { page = Page.HOME }, { Icon(Icons.Default.Home, null) }, label = { Text("Главная") })
                        NavigationBarItem(page == Page.DOWNLOADS, { page = Page.DOWNLOADS }, { Icon(Icons.Default.Download, null) }, label = { Text("Загрузки") })
                        NavigationBarItem(page == Page.LIBRARY, { page = Page.LIBRARY }, { Icon(Icons.Default.VideoLibrary, null) }, label = { Text("Библиотека") })
                    }
                }
            ) { padding ->
                when (page) {
                    Page.HOME -> LazyColumn(Modifier.fillMaxSize().padding(padding).padding(horizontal = 18.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(vertical = 18.dp)) {
                        item {
                            Text("ТВОЁ МЕДИА. ТВОИ ПРАВИЛА.", color = Blue, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            Text("Смотри и сохраняй", color = Ink, fontSize = 27.sp, fontWeight = FontWeight.Bold)
                        }
                        item {
                            OutlinedTextField(query, { query = it }, modifier = Modifier.fillMaxWidth(),
                                placeholder = { Text("Поиск по библиотеке или аниме") },
                                leadingIcon = { Icon(Icons.Default.Search, null) }, singleLine = true,
                                trailingIcon = { IconButton(onClick = { onlineSearch(query) }) { Icon(Icons.Default.Public, "Поиск аниме") } })
                        }
                        item {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(onClick = { titleDialog = true }, modifier = Modifier.weight(1f)) { Icon(Icons.Default.Add, null); Text(" Тайтл") }
                                OutlinedButton(onClick = { filePicker.launch(arrayOf("video/*")) }, modifier = Modifier.weight(1f)) { Icon(Icons.Default.FolderOpen, null); Text(" Файл") }
                            }
                        }
                        item { Text(message, color = Muted, fontSize = 13.sp) }
                        val resume = titles.flatMap { t -> t.episodes.filter { it.position > 0 && !it.watched }.map { t to it } }
                        if (resume.isNotEmpty()) item { Text("ПРОДОЛЖИТЬ ПРОСМОТР", color = Muted, fontSize = 12.sp, fontWeight = FontWeight.Bold) }
                        items(resume) { (t, e) -> MediaCard("${t.name} · S${e.season}E${e.number}", e.title, {
                            playerTitle = t.id; playerEpisode = e.id; playerUri = e.uri
                        }) }
                        items(titles.filter { it.name.contains(query, true) || query.isBlank() }) { t ->
                            MediaCard(t.name, t.kind, { selectedId = t.id; page = Page.LIBRARY })
                        }
                    }
                    Page.LIBRARY -> {
                        val current = titles.firstOrNull { it.id == selectedId }
                        if (current == null) LazyColumn(Modifier.fillMaxSize().padding(padding).padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            item { Text("Библиотека", fontSize = 26.sp, fontWeight = FontWeight.Bold) }
                            item { Button(onClick = { titleDialog = true }) { Icon(Icons.Default.Add, null); Text(" Добавить тайтл") } }
                            items(titles) { t -> MediaCard(t.name, t.kind, { selectedId = t.id }) }
                        } else LazyColumn(Modifier.fillMaxSize().padding(padding).padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            item { TextButton(onClick = { selectedId = null }) { Icon(Icons.Default.ArrowBack, null); Text(" Назад") } }
                            item { Text(current.name, fontSize = 25.sp, fontWeight = FontWeight.Bold); Text(current.kind, color = Blue); Text(current.overview, color = Muted) }
                            if (current.localUri.isNotBlank()) item {
                                Button(onClick = { playerTitle = current.id; playerUri = current.localUri }) { Icon(Icons.Default.PlayArrow, null); Text(" Смотреть файл") }
                            }
                            item { Button(onClick = { episodeDialog = true }) { Icon(Icons.Default.Add, null); Text(" Добавить серию") } }
                            current.episodes.groupBy { it.season }.toSortedMap().forEach { (season, eps) ->
                                item { Text("СЕЗОН $season", color = Blue, fontWeight = FontWeight.Bold) }
                                items(eps.sortedBy { it.number }) { ep ->
                                    MediaCard("Э${ep.number}: ${ep.title}",
                                        when { ep.watched -> "Просмотрено"; ep.position > 0 -> "Продолжить · ${timeText(ep.position)}"; else -> "Не просмотрено" },
                                        { if (ep.uri.isNotBlank()) { playerTitle = current.id; playerEpisode = ep.id; playerUri = ep.uri } else message = "У этой серии пока нет ссылки." },
                                        trailing = { Row {
                                            IconButton(onClick = {
                                                val ti = titles.indexOfFirst { it.id == current.id }
                                                if (ti >= 0) { titles[ti] = titles[ti].copy(episodes = titles[ti].episodes.map { if (it.id == ep.id) it.copy(watched = !it.watched, position = if (it.watched) it.position else 0L) else it }); persist() }
                                            }) { Icon(if (ep.watched) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked, if (ep.watched) "Отметить непросмотренной" else "Отметить просмотренной") }
                                            IconButton(onClick = { enqueueDownload("${current.name} · ${ep.title}", ep.uri) }) { Icon(Icons.Default.Download, "Скачать") }
                                        } })
                                }
                            }
                        }
                    }
                    Page.DOWNLOADS -> LazyColumn(Modifier.fillMaxSize().padding(padding).padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        item { Text("Загрузки", fontSize = 26.sp, fontWeight = FontWeight.Bold); Text("Файлы сохраняются в каталоге приложения.", color = Muted) }
                        item { Text("Нажми на готовую загрузку, чтобы открыть её прямо в VEYRA.", color = Muted, fontSize = 12.sp) }
                        items(downloads) { d ->
                            val refreshSnapshot = downloadRefresh
                            val (label, percent) = downloadStatus(context, d.id)
                            MediaCard(d.title, "${d.fileName} · $label${if (percent >= 0) " · $percent%" else ""}", {
                                val downloaded = runCatching { (context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager).getUriForDownloadedFile(d.id) }.getOrNull()
                                if (downloaded != null) { playerTitle = null; playerEpisode = null; playerUri = downloaded.toString() }
                                else message = if (label == "Ошибка") "Загрузка завершилась с ошибкой." else "Файл ещё не готов к просмотру."
                            }, trailing = { IconButton(onClick = {
                                runCatching { (context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager).remove(d.id) }
                                downloads.remove(d); writeDownloads(context, downloads.toList())
                            }) { Icon(Icons.Default.Delete, "Удалить загрузку") } })
                        }
                        if (downloads.isEmpty()) item { Text("Загрузок пока нет.", color = Muted) }
                    }
                }
            }
        }

        if (titleDialog) AlertDialog(onDismissRequest = { titleDialog = false }, title = { Text("Новый тайтл") },
            text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(titleName, { titleName = it }, label = { Text("Название") })
                OutlinedTextField(titleKind, { titleKind = it }, label = { Text("Тип: фильм / аниме / сериал") })
                OutlinedTextField(overview, { overview = it }, label = { Text("Описание") })
            } },
            confirmButton = { TextButton(onClick = {
                if (titleName.isNotBlank()) {
                    titles.add(MediaTitle(UUID.randomUUID().toString(), titleName.trim(), titleKind.trim(),
                        overview.trim(), emptyList()))
                    persist(); titleName = ""; overview = ""; titleDialog = false
                }
            }) { Text("Добавить") } },
            dismissButton = { TextButton(onClick = { titleDialog = false }) { Text("Отмена") } })

        if (episodeDialog) AlertDialog(onDismissRequest = { episodeDialog = false }, title = { Text("Новая серия") },
            text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(episodeName, { episodeName = it }, label = { Text("Название серии") })
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(seasonText, { seasonText = it }, modifier = Modifier.weight(1f),
                        label = { Text("Сезон") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                    OutlinedTextField(numberText, { numberText = it }, modifier = Modifier.weight(1f),
                        label = { Text("Номер") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                }
                OutlinedTextField(episodeUrl, { episodeUrl = it }, label = { Text("Прямая HTTPS-ссылка") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
            } },
            confirmButton = { TextButton(onClick = {
                val index = titles.indexOfFirst { it.id == selectedId }
                if (index >= 0 && episodeUrl.isNotBlank()) {
                    val source = Uri.parse(episodeUrl.trim())
                    if (source.scheme != "https" || source.host.isNullOrBlank()) {
                        message = "Укажи корректную прямую HTTPS-ссылку."
                    } else {
                        val n = (numberText.toIntOrNull() ?: 1).coerceAtLeast(1)
                        val season = (seasonText.toIntOrNull() ?: 1).coerceAtLeast(1)
                        val ep = Episode(UUID.randomUUID().toString(), episodeName.ifBlank { "Серия $n" },
                            season, n, episodeUrl.trim())
                        titles[index] = titles[index].copy(episodes = titles[index].episodes + ep)
                        persist(); episodeName = ""; episodeUrl = ""; episodeDialog = false
                    }
                }
            }) { Text("Сохранить") } },
            dismissButton = { TextButton(onClick = { episodeDialog = false }) { Text("Отмена") } })

        if (searchDialog) AlertDialog(onDismissRequest = { searchDialog = false }, title = { Text("Результаты поиска аниме") },
            text = { Column(Modifier.heightIn(max = 440.dp)) {
                if (searchLoading) CircularProgressIndicator()
                LazyColumn {
                    items(results) { result ->
                        Column(Modifier.fillMaxWidth().clickable {
                            titles.add(MediaTitle(UUID.randomUUID().toString(), result.first, "Аниме",
                                result.second, emptyList()))
                            persist(); searchDialog = false
                            message = "Метаданные добавлены. Видео и эпизоды нужно добавить отдельно."
                        }.padding(vertical = 10.dp)) {
                            Text(result.first, fontWeight = FontWeight.SemiBold)
                            Text(result.second.take(150), color = Muted, fontSize = 12.sp)
                        }
                        Divider()
                    }
                }
                if (!searchLoading && results.isEmpty()) Text("Ничего не найдено.", color = Muted)
            } },
            confirmButton = { TextButton(onClick = { searchDialog = false }) { Text("Закрыть") } })
    }
}

@Composable
private fun VideoPlayer(uri: String, title: MediaTitle?, episode: Episode?,
    onClose: () -> Unit, onProgress: (Long) -> Unit, onEnded: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val player = remember(uri) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(Uri.parse(uri)))
            prepare()
            seekTo(episode?.position ?: 0L)
            playWhenReady = true
        }
    }
    LaunchedEffect(player) {
        while (true) {
            kotlinx.coroutines.delay(3000)
            if (player.isPlaying) onProgress(player.currentPosition)
        }
    }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_ENDED) onEnded()
            }
        }
        player.addListener(listener)
        onDispose {
            onProgress(player.currentPosition)
            player.removeListener(listener)
            player.release()
        }
    }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onClose) { Icon(Icons.Default.ArrowBack, "Назад", tint = Ink) }
            Text(title?.name ?: "Воспроизведение", color = Ink, fontWeight = FontWeight.Bold)
        }
        AndroidView(factory = { PlayerView(it).apply { this.player = player } },
            modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f))
        Text(episode?.title ?: title?.name ?: "Видео", color = Ink,
            modifier = Modifier.padding(16.dp), fontSize = 18.sp, fontWeight = FontWeight.Bold)
        Text("Позиция сохраняется автоматически. После завершения серия будет отмечена просмотренной.",
            color = Muted, modifier = Modifier.padding(horizontal = 16.dp), fontSize = 12.sp)
    }
}

@Composable
private fun MediaCard(title: String, subtitle: String, onClick: () -> Unit,
    trailing: (@Composable () -> Unit)? = null) {
    Surface(Modifier.fillMaxWidth().clickable(onClick = onClick),
        color = Panel, shape = RoundedCornerShape(16.dp)) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, color = Ink, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(4.dp))
                Text(subtitle, color = Muted, fontSize = 12.sp)
            }
            trailing?.invoke()
        }
    }
}

private fun timeText(ms: Long): String {
    val seconds = (ms / 1000).coerceAtLeast(0)
    return "%02d:%02d".format(seconds / 60, seconds % 60)
}

private fun downloadStatus(context: Context, id: Long): Pair<String, Int> {
    var cursor: Cursor? = null
    return try {
        val manager = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        cursor = manager.query(DownloadManager.Query().setFilterById(id))
        if (cursor != null && cursor.moveToFirst()) {
            val status = cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
            val downloaded = cursor.getLong(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR))
            val total = cursor.getLong(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES))
            val percent = if (total > 0) (downloaded * 100 / total).toInt() else -1
            val label = when (status) {
                DownloadManager.STATUS_SUCCESSFUL -> "Готово · офлайн"
                DownloadManager.STATUS_FAILED -> "Ошибка"
                DownloadManager.STATUS_PAUSED -> "Пауза"
                DownloadManager.STATUS_RUNNING -> "Загружается"
                DownloadManager.STATUS_PENDING -> "В очереди"
                else -> "Неизвестно"
            }
            label to percent
        } else "Запись не найдена" to -1
    } catch (_: Exception) { "Недоступно" to -1 }
    finally { cursor?.close() }
}
