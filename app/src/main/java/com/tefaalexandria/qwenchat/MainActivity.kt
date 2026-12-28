package com.tefaalexandria.qwenchat

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.speech.RecognizerIntent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathData
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

/** Public repo shown on the About screen. */
internal const val REPO_URL = "https://github.com/tefaalexandria/q-unlimited"
internal const val RELEASES_API =
    "https://api.github.com/repos/tefaalexandria/q-unlimited/releases/latest"

private fun appVersion(context: android.content.Context): String = try {
    context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "؟"
} catch (e: Exception) {
    "؟"
}

private fun openUrl(context: android.content.Context, url: String) {
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    } catch (e: Exception) { /* no browser */ }
}


// ---- small stroke icons (ChatGPT-style outline), drawn locally ----
private fun strokeIcon(name: String, block: androidx.compose.ui.graphics.vector.PathBuilder.() -> Unit): ImageVector =
    ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
        path(
            fill = null,
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 1.8f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
            pathFillType = androidx.compose.ui.graphics.PathFillType.NonZero
        ) { block() }
    }.build()

private val IconMenu = strokeIcon("menu") {
    moveTo(4f, 7f); lineTo(20f, 7f)
    moveTo(4f, 12f); lineTo(20f, 12f)
    moveTo(4f, 17f); lineTo(20f, 17f)
}
private val IconCompose = strokeIcon("compose") {
    // square + pencil, like ChatGPT's new-chat icon
    moveTo(12f, 20f); lineTo(6f, 20f)
    arcTo(2f, 2f, 0f, false, true, 4f, 18f)
    lineTo(4f, 6f)
    arcTo(2f, 2f, 0f, false, true, 6f, 4f)
    lineTo(12f, 4f)
    moveTo(18.5f, 3.5f)
    lineTo(20.5f, 5.5f)
    lineTo(12f, 14f)
    lineTo(9f, 15f)
    lineTo(10f, 12f)
    close()
}
private val IconCopy = strokeIcon("copy") {
    moveTo(10f, 8f); lineTo(19f, 8f)
    arcTo(2f, 2f, 0f, false, true, 21f, 10f)
    lineTo(21f, 19f)
    arcTo(2f, 2f, 0f, false, true, 19f, 21f)
    lineTo(10f, 21f)
    arcTo(2f, 2f, 0f, false, true, 8f, 19f)
    lineTo(8f, 10f)
    arcTo(2f, 2f, 0f, false, true, 10f, 8f)
    close()
    moveTo(5f, 15f); lineTo(4f, 15f)
    arcTo(2f, 2f, 0f, false, true, 2f, 13f)
    lineTo(2f, 4f)
    arcTo(2f, 2f, 0f, false, true, 4f, 2f)
    lineTo(13f, 2f)
    arcTo(2f, 2f, 0f, false, true, 15f, 4f)
    lineTo(15f, 5f)
}
private val IconCheck = strokeIcon("check") {
    moveTo(4.5f, 12.5f); lineTo(10f, 18f); lineTo(19.5f, 6.5f)
}
private val IconDots = strokeIcon("dots") {
    moveTo(5f, 12f); lineTo(5.01f, 12f)
    moveTo(12f, 12f); lineTo(12.01f, 12f)
    moveTo(19f, 12f); lineTo(19.01f, 12f)
}
private val IconArchive = strokeIcon("archive") {
    moveTo(3f, 5f); lineTo(21f, 5f)
    moveTo(5f, 5f); lineTo(5f, 19f)
    arcTo(1f, 1f, 0f, false, false, 6f, 20f)
    lineTo(18f, 20f)
    arcTo(1f, 1f, 0f, false, false, 19f, 19f)
    lineTo(19f, 5f)
    moveTo(10f, 12f); lineTo(14f, 12f)
}
private val IconArrowUp: ImageVector =
    ImageVector.Builder("arrowUp", 24.dp, 24.dp, 24f, 24f).apply {
        path(fill = SolidColor(Color.Black)) {
            moveTo(12f, 4.5f)
            lineTo(19f, 11.5f); lineTo(17.6f, 12.9f); lineTo(13f, 8.3f)
            lineTo(13f, 19.5f); lineTo(11f, 19.5f); lineTo(11f, 8.3f)
            lineTo(6.4f, 12.9f); lineTo(5f, 11.5f)
            close()
        }
    }.build()

class MainActivity : ComponentActivity() {

    private lateinit var db: ChatDb

    private val notifPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ProviderKeys.attach(this)
        db = ChatDb(this)
        db.refreshConversations()

        // Restore: notification tap target, else last open conversation,
        // else most recent, else a fresh empty chat.
        val fromNotif = intent?.getLongExtra(ChatService.EXTRA_CONVERSATION_ID, -1L) ?: -1L
        val wantsNewChat = intent?.getBooleanExtra("new_chat", false) == true
        val restoreId = when {
            wantsNewChat -> null
            fromNotif > 0 && db.conversationExists(fromNotif) -> fromNotif
            db.savedCurrentConversationId()?.let { db.conversationExists(it) } == true ->
                db.savedCurrentConversationId()
            else -> ChatBus.conversations.value.firstOrNull { !it.archived }?.id
        }
        db.openConversation(restoreId)

        // Resume any pending request exactly as it was left.
        val pendingSince = db.pendingSince()
        if (db.pendingPrompt() != null && pendingSince > 0) {
            ChatBus.waitingSince.value = pendingSince
            ChatBus.waitingConversationId.value = db.pendingConversationId()
            if (!ChatBus.serviceRunning) ChatService.start(this)
        }

        // Restore the chosen look before the first frame.
        val prefs = getSharedPreferences("qwenchat", MODE_PRIVATE)
        ThemeBus.selected.value = prefs.getString("theme", "chatgpt") ?: "chatgpt"
        ThemeBus.darkMode.value = prefs.getString("dark_mode", "auto") ?: "auto"
        UiPrefs.fontScale.value = prefs.getFloat("font_scale", 1f)
        ServerBus.current.value = prefs.getString("server_host", "") ?: ""
        ModelBus.current.value = ModelPrefs.current(this)

        // One-time MIUI guidance if battery optimization still applies.
        val pm = getSystemService(PowerManager::class.java)
        if (!prefs.getBoolean("battery_help_shown", false) &&
            pm != null && !pm.isIgnoringBatteryOptimizations(packageName)
        ) {
            prefs.edit().putBoolean("battery_help_shown", true).apply()
            Toast.makeText(
                this,
                "عشان الرد ما يقفش في الخلفية: افتح القائمة > منع وقوف الرد في الخلفية (MIUI)",
                Toast.LENGTH_LONG
            ).show()
        }

        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(
                this, Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }

        setContent {
            val mode by ThemeBus.darkMode.collectAsState()
            val dark = when (mode) {
                "dark" -> true
                "light" -> false
                else -> isSystemInDarkTheme()
            }
            val themeId by ThemeBus.selected.collectAsState()
            val palette = paletteFor(themeId, dark)
            MaterialTheme(colorScheme = if (dark) darkColorScheme() else lightColorScheme()) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    Surface(modifier = Modifier.fillMaxSize(), color = palette.bg) {
                        var accepted by remember {
                            mutableStateOf(prefs.getBoolean("privacy_accepted", false))
                        }
                        if (accepted) {
                            ChatRoot(
                                palette, db,
                                onSend = { sendMessage(it) },
                                onRegenerate = { regenerate() }
                            )
                        } else {
                            PrivacyGate(palette) {
                                prefs.edit().putBoolean("privacy_accepted", true).apply()
                                accepted = true
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val id = intent.getLongExtra(ChatService.EXTRA_CONVERSATION_ID, -1L)
        if (id > 0 && db.conversationExists(id)) db.openConversation(id)
    }

    private fun sendMessage(text: String, addUserBubble: Boolean = true) {
        val trimmed = text.trim()
        if (trimmed.isEmpty() || ChatBus.waitingSince.value != 0L) return
        var convId = ChatBus.currentConversationId.value
        if (convId == null) {
            convId = db.createConversation()
            db.openConversation(convId)
        }
        // Sending in an archived conversation un-archives it.
        val conv = ChatBus.conversations.value.firstOrNull { it.id == convId }
        if (conv?.archived == true) db.setArchived(convId, false)

        // Context = last 2 exchanges of THIS conversation only, each
        // truncated. Stuffing 12 full messages slowed replies and ate
        // the model's context vs. the website (single question).
        val history = ChatBus.messages.value
            .filter { it.role == "user" || it.role == "assistant" }
            .let { list ->
                // Regenerating re-asks the same question: it is already the
                // last entry of the history, so do not repeat it.
                if (!addUserBubble && list.lastOrNull()?.role == "user") list.dropLast(1)
                else list
            }
            .takeLast(4)
        val instructions = getSharedPreferences("qwenchat", MODE_PRIVATE)
            .getString("instructions", "").orEmpty().trim()
        val prompt = buildString {
            if (instructions.isNotEmpty()) {
                append("تعليمات دائمة من صاحب التطبيق، اتبعها في كل رد:\n")
                append(instructions).append("\n\n")
            }
            if (history.isNotEmpty()) {
                append("دي محادثتنا اللي فاتت:\n")
                for (m in history) {
                    append(if (m.role == "user") "المستخدم: " else "المساعد: ")
                    append(m.text.take(1500)).append("\n")
                }
                append("\nالمستخدم: ").append(trimmed)
            } else {
                append(trimmed)
            }
        }
        if (addUserBubble) db.addMessage(convId, "user", trimmed)
        val now = System.currentTimeMillis()
        db.setPending(prompt, now, convId)
        ChatBus.waitingSince.value = now
        ChatBus.waitingConversationId.value = convId
        ChatService.start(this)
    }

    /** Re-asks the last question, replacing the reply that is already there. */
    private fun regenerate() {
        val convId = ChatBus.currentConversationId.value ?: return
        if (ChatBus.waitingSince.value != 0L) return
        val lastUser = db.lastUserText(convId) ?: return
        db.deleteLastAssistant(convId)
        sendMessage(lastUser, addUserBubble = false)
    }
}

@Composable
/** Shown once, before the chat UI, the first time the app opens. */
private fun PrivacyGate(palette: Palette, onAccept: () -> Unit) {
    val context = LocalContext.current
    Surface(modifier = Modifier.fillMaxSize(), color = palette.bg) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(24.dp),
            verticalArrangement = Arrangement.Center
        ) {
            Text(
                "سياسة الخصوصية",
                fontSize = 22.sp, fontWeight = FontWeight.Bold, color = palette.text
            )
            Spacer(Modifier.height(16.dp))
            Text(
                "تطبيق Qwen4 شات من تطوير أحمد توفيق — مكتب أحمد توفيق للمحاسبة.\n\n" +
                    "• الرسائل اللي بتكتبها بتتبعت لخدمة النموذج (Hugging Face) عشان تولّد الرد، ومش بتُستخدم لأي غرض تاني من المطور.\n" +
                    "• سجل المحادثات محفوظ على جهازك بس، وتقدر تحذف أي محادثة من جوه التطبيق.\n" +
                    "• التطبيق مش بيجمع بيانات شخصية، ومفيش إعلانات ولا مشتريات داخلية.\n" +
                    "• صلاحية الإشعارات بتُستخدم عشان تنبهك لما الرد يبقى جاهز والتطبيق شغال في الخلفية.\n" +
                    "• للاستفسار: ebnalex@gmail.com",
                fontSize = 14.sp, color = palette.text, lineHeight = 22.sp
            )
            Spacer(Modifier.height(20.dp))
            TextButton(onClick = { openUrl(context, REPO_URL) }) {
                Text("سياسة الخصوصية الكاملة على GitHub", color = palette.muted, fontSize = 13.sp)
            }
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(24.dp))
                    .background(palette.sendBg)
                    .clickable { onAccept() }
                    .padding(vertical = 14.dp),
                horizontalArrangement = Arrangement.Center
            ) {
                Text("موافق", color = palette.sendIcon, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

/** About screen: his logo, this build, how to reach him, and an in-app update. */
@Composable
private fun AboutDialog(palette: Palette, onClose: () -> Unit) {
    val context = LocalContext.current
    val version = remember { appVersion(context) }
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }

    fun check() {
        if (busy) return
        error = null
        status = "بيدوّر على تحديث…"
        busy = true
        scope.launch {
            val release = withContext(Dispatchers.IO) { Updater.latest() }
            if (release == null) {
                busy = false
                status = ""
                error = "مش قادر أوصل لجيت هاب. اتأكد من النت وجرّب تاني."
                return@launch
            }
            if (!Updater.isNewer(release.tag, version)) {
                busy = false
                status = "إنت على آخر نسخة ($version)."
                return@launch
            }
            val url = release.apkUrl
            if (url.isNullOrBlank()) {
                busy = false
                status = ""
                error = "النسخة ${release.tag} منشورة من غير ملف APK. جرّب تاني بعد شوية."
                return@launch
            }
            status = "فيه نسخة أحدث: ${release.tag} — بينزّل جوّه التطبيق…"
            withContext(Dispatchers.IO) {
                Updater.downloadAndInstall(
                    context, url, release.sha256,
                    onProgress = { pct ->
                        scope.launch { status = "بينزّل التحديث… $pct%" }
                    },
                    onDone = { failure ->
                        scope.launch {
                            busy = false
                            if (failure == null) {
                                status = "خلص التنزيل. كمّل من نافذة التثبيت."
                            } else {
                                status = ""
                                error = failure
                            }
                        }
                    }
                )
            }
        }
    }

    AlertDialog(
        onDismissRequest = onClose,
        containerColor = palette.drawerBg,
        title = { Text("عن التطبيق", color = palette.text) },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Image(
                    painter = painterResource(R.drawable.ic_launcher),
                    contentDescription = null,
                    modifier = Modifier
                        .size(84.dp)
                        .clip(RoundedCornerShape(20.dp))
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    "Q unlimited",
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    color = palette.text
                )
                Text("الإصدار $version", fontSize = 13.sp, color = palette.muted)
                Spacer(Modifier.height(14.dp))
                HorizontalDivider(color = palette.inputBorder)
                AboutRow(palette, "تصميم", "المحاسب القانوني أحمد توفيق")
                AboutRow(palette, "المكان", "الإسكندرية")
                AboutRow(palette, "موبايل", "01270180195") {
                    try {
                        context.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:01270180195")))
                    } catch (e: Exception) { /* no dialer */ }
                }
                AboutRow(palette, "الإيميل", "ebnalex@gmail.com") {
                    try {
                        context.startActivity(Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:ebnalex@gmail.com")))
                    } catch (e: Exception) { /* no mail app */ }
                }
                AboutRow(palette, "GitHub", "tefaalexandria/q-unlimited") {
                    openUrl(context, REPO_URL)
                }
                if (status.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    Text(status, color = palette.muted, fontSize = 12.sp)
                }
                error?.let {
                    Spacer(Modifier.height(10.dp))
                    Text(it, color = palette.error, fontSize = 12.sp)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { check() }, enabled = !busy) {
                Text(if (busy) "بيدوّر…" else "ابحث عن تحديث", color = palette.text)
            }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("تم", color = palette.muted) } }
    )
}

/** One line of the About card: label on one side, value on the other. */
@Composable
private fun AboutRow(
    palette: Palette,
    label: String,
    value: String,
    onClick: (() -> Unit)? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable { onClick() } else Modifier)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, fontSize = 12.sp, color = palette.muted)
        Spacer(Modifier.weight(1f))
        Text(
            value,
            fontSize = 12.sp,
            color = if (onClick != null) palette.accent else palette.text,
            fontWeight = if (onClick != null) FontWeight.Bold else FontWeight.Normal
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
/** Pick the look of the app; the choice is kept across launches. */
/** Three text sizes, enough to matter without a slider. */
@Composable
private fun FontDialog(
    palette: Palette,
    current: Float,
    onPick: (Float) -> Unit,
    onClose: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onClose,
        containerColor = palette.drawerBg,
        title = { Text("حجم الخط", color = palette.text) },
        text = {
            Column {
                listOf(
                    0.85f to "صغير",
                    1f to "عادي",
                    1.2f to "كبير"
                ).forEach { (scale, label) ->
                    val selected = kotlin.math.abs(scale - current) < 0.01f
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (selected) palette.selectedRow else Color.Transparent)
                            .clickable { onPick(scale) }
                            .padding(horizontal = 12.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            label, color = palette.text,
                            fontSize = (16 * scale).sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
                        )
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("تم") } }
    )
}

/** Finds a word across every saved conversation and jumps to it. */
@Composable
private fun SearchDialog(
    palette: Palette,
    db: ChatDb,
    onOpen: (Long) -> Unit,
    onClose: () -> Unit
) {
    var query by remember { mutableStateOf("") }
    val hits = remember(query) {
        if (query.trim().length < 2) emptyList() else db.searchMessages(query)
    }
    AlertDialog(
        onDismissRequest = onClose,
        containerColor = palette.drawerBg,
        title = { Text("بحث في المحادثات", color = palette.text) },
        text = {
            Column {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    textStyle = TextStyle(color = palette.text, fontSize = 14.sp),
                    placeholder = { Text("اكتب كلمة…", color = palette.muted, fontSize = 14.sp) }
                )
                Spacer(Modifier.height(10.dp))
                if (query.trim().length >= 2 && hits.isEmpty()) {
                    Text("مفيش نتايج.", color = palette.muted, fontSize = 13.sp)
                }
                LazyColumn(modifier = Modifier.heightIn(max = 320.dp)) {
                    items(hits, key = { it.conversationId.toString() + it.ts }) { hit ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { onOpen(hit.conversationId) }
                                .padding(vertical = 8.dp, horizontal = 6.dp)
                        ) {
                            Text(
                                hit.conversationTitle, color = palette.text,
                                fontSize = 13.sp, fontWeight = FontWeight.Bold,
                                maxLines = 1, overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                hit.text.replace("\n", " "), color = palette.muted,
                                fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("إغلاق") } }
    )
}

/**
 * Keys for the providers that need one. Typed by the user, stored encrypted,
 * and only ever sent to the provider they belong to.
 */
@Composable
private fun ProviderKeysDialog(palette: Palette, onClose: () -> Unit) {
    val context = LocalContext.current
    val values = remember {
        mutableStateMapOf<String, String>().apply {
            ProviderKeys.all.forEach { put(it, ProviderKeys.get(context, it).orEmpty()) }
        }
    }
    val visible = remember { mutableStateMapOf<String, Boolean>() }
    AlertDialog(
        onDismissRequest = onClose,
        containerColor = palette.drawerBg,
        title = { Text("مفاتيح المنصات", color = palette.text) },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                Text(
                    "المنصات دي بتشتغل بمفتاح من حسابك عندها. المفتاح بيتحفظ مشفّر على الجهاز، ومش بيتبعت غير للمنصة نفسها. سيبها فاضية لو مش عايزها.",
                    color = palette.muted, fontSize = 12.sp, lineHeight = 18.sp
                )
                Spacer(Modifier.height(10.dp))
                ProviderKeys.all.forEach { provider ->
                    OutlinedTextField(
                        value = values[provider].orEmpty(),
                        onValueChange = { values[provider] = it },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        visualTransformation = if (visible[provider] == true) {
                            VisualTransformation.None
                        } else {
                            PasswordVisualTransformation()
                        },
                        label = { Text(ProviderKeys.label(provider), color = palette.muted) },
                        placeholder = {
                            Text(ProviderKeys.hint(provider), color = palette.muted, fontSize = 12.sp)
                        },
                        textStyle = TextStyle(color = palette.text, fontSize = 13.sp),
                        trailingIcon = {
                            TextButton(onClick = { visible[provider] = visible[provider] != true }) {
                                Text(
                                    if (visible[provider] == true) "إخفاء" else "إظهار",
                                    fontSize = 11.sp, color = palette.muted
                                )
                            }
                        }
                    )
                    Spacer(Modifier.height(8.dp))
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                ProviderKeys.all.forEach { provider ->
                    ProviderKeys.set(context, provider, values[provider].orEmpty())
                }
                Toast.makeText(context, "اتحفظت", Toast.LENGTH_SHORT).show()
                onClose()
            }) { Text("حفظ", color = palette.text) }
        },
        dismissButton = {
            TextButton(onClick = onClose) { Text("إلغاء", color = palette.muted) }
        }
    )
}

/** Long-lived instructions added to every prompt. */
@Composable
private fun InstructionsDialog(
    palette: Palette,
    initial: String,
    onSave: (String) -> Unit,
    onClose: () -> Unit
) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onClose,
        containerColor = palette.drawerBg,
        title = { Text("تعليمات دائمة", color = palette.text) },
        text = {
            Column {
                Text(
                    "الكلام ده بيتبعت مع كل رسالة — استخدمه لتحديد طول الرد أو أسلوبه.",
                    color = palette.muted, fontSize = 13.sp, lineHeight = 19.sp
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    modifier = Modifier.fillMaxWidth().height(150.dp),
                    textStyle = TextStyle(color = palette.text, fontSize = 14.sp),
                    placeholder = {
                        Text(
                            "مثال: خلّي الردود قصيرة ومباشرة، وبالعامية المصرية.",
                            color = palette.muted, fontSize = 13.sp
                        )
                    }
                )
            }
        },
        confirmButton = { TextButton(onClick = { onSave(text.trim()) }) { Text("حفظ") } },
        dismissButton = {
            Row {
                TextButton(onClick = { text = ""; onSave("") }) { Text("مسح") }
                TextButton(onClick = onClose) { Text("إلغاء") }
            }
        }
    )
}

@Composable
private fun ThemeDialog(
    palette: Palette,
    current: String,
    darkMode: String,
    onPick: (String) -> Unit,
    onDarkMode: (String) -> Unit,
    onClose: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onClose,
        containerColor = palette.drawerBg,
        title = { Text("الثيم", color = palette.text) },
        text = {
            Column {
                val modeLabel = when (darkMode) {
                    "light" -> "نهاري"
                    "dark" -> "ليلي"
                    else -> "تلقائي (زي النظام)"
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(palette.selectedRow)
                        .clickable {
                            onDarkMode(
                                when (darkMode) {
                                    "auto" -> "light"
                                    "light" -> "dark"
                                    else -> "auto"
                                }
                            )
                        }
                        .padding(horizontal = 12.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("الوضع: $modeLabel", color = palette.text, fontSize = 15.sp)
                }
                Spacer(Modifier.height(10.dp))
                AppThemes.forEach { theme ->
                    val selected = theme.id == current
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (selected) palette.selectedRow else Color.Transparent)
                            .clickable { onPick(theme.id) }
                            .padding(horizontal = 12.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(22.dp)
                                .clip(CircleShape)
                                .background(theme.dark.accent)
                        )
                        Spacer(Modifier.width(12.dp))
                        Text(
                            theme.label, color = palette.text, fontSize = 15.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
                        )
                        if (selected) {
                            Spacer(Modifier.width(8.dp))
                            Text("✓", color = palette.accent, fontSize = 15.sp)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("تم") } }
    )
}

@Composable
private fun ChatRoot(
    palette: Palette,
    db: ChatDb,
    onSend: (String) -> Unit,
    onRegenerate: () -> Unit = {}
) {
    val context = LocalContext.current
    val conversations by ChatBus.conversations.collectAsState()
    val currentId by ChatBus.currentConversationId.collectAsState()
    val waitingSince by ChatBus.waitingSince.collectAsState()
    val waitingConvId by ChatBus.waitingConversationId.collectAsState()
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    var showArchived by remember { mutableStateOf(false) }
    var showBatteryHelp by remember { mutableStateOf(false) }
    var showAbout by remember { mutableStateOf(false) }
    var showThemes by remember { mutableStateOf(false) }
    var showInstructions by remember { mutableStateOf(false) }
    var showSearch by remember { mutableStateOf(false) }
    var showFont by remember { mutableStateOf(false) }
    var showBackup by remember { mutableStateOf(false) }
    var showModels by remember { mutableStateOf(false) }
    var showKeys by remember { mutableStateOf(false) }
    var showComparePicker by remember { mutableStateOf(false) }
    // فحص التحديث أول ما التطبيق يتفتح: لو فيه نسخة أحدث على جيت هاب يظهر تنبيه، وهو اللي يقرر
    var updateRelease by remember { mutableStateOf<Updater.Release?>(null) }
    var updateProgress by remember { mutableStateOf(-1) }
    var updateError by remember { mutableStateOf<String?>(null) }
    var updateDismissed by remember { mutableStateOf(false) }
    var screen by remember { mutableStateOf("chat") }
    var compareIds by remember { mutableStateOf(ModelPrefs.compareIds(context)) }
    val currentModel by ModelBus.current.collectAsState()
    var pendingExport by remember { mutableStateOf<String?>(null) }
    val createDoc = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        val content = pendingExport
        if (uri != null && content != null) {
            try {
                context.contentResolver.openOutputStream(uri)?.use {
                    it.write(content.toByteArray())
                }
                Toast.makeText(context, "اتحفظت", Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {
                Toast.makeText(context, "مش قادر أكتب الملف", Toast.LENGTH_SHORT).show()
            }
        }
        pendingExport = null
    }
    val themeId by ThemeBus.selected.collectAsState()
    val darkMode by ThemeBus.darkMode.collectAsState()
    val fontScale by UiPrefs.fontScale.collectAsState()
    val serverSearching by ServerBus.searching.collectAsState()
    val serverStatus by ServerBus.status.collectAsState()
    val serverHost by ServerBus.current.collectAsState()
    var renameTarget by remember { mutableStateOf<Conversation?>(null) }
    var deleteTarget by remember { mutableStateOf<Conversation?>(null) }

    fun openAndClose(id: Long?) {
        db.openConversation(id)
        scope.launch { drawerState.close() }
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet(
                modifier = Modifier.width(300.dp),
                drawerContainerColor = palette.drawerBg
            ) {
                Column(modifier = Modifier.fillMaxHeight().statusBarsPadding()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            "Q unlimited", fontSize = 18.sp, fontWeight = FontWeight.Bold,
                            color = palette.text
                        )
                        IconButton(onClick = { openAndClose(null) }) {
                            Icon(IconCompose, "محادثة جديدة", tint = palette.text)
                        }
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { openAndClose(null) }
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            IconCompose, null, tint = palette.text,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(Modifier.width(12.dp))
                        Text("محادثة جديدة", fontSize = 16.sp, color = palette.text)
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showModels = true }
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text("النموذج", fontSize = 15.sp, color = palette.text)
                            Text(
                                currentModel.name,
                                fontSize = 11.sp,
                                color = palette.muted
                            )
                        }
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                CompareBus.prepare(ModelCatalog.list(compareIds))
                                screen = "compare"
                                scope.launch { drawerState.close() }
                            }
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("مقارنة النماذج", fontSize = 15.sp, color = palette.text)
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = !serverSearching) {
                                scope.launch {
                                    val moved = findWorkingServer()
                                    if (moved != null) {
                                        ServerBus.current.value = moved
                                        context.getSharedPreferences("qwenchat", android.content.Context.MODE_PRIVATE)
                                            .edit().putString("server_host", moved).apply()
                                    }
                                }
                            }
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(
                                if (serverSearching) "بيدوّر على سيرفر…" else "ابحث عن سيرفر تاني",
                                fontSize = 15.sp, color = palette.text
                            )
                            Text(
                                serverStatus.ifBlank {
                                    if (serverHost.isBlank()) "السيرفر الافتراضي" else serverHost
                                },
                                fontSize = 11.sp, color = palette.muted
                            )
                        }
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showBatteryHelp = true }
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "منع وقوف الرد في الخلفية (MIUI)",
                            fontSize = 15.sp, color = palette.text
                        )
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showKeys = true }
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text("مفاتيح المنصات", fontSize = 15.sp, color = palette.text)
                            Text(
                                ProviderKeys.all.count { ProviderKeys.get(context, it) != null }
                                    .let { if (it == 0) "مفيش مفتاح — المنصات المحتاجة مفتاح مخفية" else "$it مفتاح محفوظ" },
                                fontSize = 11.sp,
                                color = palette.muted
                            )
                        }
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showInstructions = true }
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("تعليمات دائمة", fontSize = 15.sp, color = palette.text)
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showSearch = true }
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("بحث في المحادثات", fontSize = 15.sp, color = palette.text)
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showFont = true }
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("حجم الخط", fontSize = 15.sp, color = palette.text)
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showBackup = true }
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("نسخة احتياطية وتصدير", fontSize = 15.sp, color = palette.text)
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showThemes = true }
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("الثيم", fontSize = 15.sp, color = palette.text)
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showAbout = true }
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "عن التطبيق",
                            fontSize = 15.sp, color = palette.text
                        )
                    }
                    HorizontalDivider(color = palette.inputBorder)
                    LazyColumn(
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(vertical = 8.dp)
                    ) {
                        val active = conversations.filter { !it.archived }
                        if (active.isEmpty()) {
                            item {
                                Text(
                                    "لسه مفيش محادثات محفوظة",
                                    color = palette.muted, fontSize = 14.sp,
                                    modifier = Modifier.padding(16.dp)
                                )
                            }
                        }
                        items(active, key = { it.id }) { conv ->
                            ConversationRow(
                                palette, conv,
                                selected = conv.id == currentId,
                                waiting = conv.id == waitingConvId && waitingSince != 0L,
                                onOpen = { openAndClose(conv.id) },
                                onRename = { renameTarget = conv },
                                onArchiveToggle = { db.setArchived(conv.id, true) },
                                onPinToggle = { db.setPinned(conv.id, !conv.pinned) },
                                onDelete = { deleteTarget = conv }
                            )
                        }
                        val archived = conversations.filter { it.archived }
                        if (archived.isNotEmpty()) {
                            item {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { showArchived = !showArchived }
                                        .padding(horizontal = 16.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        IconArchive, null, tint = palette.muted,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(Modifier.width(12.dp))
                                    Text(
                                        "المؤرشفة (${archived.size})",
                                        fontSize = 15.sp, color = palette.muted
                                    )
                                }
                            }
                            if (showArchived) {
                                items(archived, key = { "a" + it.id }) { conv ->
                                    ConversationRow(
                                        palette, conv,
                                        selected = conv.id == currentId,
                                        waiting = conv.id == waitingConvId && waitingSince != 0L,
                                        onOpen = { openAndClose(conv.id) },
                                        onRename = { renameTarget = conv },
                                        onArchiveToggle = { db.setArchived(conv.id, false) },
                                        onPinToggle = { db.setPinned(conv.id, !conv.pinned) },
                                        onDelete = { deleteTarget = conv }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    ) {
        if (screen == "compare") {
            CompareScreen(
                palette = palette,
                models = ModelCatalog.list(compareIds),
                onBack = { screen = "chat" },
                onPickModels = { showComparePicker = true },
                onRun = { question ->
                    CompareBus.prepare(ModelCatalog.list(compareIds))
                    ChatService.startCompare(context, question, compareIds)
                }
            )
        } else {
            ChatScreen(
                palette = palette,
                modelName = currentModel.name,
                onOpenModels = { showModels = true },
                onOpenDrawer = { scope.launch { drawerState.open() } },
                onNewChat = { db.openConversation(null) },
                onSend = onSend,
                onRegenerate = onRegenerate
            )
        }
    }

    if (showAbout) {
        AboutDialog(palette = palette, onClose = { showAbout = false })
    }

    if (showModels) {
        ModelPickerDialog(
            palette = palette,
            multi = false,
            selected = listOf(currentModel.id),
            onConfirm = { ids ->
                ids.firstOrNull()?.let { ModelPrefs.select(context, ModelCatalog.byId(it)) }
                showModels = false
            },
            onClose = { showModels = false }
        )
    }

    if (showComparePicker) {
        ModelPickerDialog(
            palette = palette,
            multi = true,
            selected = compareIds,
            onConfirm = { ids ->
                compareIds = ids
                ModelPrefs.setCompareIds(context, ids)
                CompareBus.prepare(ModelCatalog.list(ids))
                showComparePicker = false
            },
            onClose = { showComparePicker = false }
        )
    }

    if (showBackup) {
        AlertDialog(
            onDismissRequest = { showBackup = false },
            containerColor = palette.drawerBg,
            title = { Text("نسخة احتياطية", color = palette.text) },
            text = {
                Column {
                    Text(
                        "هتختار مكان الحفظ من نافذة أندرويد — تقدر تختار درايف أو أي مكان تاني.",
                        color = palette.muted, fontSize = 13.sp, lineHeight = 19.sp
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(
                        "نسخة كاملة لكل المحادثات",
                        color = palette.text, fontSize = 15.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable {
                                pendingExport = db.exportAll()
                                showBackup = false
                                createDoc.launch("q-unlimited-backup.json")
                            }
                            .padding(vertical = 10.dp)
                    )
                    Text(
                        "تصدير المحادثة الحالية",
                        color = palette.text, fontSize = 15.sp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable {
                                val id = ChatBus.currentConversationId.value
                                if (id != null) {
                                    pendingExport = db.exportConversation(id)
                                    showBackup = false
                                    createDoc.launch("q-unlimited-chat.json")
                                } else {
                                    Toast.makeText(context, "افتح محادثة الأول", Toast.LENGTH_SHORT).show()
                                }
                            }
                            .padding(vertical = 10.dp)
                    )
                }
            },
            confirmButton = { TextButton(onClick = { showBackup = false }) { Text("إغلاق") } }
        )
    }

    if (showFont) {
        FontDialog(
            palette = palette,
            current = fontScale,
            onPick = { picked ->
                UiPrefs.fontScale.value = picked
                context.getSharedPreferences("qwenchat", android.content.Context.MODE_PRIVATE)
                    .edit().putFloat("font_scale", picked).apply()
                showFont = false
            },
            onClose = { showFont = false }
        )
    }

    if (showSearch) {
        SearchDialog(
            palette = palette,
            db = db,
            onOpen = { id ->
                showSearch = false
                scope.launch { drawerState.close() }
                db.openConversation(id)
            },
            onClose = { showSearch = false }
        )
    }

    if (showKeys) {
        ProviderKeysDialog(palette = palette, onClose = { showKeys = false })
    }

    if (showInstructions) {
        InstructionsDialog(
            palette = palette,
            initial = context.getSharedPreferences("qwenchat", android.content.Context.MODE_PRIVATE)
                .getString("instructions", "").orEmpty(),
            onSave = { text ->
                context.getSharedPreferences("qwenchat", android.content.Context.MODE_PRIVATE)
                    .edit().putString("instructions", text).apply()
                showInstructions = false
            },
            onClose = { showInstructions = false }
        )
    }

    if (showThemes) {
        ThemeDialog(
            palette = palette,
            current = themeId,
            darkMode = darkMode,
            onDarkMode = { picked ->
                ThemeBus.darkMode.value = picked
                context.getSharedPreferences("qwenchat", android.content.Context.MODE_PRIVATE)
                    .edit().putString("dark_mode", picked).apply()
            },
            onPick = { picked ->
                ThemeBus.selected.value = picked
                context.getSharedPreferences("qwenchat", android.content.Context.MODE_PRIVATE)
                    .edit().putString("theme", picked).apply()
            },
            onClose = { showThemes = false }
        )
    }

    LaunchedEffect(Unit) {
        val rel = withContext(Dispatchers.IO) { Updater.latest() }
        if (rel != null && !rel.apkUrl.isNullOrBlank() && Updater.isNewer(rel.tag, appVersion(context))) {
            updateRelease = rel
        }
    }

    val pendingUpdate = updateRelease
    if (pendingUpdate != null && !updateDismissed) {
        AlertDialog(
            onDismissRequest = { updateDismissed = true },
            title = { Text("فيه نسخة جديدة") },
            text = {
                Text(
                    when {
                        updateProgress >= 0 -> "بنزّل التحديث… $updateProgress%"
                        updateError != null -> updateError!!
                        else -> "نزلت نسخة " + pendingUpdate.tag + ". التطبيق هينزّل الملف ويتأكد من بصمته قبل التثبيت."
                    }
                )
            },
            confirmButton = {
                TextButton(
                    enabled = updateProgress < 0,
                    onClick = {
                        updateError = null
                        updateProgress = 0
                        scope.launch {
                            val url = pendingUpdate.apkUrl
                            if (url.isNullOrBlank()) {
                                updateProgress = -1
                                updateError = "النسخة " + pendingUpdate.tag + " منشورة من غير ملف APK."
                                return@launch
                            }
                            withContext(Dispatchers.IO) {
                                Updater.downloadAndInstall(
                                    context, url, pendingUpdate.sha256,
                                    onProgress = { pct -> scope.launch { updateProgress = pct } },
                                    onDone = { failure ->
                                        scope.launch {
                                            updateProgress = -1
                                            if (failure == null) updateDismissed = true else updateError = failure
                                        }
                                    }
                                )
                            }
                        }
                    }
                ) { Text("تحديث") }
            },
            dismissButton = {
                TextButton(onClick = { updateDismissed = true }) { Text("بعدين") }
            }
        )
    }

    if (showBatteryHelp) {
        AlertDialog(
            onDismissRequest = { showBatteryHelp = false },
            title = { Text("منع وقوف الرد في الخلفية") },
            text = {
                Text(
                    "على موبايلات شاومي/ريدمي (MIUI) النظام ممكن يقطع الاتصال لما تقفل الشاشة أو تفتح تطبيق تاني. عشان الرد يكمل:\n" +
                    "١) دوس «استثناء البطارية» واختار السماح/بدون قيود.\n" +
                    "٢) دوس «التشغيل التلقائي» وفعّله للتطبيق.\n" +
                    "٣) من إعدادات التطبيق > البطارية اختار «بدون قيود»."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    try {
                        context.startActivity(
                            Intent(
                                Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                                Uri.parse("package:" + context.packageName)
                            )
                        )
                    } catch (e: Exception) {
                        try {
                            context.startActivity(
                                Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                            )
                        } catch (e2: Exception) { /* ignore */ }
                    }
                }) { Text("استثناء البطارية") }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = {
                        try {
                            val i = Intent().setComponent(
                                android.content.ComponentName(
                                    "com.miui.securitycenter",
                                    "com.miui.permcenter.autostart.AutoStartManagementActivity"
                                )
                            )
                            context.startActivity(i)
                        } catch (e: Exception) {
                            Toast.makeText(
                                context,
                                "فعّل التشغيل التلقائي من إعدادات MIUI > التطبيقات",
                                Toast.LENGTH_LONG
                            ).show()
                        }
                    }) { Text("التشغيل التلقائي") }
                    TextButton(onClick = { showBatteryHelp = false }) { Text("إغلاق") }
                }
            }
        )
    }

    renameTarget?.let { conv ->
        var title by remember(conv.id) { mutableStateOf(conv.title) }
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text("إعادة تسمية المحادثة") },
            text = {
                OutlinedTextField(
                    value = title, onValueChange = { title = it },
                    singleLine = true, modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    if (title.isNotBlank()) db.renameConversation(conv.id, title)
                    renameTarget = null
                }) { Text("حفظ") }
            },
            dismissButton = {
                TextButton(onClick = { renameTarget = null }) { Text("إلغاء") }
            }
        )
    }

    deleteTarget?.let { conv ->
        val isWaitingConv = conv.id == waitingConvId && waitingSince != 0L
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("حذف المحادثة؟") },
            text = {
                Text(
                    if (isWaitingConv)
                        "في رد لسه بيجهّز في المحادثة دي. الحذف هيلغي الطلب ويمسح المحادثة كلها."
                    else "المحادثة دي هتتمسح نهائيًا ومش هتقدر ترجعها."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    if (isWaitingConv) ChatService.stop(context)
                    db.deleteConversation(conv.id)
                    deleteTarget = null
                }) { Text("احذف") }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) { Text("إلغاء") }
            }
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ConversationRow(
    palette: Palette,
    conv: Conversation,
    selected: Boolean,
    waiting: Boolean,
    onOpen: () -> Unit,
    onRename: () -> Unit,
    onArchiveToggle: () -> Unit,
    onPinToggle: () -> Unit,
    onDelete: () -> Unit
) {
    var menuOpen by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 1.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) palette.selectedRow else Color.Transparent)
            .combinedClickable(onClick = onOpen, onLongClick = { menuOpen = true })
            .padding(start = 12.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            conv.title,
            fontSize = 15.sp,
            color = palette.text,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        if (waiting) {
            Text("بيجهّز…", fontSize = 12.sp, color = palette.muted)
        }
        if (conv.pinned) {
            Text("📌", fontSize = 12.sp, modifier = Modifier.padding(horizontal = 4.dp))
        }
        Box {
            IconButton(onClick = { menuOpen = true }, modifier = Modifier.size(36.dp)) {
                Icon(IconDots, "خيارات", tint = palette.muted, modifier = Modifier.size(20.dp))
            }
            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                DropdownMenuItem(
                    text = { Text("إعادة تسمية") },
                    onClick = { menuOpen = false; onRename() }
                )
                DropdownMenuItem(
                    text = { Text(if (conv.pinned) "إلغاء التثبيت" else "تثبيت فوق") },
                    onClick = { menuOpen = false; onPinToggle() }
                )
                DropdownMenuItem(
                    text = { Text(if (conv.archived) "إلغاء الأرشفة" else "أرشفة") },
                    onClick = { menuOpen = false; onArchiveToggle() }
                )
                DropdownMenuItem(
                    text = { Text("حذف") },
                    onClick = { menuOpen = false; onDelete() }
                )
            }
        }
    }
}

/** A few ready questions for a brand-new chat. */
@Composable
private fun SuggestionChips(palette: Palette, onPick: (String) -> Unit) {
    val ideas = listOf(
        "اشرحلي حاجة ببساطة",
        "اكتبلي رسالة شغل",
        "ساعدني في Excel",
        "اقترح فكرة مشروع صغير"
    )
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ideas.forEach { idea ->
            Text(
                idea,
                fontSize = 14.sp,
                color = palette.text,
                modifier = Modifier
                    .clip(RoundedCornerShape(18.dp))
                    .background(palette.inputBg)
                    .border(1.dp, palette.inputBorder, RoundedCornerShape(18.dp))
                    .clickable { onPick(idea) }
                    .padding(horizontal = 14.dp, vertical = 8.dp)
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ChatScreen(
    palette: Palette,
    modelName: String,
    onOpenModels: () -> Unit,
    onOpenDrawer: () -> Unit,
    onNewChat: () -> Unit,
    onSend: (String) -> Unit,
    onRegenerate: () -> Unit = {}
) {
    val context = LocalContext.current
    val messages by ChatBus.messages.collectAsState()
    val currentId by ChatBus.currentConversationId.collectAsState()
    val waitingSince by ChatBus.waitingSince.collectAsState()
    val waitingConvId by ChatBus.waitingConversationId.collectAsState()
    var input by remember { mutableStateOf("") }
    val micLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val spoken = result.data
            ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
            ?.firstOrNull()
        if (!spoken.isNullOrBlank()) input = (input + " " + spoken).trim()
    }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val listState = rememberLazyListState()
    val waitingHere = waitingSince != 0L && waitingConvId == currentId
    val waitingElsewhere = waitingSince != 0L && waitingConvId != currentId

    LaunchedEffect(waitingSince) {
        while (waitingSince != 0L) {
            now = System.currentTimeMillis()
            delay(1000)
        }
    }
    LaunchedEffect(messages.size, waitingHere, currentId) {
        val target = messages.size + if (waitingHere) 1 else 0
        if (target > 0) listState.animateScrollToItem(target - 1)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.bg)
            .statusBarsPadding()
    ) {
        // Top bar — minimal, like ChatGPT
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onOpenDrawer) {
                Icon(IconMenu, "المحادثات", tint = palette.text)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    "Q unlimited",
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.text
                )
                Text(
                    modelName,
                    fontSize = 11.sp,
                    color = palette.muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.clickable { onOpenModels() }
                )
            }
            IconButton(onClick = onNewChat) {
                Icon(IconCompose, "محادثة جديدة", tint = palette.text)
            }
        }

        // Messages
        BoxWithConstraints(modifier = Modifier.weight(1f).fillMaxWidth()) {
            val maxBubbleWidth = maxWidth * 0.75f
            if (messages.isEmpty() && !waitingHere) {
                Column(
                    modifier = Modifier.fillMaxSize().padding(32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Text(
                        "إزاي أقدر أساعدك؟",
                        fontSize = 24.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.text
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(
                        "الرد ممكن ياخد من ثواني لحد حوالي ٥ دقايق، وتقدر تسيب التطبيق وترجع تلاقي كل حاجة مكانها.",
                        fontSize = 14.sp,
                        lineHeight = 21.sp,
                        color = palette.muted
                    )
                    Spacer(Modifier.height(22.dp))
                    SuggestionChips(palette) { picked -> onSend(picked) }
                }
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp)
                ) {
                    items(messages, key = { it.id }) { msg ->
                        MessageItem(
                            palette, msg, maxBubbleWidth,
                            onRegenerate = if (!waitingHere &&
                                msg.id == messages.lastOrNull { it.role == "assistant" }?.id
                            ) onRegenerate else null
                        )
                    }
                    if (waitingHere) {
                        item {
                            val secs = ((now - waitingSince) / 1000).coerceAtLeast(0)
                            val label = if (secs < 60) "بيفكر… ($secs ثانية)"
                            else "بيفكر… (${secs / 60} دقيقة و${secs % 60} ثانية)"
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    label,
                                    fontSize = 15.sp,
                                    color = palette.muted,
                                    modifier = Modifier.padding(horizontal = 4.dp)
                                )
                                Spacer(Modifier.width(10.dp))
                                Text(
                                    "إيقاف",
                                    fontSize = 14.sp,
                                    color = palette.error,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(14.dp))
                                        .clickable { ChatService.stop(context) }
                                        .padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }
                }
            }
        }

        // Subtle waiting status when the reply belongs to another conversation
        if (waitingElsewhere) {
            val secs = ((now - waitingSince) / 1000).coerceAtLeast(0)
            Text(
                "في رد بيجهّز في محادثة تانية… ($secs ثانية)",
                fontSize = 13.sp,
                color = palette.muted,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 2.dp)
            )
        }

        // Input pill — ChatGPT style
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 12.dp, vertical = 10.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(28.dp))
                    .background(palette.inputBg)
                    .border(1.dp, palette.inputBorder, RoundedCornerShape(28.dp))
                    .padding(start = 18.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.Bottom
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .padding(vertical = 8.dp)
                ) {
                    if (input.isEmpty()) {
                        Text(
                            "اسأل أي حاجة…",
                            fontSize = 16.sp,
                            color = palette.muted
                        )
                    }
                    BasicTextField(
                        value = input,
                        onValueChange = { input = it },
                        textStyle = TextStyle(
                            fontSize = 16.sp,
                            lineHeight = 22.sp,
                            color = palette.text
                        ),
                        cursorBrush = SolidColor(palette.text),
                        keyboardOptions = KeyboardOptions(
                            capitalization = KeyboardCapitalization.Sentences
                        ),
                        maxLines = 6,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                val canSend = input.isNotBlank() && waitingSince == 0L
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .clickable(enabled = waitingSince == 0L) {
                            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                                putExtra(
                                    RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                                    RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
                                )
                                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ar-EG")
                                putExtra(RecognizerIntent.EXTRA_PROMPT, "اتكلم وأنا هكتب")
                            }
                            try {
                                micLauncher.launch(intent)
                            } catch (e: Exception) {
                                Toast.makeText(
                                    context, "مفيش تطبيق تحويل كلام على الجهاز", Toast.LENGTH_SHORT
                                ).show()
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Text("🎤", fontSize = 16.sp)
                }
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(if (canSend) palette.sendBg else palette.sendDisabledBg)
                        .clickable(enabled = canSend) {
                            onSend(input)
                            input = ""
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        IconArrowUp, "إرسال",
                        tint = palette.sendIcon,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    }
}

/**
 * Draws a reply the way the model wrote it: bold, italic, inline code and code
 * blocks are styled instead of showing their markers.
 */
@Composable
internal fun MdBody(
    text: String,
    palette: Palette,
    scale: Float,
    color: androidx.compose.ui.graphics.Color = palette.text,
    modifier: Modifier = Modifier
) {
    val mono = androidx.compose.ui.text.font.FontFamily.Monospace
    // Direction follows the first strong character of the reply, so an English
    // answer reads left-to-right inside an Arabic screen and the colon stops
    // jumping to the start of the line. Content keeps every line's own bidi
    // order inside a mixed reply; the alignment is absolute (Left/Right) so it
    // does not fall back to the Arabic layout direction.
    fun styleFor(text: String) = androidx.compose.ui.text.TextStyle(
        textDirection = androidx.compose.ui.text.style.TextDirection.Content,
        textAlign = if (firstStrongIsRtl(text)) {
            androidx.compose.ui.text.style.TextAlign.Right
        } else {
            androidx.compose.ui.text.style.TextAlign.Left
        }
    )
    Column(modifier) {
        Md.blocks(text).forEach { block ->
            if (block.code) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(palette.inputBg)
                        .padding(horizontal = 10.dp, vertical = 8.dp)
                ) {
                    Text(
                        block.text,
                        style = styleFor(block.text),
                        modifier = Modifier.fillMaxWidth(),
                        fontFamily = mono,
                        fontSize = (13 * scale).sp,
                        lineHeight = (19 * scale).sp,
                        color = color
                    )
                }
            } else {
                val body = block.text.split("\n").joinToString("\n") { Md.clean(it) }
                Text(
                    Md.inline(body, color, palette.inputBorder, mono),
                    style = styleFor(body),
                    // Full width, so textAlign decides the side instead of the
                    // RTL column placing a wrap-content box at the right edge.
                    modifier = Modifier.fillMaxWidth(),
                    fontSize = (16 * scale).sp,
                    lineHeight = (26 * scale).sp,
                    color = color
                )
            }
        }
    }
}

@Composable
private fun MessageItem(
    palette: Palette,
    msg: ChatMessage,
    maxBubbleWidth: androidx.compose.ui.unit.Dp,
    onRegenerate: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scale by UiPrefs.fontScale.collectAsState()
    var copied by remember(msg.id) { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            delay(1600)
            copied = false
        }
    }
    fun copy() {
        clipboard.setText(AnnotatedString(msg.text))
        copied = true
        Toast.makeText(context, "اتنسخ", Toast.LENGTH_SHORT).show()
    }

    if (msg.role == "user") {
        // User: light-gray rounded bubble at the end side (ChatGPT style)
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.End
        ) {
            Box(
                modifier = Modifier
                    .widthIn(max = maxBubbleWidth)
                    .clip(RoundedCornerShape(24.dp))
                    .background(palette.userBubble)
                    .padding(horizontal = 18.dp, vertical = 10.dp)
            ) {
                SelectionContainer {
                    MdBody(msg.text, palette, scale)
                }
            }
            CopyAction(palette, copied, { copy() }) {
                val send = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, msg.text)
                }
                try {
                    context.startActivity(Intent.createChooser(send, "مشاركة الرد"))
                } catch (e: Exception) { /* nothing to share with */ }
            }
        }
    } else {
        // Assistant: plain full-width text, no bubble + copy action row
        Column(modifier = Modifier.fillMaxWidth()) {
            SelectionContainer {
                MdBody(
                    msg.text, palette, scale,
                    color = if (msg.role == "error") palette.error else palette.text,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
            }
            CopyAction(palette, copied, { copy() }) {
                val send = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, msg.text)
                }
                try {
                    context.startActivity(Intent.createChooser(send, "مشاركة الرد"))
                } catch (e: Exception) { /* nothing to share with */ }
            }
            if (onRegenerate != null) {
                Text(
                    "إعادة توليد",
                    fontSize = 12.sp,
                    color = palette.muted,
                    modifier = Modifier
                        .align(Alignment.Start)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { onRegenerate() }
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }
        }
    }
}

/** True when the first letter in the text is Arabic/Hebrew (right-to-left). */
internal fun firstStrongIsRtl(text: String): Boolean {
    for (ch in text) {
        if (ch.isLetter()) {
            val c = ch.code
            return c in 0x0590..0x08FF || c in 0xFB1D..0xFDFF || c in 0xFE70..0xFEFF
        }
    }
    return false
}

@Composable
private fun CopyAction(
    palette: Palette,
    copied: Boolean,
    onCopy: () -> Unit,
    onShare: (() -> Unit)? = null
) {
    Row(
        modifier = Modifier
            .padding(top = 2.dp)
            .alpha(if (copied) 1f else 0.85f),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = onCopy, modifier = Modifier.size(34.dp)) {
            Icon(
                if (copied) IconCheck else IconCopy,
                contentDescription = "نسخ",
                tint = palette.muted,
                modifier = Modifier.size(17.dp)
            )
        }
        if (onShare != null) {
            Text(
                "مشاركة",
                fontSize = 12.sp,
                color = palette.muted,
                modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { onShare() }
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            )
        }
    }
}
