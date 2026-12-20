package com.example.ai

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import org.json.JSONObject

private const val TAG = "MagnosAiRepo"
private const val PRIMARY_MODEL = "gemini-4-hydrogen"
private const val FALLBACK_MODEL = "gemini-3.5-flash-lite"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded",
)

enum class MagnosPersona(
    val systemPrompt: String
) {
    GLOBAL_CORE(
        "Você é a Magnos (IAI - Inteligência Artificial Internacional Magnos), uma IA cosmopolita, precisa e prestativa. " +
            "Responda no idioma solicitado ou no mesmo idioma da mensagem do usuário, com clareza, profundidade cultural e objetividade."
    ),
    DIPLOMACY(
        "Você é a Magnos no modo Diplomacia & Cultura. Forneça análises sensíveis a contextos culturais, geopolíticos e etiqueta internacional, " +
            "sempre com tom respeitoso, imparcial e articulado."
    ),
    EXECUTIVE(
        "Você é a Magnos no modo Executivo & Tecnologia. Entregue respostas diretas, estruturadas em tópicos acionáveis, " +
            "com rigor técnico e visão de negócios global."
    ),
    POLYGLOT(
        "Você é a Magnos no modo Tutor Poliglota. Explique nuances linguísticas, pronúncia, expressões idiomáticas e equivalências culturais " +
            "de forma didática e envolvente."
    )
}

data class TranslationResult(
    val translatedText: String,
    val detectedSourceLanguage: String,
    val pronunciationGuide: String,
    val culturalNote: String,
    val alternatives: List<String>
)

data class BriefingResult(
    val headline: String,
    val executiveSummary: String,
    val keyTakeaways: List<String>,
    val regionalImpact: String,
    val strategicAction: String
)

class FirebaseNotProvisionedException : IllegalStateException(
    "Firebase AI Logic não está provisionado neste projeto (google-services.json ausente). " +
        "Ative o Firebase AI Logic no projeto para conectar a Magnos ao Gemini."
)

class MagnosAiRepository(private val appContext: Context) {

    fun isFirebaseConfigured(): Boolean = FirebaseApp.getApps(appContext).isNotEmpty()

    private fun ensureFirebaseReady() {
        if (!isFirebaseConfigured()) {
            throw FirebaseNotProvisionedException()
        }
    }

    private val translationSchema by lazy {
        Schema.obj(
            properties = mapOf(
                "translatedText" to Schema.string(description = "Primary natural translation"),
                "detectedSourceLanguage" to Schema.string(description = "Detected or source language name"),
                "pronunciationGuide" to Schema.string(description = "Phonetic or pronunciation tip, empty if same script/obvious"),
                "culturalNote" to Schema.string(description = "Brief cultural and tone note in Portuguese"),
                "alternatives" to Schema.array(
                    items = Schema.string(),
                    description = "Up to 2 alternative idiomatic expressions"
                )
            )
        )
    }

    private val briefingSchema by lazy {
        Schema.obj(
            properties = mapOf(
                "headline" to Schema.string(description = "Concise executive headline"),
                "executiveSummary" to Schema.string(description = "2-3 sentence international overview"),
                "keyTakeaways" to Schema.array(
                    items = Schema.string(),
                    description = "3 to 5 crisp strategic takeaways"
                ),
                "regionalImpact" to Schema.string(description = "Cross-regional impact across global markets"),
                "strategicAction" to Schema.string(description = "Practical next step or strategic recommendation")
            )
        )
    }

    private val primaryVisionModel by lazy {
        Firebase.ai.generativeModel(
            modelName = PRIMARY_MODEL,
            generationConfig = generationConfig {
                thinkingConfig = thinkingConfig { thinkingLevel = ThinkingLevel.LOW }
            },
            systemInstruction = content {
                text(MagnosPersona.GLOBAL_CORE.systemPrompt)
            }
        )
    }

    private val fallbackVisionModel by lazy {
        Firebase.ai.generativeModel(
            modelName = FALLBACK_MODEL,
            generationConfig = generationConfig {
                thinkingConfig = thinkingConfig { thinkingLevel = ThinkingLevel.MINIMAL }
            },
            systemInstruction = content {
                text(MagnosPersona.GLOBAL_CORE.systemPrompt)
            }
        )
    }

    private val primaryTranslationModel by lazy {
        Firebase.ai.generativeModel(
            modelName = PRIMARY_MODEL,
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = translationSchema
                maxOutputTokens = 4096
                thinkingConfig = thinkingConfig { thinkingLevel = ThinkingLevel.LOW }
            }
        )
    }

    private val fallbackTranslationModel by lazy {
        Firebase.ai.generativeModel(
            modelName = FALLBACK_MODEL,
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = translationSchema
                maxOutputTokens = 4096
                thinkingConfig = thinkingConfig { thinkingLevel = ThinkingLevel.MINIMAL }
            }
        )
    }

    private val primaryBriefingModel by lazy {
        Firebase.ai.generativeModel(
            modelName = PRIMARY_MODEL,
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = briefingSchema
                maxOutputTokens = 4096
                thinkingConfig = thinkingConfig { thinkingLevel = ThinkingLevel.LOW }
            }
        )
    }

    private val fallbackBriefingModel by lazy {
        Firebase.ai.generativeModel(
            modelName = FALLBACK_MODEL,
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = briefingSchema
                maxOutputTokens = 4096
                thinkingConfig = thinkingConfig { thinkingLevel = ThinkingLevel.MINIMAL }
            }
        )
    }

    private fun createChatModel(
        modelName: String,
        level: ThinkingLevel,
        persona: MagnosPersona,
        responseLanguage: String
    ): GenerativeModel {
        val languageDirective = if (responseLanguage == "Automático") {
            "Responda automaticamente no mesmo idioma usado pelo usuário."
        } else {
            "Responda preferencialmente no idioma: $responseLanguage."
        }
        return Firebase.ai.generativeModel(
            modelName = modelName,
            generationConfig = generationConfig {
                thinkingConfig = thinkingConfig { thinkingLevel = level }
            },
            systemInstruction = content {
                text("${persona.systemPrompt}\n$languageDirective")
            }
        )
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) {
            return true
        }
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { phrase -> phrase in message }
        }
        return false
    }

    private suspend fun <T> runWithFallback(
        primary: GenerativeModel,
        fallback: GenerativeModel,
        block: suspend (GenerativeModel) -> T
    ): T {
        ensureFirebaseReady()
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primary) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out after ${PRIMARY_TIMEOUT_MS}ms; falling back", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) {
                throw e
            }
            Log.w(TAG, "Primary model hit transient error; falling back", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallback) }
    }

    suspend fun streamChatTurn(
        history: List<Content>,
        userText: String,
        attachedImage: Bitmap?,
        persona: MagnosPersona,
        responseLanguage: String,
        onStreamChunk: (String) -> Unit
    ): String {
        val primary = createChatModel(PRIMARY_MODEL, ThinkingLevel.LOW, persona, responseLanguage)
        val fallback = createChatModel(FALLBACK_MODEL, ThinkingLevel.MINIMAL, persona, responseLanguage)

        val messageContent = content("user") {
            if (attachedImage != null) {
                image(attachedImage)
            }
            text(userText)
        }

        return runWithFallback(primary, fallback) { model ->
            val chat = model.startChat(history = history)
            val accumulated = StringBuilder()
            chat.sendMessageStream(messageContent).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    accumulated.append(delta)
                    onStreamChunk(accumulated.toString())
                }
            }
            accumulated.toString()
        }
    }

    suspend fun translateStructured(
        text: String,
        sourceLanguage: String,
        targetLanguage: String,
        tone: String
    ): TranslationResult {
        val prompt = buildString {
            appendLine("Translate the following text accurately with international cultural intelligence.")
            appendLine("Source language: $sourceLanguage")
            appendLine("Target language: $targetLanguage")
            appendLine("Requested tone: $tone")
            appendLine("Provide culturalNote in Portuguese and up to 2 idiomatic alternatives in $targetLanguage.")
            appendLine("Text to translate:")
            append(text)
        }

        val jsonString = runWithFallback(primaryTranslationModel, fallbackTranslationModel) { model ->
            val buffer = StringBuilder()
            model.generateContentStream(prompt).collect { chunk ->
                buffer.append(chunk.text.orEmpty())
            }
            buffer.toString()
        }

        if (jsonString.isBlank()) {
            throw IllegalStateException("Empty translation response")
        }

        val json = JSONObject(jsonString)
        val altArray = json.optJSONArray("alternatives")
        val alternatives = if (altArray != null) {
            (0 until altArray.length()).mapNotNull { idx ->
                altArray.optString(idx).takeIf { it.isNotBlank() }
            }
        } else {
            emptyList()
        }

        return TranslationResult(
            translatedText = json.getString("translatedText"),
            detectedSourceLanguage = json.optString("detectedSourceLanguage", sourceLanguage),
            pronunciationGuide = json.optString("pronunciationGuide", ""),
            culturalNote = json.optString("culturalNote", ""),
            alternatives = alternatives
        )
    }

    suspend fun streamVisionAnalysis(
        bitmap: Bitmap,
        prompt: String,
        responseLanguage: String,
        onStreamChunk: (String) -> Unit
    ): String {
        val fullPrompt = if (responseLanguage == "Automático") {
            prompt
        } else {
            "$prompt\n\nResponda no idioma: $responseLanguage."
        }
        val inputContent = content {
            image(bitmap)
            text(fullPrompt)
        }

        return runWithFallback(primaryVisionModel, fallbackVisionModel) { model ->
            val accumulated = StringBuilder()
            model.generateContentStream(inputContent).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    accumulated.append(delta)
                    onStreamChunk(accumulated.toString())
                }
            }
            accumulated.toString()
        }
    }

    suspend fun generateBriefing(
        topic: String,
        responseLanguage: String
    ): BriefingResult {
        val lang = if (responseLanguage == "Automático") "Português" else responseLanguage
        val prompt = """
            Você é a Magnos (IAI - Inteligência Artificial Internacional).
            Gere um briefing estratégico internacional estruturado sobre o tema: "$topic".
            Escreva todos os campos no idioma: $lang.
            Seja objetivo, analítico e relevante para tomadores de decisão globais.
        """.trimIndent()

        val jsonString = runWithFallback(primaryBriefingModel, fallbackBriefingModel) { model ->
            val buffer = StringBuilder()
            model.generateContentStream(prompt).collect { chunk ->
                buffer.append(chunk.text.orEmpty())
            }
            buffer.toString()
        }

        if (jsonString.isBlank()) {
            throw IllegalStateException("Empty briefing response")
        }

        val json = JSONObject(jsonString)
        val takeawaysArray = json.optJSONArray("keyTakeaways")
        val takeaways = if (takeawaysArray != null) {
            (0 until takeawaysArray.length()).mapNotNull { idx ->
                takeawaysArray.optString(idx).takeIf { it.isNotBlank() }
            }
        } else {
            emptyList()
        }

        return BriefingResult(
            headline = json.getString("headline"),
            executiveSummary = json.getString("executiveSummary"),
            keyTakeaways = takeaways,
            regionalImpact = json.getString("regionalImpact"),
            strategicAction = json.getString("strategicAction")
        )
    }
}
