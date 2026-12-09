package com.veyra.app
import android.webkit.URLUtil
import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.webkit.URLUtil
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.net.URLUtil

private val Navy = Color(0xFF071426)
private val Panel = Color(0xFF10243D)
private val Blue = Color(0xFF55A7FF)
private val Ink = Color(0xFFEAF2FF)
private val Muted = Color(0xFF9EB0C8)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { VeyraApp(this) }
    }
}

private data class TitleItem(val name: String, val kind: String, val detail: String)
private enum class Page { HOME, DOWNLOADS, LIBRARY }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun VeyraApp(context: Context) {
    var page by remember { mutableStateOf(Page.HOME) }
    var query by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    var showDownloadDialog by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("Добавляй прямые ссылки на файлы, которые разрешено скачивать.") }
    val titles = remember {
        listOf(
            TitleItem("Добавить свой источник", "Источник", "Прямая ссылка или локальный файл"),
            TitleItem("Моя библиотека", "Коллекция", "Здесь появятся добавленные тайтлы")
        )
    }

    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Blue, background = Navy, surface = Panel,
            onBackground = Ink, onSurface = Ink, secondary = Muted
        )
    ) {
        Scaffold(
            containerColor = Navy,
            topBar = {
                TopAppBar(
                    title = { Text("VEYRA", fontWeight = FontWeight.Black, letterSpacing = 3.sp) },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = Navy, titleContentColor = Ink)
                )
            },
            bottomBar = {
                NavigationBar(containerColor = Panel, contentColor = Ink) {
                    NavigationBarItem(selected = page == Page.HOME, onClick = { page = Page.HOME },
                        icon = { Icon(Icons.Default.Home, null) }, label = { Text("Главная") })
                    NavigationBarItem(selected = page == Page.DOWNLOADS, onClick = { page = Page.DOWNLOADS },
                        icon = { Icon(Icons.Default.Download, null) }, label = { Text("Загрузки") })
                    NavigationBarItem(selected = page == Page.LIBRARY, onClick = { page = Page.LIBRARY },
                        icon = { Icon(Icons.Default.LibraryMusic, null) }, label = { Text("Библиотека") })
                }
            }
        ) { padding ->
            Column(Modifier.fillMaxSize().padding(padding).padding(horizontal = 18.dp)) {
                when (page) {
                    Page.HOME -> {
                        Spacer(Modifier.height(18.dp))
                        Text("ТВОЁ МЕДИА. ТВОИ ПРАВИЛА.", color = Blue, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        Text("Смотри и сохраняй", color = Ink, fontSize = 27.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(16.dp))
                        OutlinedTextField(
                            value = query, onValueChange = { query = it },
                            modifier = Modifier.fillMaxWidth(),
                            placeholder = { Text("Поиск по моей библиотеке") },
                            leadingIcon = { Icon(Icons.Default.Search, null) },
                            singleLine = true
                        )
                        Spacer(Modifier.height(18.dp))
                        Text("БЫСТРЫЕ ДЕЙСТВИЯ", color = Muted, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(10.dp))
                        ActionCard("Скачать по ссылке", "Сохрани разрешённый прямой URL в память приложения") {
                            showDownloadDialog = true
                        }
                        Spacer(Modifier.height(10.dp))
                        ActionCard("Открыть загрузки", "Посмотреть очередь загрузок Android") { page = Page.DOWNLOADS }
                        Spacer(Modifier.height(18.dp))
                        Text(message, color = Muted, fontSize = 13.sp)
                    }
                    Page.DOWNLOADS -> {
                        Spacer(Modifier.height(18.dp))
                        Text("Загрузки", fontSize = 26.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(12.dp))
                        Text("Загрузки выполняются системным менеджером Android. Статус и управление доступны в уведомлениях и системном списке загрузок.", color = Muted)
                        Spacer(Modifier.height(14.dp))
                        Button(onClick = { showDownloadDialog = true }) { Icon(Icons.Default.Download, null); Spacer(Modifier.width(8.dp)); Text("Новая загрузка") }
                    }
                    Page.LIBRARY -> {
                        Spacer(Modifier.height(18.dp))
                        Text("Библиотека", fontSize = 26.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(12.dp))
                        titles.filter { it.name.contains(query, true) || query.isBlank() }.forEach {
                            ActionCard(it.name, "${it.kind} · ${it.detail}") { message = it.detail }
                            Spacer(Modifier.height(10.dp))
                        }
                        Text("Каталог тайтлов, сезоны, озвучки и синхронизация прогресса пока не подключены к источнику данных.", color = Muted, fontSize = 13.sp)
                    }
                }
            }
        }

        if (showDownloadDialog) {
            AlertDialog(
                onDismissRequest = { showDownloadDialog = false },
                title = { Text("Новая загрузка") },
                text = {
                    Column {
                        Text("Вставь прямую HTTPS-ссылку на файл. Скачивание защищённого или DRM-контента не поддерживается.")
                        Spacer(Modifier.height(10.dp))
                        OutlinedTextField(
                            value = url, onValueChange = { url = it },
                            label = { Text("https://…") }, singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri)
                        )
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        val parsed = runCatching { Uri.parse(url.trim()) }.getOrNull()
                        if (parsed != null && parsed.scheme == "https" && !parsed.host.isNullOrBlank()) {
                            runCatching {
                                val request = DownloadManager.Request(parsed)
                                    .setTitle(URLUtil.guessFileName(url, null, null))
                                    .setDescription("Загрузка через VEYRA")
                                    .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                                    .setDestinationInExternalFilesDir(context, Environment.DIRECTORY_MOVIES,
                                        URLUtil.guessFileName(url, null, null))
                                (context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager).enqueue(request)
                                message = "Загрузка добавлена в системную очередь Android."
                                url = ""
                                showDownloadDialog = false
                            }.onFailure { message = "Не удалось добавить загрузку: ${it.message}" }
                        } else {
                            message = "Нужна корректная прямая HTTPS-ссылка."
                        }
                    }) { Text("Скачать") }
                },
                dismissButton = { TextButton(onClick = { showDownloadDialog = false }) { Text("Отмена") } }
            )
        }
    }
}

@Composable
private fun ActionCard(title: String, subtitle: String, onClick: () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        color = Panel, shape = RoundedCornerShape(18.dp)
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(title, color = Ink, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
            Spacer(Modifier.height(4.dp))
            Text(subtitle, color = Muted, fontSize = 12.sp)
        }
    }
}
