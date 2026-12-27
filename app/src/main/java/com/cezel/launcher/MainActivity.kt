package com.cezel.launcher

import android.content.Intent
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.Lifecycle
import androidx.compose.ui.viewinterop.AndroidView
import android.app.Activity
import android.appwidget.AppWidgetProviderInfo
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetHost
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import android.content.pm.ResolveInfo
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val Night = Color(0xFF080711)
private val Panel = Color(0xFF151323)
private val Violet = Color(0xFF9B5CFF)
private val SoftText = Color(0xFFB9B3CC)

data class AppEntry(val name: String, val packageName: String, val icon: android.graphics.Bitmap)

private const val CEZEL_APPWIDGET_HOST_ID = 2048

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = android.graphics.Color.rgb(8, 7, 17)
        window.navigationBarColor = android.graphics.Color.rgb(8, 7, 17)
        window.decorView.systemUiVisibility = 0
        setContent { CezelApp() }
    }
}

@Composable
private fun CezelApp() {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("cezel_launcher", android.content.Context.MODE_PRIVATE) }
    val widgetHost = remember { AppWidgetHost(context, CEZEL_APPWIDGET_HOST_ID) }
    val widgetManager = remember { AppWidgetManager.getInstance(context) }
    var widgetIds by remember {
        val savedOrder = prefs.getString("hosted_widget_order", "").orEmpty().split("|").mapNotNull { it.toIntOrNull() }
        val savedIds = prefs.getStringSet("hosted_widget_ids", emptySet())?.mapNotNull { it.toIntOrNull() }.orEmpty()
        mutableStateOf((savedOrder.filter { savedIds.contains(it) } + savedIds.filterNot { savedOrder.contains(it) }).distinct())
    }
    fun updateWidgetIds(updated: List<Int>) {
        widgetIds = updated.distinct()
        prefs.edit()
            .putStringSet("hosted_widget_ids", widgetIds.map { it.toString() }.toSet())
            .putString("hosted_widget_order", widgetIds.joinToString("|"))
            .apply()
    }
    val widgetLifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    var appRefreshKey by remember { mutableIntStateOf(0) }
    DisposableEffect(widgetHost, widgetLifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    try { widgetHost.startListening() } catch (_: Exception) { }
                    appRefreshKey++
                }
                Lifecycle.Event.ON_PAUSE -> try { widgetHost.stopListening() } catch (_: Exception) { }
                else -> Unit
            }
        }
        widgetLifecycleOwner.lifecycle.addObserver(observer)
        if (widgetLifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            try { widgetHost.startListening() } catch (_: Exception) { }
        }
        onDispose {
            widgetLifecycleOwner.lifecycle.removeObserver(observer)
            try { widgetHost.stopListening() } catch (_: Exception) { }
        }
    }
    var apps by remember { mutableStateOf(emptyList<AppEntry>()) }
    var page by remember { mutableStateOf("home") }
    var wallpaperUri by remember { mutableStateOf(prefs.getString("wallpaper_uri", null)) }
    val wallpaperPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            try { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) { }
            wallpaperUri = uri.toString()
            prefs.edit().putString("wallpaper_uri", wallpaperUri).apply()
        }
    }
    val wallpaper = remember(wallpaperUri) {
        if (wallpaperUri == null) null else try {
            context.contentResolver.openInputStream(Uri.parse(wallpaperUri!!))?.use { BitmapFactory.decodeStream(it) }
        } catch (_: Exception) { null }
    }
    var search by remember { mutableStateOf("") }
    var showLabels by remember { mutableStateOf(prefs.getBoolean("show_labels", true)) }
    var showCategory by remember { mutableStateOf(prefs.getBoolean("show_category", true)) }
    var compactList by remember { mutableStateOf(prefs.getBoolean("compact_list", false)) }
    var showAlphabetHeaders by remember { mutableStateOf(prefs.getBoolean("alphabet_headers", true)) }
    var iconSize by remember { mutableFloatStateOf(prefs.getInt("icon_size", 52).toFloat()) }
    var favorites by remember { mutableStateOf(prefs.getStringSet("favorites", emptySet())?.toSet() ?: emptySet()) }
    var favoriteOrder by remember { mutableStateOf(prefs.getString("favorite_order", "")?.split("|")?.filter { it.isNotBlank() } ?: emptyList()) }
    fun moveFavorite(packageName: String, direction: Int) {
        val ordered = (favoriteOrder.filter { favorites.contains(it) } + favorites.filterNot { favoriteOrder.contains(it) }).toMutableList()
        val index = ordered.indexOf(packageName)
        val target = index + direction
        if (index >= 0 && target in ordered.indices) {
            val item = ordered.removeAt(index)
            ordered.add(target, item)
            favoriteOrder = ordered
            prefs.edit().putString("favorite_order", ordered.joinToString("|")).apply()
        }
    }
    var hiddenApps by remember { mutableStateOf(prefs.getStringSet("hidden_apps", emptySet())?.toSet() ?: emptySet()) }
    fun toggleHidden(app: AppEntry) {
        val updated = hiddenApps.toMutableSet()
        if (!updated.add(app.packageName)) updated.remove(app.packageName)
        hiddenApps = updated
        prefs.edit().putStringSet("hidden_apps", updated).apply()
    }
    fun toggleFavorite(app: AppEntry) {
        val updated = favorites.toMutableSet()
        if (!updated.add(app.packageName)) updated.remove(app.packageName)
        favorites = updated
        val order = (favoriteOrder.filter { updated.contains(it) } + updated.filterNot { favoriteOrder.contains(it) })
        favoriteOrder = order
        prefs.edit().putStringSet("favorites", updated).putString("favorite_order", order.joinToString("|")).apply()
    }
    var drawerOpen by remember { mutableStateOf(false) }
    var edgeDrag by remember { mutableFloatStateOf(0f) }
    var clock by remember { mutableStateOf(Date()) }

    fun loadApps() {
        val intent = Intent(Intent.ACTION_MAIN, null).addCategory(Intent.CATEGORY_LAUNCHER)
        apps = context.packageManager.queryIntentActivities(intent, 0)
            .mapNotNull { info ->
                try {
                    AppEntry(
                        info.loadLabel(context.packageManager).toString(),
                        info.activityInfo.packageName,
                        info.loadIcon(context.packageManager).toBitmap(96, 96)
                    )
                } catch (_: Exception) { null }
            }
            .distinctBy { it.packageName }
            .sortedBy { it.name.lowercase(Locale.getDefault()) }
    }

    LaunchedEffect(appRefreshKey) {
        loadApps()
    }

    LaunchedEffect(Unit) {
        while (true) {
            clock = Date()
            delay(1000)
        }
    }

    BackHandler(drawerOpen || page != "home") { if (drawerOpen) drawerOpen = false else { page = "home"; search = "" } }

    MaterialTheme(colorScheme = darkColorScheme(
        background = Night, surface = Panel, primary = Violet,
        onBackground = Color.White, onSurface = Color.White
    )) {
        Box(
            Modifier.fillMaxSize()
                .background(Brush.verticalGradient(listOf(Color(0xFF090714), Color(0xFF100D20), Night)))
                .pointerInput(drawerOpen) {
                    detectHorizontalDragGestures(
                        onDragStart = { edgeDrag = if (drawerOpen) 0f else if (it.x < 36.dp.toPx()) 0f else -1000f },
                        onHorizontalDrag = { _, amount -> edgeDrag += amount },
                        onDragEnd = {
                            if (!drawerOpen && edgeDrag > 70f) drawerOpen = true
                            if (drawerOpen && edgeDrag < -70f) drawerOpen = false
                            edgeDrag = 0f
                        }
                    )
                }
        ) {
            Box(Modifier.fillMaxSize().padding(horizontal = 22.dp, vertical = 18.dp)) {
                AnimatedContent(
                    targetState = page,
                    transitionSpec = { fadeIn() togetherWith fadeOut() },
                    label = "page"
                ) { target ->
                    when (target) {
                        "apps" -> AppDrawer(apps.filterNot { hiddenApps.contains(it.packageName) }, search, { search = it }, favorites, ::toggleFavorite, hiddenApps, ::toggleHidden, { launchApp(context, it) }, { page = "home" })
                        "widgets" -> WidgetPage(clock, widgetHost, widgetIds, ::updateWidgetIds)
                        "control" -> ControlCenterPage(
                            onOpenPanel = { action ->
                                try { context.startActivity(Intent(action)) }
                                catch (_: Exception) { context.startActivity(Intent(android.provider.Settings.ACTION_SETTINGS)) }
                            },
                            onOpenSettings = { page = "settings" },
                            onOpenNotifications = { page = "notifications" }
                        )
                        "notifications" -> NotificationCenterPage(
                            onOpenAccessSettings = { context.startActivity(Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS")) }
                        )
                        "settings" -> SettingsPage(showCategory, { showCategory = it; prefs.edit().putBoolean("show_category", it).apply() }, compactList, { compactList = it; prefs.edit().putBoolean("compact_list", it).apply() }, showAlphabetHeaders, { showAlphabetHeaders = it; prefs.edit().putBoolean("alphabet_headers", it).apply() }, iconSize, { iconSize = it; prefs.edit().putInt("icon_size", it.toInt()).apply() }, apps.filter { hiddenApps.contains(it.packageName) }, ::toggleHidden, { wallpaperPicker.launch(arrayOf("image/*")) }, { wallpaperUri = null; prefs.edit().remove("wallpaper_uri").apply() }, { context.startActivity(Intent(android.provider.Settings.ACTION_SETTINGS)) })
                        else -> HomePage(clock, apps.filterNot { hiddenApps.contains(it.packageName) }, showCategory, compactList, showAlphabetHeaders, iconSize, favorites, favoriteOrder, ::moveFavorite, ::toggleFavorite, wallpaper, widgetHost, widgetIds, { launchApp(context, it) }, { page = it })
                    }
                }
            }
            AnimatedVisibility(
                visible = drawerOpen,
                enter = slideInHorizontally(initialOffsetX = { -it }),
                exit = slideOutHorizontally(targetOffsetX = { -it })
            ) {
                Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .48f))) {
                    SideAppDrawer(
                        apps = apps, search = search, onSearch = { search = it },
                        favorites = favorites, onFavorite = ::toggleFavorite,
                        hiddenApps = hiddenApps, onHide = ::toggleHidden,
                        onLaunch = { app -> drawerOpen = false; search = ""; launchApp(context, app) },
                        onClose = { drawerOpen = false }
                    )
                }
            }
        }
    }
}


private fun categoryOf(app: AppEntry): String {
    val p = app.packageName.lowercase(Locale.ROOT)
    val n = app.name.lowercase(Locale.ROOT)
    return when {
        listOf("whatsapp", "instagram", "facebook", "telegram", "snapchat", "tiktok", "discord", "messenger", "twitter").any { p.contains(it) || n.contains(it) } -> "Sosyal"
        listOf("game", "pubg", "freefire", "mobilelegends", "supercell", "roblox", "minecraft", "asphalt", "callofduty").any { p.contains(it) || n.contains(it) } -> "Oyun"
        listOf("settings", "system", "camera", "phone", "contacts", "calendar", "clock", "files", "android").any { p.contains(it) || n.contains(it) } -> "Sistem"
        else -> "Diğer"
    }
}

@Composable
private fun AppCategoryBar(selected: String, onSelect: (String) -> Unit) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        listOf("Tümü", "Favoriler", "Sosyal", "Oyun", "Sistem", "Diğer").forEach { category ->
            FilterChip(
                selected = selected == category,
                onClick = { onSelect(category) },
                label = { Text(category, fontSize = 11.sp) },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = Violet.copy(alpha = .24f),
                    selectedLabelColor = Color.White,
                    labelColor = SoftText
                ),
                border = FilterChipDefaults.filterChipBorder(
                    enabled = true, selected = selected == category,
                    borderColor = Color.White.copy(alpha = .10f),
                    selectedBorderColor = Violet.copy(alpha = .65f)
                )
            )
        }
    }
}

private fun launchApp(context: android.content.Context, app: AppEntry) {
    val intent = context.packageManager.getLaunchIntentForPackage(app.packageName)
    if (intent != null) context.startActivity(intent)
}

@Composable
private fun HomePage(
    date: Date, apps: List<AppEntry>, showCategory: Boolean, compactList: Boolean, showAlphabetHeaders: Boolean, iconSize: Float, favorites: Set<String>,
    favoriteOrder: List<String>, onMoveFavorite: (String, Int) -> Unit, onRemoveFavorite: (AppEntry) -> Unit,
    wallpaper: android.graphics.Bitmap?, widgetHost: AppWidgetHost, widgetIds: List<Int>, onLaunch: (AppEntry) -> Unit, onNavigate: (String) -> Unit
) {
    val homeContext = LocalContext.current
    var query by remember { mutableStateOf("") }
    val time = remember(date) { SimpleDateFormat("HH:mm", Locale.getDefault()).format(date) }
    val day = remember(date) { SimpleDateFormat("EEEE, d MMMM", Locale("tr")).format(date) }
    val visibleApps = apps.filter { it.name.contains(query, ignoreCase = true) }
        .sortedBy { it.name.lowercase(Locale.getDefault()) }
    val groupedApps = if (showAlphabetHeaders) {
        visibleApps.groupBy { it.name.firstOrNull()?.uppercaseChar()?.toString() ?: "#" }.toSortedMap()
    } else {
        mapOf("" to visibleApps)
    }
    Box(Modifier.fillMaxSize()) {
        if (wallpaper != null) {
            Image(bitmap = wallpaper.asImageBitmap(), contentDescription = "Duvar kağıdı",
                contentScale = androidx.compose.ui.layout.ContentScale.Crop, modifier = Modifier.fillMaxSize())
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .54f)))
        }
        Column(Modifier.fillMaxSize().padding(top = 8.dp, bottom = 8.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column {
                    Text("CEZEL", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold, letterSpacing = 4.sp)
                    Text("Minimal. Powerful. Yours.", color = SoftText, fontSize = 10.sp)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(9.dp), verticalAlignment = Alignment.CenterVertically) {
                    Surface(modifier = Modifier.clip(CircleShape).clickable { onNavigate("notifications") },
                        shape = CircleShape, color = Violet.copy(alpha = .16f)) {
                        Icon(Icons.Rounded.NotificationsNone, "Bildirim merkezi", tint = Violet, modifier = Modifier.padding(11.dp).size(20.dp))
                    }
                    Surface(modifier = Modifier.clip(CircleShape).clickable { onNavigate("control") },
                        shape = CircleShape, color = Violet.copy(alpha = .16f)) {
                        Icon(Icons.Rounded.Tune, "Kontrol merkezi", tint = Violet, modifier = Modifier.padding(11.dp).size(20.dp))
                    }
                    Surface(modifier = Modifier.clip(CircleShape).clickable { onNavigate("widgets") },
                        shape = CircleShape, color = Violet.copy(alpha = .16f)) {
                        Icon(Icons.Rounded.Widgets, "Widgetlar", tint = Violet, modifier = Modifier.padding(11.dp).size(20.dp))
                    }
                    Surface(modifier = Modifier.clip(CircleShape).clickable { onNavigate("settings") },
                        shape = CircleShape, color = Violet.copy(alpha = .16f)) {
                        Icon(Icons.Rounded.Settings, "Ayarlar", tint = Violet, modifier = Modifier.padding(11.dp).size(20.dp))
                    }
                }
            }
            Spacer(Modifier.height(22.dp))
            Text(day.replaceFirstChar { it.uppercase() }, color = SoftText, fontSize = 13.sp)
            Text(time, color = Color.White, fontSize = 64.sp, fontWeight = FontWeight.Light, letterSpacing = (-3).sp)
            Spacer(Modifier.height(15.dp))
            OutlinedTextField(
                value = query, onValueChange = { query = it }, modifier = Modifier.fillMaxWidth(),
                placeholder = { Text("Uygulama ara…", color = SoftText) },
                leadingIcon = { Icon(Icons.Rounded.Search, null, tint = Violet) },
                trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Rounded.Close, "Temizle", tint = SoftText) } },
                singleLine = true, shape = RoundedCornerShape(18.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = Violet, unfocusedBorderColor = Color.White.copy(alpha = .10f),
                    focusedTextColor = Color.White, unfocusedTextColor = Color.White, cursorColor = Violet,
                    focusedContainerColor = Color(0x99171327), unfocusedContainerColor = Color(0x99171327)
                )
            )
            if (widgetIds.isNotEmpty()) {
                val widgetManager = remember(homeContext) { AppWidgetManager.getInstance(homeContext) }
                Column(Modifier.fillMaxWidth().padding(top = 14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("WIDGET'LAR", color = SoftText, fontSize = 10.sp, letterSpacing = 2.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.weight(1f))
                        Text("Yönet  ›", color = Violet, fontSize = 11.sp, modifier = Modifier.clickable { onNavigate("widgets") })
                    }
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        widgetIds.forEach { widgetId ->
                            val provider = remember(widgetId) { widgetManager.getAppWidgetInfo(widgetId) }
                            if (provider != null) {
                                Surface(
                                    color = Color(0x99171327),
                                    shape = RoundedCornerShape(18.dp),
                                    modifier = Modifier.width(300.dp),
                                    border = androidx.compose.foundation.BorderStroke(1.dp, Color.White.copy(alpha = .08f))
                                ) {
                                    AndroidView(
                                        factory = { viewContext -> widgetHost.createView(viewContext, widgetId, provider).apply { setAppWidget(widgetId, provider) } },
                                        modifier = Modifier.fillMaxWidth().heightIn(min = 90.dp, max = 190.dp).padding(8.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(top = 17.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("UYGULAMALAR", color = SoftText, fontSize = 10.sp, letterSpacing = 2.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.weight(1f))
                Text("${visibleApps.size}", color = Violet, fontSize = 11.sp)
                Spacer(Modifier.width(10.dp))
                Text("Tümü  ›", color = Violet, fontSize = 12.sp, modifier = Modifier.clickable { onNavigate("apps") })
            }
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(bottom = 22.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                groupedApps.forEach { (letter, entries) ->
                    if (letter.isNotEmpty()) {
                        item(key = "section_$letter") {
                            Text(letter, color = Violet, fontSize = 11.sp, fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(start = 5.dp, top = 13.dp, bottom = 5.dp))
                        }
                    }
                    items(entries, key = { it.packageName }) { app ->
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(15.dp))
                                .clickable { onLaunch(app) }
                                .padding(horizontal = 7.dp, vertical = if (compactList) 3.dp else 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Image(app.icon.asImageBitmap(), app.name,
                                Modifier.size(iconSize.coerceIn(40f, 56f).dp).clip(RoundedCornerShape(13.dp)))
                            Column(Modifier.weight(1f).padding(start = 14.dp)) {
                                Text(app.name, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                                if (showCategory) Text(categoryOf(app), color = SoftText, fontSize = 10.sp)
                            }
                            IconButton(onClick = { onRemoveFavorite(app) }) {
                                Icon(if (favorites.contains(app.packageName)) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                                    "Favorilere ekle", tint = if (favorites.contains(app.packageName)) Violet else SoftText.copy(alpha = .65f))
                            }
                        }
                    }
                }
                if (visibleApps.isEmpty()) {
                    item { Text("Uygulama bulunamadı.", color = SoftText, modifier = Modifier.padding(18.dp)) }
                }
            }
        }
    }
}


@Composable
private fun SideAppDrawer(
    apps: List<AppEntry>, search: String, onSearch: (String) -> Unit,
    favorites: Set<String>, onFavorite: (AppEntry) -> Unit,
    hiddenApps: Set<String>, onHide: (AppEntry) -> Unit,
    onLaunch: (AppEntry) -> Unit, onClose: () -> Unit
) {
    var selectedCategory by remember { mutableStateOf("Tümü") }
    var ascending by remember { mutableStateOf(true) }
    val filtered = apps.filter {
        !hiddenApps.contains(it.packageName) &&
            it.name.contains(search, ignoreCase = true) &&
            (selectedCategory == "Tümü" || (selectedCategory == "Favoriler" && favorites.contains(it.packageName)) || categoryOf(it) == selectedCategory)
    }.sortedBy { it.name.lowercase(Locale.getDefault()) }.let { if (ascending) it else it.reversed() }
    Surface(
        modifier = Modifier.fillMaxHeight().fillMaxWidth(.88f),
        color = Color(0xFF100D1C),
        shape = RoundedCornerShape(topEnd = 28.dp, bottomEnd = 28.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, Violet.copy(alpha = .28f))
    ) {
        Column(Modifier.fillMaxSize().padding(start = 20.dp, end = 16.dp, top = 30.dp, bottom = 18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("CEZEL", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold, letterSpacing = 3.sp)
                    Text("Uygulamalar", color = SoftText, fontSize = 12.sp)
                }
                IconButton(onClick = onClose) { Icon(Icons.Rounded.Close, "Kapat", tint = SoftText) }
            }
            OutlinedTextField(
                value = search, onValueChange = onSearch, modifier = Modifier.fillMaxWidth().padding(top = 14.dp),
                placeholder = { Text("Uygulama ara…", color = SoftText) },
                leadingIcon = { Icon(Icons.Rounded.Search, null, tint = Violet) },
                singleLine = true, shape = RoundedCornerShape(16.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = Violet, unfocusedBorderColor = Color.White.copy(alpha = .12f),
                    focusedTextColor = Color.White, unfocusedTextColor = Color.White, cursorColor = Violet
                )
            )
            Spacer(Modifier.height(12.dp))
            AppCategoryBar(selectedCategory, { selectedCategory = it })
            Row(Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("${filtered.size} uygulama", color = SoftText, fontSize = 11.sp, modifier = Modifier.weight(1f))
                Text(if (ascending) "A-Z" else "Z-A", color = Violet, fontSize = 11.sp,
                    modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { ascending = !ascending }.padding(8.dp))
            }
            LazyColumn(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                items(filtered, key = { it.packageName }) { app ->
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                            .clickable { onLaunch(app) }.padding(vertical = 9.dp, horizontal = 5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        androidx.compose.foundation.Image(app.icon.asImageBitmap(), app.name,
                            Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)))
                        Text(app.name, color = Color.White, fontSize = 14.sp,
                            modifier = Modifier.padding(start = 13.dp).weight(1f),
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        IconButton(onClick = { onFavorite(app) }) {
                            Icon(if (favorites.contains(app.packageName)) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                                "Favori", tint = if (favorites.contains(app.packageName)) Violet else SoftText)
                        }
                        IconButton(onClick = { onHide(app) }) {
                            Icon(Icons.Rounded.VisibilityOff, "Gizle", tint = SoftText)
                        }
                        Icon(Icons.Rounded.ChevronRight, null, tint = SoftText)
                    }
                }
            }
        }
    }
}

@Composable
private fun InfoTile(title: String, body: String, icon: androidx.compose.ui.graphics.vector.ImageVector, modifier: Modifier = Modifier) {
    Surface(modifier, color = Panel.copy(alpha = .9f), shape = RoundedCornerShape(22.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, Color.White.copy(alpha = .06f))) {
        Column(Modifier.padding(15.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(icon, null, tint = Violet, modifier = Modifier.size(22.dp))
            Text(title, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
            Text(body, color = SoftText, fontSize = 11.sp, lineHeight = 16.sp)
        }
    }
}

@Composable
private fun AppIcon(app: AppEntry, showLabel: Boolean, iconSize: Float, onLaunch: (AppEntry) -> Unit) {
    Column(
        modifier = Modifier.width(68.dp).clickable { onLaunch(app) },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        androidx.compose.foundation.Image(
            bitmap = app.icon.asImageBitmap(), contentDescription = app.name,
            modifier = Modifier.size(iconSize.dp).clip(RoundedCornerShape(15.dp))
        )
        if (showLabel) Text(app.name, color = Color.White, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun AppDrawer(
    apps: List<AppEntry>, search: String, onSearch: (String) -> Unit,
    favorites: Set<String>, onFavorite: (AppEntry) -> Unit,
    hiddenApps: Set<String>, onHide: (AppEntry) -> Unit,
    onLaunch: (AppEntry) -> Unit, onBack: () -> Unit
) {
    var selectedCategory by remember { mutableStateOf("Tümü") }
    var ascending by remember { mutableStateOf(true) }
    val filtered = apps.filter {
        !hiddenApps.contains(it.packageName) &&
            it.name.contains(search, ignoreCase = true) &&
            (selectedCategory == "Tümü" || (selectedCategory == "Favoriler" && favorites.contains(it.packageName)) || categoryOf(it) == selectedCategory)
    }.sortedBy { it.name.lowercase(Locale.getDefault()) }.let { if (ascending) it else it.reversed() }
    Column(Modifier.fillMaxSize().padding(top = 8.dp, bottom = 22.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.Rounded.ArrowBack, null, tint = Color.White) }
            Text("Uygulamalar", color = Color.White, fontSize = 25.sp, fontWeight = FontWeight.SemiBold)
        }
        OutlinedTextField(
            value = search, onValueChange = onSearch, modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
            placeholder = { Text("Uygulama ara…", color = SoftText) },
            leadingIcon = { Icon(Icons.Rounded.Search, null, tint = Violet) },
            singleLine = true, shape = RoundedCornerShape(18.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = Violet, unfocusedBorderColor = Color.White.copy(alpha = .12f),
                focusedTextColor = Color.White, unfocusedTextColor = Color.White,
                cursorColor = Violet
            )
        )
        Spacer(Modifier.height(12.dp))
        AppCategoryBar(selectedCategory, { selectedCategory = it })
        Row(Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("${filtered.size} uygulama", color = SoftText, fontSize = 11.sp, modifier = Modifier.weight(1f))
            Text(if (ascending) "A-Z" else "Z-A", color = Violet, fontSize = 11.sp,
                modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { ascending = !ascending }.padding(8.dp))
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            items(filtered, key = { it.packageName }) { app ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(15.dp)).clickable { onLaunch(app) }.padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    androidx.compose.foundation.Image(app.icon.asImageBitmap(), null, Modifier.size(38.dp).clip(RoundedCornerShape(12.dp)))
                    Text(app.name, color = Color.White, fontSize = 14.sp, modifier = Modifier.padding(start = 14.dp).weight(1f))
                    IconButton(onClick = { onFavorite(app) }) {
                        Icon(if (favorites.contains(app.packageName)) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                            "Favori", tint = if (favorites.contains(app.packageName)) Violet else SoftText)
                    }
                    IconButton(onClick = { onHide(app) }) {
                        Icon(Icons.Rounded.VisibilityOff, "Gizle", tint = SoftText)
                    }
                    Icon(Icons.Rounded.ChevronRight, null, tint = SoftText)
                }
            }
        }
    }
}

@Composable
private fun WidgetPage(date: Date, host: AppWidgetHost, widgetIds: List<Int>, onWidgetIdsChange: (List<Int>) -> Unit) {
    val context = LocalContext.current
    val manager = remember { AppWidgetManager.getInstance(context) }
    var refresh by remember { mutableIntStateOf(0) }
    var pendingWidgetId by remember { mutableIntStateOf(-1) }
    fun saveWidget(id: Int) {
        onWidgetIdsChange(widgetIds + id)
        pendingWidgetId = -1
        refresh++
    }
    val configureLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val id = pendingWidgetId
        if (result.resultCode == Activity.RESULT_OK && id != -1) saveWidget(id)
        else if (id != -1) {
            host.deleteAppWidgetId(id)
            pendingWidgetId = -1
        }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val id = result.data?.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, -1) ?: -1
        if (result.resultCode == Activity.RESULT_OK && id != -1) {
            val provider = manager.getAppWidgetInfo(id)
            if (provider?.configure != null) {
                pendingWidgetId = id
                val configureIntent = Intent(AppWidgetManager.ACTION_APPWIDGET_CONFIGURE)
                    .setComponent(provider.configure)
                    .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
                configureLauncher.launch(configureIntent)
            } else {
                saveWidget(id)
            }
        } else if (id != -1) {
            host.deleteAppWidgetId(id)
        }
    }
    fun moveWidget(id: Int, direction: Int) {
        val index = widgetIds.indexOf(id)
        val target = index + direction
        if (index < 0 || target !in widgetIds.indices) return
        val updated = widgetIds.toMutableList()
        val item = updated.removeAt(index)
        updated.add(target, item)
        onWidgetIdsChange(updated)
        refresh++
    }
    val time = SimpleDateFormat("HH:mm", Locale.getDefault()).format(date)
    val day = SimpleDateFormat("EEEE, d MMMM", Locale("tr")).format(date)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = 8.dp, bottom = 22.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Widget'lar", color = Color.White, fontSize = 27.sp, fontWeight = FontWeight.SemiBold)
                Text("Ana ekranını kendi araçlarınla genişlet.", color = SoftText, fontSize = 12.sp)
            }
            Button(onClick = {
                val id = host.allocateAppWidgetId()
                val intent = Intent(AppWidgetManager.ACTION_APPWIDGET_PICK).putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
                picker.launch(intent)
            }, colors = ButtonDefaults.buttonColors(containerColor = Violet)) {
                Icon(Icons.Rounded.Add, null, modifier = Modifier.size(17.dp))
                Spacer(Modifier.width(5.dp))
                Text("Ekle")
            }
        }
        Surface(color = Panel, shape = RoundedCornerShape(22.dp), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(18.dp)) {
                Text("CEZEL ZAMAN", color = Violet, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
                Text(time, color = Color.White, fontSize = 48.sp, fontWeight = FontWeight.Light)
                Text(day.replaceFirstChar { it.uppercase() }, color = SoftText, fontSize = 12.sp)
            }
        }
        if (widgetIds.isEmpty()) {
            Surface(color = Panel, shape = RoundedCornerShape(20.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().padding(22.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Rounded.Widgets, null, tint = Violet, modifier = Modifier.size(32.dp))
                    Text("Henüz sistem widget'ı eklenmedi", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 10.dp))
                    Text("Ekle düğmesiyle cihazındaki uyumlu widget'ları seçebilirsin.", color = SoftText, fontSize = 11.sp, lineHeight = 16.sp, modifier = Modifier.padding(top = 5.dp))
                }
            }
        } else {
            widgetIds.forEach { id ->
                val info = remember(id, refresh) { manager.getAppWidgetInfo(id) }
                if (info != null) {
                    Surface(color = Color(0xFF11101A), shape = RoundedCornerShape(20.dp), modifier = Modifier.fillMaxWidth(), border = androidx.compose.foundation.BorderStroke(1.dp, Color.White.copy(alpha = .08f))) {
                        Column(Modifier.padding(10.dp)) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text(info.loadLabel(context.packageManager).toString(), color = Color.White, fontSize = 12.sp, modifier = Modifier.weight(1f), maxLines = 1)
                                IconButton(onClick = { moveWidget(id, -1) }, enabled = widgetIds.indexOf(id) > 0) {
                                    Icon(Icons.Rounded.ArrowUpward, "Yukarı taşı", tint = if (widgetIds.indexOf(id) > 0) SoftText else SoftText.copy(alpha = .3f))
                                }
                                IconButton(onClick = { moveWidget(id, 1) }, enabled = widgetIds.indexOf(id) < widgetIds.lastIndex) {
                                    Icon(Icons.Rounded.ArrowDownward, "Aşağı taşı", tint = if (widgetIds.indexOf(id) < widgetIds.lastIndex) SoftText else SoftText.copy(alpha = .3f))
                                }
                                IconButton(onClick = {
                                    host.deleteAppWidgetId(id)
                                    onWidgetIdsChange(widgetIds - id)
                                }) { Icon(Icons.Rounded.Close, "Widget'ı kaldır", tint = SoftText) }
                            }
                            key(id, refresh) {
                                AndroidView(
                                    factory = { viewContext ->
                                        host.createView(viewContext, id, info).apply { setAppWidget(id, info) }
                                    },
                                    modifier = Modifier.fillMaxWidth().heightIn(min = 90.dp, max = 420.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
        Text("Not: Widget sağlayıcısının kendi izinleri ve yapılandırma ekranları Android tarafından yönetilir.", color = SoftText, fontSize = 10.sp, lineHeight = 15.sp)
    }
}

@Composable
private fun SettingsPage(
 showCategory:Boolean,onShowCategory:(Boolean)->Unit,compactList:Boolean,onCompactList:(Boolean)->Unit,
 showAlphabetHeaders:Boolean,onShowAlphabetHeaders:(Boolean)->Unit,iconSize:Float,onIconSize:(Float)->Unit,
 hiddenApps:List<AppEntry>,onUnhide:(AppEntry)->Unit,onChooseWallpaper:()->Unit,onClearWallpaper:()->Unit,onOpenSystemSettings:()->Unit
) {
 Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top=8.dp,bottom=22.dp),verticalArrangement=Arrangement.spacedBy(14.dp)) {
  Text("CEZEL Ayarları",color=Color.White,fontSize=27.sp,fontWeight=FontWeight.SemiBold)
  Text("Arayüzünü ve cihaz deneyimini yönet.",color=SoftText,fontSize=12.sp)
  Surface(color=Panel,shape=RoundedCornerShape(22.dp),modifier=Modifier.fillMaxWidth()) {
   Column(Modifier.padding(18.dp)) {
    Text("ANA EKRAN",color=Violet,fontSize=11.sp,fontWeight=FontWeight.Bold,letterSpacing=1.5.sp)
    SettingSwitch("Kategori bilgileri","Uygulama adlarının altında kategori göster",showCategory,onShowCategory)
    Divider(color=Color.White.copy(alpha=.08f))
    SettingSwitch("Kompakt liste","Uygulamalar arasındaki boşluğu azalt",compactList,onCompactList)
    Divider(color=Color.White.copy(alpha=.08f))
    SettingSwitch("Alfabetik başlıklar","Uygulamaları harf gruplarına ayır",showAlphabetHeaders,onShowAlphabetHeaders)
    Divider(color=Color.White.copy(alpha=.08f),modifier=Modifier.padding(vertical=12.dp))
    Text("Simge boyutu: ${iconSize.toInt()} dp",color=Color.White,fontSize=14.sp)
    Slider(value=iconSize,onValueChange=onIconSize,valueRange=40f..56f,steps=7)
   }
  }
  Surface(color=Panel,shape=RoundedCornerShape(22.dp),modifier=Modifier.fillMaxWidth()) {
   Column(Modifier.padding(18.dp)) {
    Text("KİŞİSELLEŞTİRME",color=Violet,fontSize=11.sp,fontWeight=FontWeight.Bold,letterSpacing=1.5.sp)
    Text("Duvar kağıdı",color=Color.White,fontSize=14.sp,modifier=Modifier.padding(top=14.dp))
    Text("Ana ekran arka planını değiştir.",color=SoftText,fontSize=11.sp,modifier=Modifier.padding(top=3.dp))
    Row(horizontalArrangement=Arrangement.spacedBy(10.dp),modifier=Modifier.padding(top=10.dp)) {
     Button(onClick=onChooseWallpaper,colors=ButtonDefaults.buttonColors(containerColor=Violet)){Text("Fotoğraf seç")}
     OutlinedButton(onClick=onClearWallpaper){Text("Varsayılana dön")}
    }
   }
  }
  Surface(color=Panel,shape=RoundedCornerShape(22.dp),modifier=Modifier.fillMaxWidth()) {
   Column(Modifier.padding(18.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
    Text("UYGULAMA YÖNETİMİ",color=Violet,fontSize=11.sp,fontWeight=FontWeight.Bold,letterSpacing=1.5.sp)
    Text("Gizlenen uygulamalar",color=Color.White,fontSize=14.sp,modifier=Modifier.padding(top=4.dp))
    if(hiddenApps.isEmpty()) Text("Gizlenmiş uygulama yok.",color=SoftText,fontSize=12.sp)
    else hiddenApps.forEach { app ->
     Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
      Image(app.icon.asImageBitmap(),app.name,Modifier.size(34.dp).clip(RoundedCornerShape(9.dp)))
      Text(app.name,color=Color.White,fontSize=13.sp,modifier=Modifier.weight(1f).padding(start=10.dp))
      Text("Geri göster",color=Violet,fontSize=12.sp,modifier=Modifier.clickable{onUnhide(app)}.padding(8.dp))
     }
    }
   }
  }
  Surface(color=Panel,shape=RoundedCornerShape(22.dp),modifier=Modifier.fillMaxWidth()) {
   Column(Modifier.padding(18.dp)) {
    Text("CİHAZ",color=Violet,fontSize=11.sp,fontWeight=FontWeight.Bold,letterSpacing=1.5.sp)
    Row(Modifier.fillMaxWidth().clickable{onOpenSystemSettings()}.padding(vertical=12.dp),verticalAlignment=Alignment.CenterVertically) {
     Icon(Icons.Rounded.Settings,null,tint=Violet)
     Column(Modifier.weight(1f).padding(start=12.dp)) {
      Text("Android sistem ayarları",color=Color.White,fontSize=14.sp)
      Text("Bağlantı, pil, ekran ve güvenlik ayarlarını aç",color=SoftText,fontSize=11.sp)
     }
     Icon(Icons.Rounded.ChevronRight,null,tint=SoftText)
    }
   }
  }
  Surface(color=Panel,shape=RoundedCornerShape(22.dp),modifier=Modifier.fillMaxWidth()) {
   Column(Modifier.padding(18.dp)) {
    Text("CEZEL OS EXPERIENCE",color=Color.White,fontWeight=FontWeight.SemiBold)
    Text("Sürüm 0.2.0.0 • Android üzerinde geliştirilen CEZEL sistem arayüzü",color=SoftText,fontSize=11.sp,modifier=Modifier.padding(top=6.dp))
   }
  }
 }
}

@Composable
private fun ControlCenterPage(
    onOpenPanel: (String) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenNotifications: () -> Unit
) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = 8.dp, bottom = 22.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text("Kontrol Merkezi", color = Color.White, fontSize = 27.sp, fontWeight = FontWeight.SemiBold)
        Text("Cihazın temel sistem panellerine CEZEL üzerinden eriş.", color = SoftText, fontSize = 12.sp)
        Surface(color = Panel, shape = RoundedCornerShape(22.dp), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(18.dp)) {
                Text("BAĞLANTI", color = Violet, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
                Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ControlTile("Wi-Fi ve ağ", "Bağlantıları yönet", Icons.Rounded.Wifi, Modifier.weight(1f)) {
                        onOpenPanel(android.provider.Settings.ACTION_WIFI_SETTINGS)
                    }
                    ControlTile("Bluetooth", "Kablosuz cihazlar", Icons.Rounded.Bluetooth, Modifier.weight(1f)) {
                        onOpenPanel(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS)
                    }
                }
            }
        }
        Surface(color = Panel, shape = RoundedCornerShape(22.dp), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(18.dp)) {
                Text("CİHAZ", color = Violet, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
                Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ControlTile("Ekran", "Parlaklık ve görünüm", Icons.Rounded.Brightness6, Modifier.weight(1f)) {
                        onOpenPanel(android.provider.Settings.ACTION_DISPLAY_SETTINGS)
                    }
                    ControlTile("Ses", "Zil ve ses düzeyleri", Icons.Rounded.VolumeUp, Modifier.weight(1f)) {
                        onOpenPanel(android.provider.Settings.ACTION_SOUND_SETTINGS)
                    }
                }
                Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ControlTile("Pil", "Güç ve tasarruf", Icons.Rounded.BatteryChargingFull, Modifier.weight(1f)) {
                        onOpenPanel(android.provider.Settings.ACTION_BATTERY_SAVER_SETTINGS)
                    }
                    ControlTile("Konum", "Konum servisleri", Icons.Rounded.LocationOn, Modifier.weight(1f)) {
                        onOpenPanel(android.provider.Settings.ACTION_LOCATION_SOURCE_SETTINGS)
                    }
                }
            }
        }
        Surface(color = Panel, shape = RoundedCornerShape(22.dp), modifier = Modifier.fillMaxWidth()) {
            Row(
                Modifier.fillMaxWidth().clickable { onOpenNotifications() }.padding(18.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Rounded.NotificationsNone, null, tint = Violet, modifier = Modifier.size(24.dp))
                Column(Modifier.weight(1f).padding(start = 13.dp)) {
                    Text("Bildirim merkezi", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                    Text("Bildirim erişimini etkinleştir ve bildirimlerini görüntüle", color = SoftText, fontSize = 11.sp)
                }
                Icon(Icons.Rounded.ChevronRight, null, tint = SoftText)
            }
        }
        Surface(color = Panel, shape = RoundedCornerShape(22.dp), modifier = Modifier.fillMaxWidth()) {
            Row(
                Modifier.fillMaxWidth().clickable { onOpenSettings() }.padding(18.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Rounded.Tune, null, tint = Violet, modifier = Modifier.size(24.dp))
                Column(Modifier.weight(1f).padding(start = 13.dp)) {
                    Text("CEZEL arayüz ayarları", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                    Text("Ana ekran, simgeler ve kişiselleştirme", color = SoftText, fontSize = 11.sp)
                }
                Icon(Icons.Rounded.ChevronRight, null, tint = SoftText)
            }
        }
        Text(
            "Bilgi: Bu kısayollar Android'in kendi sistem panellerini açar. Sistem izinleri olmadan Wi-Fi, Bluetooth veya diğer korumalı anahtarları doğrudan değiştirmez.",
            color = SoftText, fontSize = 10.sp, lineHeight = 15.sp,
            modifier = Modifier.padding(horizontal = 3.dp)
        )
    }
}

@Composable
private fun ControlTile(
    title: String,
    subtitle: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        modifier = modifier.height(112.dp).clickable { onClick() },
        color = Color(0xFF201B32),
        shape = RoundedCornerShape(17.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, Color.White.copy(alpha = .06f))
    ) {
        Column(Modifier.padding(13.dp), verticalArrangement = Arrangement.SpaceBetween) {
            Icon(icon, null, tint = Violet, modifier = Modifier.size(22.dp))
            Column {
                Text(title, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Text(subtitle, color = SoftText, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun NotificationCenterPage(onOpenAccessSettings: () -> Unit) {
    val context = LocalContext.current
    val notifications by CezelNotificationStore.notifications.collectAsState()
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = 8.dp, bottom = 22.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Bildirim Merkezi", color = Color.White, fontSize = 27.sp, fontWeight = FontWeight.SemiBold)
                Text("${notifications.size} etkin bildirim", color = SoftText, fontSize = 12.sp)
            }
            if (notifications.isNotEmpty()) {
                TextButton(onClick = { CezelNotificationStore.dismissAll() }) {
                    Text("Tümünü temizle", color = Violet, fontSize = 11.sp)
                }
            }
        }
        Surface(color = Panel, shape = RoundedCornerShape(20.dp), modifier = Modifier.fillMaxWidth()) {
            Row(
                Modifier.fillMaxWidth().clickable { onOpenAccessSettings() }.padding(16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Rounded.NotificationsActive, null, tint = Violet, modifier = Modifier.size(23.dp))
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    Text("Bildirim erişimini yönet", color = Color.White, fontSize = 14.sp)
                    Text("Android ayarlarından CEZEL'e izin ver", color = SoftText, fontSize = 11.sp)
                }
                Icon(Icons.Rounded.ChevronRight, null, tint = SoftText)
            }
        }
        if (notifications.isEmpty()) {
            Surface(color = Panel, shape = RoundedCornerShape(22.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().padding(vertical = 34.dp, horizontal = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Rounded.NotificationsOff, null, tint = Violet, modifier = Modifier.size(34.dp))
                    Text("Henüz bildirim yok", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 12.dp))
                    Text("Erişim izni verildiğinde yeni bildirimler burada görünür.", color = SoftText, fontSize = 11.sp, modifier = Modifier.padding(top = 5.dp))
                }
            }
        } else {
            notifications.forEach { item ->
                Surface(
                    color = Panel,
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier.fillMaxWidth().clickable {
                        try {
                            item.contentIntent?.send()
                                ?: context.packageManager.getLaunchIntentForPackage(item.packageName)?.let { context.startActivity(it) }
                        } catch (_: Exception) {
                            android.widget.Toast.makeText(context, "Bildirim açılamadı.", android.widget.Toast.LENGTH_SHORT).show()
                        }
                    }
                ) {
                    Column(Modifier.padding(15.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(item.appName, color = Violet, fontSize = 10.sp, modifier = Modifier.weight(1f), maxLines = 1)
                            Text(
                                SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(item.postedAt)),
                                color = SoftText, fontSize = 10.sp
                            )
                            IconButton(onClick = { CezelNotificationStore.dismiss(item.key) }, modifier = Modifier.size(30.dp)) {
                                Icon(Icons.Rounded.Close, "Bildirimi temizle", tint = SoftText, modifier = Modifier.size(16.dp))
                            }
                        }
                        Text(item.title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        if (item.message.isNotBlank()) Text(item.message, color = SoftText, fontSize = 12.sp, lineHeight = 17.sp)
                        Text("Açmak için dokun", color = Violet.copy(alpha = .85f), fontSize = 10.sp, modifier = Modifier.padding(top = 3.dp))
                    }
                }
            }
        }
        Text("Bildirim içeriği yalnızca Android ayarlarından bildirim erişimini sen etkinleştirdiğinde CEZEL'e aktarılır.", color = SoftText, fontSize = 10.sp, lineHeight = 15.sp)
    }
}

@Composable
private fun SettingSwitch(title:String,description:String,checked:Boolean,onCheckedChange:(Boolean)->Unit) {
 Row(Modifier.fillMaxWidth().padding(vertical=10.dp),verticalAlignment=Alignment.CenterVertically) {
  Column(Modifier.weight(1f).padding(end=12.dp)) {
   Text(title,color=Color.White,fontSize=14.sp)
   Text(description,color=SoftText,fontSize=11.sp,lineHeight=15.sp)
  }
  Switch(checked=checked,onCheckedChange=onCheckedChange)
 }
}
