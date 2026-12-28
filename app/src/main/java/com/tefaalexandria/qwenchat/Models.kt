package com.tefaalexandria.qwenchat

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow

/** Which wire format a server speaks. */
enum class ModelKind { OPENAI, GRADIO }

/**
 * One model the app can talk to. Every entry is free: a community Hugging Face
 * Space, the keyless Pollinations / APIsFreeLLM endpoints, or the anonymous
 * AI Horde front. Nothing here needs a paid key or an account.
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
    val baseUrl: String? = null,
    /** Model id the provider expects in the request body. */
    val wireModel: String? = null,
    /** Free anonymous key, when the provider wants one in the header. */
    val apiKey: String? = null,
    /** Where a reachability probe can look; defaults to baseUrl minus the call path. */
    val modelsUrl: String? = null,
    /** Provider whose user-entered key this model needs (see ProviderKeys). */
    val keyProvider: String? = null,
    /** True when the model behind the entry refuses a lot; false for abliterated/heretic/roleplay. */
    val censored: Boolean = true
) {
    /** "غير مقيّد" / "مقيّد", shown next to every model. */
    val kindLabel: String get() = if (censored) "مقيّد" else "غير مقيّد"
}

/**
 * The models offered in the picker. Uncensored models come first and are the
 * default, then the censored ones; inside each group the ones that answered
 * fastest in testing come first. Every entry is checked live before it is
 * shown, so a sleeping server never appears as an option.
 */
object ModelCatalog {

    private const val HORDE_BASE = "https://oai.aihorde.net/v1/chat/completions"
    private const val HORDE_MODELS = "https://oai.aihorde.net/v1/models"
    // AI Horde rejects a Bearer header for the anonymous key: the keyless front
    // only works when no Authorization header is sent at all.
    private val HORDE_KEY: String? = null
    private const val AFLLM_BASE = "https://api.apillmfree.com/v1/chat/completions"

    private fun horde(id: String, name: String, family: String, note: String, censored: Boolean) =
        AiModel(
            id = "horde-" + id.substringAfter('/').lowercase().replace('.', '-').replace('_', '-'),
            name = name,
            family = family,
            host = "oai.aihorde.net",
            kind = ModelKind.OPENAI,
            note = note,
            baseUrl = HORDE_BASE,
            wireModel = id,
            apiKey = HORDE_KEY,
            modelsUrl = HORDE_MODELS,
            censored = censored
        )

    private fun freeAi(model: String, name: String, note: String) = AiModel(
        id = "freeai-" + model.replace('.', '-'),
        name = name,
        family = "Free.ai",
        host = "api.free.ai",
        kind = ModelKind.OPENAI,
        note = note,
        baseUrl = "https://api.free.ai/v1/chat/completions",
        wireModel = model,
        modelsUrl = "https://api.free.ai/v1/models",
        censored = true
    )

    private fun ovh(model: String, name: String, note: String) = AiModel(
        id = "ovh-" + model.lowercase().replace('.', '-').replace('_', '-'),
        name = name,
        family = "OVHcloud",
        host = "oai.endpoints.kepler.ai.cloud.ovh.net",
        kind = ModelKind.OPENAI,
        note = note,
        baseUrl = "https://oai.endpoints.kepler.ai.cloud.ovh.net/v1/chat/completions",
        wireModel = model,
        modelsUrl = "https://oai.endpoints.kepler.ai.cloud.ovh.net/v1/models",
        censored = true
    )

    private fun inferaft(id: String, name: String, note: String, censored: Boolean) = AiModel(
        id = "inferaft-" + id.replace('.', '-'),
        name = name,
        family = "Inferaft",
        host = "inferaft.com",
        kind = ModelKind.OPENAI,
        note = note,
        baseUrl = "https://inferaft.com/v1/chat/completions",
        wireModel = id,
        modelsUrl = "https://inferaft.com/v1/models",
        keyProvider = ProviderKeys.INFERAFT,
        censored = censored
    )

    private fun inferway(id: String, name: String, note: String, censored: Boolean) = AiModel(
        id = "inferway-" + id.substringAfter('/').lowercase().replace('.', '-'),
        name = name,
        family = "Inferway",
        host = "api.inferway.ai",
        kind = ModelKind.OPENAI,
        note = note,
        baseUrl = "https://api.inferway.ai/v1/chat/completions",
        wireModel = id,
        modelsUrl = "https://api.inferway.ai/v1/models",
        keyProvider = ProviderKeys.INFERWAY,
        censored = censored
    )

    private fun freeModel(id: String, name: String, note: String, censored: Boolean) = AiModel(
        id = "freemodel-" + id.replace('.', '-'),
        name = name,
        family = "FreeModel",
        host = "freemodel.in",
        kind = ModelKind.OPENAI,
        note = note,
        baseUrl = "https://freemodel.in/api/v1/chat/completions",
        wireModel = id,
        modelsUrl = "https://freemodel.in/api/v1/models",
        keyProvider = ProviderKeys.FREEMODEL,
        censored = censored
    )

    val all: List<AiModel> = listOf(
        // ---------------------------------------------------------- uncensored
        horde(
            "koboldcpp/L3-8B-Lunaris-v1.i1-Q4_K_M", "L3 8B Lunaris", "Llama 3",
            "خفيف وسريع", false
        ),
        horde(
            "koboldcpp/Qwen4-35B-A3B-Uncensored", "Qwen4 35B A3B Uncensored", "Qwen",
            "أقوى نموذج غير مقيّد على Horde", false
        ),
        horde(
            "koboldcpp/Qwen3.5-35B-A3B-heretic-v2", "Qwen3.5 35B A3B Heretic v2", "Qwen",
            "heretic — قيود أقل", false
        ),
        horde(
            "koboldcpp/G4-MeroMero-26B-A4B-it-uncensored-heretic",
            "Gemma 4 26B A4B MeroMero Uncensored", "Gemma",
            "uncensored + heretic", false
        ),
        horde(
            "koboldcpp/L3-Super-Nova-RP-8B", "L3 Super Nova RP 8B", "Llama 3",
            "للمحادثات والقصص — غير مقيّد", false
        ),
        horde(
            "koboldcpp/L3-8B-Stheno-v3.4-Q4_K_M", "L3 8B Stheno v3.4", "Llama 3",
            "RP بلا قيود", false
        ),
        horde(
            "koboldcpp/L3-8B-Stheno-v3.2", "L3 8B Stheno v3.2", "Llama 3",
            "RP بلا قيود", false
        ),
        horde(
            "koboldcpp/mini-magnum-12b-v1.1", "Mini Magnum 12B v1.1", "Magnum",
            "غير مقيّد", false
        ),
        horde(
            "koboldcpp/RPBizkit-Gemma4-v2-26B-A4B", "Gemma 4 26B A4B RPBizkit v2", "Gemma",
            "RP — قيود أقل", false
        ),
        horde(
            "koboldcpp/L3-Lumimaid-8B-v0.1", "L3 Lumimaid 8B", "Llama 3",
            "RP بلا قيود", false
        ),
        horde(
            "koboldcpp/debug-Gemma-4-E2B-it-ARA-Abliterated.i1",
            "Gemma 4 E2B Abliterated (عربي)", "Gemma",
            "abliterated — بيرد بالعربي", false
        ),
        AiModel(
            "afllm-free", "APIsFreeLLM free-ai", "Free AI",
            "api.apillmfree.com", ModelKind.OPENAI,
            note = "أسرع واحد فيهم — من غير مفتاح",
            baseUrl = AFLLM_BASE,
            wireModel = "free-ai",
            modelsUrl = "https://api.apillmfree.com/v1/models",
            censored = false
        ),

        // المفاتيح اللي المستخدم بيحطها بنفسه (بتظهر بس لما يكون فيه مفتاح)
        inferaft(
            "deepseek-v4.1-flash-1214-uncensored", "DeepSeek V4.1 Flash Uncensored (Inferaft)",
            "غير مقيّد — سياق مليون توكن", false
        ),
        inferaft(
            "deepseek-v4.1-flash-uncensored-fast", "DeepSeek V4.1 Flash Uncensored Fast (Inferaft)",
            "غير مقيّد — أسرع", false
        ),
        inferaft("glm-5.3-flash-uncensored", "GLM 5.3 Flash Uncensored (Inferaft)", "غير مقيّد", false),
        inferaft("glm-5.3-uncensored", "GLM 5.3 Uncensored (Inferaft)", "غير مقيّد", false),
        inferway(
            "inferway/qwen3.8-27b-uncensored", "Qwen3.8 27B Uncensored (Inferway)",
            "غير مقيّد", false
        ),
        inferway(
            "qwen/qwen4-35b-a3b-uncensored", "Qwen4 35B A3B Uncensored (Inferway)",
            "غير مقيّد", false
        ),
        inferway(
            "deepseek/deepseek-v4.1-uncensored", "DeepSeek V4.1 Uncensored (Inferway)",
            "غير مقيّد", false
        ),
        inferway(
            "z-ai/glm-5.3-flash-uncensored", "GLM 5.3 Flash Uncensored (Inferway)",
            "غير مقيّد — سريع", false
        ),
        inferway(
            "z-ai/glm-5.4-uncensored", "GLM 5.4 Uncensored (Inferway)",
            "غير مقيّد", false
        ),

        // ------------------------------------------------------------ censored
        AiModel(
            "pollinations", "Pollinations", "Pollinations",
            "text.pollinations.ai", ModelKind.OPENAI,
            note = "مجاني من غير مفتاح — بيرد دايماً",
            baseUrl = "https://text.pollinations.ai/openai",
            wireModel = "openai",
            modelsUrl = "https://text.pollinations.ai/models",
            censored = true
        ),
        freeAi("auto-fast", "Free.ai Auto Fast", "أسرع اختيار عندهم — ٠.٤٨ ثانية"),
        freeAi("auto-coding", "Free.ai Auto Coding", "للكود — ٠.٣٥ ثانية"),
        freeAi("auto-reasoning", "Free.ai Auto Reasoning", "بيفكر قبل الرد — ٠.٥٣ ثانية"),
        AiModel(
            "kilo-flint", "Recursive Flint v1.1 (Kilo)", "Kilo Gateway",
            "api.kilo.ai", ModelKind.OPENAI,
            note = "من غير مفتاح — ١.١٣ ثانية",
            baseUrl = "https://api.kilo.ai/v1/chat/completions",
            wireModel = "recursive/flint-v1.1:free",
            modelsUrl = "https://api.kilo.ai/v1/models",
            censored = true
        ),
        AiModel(
            "llm7-gptoss", "GPT-OSS 20B (LLM7)", "LLM7.io",
            "api.llm7.io", ModelKind.OPENAI,
            note = "من غير مفتاح — بيرد من حقل reasoning",
            baseUrl = "https://api.llm7.io/v1/chat/completions",
            wireModel = "gpt-oss:20b",
            modelsUrl = "https://api.llm7.io/v1/models",
            censored = true
        ),
        AiModel(
            "kilo-small", "Kilo Auto Small", "Kilo Gateway",
            "api.kilo.ai", ModelKind.OPENAI,
            note = "من غير مفتاح — بيرد في نص ثانية",
            baseUrl = "https://api.kilo.ai/v1/chat/completions",
            wireModel = "kilo-auto/small",
            modelsUrl = "https://api.kilo.ai/v1/models",
            censored = true
        ),
        ovh(
            "Mistral-Small-3.2-24B-Instruct-2506", "Mistral Small 3.2 24B (OVH)",
            "من غير مفتاح — بيرد في ثانية"
        ),
        ovh("gpt-oss-20b", "GPT-OSS 20B (OVH)", "من غير مفتاح — ٠.٧٣ ثانية"),
        ovh("gpt-oss-120b", "GPT-OSS 120B (OVH)", "الأكبر عند OVH — ٠.٦٨ ثانية"),
        ovh("qwen3-vl-30b-a3b", "Qwen3 VL 30B A3B (OVH)", "من غير مفتاح — بيفهم صور"),
        horde(
            "Qwen/Qwen4-35B-A3B", "Qwen4 35B A3B", "Qwen",
            "النسخة العادية المقيّدة", true
        ),
        horde(
            "koboldcpp/gemma-4-E4B-it", "Gemma 4 E4B", "Gemma",
            "جوجل — مقيّد", true
        ),
        horde(
            "koboldcpp/Llama-3.2-3B-Instruct", "Llama 3.2 3B", "Llama",
            "مقيّد — أصغر واحد", true
        ),

        inferaft("qwen-3.8-27b", "Qwen 3.8 27B (Inferaft)", "مقيّد", true),
        inferaft("glm-5.3-flash", "GLM 5.3 Flash (Inferaft)", "مقيّد — سريع", true),
        inferaft("qwen4-35b", "Qwen4 35B (Inferaft)", "مقيّد", true),
        inferway("qwen/qwen4-35b-a3b", "Qwen4 35B A3B (Inferway)", "مقيّد", true),
        inferway("z-ai/glm-5.3", "GLM 5.3 (Inferway)", "مقيّد", true),
        freeModel("qwen4-max", "Qwen4 Max (FreeModel)", "مقيّد", true),
        freeModel("glm-5.3", "GLM 5.3 (FreeModel)", "مقيّد", true),
        freeModel("deepseek-v4-pro", "DeepSeek V4 Pro (FreeModel)", "مقيّد", true),
        freeModel("gemini-3.8-flash", "Gemini 3.8 Flash (FreeModel)", "مقيّد — سريع", true),

        // ------------------------------------- community Spaces (may come back)
        AiModel(
            "qwen4-35b", "Qwen4 35B A3B — Space", "Qwen",
            "wskwcwtjun-qwen4-35b-a3b.hf.space", ModelKind.GRADIO,
            api = "/v2/chat", note = "السيرفر الأصلي بتاع التطبيق", censored = true
        ),
        AiModel(
            "gemma4-31b", "Gemma 4 31B Abliterated — Space", "Gemma",
            "markpaulm-gemma-4-31b-it-abliterated.hf.space", ModelKind.GRADIO,
            api = "/chat", note = "جوجل — بلا قيود", censored = false
        ),
        AiModel(
            "qwen38-27b", "Qwen3.8 27B Uncensored — Space", "Qwen",
            "jonathancolletti-qwen3-8-27b-uncensored-demo.hf.space", ModelKind.GRADIO,
            api = "/respond", note = "غير مقيّد — بيفهم صور كمان", censored = false
        ),
        AiModel(
            "qwen38-27b-chat", "Qwen3.8 27B Uncensored Chat — Space", "Qwen",
            "microhero-qwen3-8-27b-uncensored-chat.hf.space", ModelKind.GRADIO,
            api = "/respond", note = "غير مقيّد", censored = false
        ),
        AiModel(
            "deepseek-v41", "DeepSeek V4.1 Flash Uncensored — Space", "DeepSeek",
            "hamidsahraye-deepseek-v4-1-flash-uncensored-fp8.hf.space", ModelKind.GRADIO,
            api = "/respond", note = "غير مقيّد", censored = false
        ),
        AiModel(
            "qwen35-9b-heretic", "Qwen3.5 9B Heretic — Space", "Qwen",
            "returnsql-davidau-qwen3-5-9b-claude-4-6-highiq-thinking-heretic-uncensored.hf.space",
            ModelKind.GRADIO, api = "/respond", note = "heretic — غير مقيّد", censored = false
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
    private val DEFAULT_COMPARE = listOf("horde-l3-8b-lunaris-v1-i1-q4-k-m", "afllm-free")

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

    /** Two or three models for the comparison screen; defaults to the first two. */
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
