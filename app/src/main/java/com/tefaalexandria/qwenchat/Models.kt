package com.tefaalexandria.qwenchat

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow

/** Which wire format a server speaks. */
enum class ModelKind { OPENAI, GRADIO }

/**
 * One model the app can talk to. Every entry is a free Hugging Face Space, so
 * nothing here needs an API key or an account.
 */
data class AiModel(
    val id: String,
    val name: String,
    val family: String,
    val host: String,
    val kind: ModelKind,
    /** Endpoint hint for Gradio servers that name their chat function differently. */
    val api: String? = null,
    val note: String = "",
    /** Full chat-completions URL for an OpenAI-compatible host that is not a Space. */
    val baseUrl: String? = null
)

/**
 * The models offered in the picker, most reliable first. Names are the real
 * model names; the Space behind each one is a community free server that can
 * sleep or run out of GPU quota, so the picker checks them live.
 */
object ModelCatalog {

    val all: List<AiModel> = listOf(
        AiModel(
            "pollinations", "Pollinations", "Pollinations",
            "text.pollinations.ai", ModelKind.OPENAI,
            note = "مجاني من غير مفتاح ولا حساب — بيشتغل على طول",
            baseUrl = "https://text.pollinations.ai/openai"
        ),
        AiModel(
            "qwen4-35b", "Qwen4 35B A3B", "Qwen",
            "wskwcwtjun-qwen4-35b-a3b.hf.space", ModelKind.GRADIO,
            api = "/v2/chat", note = "السيرفر الأصلي بتاع التطبيق"
        ),
        AiModel(
            "qwen4-35b-gguf", "Qwen4 35B A3B — نسخة GGUF", "Qwen",
            "hispa-nico-qwen-4-35b-a3b.hf.space", ModelKind.OPENAI,
            note = "أسرع نسخة من Qwen4"
        ),
        AiModel(
            "gemma4-e4b", "Gemma 4 E4B", "Gemma",
            "rikunarita-gemma-4-e4b-it-gguf-ud-q5-k-xl.hf.space", ModelKind.OPENAI,
            note = "جوجل — خفيف وسريع"
        ),
        AiModel(
            "deepseek-v41", "DeepSeek V4.1 Flash", "DeepSeek",
            "hamidsahraye-deepseek-v4-1-flash-uncensored-fp8.hf.space", ModelKind.GRADIO,
            api = "/respond", note = "بلا قيود"
        ),
        AiModel(
            "gemma4-31b", "Gemma 4 31B Abliterated", "Gemma",
            "markpaulm-gemma-4-31b-it-abliterated.hf.space", ModelKind.GRADIO,
            api = "/chat", note = "جوجل — بلا قيود"
        ),
        AiModel(
            "qwen38-27b", "Qwen3.8 27B Obliterated", "Qwen",
            "rofergon-qwen38-27b-obliterated.hf.space", ModelKind.GRADIO,
            api = "/chat", note = "بلا قيود"
        ),
        AiModel(
            "qwen4-35b-maxq", "Qwen4 35B A3B MaxQ", "Qwen",
            "cpuai-qwen4-35b-maxq-cpu.hf.space", ModelKind.OPENAI,
            note = "نسخة مضغوطة على CPU"
        ),
        AiModel(
            "mellum2-12b", "Mellum2 12B Thinking", "Mellum",
            "usermma-mellum2-12b-a2-5b-thinking-abliterated.hf.space", ModelKind.OPENAI,
            note = "بيفكر قبل ما يرد — بلا قيود"
        ),
        AiModel(
            "lfm25-8b", "LFM2.5 8B A1B", "LFM",
            "usermma-lfm2-5-8b-a1b-abliterated-q3.hf.space", ModelKind.OPENAI,
            note = "بلا قيود"
        ),
        AiModel(
            "spark-4b", "Spark X2.6 4B", "Spark",
            "rikunarita-spark-x2-6-4b-abliterated-fit-gguf-q6-k.hf.space", ModelKind.OPENAI,
            note = "صغير وسريع — بلا قيود"
        ),
        AiModel(
            "minicpm5-1b", "MiniCPM5 1B", "MiniCPM",
            "usermma-minicpm5-abliterated-q3.hf.space", ModelKind.OPENAI,
            note = "أصغر وأسرع نموذج في اللستة"
        )
    )

    fun byId(id: String?): AiModel = all.firstOrNull { it.id == id } ?: all.first()

    fun list(ids: List<String>): List<AiModel> = ids.map { byId(it) }.distinctBy { it.id }
}

/** The model the chat screen is using right now. */
object ModelBus {
    val current = MutableStateFlow(ModelCatalog.all.first())
}

/** Remembers the chosen model and the models picked for a comparison. */
object ModelPrefs {

    /** Two different models, so the first comparison is not the same answer twice. */
    private val DEFAULT_COMPARE = listOf("pollinations", "qwen4-35b")

    private fun prefs(c: Context) =
        c.getSharedPreferences("qwenchat", Context.MODE_PRIVATE)

    fun current(c: Context): AiModel = ModelCatalog.byId(prefs(c).getString("model_id", null))

    fun select(c: Context, model: AiModel) {
        prefs(c).edit().putString("model_id", model.id).apply()
        // The original Gradio server is reached through ServerBus, so keep the
        // two in step when a Gradio model is chosen.
        if (model.kind == ModelKind.GRADIO) ServerBus.current.value = model.host
        ModelBus.current.value = model
    }

    /** Two or three models for the comparison screen; defaults to the first three. */
    fun compareIds(c: Context): List<String> {
        val saved = prefs(c).getString("compare_ids", null)
            ?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }
            ?.map { ModelCatalog.byId(it).id }
            ?.distinct()
            .orEmpty()
        return if (saved.size >= 2) saved else DEFAULT_COMPARE
    }

    fun setCompareIds(c: Context, ids: List<String>) {
        prefs(c).edit().putString("compare_ids", ids.joinToString(",")).apply()
    }
}
