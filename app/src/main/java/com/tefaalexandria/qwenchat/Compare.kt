package com.tefaalexandria.qwenchat

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** One model's answer inside a comparison run. */
data class CompareAnswer(
    val modelId: String,
    val status: String = "بانتظار",
    val text: String = "",
    val error: String? = null,
    val collapsed: Boolean = false,
    val done: Boolean = false
)

/**
 * State of the last comparison. It lives outside the screen so leaving the
 * screen (or the screen being recreated) does not throw away answers that are
 * still arriving.
 */
object CompareBus {

    val question = MutableStateFlow("")
    /** Models the next comparison will ask. */
    val lastModels = MutableStateFlow<List<String>>(emptyList())
    val answers = MutableStateFlow<List<CompareAnswer>>(emptyList())
    val running = MutableStateFlow(false)

    private val scope = kotlinx.coroutines.CoroutineScope(
        kotlinx.coroutines.SupervisorJob() + Dispatchers.IO
    )

    /** Models whose card was cancelled by hand; their late answers are dropped. */
    private val cancelled = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    /** Asks one model again, leaving the other cards exactly as they are. */
    fun retry(modelId: String) {
        val index = answers.value.indexOfFirst { it.modelId == modelId }
        if (index < 0) return
        val questionText = question.value
        if (questionText.isBlank()) return
        cancelled.remove(modelId)
        patch(index) { CompareAnswer(modelId, status = "بيفكر…") }
        val model = ModelCatalog.byId(modelId)
        scope.launch { askOne(index, model, questionText) }
    }

    /** Stops waiting on one model; its late answer is ignored when it arrives. */
    fun cancel(modelId: String) {
        val index = answers.value.indexOfFirst { it.modelId == modelId }
        if (index < 0) return
        cancelled.add(modelId)
        patch(index) { it.copy(status = "اتلغى", text = "", error = null, done = true) }
    }

    /** Clears the last comparison, so the screen starts on its prompt. */
    fun prepare(models: List<AiModel>) {
        question.value = ""
        running.value = false
        answers.value = emptyList()
        lastModels.value = models.map { it.id }
    }

    fun toggle(modelId: String) {
        answers.update { list ->
            list.map { if (it.modelId == modelId) it.copy(collapsed = !it.collapsed) else it }
        }
    }

    /** Asks every chosen model the same question at the same time. */
    suspend fun run(questionText: String, models: List<AiModel>) = coroutineScope {
        question.value = questionText
        answers.value = models.map { CompareAnswer(it.id, status = "بيفكر…") }
        running.value = true
        try {
            models.mapIndexed { index, model ->
                async(Dispatchers.IO) { askOne(index, model, questionText) }
            }.awaitAll()
        } finally {
            running.value = false
        }
    }

    private suspend fun askOne(index: Int, model: AiModel, questionText: String) {
        try {
            val text = try {
                ChatClient.ask(model, questionText) { partial ->
                    patch(index) { it.copy(text = partial) }
                }
            } catch (e: StoppedException) {
                throw e
            } catch (e: kotlinx.coroutines.CancellationException) {
                // Leaving the screen or cancelling the card is a cancel, not a failure.
                cancelled.add(model.id)
                patch(index) { it.copy(status = "اتلغى", text = "", error = null, done = true) }
                throw e
            } catch (e: Exception) {
                // Still nothing after the retries: move to a server that answers,
                // exactly like the drawer's "ابحث عن سيرفر تاني" button, and ask once more.
                val moved = if (model.kind == ModelKind.GRADIO) findWorkingServer() else null
                if (moved == null) throw e
                patch(index) { it.copy(text = "", status = "بيجرّب سيرفر تاني…") }
                ChatClient.ask(model.copy(host = moved, api = null), questionText) { partial ->
                    patch(index) { it.copy(text = partial) }
                }
            }
            if (cancelled.contains(model.id)) return
            patch(index) { it.copy(text = text, status = "خلص", done = true) }
        } catch (e: Exception) {
            if (cancelled.contains(model.id)) return
            patch(index) {
                it.copy(
                    status = "مش رد",
                    error = e.message ?: "حصل خطأ غير معروف.",
                    done = true
                )
            }
        }
    }

    private fun patch(index: Int, block: (CompareAnswer) -> CompareAnswer) {
        answers.update { list ->
            list.mapIndexed { i, answer -> if (i == index) block(answer) else answer }
        }
    }
}

/**
 * The comparison screen: the question goes to two or three models at once and
 * their answers sit side by side, each one collapsible on its own.
 */
@Composable
fun CompareScreen(
    palette: Palette,
    models: List<AiModel>,
    onBack: () -> Unit,
    onPickModels: () -> Unit,
    onRun: (String) -> Unit
) {
    val answers by CompareBus.answers.collectAsState()
    val running by CompareBus.running.collectAsState()
    var input by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.bg)
            .statusBarsPadding()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "مقارنة النماذج",
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = palette.text,
                modifier = Modifier.weight(1f)
            )
            TextButton(onClick = onBack) { Text("رجوع", color = palette.muted, fontSize = 14.sp) }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            models.forEach { model ->
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(16.dp))
                        .background(palette.userBubble)
                        .border(1.dp, palette.inputBorder, RoundedCornerShape(16.dp))
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(model.name, fontSize = 12.sp, color = palette.text)
                }
            }
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(16.dp))
                    .clickable { onPickModels() }
                    .padding(horizontal = 10.dp, vertical = 6.dp)
            ) {
                Text("تعديل", fontSize = 12.sp, color = palette.muted, fontWeight = FontWeight.Bold)
            }
        }

        Spacer(Modifier.height(8.dp))
        HorizontalDivider(color = palette.inputBorder)

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            if (answers.isEmpty()) {
                Column(
                    modifier = Modifier.fillMaxSize().padding(28.dp),
                    verticalArrangement = Arrangement.Center
                ) {
                    Text(
                        "اكتب سؤال واحد، وهيبعت لكل النماذج المختارة في نفس الوقت. الردود تظهر جنب بعض، وتقدر تقفل وتفتح أي واحد.",
                        fontSize = 14.sp,
                        lineHeight = 21.sp,
                        color = palette.muted
                    )
                    Spacer(Modifier.height(16.dp))
                    CompareSuggestions(palette) { picked -> input = picked }
                }
            } else {
                BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                    val count = answers.size.coerceAtLeast(1)
                    val cardWidth = if (count <= 2) {
                        (maxWidth - 24.dp) / count
                    } else {
                        maxWidth * 0.62f
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .horizontalScroll(rememberScrollState())
                            .padding(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        answers.forEach { answer ->
                            AnswerCard(
                                palette = palette,
                                answer = answer,
                                width = cardWidth,
                                onToggle = { CompareBus.toggle(answer.modelId) },
                                onRetry = { CompareBus.retry(answer.modelId) },
                                onCancel = { CompareBus.cancel(answer.modelId) }
                            )
                        }
                    }
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.Bottom
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(28.dp))
                    .background(palette.inputBg)
                    .border(1.dp, palette.inputBorder, RoundedCornerShape(28.dp))
                    .padding(start = 18.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.Bottom
            ) {
                Box(modifier = Modifier.weight(1f).padding(vertical = 8.dp)) {
                    if (input.isEmpty()) {
                        Text("السؤال اللي هيتبعت لكلهم…", fontSize = 15.sp, color = palette.muted)
                    }
                    BasicTextField(
                        value = input,
                        onValueChange = { input = it },
                        textStyle = TextStyle(fontSize = 15.sp, lineHeight = 21.sp, color = palette.text),
                        cursorBrush = SolidColor(palette.text),
                        maxLines = 4,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                val canSend = input.isNotBlank() && !running
                Box(
                    modifier = Modifier
                        .height(36.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(if (canSend) palette.sendBg else palette.sendDisabledBg)
                        .clickable(enabled = canSend) {
                            val question = input.trim()
                            input = ""
                            onRun(question)
                        }
                        .padding(horizontal = 14.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        if (running) "…" else "قارن",
                        color = palette.sendIcon,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

@Composable
private fun AnswerCard(
    palette: Palette,
    answer: CompareAnswer,
    width: androidx.compose.ui.unit.Dp,
    onToggle: () -> Unit,
    onRetry: () -> Unit,
    onCancel: () -> Unit
) {
    val model = ModelCatalog.byId(answer.modelId)
    val clipboard = LocalClipboardManager.current
    Column(
        modifier = Modifier
            .width(width)
            .then(if (answer.collapsed) Modifier else Modifier.fillMaxHeight())
            .clip(RoundedCornerShape(16.dp))
            .background(palette.userBubble)
            .border(1.dp, palette.inputBorder, RoundedCornerShape(16.dp))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { onToggle() }
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    model.name,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    color = palette.text,
                    maxLines = 1
                )
                Text(
                    when {
                        answer.error != null -> "مش رد"
                        answer.done -> "خلص"
                        else -> answer.status
                    },
                    fontSize = 11.sp,
                    color = if (answer.error != null) palette.error else palette.muted
                )
            }
            Text(
                if (answer.collapsed) "▸" else "▾",
                fontSize = 14.sp,
                color = palette.muted,
                modifier = Modifier.padding(start = 6.dp)
            )
        }
        if (!answer.collapsed) {
            HorizontalDivider(color = palette.inputBorder)
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(10.dp)
                ) {
                    // Same formatting as the chat bubbles: **bold**, *italic* and `code` are drawn,
                    // not shown as markers. Scale 13/16 keeps the smaller card text size.
                    MdBody(
                        answer.error ?: answer.text.ifBlank { "…" },
                        palette,
                        13f / 16f,
                        color = if (answer.error != null) palette.error else palette.text
                    )
                }
            }
            val failed = answer.error != null || (answer.done && answer.text.isBlank())
            val running = !answer.done && answer.error == null
            if (answer.text.isNotBlank() || answer.error != null || failed || running) {
                HorizontalDivider(color = palette.inputBorder)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (failed) {
                        Text(
                            "إعادة الطلب",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = palette.accent,
                            modifier = Modifier
                                .clickable { onRetry() }
                                .padding(vertical = 6.dp, horizontal = 8.dp)
                        )
                    }
                    if (running) {
                        Text(
                            "إلغاء",
                            fontSize = 12.sp,
                            color = palette.muted,
                            modifier = Modifier
                                .clickable { onCancel() }
                                .padding(vertical = 6.dp, horizontal = 8.dp)
                        )
                    }
                    if (answer.text.isNotBlank() || answer.error != null) {
                        Text(
                            "نسخ",
                            fontSize = 12.sp,
                            color = palette.muted,
                            modifier = Modifier
                                .clickable {
                                    clipboard.setText(AnnotatedString(answer.error ?: answer.text))
                                }
                                .padding(vertical = 6.dp, horizontal = 8.dp)
                        )
                    }
                }
            }
        }
    }
}

/** "note · غير مقيّد", without repeating a type the note already states. */
private fun label(model: AiModel): String {
    val note = model.note.ifBlank { model.family }
    return if (note.contains(model.kindLabel)) note else "$note · ${model.kindLabel}"
}

/**
 * Model list. In single mode it sets the model for the chat; in multi mode it
 * picks the two or three models a comparison runs on. Every model is checked
 * live so a sleeping server shows up before it is chosen.
 */
@Composable
fun ModelPickerDialog(
    palette: Palette,
    multi: Boolean,
    selected: List<String>,
    onConfirm: (List<String>) -> Unit,
    onClose: () -> Unit
) {
    var picks by remember { mutableStateOf(selected) }
    val status = remember { mutableStateMapOf<String, String>() }

    LaunchedEffect(Unit) {
        coroutineScope {
            // One worker per provider, not per model: AI Horde refuses more
            // than two requests a second, so its models are checked in turn.
            // Providers that need a key the user has not entered are left out
            // entirely, so the list stays clean instead of showing failures.
            ModelCatalog.all.filter { ChatClient.usable(it) }.groupBy { it.host }.forEach { (_, group) ->
                launch(Dispatchers.IO) {
                    for (model in group) {
                        // Only a real message decides: a listing endpoint that
                        // refuses (some free hosts do) says nothing about chat.
                        withContext(Dispatchers.Main) { status[model.id] = "بيتسأل…" }
                        val live = ChatClient.probe(model)
                        withContext(Dispatchers.Main) {
                            status[model.id] = if (live) "شغال" else "مش بيرد"
                        }
                        delay(600)
                    }
                }
            }
        }
    }

    val available = ModelCatalog.all.filter { ChatClient.usable(it) }
    val liveModels = available.filter { status[it.id] == "شغال" }
    val waiting = available.count { status[it.id] == null || status[it.id] == "بيتسأل…" }
    // Confirmed dead servers are not listed at all; the ones still being asked
    // stay visible with their state so the list is usable from the first second.
    val shown = available.filter {
        val st = status[it.id]
        st != "مش متاح" && st != "مش بيرد"
    }

    fun toggle(id: String) {
        // Every model can be picked: the comparison asks them all at once and
        // each answer appears as soon as that model starts replying.
        picks = when {
            !multi -> listOf(id)
            picks.contains(id) -> picks - id
            else -> picks + id
        }
    }

    AlertDialog(
        onDismissRequest = onClose,
        containerColor = palette.drawerBg,
        title = {
            Text(
                if (multi) "نماذج المقارنة" else "اختار النموذج",
                color = palette.text
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 430.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                if (multi) {
                    Text(
                        "اختار النماذج اللي عايز تقارنها — أي عدد. كلهم بيتبعتلهم السؤال في نفس الوقت، ورد كل واحد بيظهر أول ما يوصل.",
                        fontSize = 12.sp,
                        lineHeight = 18.sp,
                        color = palette.muted
                    )
                    Spacer(Modifier.height(8.dp))
                }
                Text(
                    if (waiting > 0) {
                        "بنتحقق من النماذج… الشغال لحد دلوقتي: ${liveModels.size}"
                    } else {
                        "الشغال دلوقتي: ${liveModels.size} من ${available.size}"
                    },
                    fontSize = 12.sp,
                    color = if (liveModels.isEmpty() && waiting == 0) palette.error else palette.accent
                )
                Spacer(Modifier.height(8.dp))
                if (liveModels.isEmpty() && waiting == 0) {
                    Text(
                        "مفيش نموذج ردّ دلوقتي. جرّب تفتح الليستة تاني بعد شوية.",
                        fontSize = 12.sp, color = palette.muted
                    )
                }
                shown.forEach { model ->
                    val picked = picks.contains(model.id)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { toggle(model.id) }
                            .padding(horizontal = 8.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                model.name,
                                fontSize = 14.sp,
                                fontWeight = if (picked) FontWeight.Bold else FontWeight.Normal,
                                color = palette.text
                            )
                            Text(
                                label(model),
                                fontSize = 11.sp,
                                color = if (model.censored) palette.muted else palette.accent
                            )
                        }
                        val state = status[model.id]
                        Text(
                            when (state) {
                                null, "بيتسأل…" -> "بنسأله…"
                                "شغال" -> "شغال"
                                else -> "مش بيرد"
                            },
                            fontSize = 11.sp,
                            color = when (state) {
                                null, "بيتسأل…" -> palette.muted
                                "شغال" -> palette.accent
                                else -> palette.error
                            },
                            modifier = Modifier.padding(horizontal = 8.dp)
                        )
                        Box(
                            modifier = Modifier
                                .size(20.dp)
                                .clip(CircleShape)
                                .background(if (picked) palette.sendBg else palette.inputBg)
                                .border(1.dp, palette.inputBorder, CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            if (picked) {
                                Text("✓", fontSize = 11.sp, color = palette.sendIcon)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            val ready = if (multi) picks.size >= 2 else picks.size == 1
            TextButton(
                enabled = ready,
                onClick = { onConfirm(picks) }
            ) { Text("تم", color = if (ready) palette.text else palette.muted) }
        },
        dismissButton = {
            TextButton(onClick = onClose) { Text("إلغاء", color = palette.muted) }
        }
    )
}

/** Three ready-made questions, so a comparison starts with one tap. */
@Composable
private fun CompareSuggestions(palette: Palette, onPick: (String) -> Unit) {
    val ideas = listOf(
        "اكتب جملة قصيرة عن البحر",
        "إيه الفرق بين الاسم والفعل؟",
        "قول نكتة قصيرة"
    )
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ideas.forEach { idea ->
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(16.dp))
                    .background(palette.userBubble)
                    .border(1.dp, palette.inputBorder, RoundedCornerShape(16.dp))
                    .clickable { onPick(idea) }
                    .padding(horizontal = 14.dp, vertical = 10.dp)
            ) {
                Text(idea, fontSize = 13.sp, color = palette.text)
            }
        }
    }
}
