package com.karrar.gitbuilder

import android.app.DownloadManager
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.provider.OpenableColumns
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.*
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.*
import java.util.zip.ZipInputStream

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        GitHub.token = getPreferences(0).getString("token", "")!!
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) { App() }
            }
        }
    }

    private fun fileName(u: Uri) = contentResolver.query(u, null, null, null, null)!!.use {
        it.moveToFirst(); it.getString(it.getColumnIndexOrThrow(OpenableColumns.DISPLAY_NAME))
    }

    /** zip -> its files (common root folder removed), otherwise the single file */
    private fun read(u: Uri): Map<String, ByteArray> {
        val name = fileName(u)
        val input = contentResolver.openInputStream(u)!!
        if (!name.endsWith(".zip", true)) return mapOf(name to input.use { it.readBytes() })
        val out = mutableMapOf<String, ByteArray>()
        ZipInputStream(input).use { z ->
            generateSequence { z.nextEntry }.filter { !it.isDirectory }.forEach { out[it.name] = z.readBytes() }
        }
        val root = out.keys.firstOrNull()?.substringBefore('/', "") ?: ""
        val strip = root.isNotEmpty() && root !in listOf("app", "lib") && out.keys.all { it.startsWith("$root/") }
        return out.mapKeys { if (strip) it.key.removePrefix("$root/") else it.key }
    }

    @Composable
    fun App() {
        var tab by remember { mutableIntStateOf(if (GitHub.token.isEmpty()) 2 else 0) }
        var msg by remember { mutableStateOf("") }
        var busy by remember { mutableStateOf(false) }
        val scope = rememberCoroutineScope()
        fun run(work: suspend CoroutineScope.() -> Unit) {
            if (busy) return
            scope.launch {
                busy = true
                try { work() } catch (e: Exception) { msg = "خطأ: ${e.message}" }
                busy = false
            }
        }
        suspend fun <T> io(f: () -> T) = withContext(Dispatchers.IO) { f() }
        val workflow = { assets.open("build.yml").readBytes() }

        var name by remember { mutableStateOf("") }
        var lang by remember { mutableStateOf("Kotlin") }
        var repos by remember { mutableStateOf(listOf<Repo>()) }
        var selected by remember { mutableStateOf<Repo?>(null) }
        var clientId by remember { mutableStateOf(getPreferences(0).getString("client", "")!!) }
        var userCode by remember { mutableStateOf("") }
        val clipboard = LocalClipboardManager.current

        fun newProject(files: () -> Map<String, ByteArray>) = run {
            require(name.matches(Regex("[A-Za-z][A-Za-z0-9_-]*"))) { "الاسم بالإنكليزي وبدون فراغات" }
            msg = "جاي ينرفع..."
            io {
                val content = files()
                val r = GitHub.create(name, lang)
                GitHub.commit(r, content + (".github/workflows/build.yml" to workflow()), "first build")
            }
            msg = "تم ✅ البناء بدأ، تابعه من تبويب تطبيقاتي"
        }

        val importer = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { u ->
            if (u != null) newProject {
                val files = read(u)
                // a single html page becomes a full app
                if (lang == "HTML" && files.keys.none { it.startsWith("app/") })
                    template("HTML", name, "com.karrar.a" + name.lowercase().replace("-", "_")) +
                        files.mapKeys { "app/src/main/assets/" + if (files.size == 1) "index.html" else it.key }
                else files
            }
        }
        val updater = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { u ->
            val r = selected
            if (u != null && r != null) run {
                msg = "جاي يتحدث..."
                io {
                    var files = read(u)
                    if (!fileName(u).endsWith(".zip", true)) {
                        val file = files.keys.first()
                        val found = GitHub.paths(r).filter { it.substringAfterLast('/') == file }
                        require(found.size == 1) { "ما لكيت ملف واحد باسم $file، ارفعه ZIP بمساره" }
                        files = mapOf(found[0] to files.values.first())
                    }
                    GitHub.commit(r, files + (".github/workflows/build.yml" to workflow()), "update")
                }
                msg = "تم التحديث ✅ انتظر البناء وبعدين نزّل"
            }
        }

        if (userCode.isNotEmpty()) {
            BackHandler { userCode = "" }
            Column(Modifier.fillMaxSize().systemBarsPadding()) {
                Text("الصق هذا الرمز (انتسخ): $userCode", Modifier.padding(16.dp))
                AndroidView({ c ->
                    WebView(c).apply {
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        webViewClient = WebViewClient()
                        loadUrl("https://github.com/login/device")
                    }
                }, Modifier.fillMaxSize())
            }
            return
        }

        Scaffold(bottomBar = {
            NavigationBar {
                listOf("➕" to "إنشاء", "📦" to "تطبيقاتي", "⚙️" to "الإعدادات").forEachIndexed { i, t ->
                    NavigationBarItem(tab == i, { tab = i; msg = "" }, { Text(t.first) }, label = { Text(t.second) })
                }
            }
        }) { pad ->
            Column(Modifier.padding(pad).padding(16.dp).fillMaxSize().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (msg.isNotEmpty()) Text(msg, color = MaterialTheme.colorScheme.primary)
                val wide = Modifier.fillMaxWidth()
                when (tab) {
                    0 -> {
                        OutlinedTextField(name, { name = it.trim() }, wide, label = { Text("اسم التطبيق (إنكليزي)") })
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            LANGS.forEach { FilterChip(lang == it, { lang = it }, { Text(it) }) }
                        }
                        Button({ newProject { template(lang, name, "com.karrar.a" + name.lowercase().replace("-", "_")) } }, wide) { Text("إنشاء تطبيق جديد") }
                        OutlinedButton({ importer.launch("*/*") }, wide) { Text("إستيراد ملفات (ZIP أو HTML)") }
                    }
                    1 -> {
                        Button({ selected = null; run { repos = io { GitHub.repos() } } }, wide) { Text("🔄 عرض التطبيقات") }
                        repos.forEach { r ->
                            Card({ selected = r; run { msg = r.name + ": " + io { GitHub.status(r) } } }, wide) {
                                Text("${r.name}  •  ${r.lang}", Modifier.padding(16.dp))
                            }
                            if (selected?.full == r.full) {
                                Button({ updater.launch("*/*") }, wide) { Text("⬆️ تحديث بملف") }
                                OutlinedButton({
                                    clipboard.setText(AnnotatedString("عدّل تطبيقي (${r.lang}). رجعلي كل ملف معدل كامل بنفس اسمه، وإذا أكثر من ملف اذكر مساره حتى أضغطهن ZIP. المطلوب: "))
                                    msg = "انتسخ الطلب، الصقه بالذكاء وكمّله"
                                }, wide) { Text("📋 نسخ طلب للذكاء") }
                                OutlinedButton({ run {
                                    val url = io { GitHub.apkUrl(r) }
                                    getSystemService(DownloadManager::class.java).enqueue(
                                        DownloadManager.Request(Uri.parse(url)).setTitle("${r.name}.apk")
                                            .setMimeType("application/vnd.android.package-archive")
                                            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                                            .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, "${r.name}.apk"))
                                    msg = "جاي ينزل، اضغط الإشعار حتى تثبته"
                                } }, wide) { Text("⬇️ تنزيل آخر APK") }
                            }
                        }
                    }
                    else -> {
                        OutlinedTextField(clientId, { clientId = it.trim() }, wide, label = { Text("OAuth Client ID") })
                        Button({ run {
                            getPreferences(0).edit().putString("client", clientId).apply()
                            val d = io { GitHub.token = ""; GitHub.deviceCode(clientId) }
                            userCode = d.getString("user_code")
                            clipboard.setText(AnnotatedString(userCode))
                            var wait = d.getLong("interval")
                            val end = System.currentTimeMillis() + d.getLong("expires_in") * 1000
                            while (System.currentTimeMillis() < end) {
                                delay((wait + 1) * 1000)
                                val p = try { io { GitHub.poll(clientId, d.getString("device_code")) } }
                                    catch (e: java.io.IOException) { continue }
                                if (p.has("access_token")) {
                                    GitHub.token = p.getString("access_token")
                                    getPreferences(0).edit().putString("token", GitHub.token).apply()
                                    userCode = ""
                                    msg = "تم الربط ✅ " + io { GitHub.user() }
                                    break
                                }
                                when (p.optString("error")) {
                                    "slow_down" -> wait += 5
                                    "authorization_pending" -> {}
                                    else -> { userCode = ""; error(p.optString("error")) }
                                }
                            }
                        } }, wide) { Text("🔗 ربط بحساب GitHub") }
                        if (GitHub.token.isNotEmpty()) TextButton({
                            GitHub.token = ""
                            getPreferences(0).edit().remove("token").apply()
                            msg = "انفصل الحساب"
                        }) { Text("فصل الحساب") }
                    }
                }
            }
        }
    }
}