package app.materialtube

import android.Manifest
import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import android.app.Activity
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

const val SOURCE_URL = "https://github.com/darkmasksss/MaterialTube"
const val TELEGRAM_URL = "https://t.me/MaterialTube"

fun openUrl(ctx: Context, url: String) = ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))

fun versionOf(ctx: Context): String = ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: "0"

object Cfg {
    private lateinit var p: SharedPreferences
    var theme by mutableIntStateOf(0); private set
    var dynamic by mutableStateOf(true); private set
    var quality by mutableIntStateOf(720); private set
    var lang by mutableStateOf(""); private set
    var notify by mutableStateOf(false); private set
    var audioLang by mutableStateOf(""); private set

    fun init(c: Context) {
        p = c.getSharedPreferences("cfg", Context.MODE_PRIVATE)
        theme = p.getInt("theme", 0)
        dynamic = p.getBoolean("dynamic", true)
        quality = p.getInt("quality", 720)
        lang = p.getString("lang", "") ?: ""
        notify = p.getBoolean("notify", false)
        audioLang = p.getString("alang", "") ?: ""
    }

    fun putTheme(v: Int) { theme = v; p.edit().putInt("theme", v).apply() }
    fun putDynamic(v: Boolean) { dynamic = v; p.edit().putBoolean("dynamic", v).apply() }
    fun putQuality(v: Int) { quality = v; p.edit().putInt("quality", v).apply() }
    fun putNotify(v: Boolean) { notify = v; p.edit().putBoolean("notify", v).apply() }
    fun putAudioLang(v: String) { audioLang = v; p.edit().putString("alang", v).apply() }
    fun putLang(v: String) { lang = v; p.edit().putString("lang", v).apply() }
}

@Composable
fun PageBar(title: String, onBack: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onBack) { Icon(Icons.Default.ArrowBack, str(R.string.back)) }
        Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
    }
}

@Composable
fun Section(title: String) {
    Text(title, Modifier.padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 8.dp),
        style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
}

@Composable
fun ChipRow(options: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEachIndexed { i, s -> FilterChip(selected == i, { onSelect(i) }, { Text(s) }, shape = CircleShape) }
    }
}

@Composable
fun SwitchRow(title: String, sub: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    ListItem(
        { Text(title) }, Modifier.clickable { onChange(!checked) },
        supportingContent = { Text(sub) },
        trailingContent = { Switch(checked, onChange) }
    )
}

@Composable
fun SettingsScreen(prefs: SharedPreferences, onBack: () -> Unit, onAbout: () -> Unit, toast: (String) -> Unit) {
    val ctx = LocalContext.current
    val qualities = listOf(360, 480, 720, 1080)
    val langs = listOf("", "ru", "en")
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) { Cfg.putNotify(true); Notifier.schedule(ctx) } else toast(str(R.string.notify_denied))
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        PageBar(str(R.string.settings), onBack)
        Section(str(R.string.appearance))
        ChipRow(listOf(str(R.string.theme_system), str(R.string.theme_light), str(R.string.theme_dark)), Cfg.theme) { Cfg.putTheme(it) }
        if (Build.VERSION.SDK_INT >= 31) SwitchRow(str(R.string.dynamic_colors), str(R.string.dynamic_colors_sub), Cfg.dynamic) { Cfg.putDynamic(it) }
        Section(str(R.string.language))
        ChipRow(listOf(str(R.string.lang_system), "Русский", "English"), langs.indexOf(Cfg.lang).coerceAtLeast(0)) {
            if (langs[it] != Cfg.lang) {
                Cfg.putLang(langs[it])
                (ctx as? Activity)?.recreate()
            }
        }
        Section(str(R.string.playback))
        Text(str(R.string.default_quality), Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
        ChipRow(qualities.map { "${it}p" }, qualities.indexOf(Cfg.quality).coerceAtLeast(0)) { Cfg.putQuality(qualities[it]) }
        Section(str(R.string.notifications))
        SwitchRow(str(R.string.notify_title), str(R.string.notify_sub), Cfg.notify) { on ->
            when {
                !on -> { Cfg.putNotify(false); Notifier.cancel(ctx) }
                Notifier.canPost(ctx) -> { Cfg.putNotify(true); Notifier.schedule(ctx) }
                else -> notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        Section(str(R.string.data))
        ListItem({ Text(str(R.string.clear_history)) }, Modifier.clickable { Local.clearHistory(); toast(str(R.string.history_cleared)) })
        ListItem({ Text(str(R.string.clear_search)) }, Modifier.clickable { prefs.save("h", emptyList()); toast(str(R.string.search_cleared)) })
        Section(str(R.string.app_section))
        ListItem({ Text(str(R.string.about)) }, Modifier.clickable { onAbout() },
            supportingContent = { Text(str(R.string.about_sub)) })
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
fun AboutScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val ver = remember { versionOf(ctx) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        PageBar(str(R.string.about), onBack)
        Column(Modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Image(painterResource(R.drawable.ic_avatar), null, Modifier.size(96.dp).clip(RoundedCornerShape(28.dp)))
            Text("MaterialTube", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Text(str(R.string.version_n, ver), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Section(str(R.string.info))
        ListItem({ Text(str(R.string.source_code)) }, Modifier.clickable { openUrl(ctx, SOURCE_URL) },
            supportingContent = { Text("github.com/darkmasksss/MaterialTube") })
        ListItem({ Text(str(R.string.telegram_channel)) }, Modifier.clickable { openUrl(ctx, TELEGRAM_URL) },
            supportingContent = { Text("t.me/MaterialTube") })
        ListItem({ Text(str(R.string.license)) }, supportingContent = { Text(str(R.string.license_value)) })
        ListItem({ Text(str(R.string.libraries)) }, supportingContent = { Text("NewPipeExtractor, Jetpack Compose, Media3 ExoPlayer, OkHttp, Coil") })
        Text(str(R.string.disclaimer),
            Modifier.padding(16.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(24.dp))
    }
}
