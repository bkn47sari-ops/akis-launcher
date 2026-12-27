package com.cezel.launcher

import android.content.Intent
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
    val prefs = remember { context.getSharedPreferences("cezel_launcher", android.content.Context.MODE_PRIVATE) }
    var showLabels by remember { mutableStateOf(prefs.getBoolean("show_labels", true)) }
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

    LaunchedEffect(Unit) {
        loadApps()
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
                        "widgets" -> WidgetPage(clock)
                        "settings" -> SettingsPage(showLabels, { showLabels = it; prefs.edit().putBoolean("show_labels", it).apply() }, iconSize, { iconSize = it; prefs.edit().putInt("icon_size", it.toInt()).apply() }, apps.filter { hiddenApps.contains(it.packageName) }, ::toggleHidden, { wallpaperPicker.launch(arrayOf("image/*")) }, { wallpaperUri = null; prefs.edit().remove("wallpaper_uri").apply() })
                        else -> HomePage(clock, apps.filterNot { hiddenApps.contains(it.packageName) }, showLabels, iconSize, favorites, favoriteOrder, ::moveFavorite, ::toggleFavorite, wallpaper, { launchApp(context, it) }, { page = it })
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
    date: Date, apps: List<AppEntry>, showLabels: Boolean, iconSize: Float, favorites: Set<String>,
    favoriteOrder: List<String>, onMoveFavorite: (String, Int) -> Unit, onRemoveFavorite: (AppEntry) -> Unit,
    wallpaper: android.graphics.Bitmap?, onLaunch: (AppEntry) -> Unit, onNavigate: (String) -> Unit
) {
    var editing by remember { mutableStateOf(false) }
    val time = remember(date) { SimpleDateFormat("HH:mm", Locale.getDefault()).format(date) }
    val day = remember(date) { SimpleDateFormat("EEEE, d MMMM", Locale("tr")).format(date) }
    Box(Modifier.fillMaxSize()) {
        if (wallpaper != null) {
            Image(bitmap = wallpaper.asImageBitmap(), contentDescription = "Duvar kağıdı", contentScale = androidx.compose.ui.layout.ContentScale.Crop, modifier = Modifier.fillMaxSize())
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .48f)))
        }
        Column(Modifier.fillMaxSize().padding(top = 8.dp, bottom = 22.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Column {
                Text("CEZEL", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold, letterSpacing = 4.sp)
                Text("Daha fazlası için.", color = SoftText, fontSize = 11.sp)
            }
            Surface(
                modifier = Modifier.clip(CircleShape).clickable { onNavigate("settings") },
                shape = CircleShape, color = Violet.copy(alpha = .15f)
            ) {
                Icon(Icons.Rounded.Settings, "Ayarlar", tint = Violet, modifier = Modifier.padding(11.dp).size(20.dp))
            }
        }
        Spacer(Modifier.height(4.dp))
        Column {
            Text(day.replaceFirstChar { it.uppercase() }, color = SoftText, fontSize = 14.sp)
            Text(time, color = Color.White, fontSize = 68.sp, fontWeight = FontWeight.Light, letterSpacing = (-3).sp)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("Sık kullanılanlar", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (editing) "Bitti" else "Düzenle", color = Violet, fontSize = 12.sp,
                    modifier = Modifier.clickable { editing = !editing }.padding(end = 12.dp))
                Text("Tümünü gör  ›", color = Violet, fontSize = 12.sp, modifier = Modifier.clickable { onNavigate("apps") })
            }
        }
        val favoriteApps = apps.filter { favorites.contains(it.packageName) }
            .sortedBy { favoriteOrder.indexOf(it.packageName).let { index -> if (index < 0) Int.MAX_VALUE else index } }.take(8)
        if (favoriteApps.isNotEmpty()) {
            if (editing) {
                Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    favoriteApps.forEachIndexed { index, app ->
                        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Panel).padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            androidx.compose.foundation.Image(app.icon.asImageBitmap(), app.name, Modifier.size(34.dp).clip(RoundedCornerShape(9.dp)))
                            Text(app.name, color = Color.White, fontSize = 12.sp, modifier = Modifier.weight(1f).padding(start = 10.dp), maxLines = 1)
                            IconButton(onClick = { onMoveFavorite(app.packageName, -1) }, enabled = index > 0) {
                                Icon(Icons.Rounded.KeyboardArrowUp, "Yukarı taşı", tint = if (index > 0) Violet else SoftText.copy(alpha = .3f))
                            }
                            IconButton(onClick = { onMoveFavorite(app.packageName, 1) }, enabled = index < favoriteApps.lastIndex) {
                                Icon(Icons.Rounded.KeyboardArrowDown, "Aşağı taşı", tint = if (index < favoriteApps.lastIndex) Violet else SoftText.copy(alpha = .3f))
                            }
                            IconButton(onClick = { onRemoveFavorite(app) }) {
                                Icon(Icons.Rounded.Close, "Favorilerden çıkar", tint = SoftText)
                            }
                        }
                    }
                }
            } else {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                    favoriteApps.take(4).forEach { AppIcon(it, showLabels, iconSize, onLaunch) }
                }
            }
        } else {
            Text("Favori eklemek için uygulama listesindeki yıldız simgesini kullan.", color = SoftText, fontSize = 12.sp)
        }
        Surface(
            modifier = Modifier.fillMaxWidth().clickable { onNavigate("apps") },
            color = Color(0xCC1B172B), shape = RoundedCornerShape(22.dp),
            border = androidx.compose.foundation.BorderStroke(1.dp, Violet.copy(alpha = .25f))
        ) {
            Row(Modifier.padding(horizontal = 17.dp, vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Search, null, tint = Violet)
                Spacer(Modifier.width(12.dp))
                Text("Uygulama ara…", color = SoftText, modifier = Modifier.weight(1f), fontSize = 14.sp)
                Icon(Icons.Rounded.ArrowForward, null, tint = SoftText)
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
private fun WidgetPage(date: Date) {
    val time = SimpleDateFormat("HH:mm", Locale.getDefault()).format(date)
    val day = SimpleDateFormat("EEEE, d MMMM", Locale("tr")).format(date)
    Column(Modifier.fillMaxSize().padding(top = 8.dp, bottom = 22.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text("Widget'lar", color = Color.White, fontSize = 27.sp, fontWeight = FontWeight.SemiBold)
        Surface(color = Panel, shape = RoundedCornerShape(26.dp), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(22.dp)) {
                Text(time, color = Color.White, fontSize = 48.sp, fontWeight = FontWeight.Light)
                Text(day.replaceFirstChar { it.uppercase() }, color = SoftText)
                Spacer(Modifier.height(18.dp))
                Text("CEZEL • Zaman widget'ı", color = Violet, fontSize = 12.sp)
            }
        }
        Text("Widget alanı", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
        Text("Bu bölüm sonraki sürümlerde sistem widget'larını ve yeniden boyutlandırılabilir kartları destekleyecek.", color = SoftText, fontSize = 13.sp, lineHeight = 20.sp)
    }
}

@Composable
private fun SettingsPage(showLabels: Boolean, onLabels: (Boolean) -> Unit, iconSize: Float, onIconSize: (Float) -> Unit, hiddenApps: List<AppEntry>, onUnhide: (AppEntry) -> Unit, onChooseWallpaper: () -> Unit, onClearWallpaper: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(top = 8.dp, bottom = 116.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        Text("Ayarlar", color = Color.White, fontSize = 27.sp, fontWeight = FontWeight.SemiBold)
        Surface(color = Panel, shape = RoundedCornerShape(22.dp), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(18.dp)) {
                Text("Görünüm", color = Violet, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Uygulama isimleri", color = Color.White, fontSize = 14.sp)
                        Text("Ana ekranda ikonların altında göster", color = SoftText, fontSize = 11.sp)
                    }
                    Switch(checked = showLabels, onCheckedChange = onLabels)
                }
                Divider(color = Color.White.copy(alpha = .08f), modifier = Modifier.padding(vertical = 14.dp))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Simge boyutu", color = Color.White, fontSize = 14.sp)
                        Text("${iconSize.toInt()} dp", color = SoftText, fontSize = 11.sp)
                    }
                    Text("A", color = Violet, fontSize = 20.sp)
                }
                Slider(value = iconSize, onValueChange = onIconSize, valueRange = 40f..68f, steps = 6)
                Divider(color = Color.White.copy(alpha = .08f), modifier = Modifier.padding(vertical = 14.dp))
                Text("Duvar kağıdı", color = Color.White, fontSize = 14.sp)
                Text("Galeriden kendi görselini seç", color = SoftText, fontSize = 11.sp, modifier = Modifier.padding(top = 3.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 10.dp)) {
                    Button(onClick = onChooseWallpaper, colors = ButtonDefaults.buttonColors(containerColor = Violet)) { Text("Fotoğraf seç") }
                    OutlinedButton(onClick = onClearWallpaper) { Text("Sıfırla") }
                }
            }
        }
        if (hiddenApps.isNotEmpty()) {
            Surface(color = Panel, shape = RoundedCornerShape(22.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Gizlenen uygulamalar", color = Violet, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    hiddenApps.forEach { app ->
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            androidx.compose.foundation.Image(app.icon.asImageBitmap(), app.name, Modifier.size(32.dp).clip(RoundedCornerShape(9.dp)))
                            Text(app.name, color = Color.White, fontSize = 13.sp, modifier = Modifier.weight(1f).padding(start = 10.dp))
                            Text("Geri göster", color = Violet, fontSize = 12.sp, modifier = Modifier.clickable { onUnhide(app) }.padding(8.dp))
                        }
                    }
                }
            }
        }
        Surface(color = Panel, shape = RoundedCornerShape(22.dp), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(18.dp)) {
                Text("CEZEL Launcher", color = Color.White, fontWeight = FontWeight.SemiBold)
                Text("Sürüm 0.1.0 • İlk geliştirme sürümü", color = SoftText, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
            }
        }
    }
}
