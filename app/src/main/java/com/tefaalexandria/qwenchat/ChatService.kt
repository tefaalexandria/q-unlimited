package com.tefaalexandria.qwenchat

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import java.util.concurrent.atomic.AtomicBoolean
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Foreground service that owns the network request so Android does not kill
 * it when Ahmed switches apps. The reply is written to SQLite before the
 * notification is updated, so nothing is lost even if the UI is gone.
 */
class ChatService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var db: ChatDb
    private val running = AtomicBoolean(false)
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onCreate() {
        super.onCreate()
        ProviderKeys.attach(this)
        db = ChatDb(this)
        ChatBus.serviceRunning = true
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            // Ask the streaming code to stop; it saves whatever arrived and
            // then closes the service itself.
            QwenApi.stopRequested = true
            return START_STICKY
        }
        if (intent?.action == ACTION_COMPARE) {
            val question = intent.getStringExtra(EXTRA_QUESTION).orEmpty()
            val ids = intent.getStringArrayListExtra(EXTRA_MODELS)?.toList().orEmpty()
            startForegroundCompat(workingNotification("بنقارن بين النماذج…"))
            acquireWakeLock()
            QwenApi.stopRequested = false
            scope.launch {
                val ok = try {
                    CompareBus.run(question, ModelCatalog.list(ids))
                    true
                } catch (e: Exception) {
                    false
                } finally {
                    releaseWakeLock()
                }
                val manager = getSystemService(NotificationManager::class.java)
                manager.notify(
                    NOTIF_READY_ID,
                    NotificationCompat.Builder(this@ChatService, CHANNEL_ID)
                        .setSmallIcon(R.drawable.ic_launcher)
                        .setContentTitle(if (ok) "المقارنة جاهزة" else "المقارنة وقعت فيها مشكلة")
                        .setContentText("اضغط عشان تشوف الردود")
                        .setContentIntent(openAppIntent(null))
                        .setAutoCancel(true)
                        .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                        .build()
                )
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
            return START_STICKY
        }
        val convId = db.pendingConversationId()
        startForegroundCompat(waitingNotification(convId))
        val prompt = db.pendingPrompt()
        if (prompt.isNullOrBlank()) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        if (ChatBus.waitingSince.value == 0L) {
            ChatBus.waitingSince.value = db.pendingSince().takeIf { it > 0 }
                ?: System.currentTimeMillis()
        }
        ChatBus.waitingConversationId.value = convId
        if (!running.compareAndSet(false, true)) {
            // A request is already in flight; do not start a duplicate.
            return START_STICKY
        }
        QwenApi.stopRequested = false
        acquireWakeLock()
        val model = ModelPrefs.current(this)
        // The original Qwen4 Space has its own resumable queue; every other
        // server answers in one streaming response, so a retry just re-asks.
        val resumable = model.kind == ModelKind.GRADIO && model.id == DEFAULT_MODEL_ID
        val existingEvent = db.pendingEvent()
        scope.launch {
            // One attempt at the reply, so a failure can be retried after the
            // app has moved to a server that actually answers.
            suspend fun askOne(m: AiModel): String = if (m.kind != ModelKind.GRADIO || m.id != DEFAULT_MODEL_ID) {
                ChatClient.ask(m, prompt) { db.setPendingPartial(it) }
            } else if (!existingEvent.isNullOrBlank()) {
                // Resume the already-submitted request (reconnecting the SSE
                // stream as needed). Resubmit ONLY if the server explicitly
                // lost the request; never on a plain connection drop, which
                // used to duplicate the question.
                try {
                    val r = QwenApi.awaitReply(existingEvent) { db.setPendingPartial(it) }
                    if (r.tokens >= 4000) {
                        // Hit the cap on a resumed reply: continue it.
                        r.text + "\n" + QwenApi.askFull(
                            "كمّل الرد ده من حيث وقف، من غير إعادة أي جزء:\n---\n" +
                                r.text.takeLast(2000) + "\n---",
                            onEventId = { db.setPendingEvent(it) },
                            onPartial = { db.setPendingPartial(it) }
                        )
                    } else r.text
                } catch (e: EventLostException) {
                    QwenApi.askFull(
                        prompt,
                        onEventId = { db.setPendingEvent(it) },
                        onPartial = { db.setPendingPartial(it) }
                    )
                }
            } else {
                QwenApi.askFull(
                    prompt,
                    onEventId = { db.setPendingEvent(it) },
                    onPartial = { db.setPendingPartial(it) }
                )
            }

            // Walk the failover chain: the chosen model, then the other
            // providers' models (uncensored first). The first one that answers
            // becomes the model the app stays on.
            suspend fun askWithFailover(): String {
                var last: Exception? = null
                for (m in ChatClient.failoverChain(model)) {
                    if (QwenApi.stopRequested) throw StoppedException("اتوقف بناءً على طلبك.")
                    try {
                        val text = askOne(m)
                        if (text.isNotBlank()) {
                            if (m.id != model.id) {
                                ModelPrefs.select(this@ChatService, m)
                                ModelBus.current.value = m
                            }
                            return text
                        }
                        last = EmptyReplyException("الرد وصل فاضي.")
                    } catch (e: StoppedException) {
                        throw e
                    } catch (e: Exception) {
                        last = e
                    }
                }
                throw last ?: QwenException("مفيش نموذج رد. جرّب تاني.")
            }

            try {
                val reply = try {
                    askWithFailover()
                } catch (e: QwenException) {
                    // The Space may have gone quiet or lost the request. Before
                    // showing an error, find a server that answers, switch to it,
                    // and ask once more; only then report the failure.
                    val moved = if (model.kind == ModelKind.GRADIO) findWorkingServer() else null
                    if (moved == null || moved == ServerBus.current.value) throw e
                    ServerBus.current.value = moved
                    getSharedPreferences("qwenchat", MODE_PRIVATE)
                        .edit().putString("server_host", moved).apply()
                    QwenApi.stopRequested = false
                    askOne(model.copy(host = moved, api = null))
                }
                db.addMessage(targetConversation(convId), "assistant", reply)
                finish(success = true, convId = convId)
            } catch (e: StoppedException) {
                val partial = db.pendingPartial().orEmpty().trim()
                db.addMessage(
                    targetConversation(convId), "assistant",
                    if (partial.isEmpty()) "(اتوقف قبل ما يبدأ الرد)" else partial + "\n\n(اتوقف)"
                )
                finish(success = true, convId = convId)
            } catch (e: QwenException) {
                db.addMessage(targetConversation(convId), "error", e.message ?: "حصل خطأ غير معروف.")
                finish(success = false, convId = convId)
            } catch (e: kotlinx.coroutines.CancellationException) {
                // The work was cancelled on purpose (the service went away, the
                // user stopped it, the scope was torn down). That is not an error
                // and must never be shown as one.
                finish(success = true, convId = convId)
                throw e
            } catch (e: Exception) {
                db.addMessage(targetConversation(convId), "error", "حصل خطأ غير متوقع: ${e.message ?: ""}")
                finish(success = false, convId = convId)
            } finally {
                running.set(false)
                releaseWakeLock()
            }
        }
        return START_STICKY
    }

    private fun acquireWakeLock() {
        try {
            val pm = getSystemService(PowerManager::class.java)
            wakeLock = pm.newWakeLock(
                PowerManager.PARTIAL_WAKE_LOCK, "qwenchat:streaming"
            ).apply { setReferenceCounted(false); acquire(30 * 60_000L) }
        } catch (e: Exception) { /* best effort */ }
    }

    private fun releaseWakeLock() {
        try {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        } catch (e: Exception) { /* ignore */ }
        wakeLock = null
    }

    /** Conversation the reply belongs to; recreated if it was deleted mid-flight. */
    private fun targetConversation(convId: Long?): Long =
        if (convId != null && db.conversationExists(convId)) convId
        else db.createConversation("محادثة")

    private fun finish(success: Boolean, convId: Long?) {
        db.clearPending()
        ChatBus.waitingSince.value = 0L
        ChatBus.waitingConversationId.value = null
        val nm = getSystemService(NotificationManager::class.java)
        nm.notify(
            NOTIF_READY_ID,
            NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_launcher)
                .setContentTitle(if (success) "Qwen4: الرد جاهز" else "Qwen4: حصلت مشكلة")
                .setContentText(
                    if (success) "اضغط عشان تشوف الرد" else "اضغط عشان تشوف التفاصيل"
                )
                .setContentIntent(openAppIntent(convId))
                .setAutoCancel(true)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .build()
        )
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun workingNotification(title: String): Notification =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher)
            .setContentTitle(title)
            .setContentText("ممكن تخرج من التطبيق عادي، النتيجة هتوصلك هنا")
            .setContentIntent(openAppIntent(null))
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()

    private fun waitingNotification(convId: Long?): Notification =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher)
            .setContentTitle("Qwen4 بيجهّز الرد…")
            .setContentText("ممكن تخرج من التطبيق عادي، الرد هيوصلك هنا")
            .setContentIntent(openAppIntent(convId))
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()

    private fun openAppIntent(convId: Long?): PendingIntent {
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            if (convId != null) putExtra(EXTRA_CONVERSATION_ID, convId)
        }
        return PendingIntent.getActivity(
            this, 0, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun startForegroundCompat(notification: Notification) {
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(
                NOTIF_WAITING_ID, notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            startForeground(NOTIF_WAITING_ID, notification)
        }
    }

    private fun createChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID, "ردود Qwen4", NotificationManager.IMPORTANCE_DEFAULT
        ).apply { description = "إشعار لما رد Qwen4 يجهز" }
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    override fun onDestroy() {
        running.set(false)
        releaseWakeLock()
        ChatBus.serviceRunning = false
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val CHANNEL_ID = "qwen_replies"
        private const val NOTIF_WAITING_ID = 1001
        private const val NOTIF_READY_ID = 1002
        private const val DEFAULT_MODEL_ID = "qwen4-35b"
        const val ACTION_STOP = "com.tefaalexandria.qwenchat.STOP"
        const val ACTION_COMPARE = "com.tefaalexandria.qwenchat.COMPARE"
        const val EXTRA_CONVERSATION_ID = "conversation_id"
        const val EXTRA_QUESTION = "question"
        const val EXTRA_MODELS = "models"

        fun start(context: Context) {
            ContextCompat.startForegroundService(
                context, Intent(context, ChatService::class.java)
            )
        }

        fun startCompare(context: Context, question: String, modelIds: List<String>) {
            val intent = Intent(context, ChatService::class.java).apply {
                action = ACTION_COMPARE
                putExtra(EXTRA_QUESTION, question)
                putStringArrayListExtra(EXTRA_MODELS, ArrayList(modelIds))
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            context.startService(
                Intent(context, ChatService::class.java).setAction(ACTION_STOP)
            )
        }
    }
}
