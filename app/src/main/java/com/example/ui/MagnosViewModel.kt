package com.example.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.ai.BriefingResult
import com.example.ai.MagnosAiRepository
import com.example.ai.MagnosPersona
import com.example.ai.TranslationResult
import com.example.data.MagnosPreferencesRepository
import com.example.data.MagnosUserSettings
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.content
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

private const val TAG = "MagnosViewModel"
private const val MAX_IMAGE_DIMENSION = 1536

val MAGNOS_SUPPORTED_LANGUAGES = listOf(
    "Automático",
    "Português",
    "English",
    "Español",
    "Français",
    "Deutsch",
    "Italiano",
    "日本語",
    "中文",
    "العربية",
    "한국어",
    "Русский"
)

val TRANSLATOR_TONES = listOf(
    "Natural",
    "Diplomático",
    "Executivo",
    "Casual"
)

val BRIEFING_PRESETS = listOf(
    "América Latina & Tecnologia",
    "União Europeia & Regulação de IA",
    "Ásia-Pacífico & Semicondutores",
    "Transição Energética Global",
    "Economia & Mercados Emergentes"
)

data class ChatMessage(
    val id: String = UUID.randomUUID().toString(),
    val isUser: Boolean,
    val text: String,
    val attachedImage: Bitmap? = null,
    val isStreaming: Boolean = false
)

sealed interface AsyncUiState<out T> {
    data object Idle : AsyncUiState<Nothing>
    data object Loading : AsyncUiState<Nothing>
    data class Streaming(val partialText: String) : AsyncUiState<Nothing>
    data class Success<T>(val data: T) : AsyncUiState<T>
    data class Error(val message: String) : AsyncUiState<Nothing>
}

data class MagnosChatUiState(
    val messages: List<ChatMessage> = emptyList(),
    val selectedPersona: MagnosPersona = MagnosPersona.GLOBAL_CORE,
    val selectedLanguage: String = "Automático",
    val pendingImageUri: Uri? = null,
    val pendingImageBitmap: Bitmap? = null,
    val isGenerating: Boolean = false,
    val errorMessage: String? = null
)

data class TranslatorUiState(
    val sourceText: String = "",
    val sourceLanguage: String = "Automático",
    val targetLanguage: String = "English",
    val selectedTone: String = "Natural",
    val resultState: AsyncUiState<TranslationResult> = AsyncUiState.Idle
)

data class VisionUiState(
    val selectedImageUri: Uri? = null,
    val selectedBitmap: Bitmap? = null,
    val prompt: String = "",
    val resultState: AsyncUiState<String> = AsyncUiState.Idle
)

data class BriefingUiState(
    val customTopic: String = "",
    val selectedPreset: String = BRIEFING_PRESETS.first(),
    val resultState: AsyncUiState<BriefingResult> = AsyncUiState.Idle
)

class MagnosViewModel(
    private val appContext: Context,
    private val aiRepository: MagnosAiRepository,
    private val preferencesRepository: MagnosPreferencesRepository
) : ViewModel() {

    val isFirebaseConfigured: Boolean = aiRepository.isFirebaseConfigured()

    val settings: StateFlow<MagnosUserSettings> = preferencesRepository.settingsFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = MagnosUserSettings()
    )

    private val _chatState = MutableStateFlow(MagnosChatUiState())
    val chatState: StateFlow<MagnosChatUiState> = _chatState.asStateFlow()

    private val _translatorState = MutableStateFlow(TranslatorUiState())
    val translatorState: StateFlow<TranslatorUiState> = _translatorState.asStateFlow()

    private val _visionState = MutableStateFlow(VisionUiState())
    val visionState: StateFlow<VisionUiState> = _visionState.asStateFlow()

    private val _briefingState = MutableStateFlow(BriefingUiState())
    val briefingState: StateFlow<BriefingUiState> = _briefingState.asStateFlow()

    private val conversationHistory = mutableListOf<Content>()

    init {
        viewModelScope.launch {
            preferencesRepository.settingsFlow.collect { userSettings ->
                _chatState.update { current ->
                    if (current.messages.isEmpty()) {
                        current.copy(selectedLanguage = userSettings.defaultLanguage)
                    } else {
                        current
                    }
                }
            }
        }
    }

    fun setDarkObsidianMode(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setDarkObsidianMode(enabled)
        }
    }

    fun setDefaultLanguage(language: String) {
        viewModelScope.launch {
            preferencesRepository.setDefaultLanguage(language)
            _chatState.update { it.copy(selectedLanguage = language) }
        }
    }

    fun selectPersona(persona: MagnosPersona) {
        _chatState.update { it.copy(selectedPersona = persona) }
    }

    fun selectChatLanguage(language: String) {
        _chatState.update { it.copy(selectedLanguage = language) }
    }

    fun attachChatImage(uri: Uri?) {
        if (uri == null) return
        viewModelScope.launch {
            val bitmap = decodeScaledBitmap(uri)
            if (bitmap != null) {
                _chatState.update {
                    it.copy(
                        pendingImageUri = uri,
                        pendingImageBitmap = bitmap,
                        errorMessage = null
                    )
                }
            } else {
                _chatState.update {
                    it.copy(errorMessage = "Não foi possível carregar a imagem selecionada.")
                }
            }
        }
    }

    fun clearPendingChatImage() {
        _chatState.update { it.copy(pendingImageUri = null, pendingImageBitmap = null) }
    }

    fun startNewChat() {
        conversationHistory.clear()
        _chatState.update {
            MagnosChatUiState(
                selectedPersona = it.selectedPersona,
                selectedLanguage = settings.value.defaultLanguage
            )
        }
    }

    fun dismissChatError() {
        _chatState.update { it.copy(errorMessage = null) }
    }

    fun sendChatMessage(rawPrompt: String) {
        val prompt = rawPrompt.trim()
        val attachedBitmap = _chatState.value.pendingImageBitmap
        if (prompt.isEmpty() && attachedBitmap == null) return
        if (_chatState.value.isGenerating) return

        val effectivePrompt = prompt.ifEmpty { "Analise esta imagem em detalhes." }
        val userMsg = ChatMessage(
            isUser = true,
            text = effectivePrompt,
            attachedImage = attachedBitmap
        )
        val assistantMsgId = UUID.randomUUID().toString()
        val placeholderAssistantMsg = ChatMessage(
            id = assistantMsgId,
            isUser = false,
            text = "",
            isStreaming = true
        )

        val currentPersona = _chatState.value.selectedPersona
        val currentLanguage = _chatState.value.selectedLanguage
        val historySnapshot = conversationHistory.toList()

        _chatState.update {
            it.copy(
                messages = it.messages + userMsg + placeholderAssistantMsg,
                pendingImageUri = null,
                pendingImageBitmap = null,
                isGenerating = true,
                errorMessage = null
            )
        }

        viewModelScope.launch {
            try {
                val replyText = aiRepository.streamChatTurn(
                    history = historySnapshot,
                    userText = effectivePrompt,
                    attachedImage = attachedBitmap,
                    persona = currentPersona,
                    responseLanguage = currentLanguage
                ) { partial ->
                    _chatState.update { state ->
                        state.copy(
                            messages = state.messages.map { msg ->
                                if (msg.id == assistantMsgId) {
                                    msg.copy(text = partial, isStreaming = true)
                                } else {
                                    msg
                                }
                            }
                        )
                    }
                }

                if (replyText.isNotBlank()) {
                    conversationHistory.add(
                        content("user") {
                            if (attachedBitmap != null) image(attachedBitmap)
                            text(effectivePrompt)
                        }
                    )
                    conversationHistory.add(content("model") { text(replyText) })
                    _chatState.update { state ->
                        state.copy(
                            messages = state.messages.map { msg ->
                                if (msg.id == assistantMsgId) {
                                    msg.copy(text = replyText, isStreaming = false)
                                } else {
                                    msg
                                }
                            },
                            isGenerating = false
                        )
                    }
                } else {
                    removeStreamingPlaceholderAndSetError(
                        assistantMsgId,
                        "O modelo retornou uma resposta vazia."
                    )
                }
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Chat timed out", e)
                removeStreamingPlaceholderAndSetError(
                    assistantMsgId,
                    "A solicitação expirou após a tentativa alternativa. Tente novamente."
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Chat generation failed", e)
                removeStreamingPlaceholderAndSetError(
                    assistantMsgId,
                    e.localizedMessage ?: "Falha na comunicação com a Magnos."
                )
            }
        }
    }

    private fun removeStreamingPlaceholderAndSetError(assistantMsgId: String, message: String) {
        _chatState.update { state ->
            state.copy(
                messages = state.messages.filterNot { it.id == assistantMsgId && it.text.isBlank() }
                    .map { if (it.id == assistantMsgId) it.copy(isStreaming = false) else it },
                isGenerating = false,
                errorMessage = message
            )
        }
    }

    // --- Translator ---
    fun updateTranslatorInput(text: String) {
        _translatorState.update { it.copy(sourceText = text) }
    }

    fun selectTranslatorSourceLanguage(lang: String) {
        _translatorState.update { it.copy(sourceLanguage = lang) }
    }

    fun selectTranslatorTargetLanguage(lang: String) {
        _translatorState.update { it.copy(targetLanguage = lang) }
    }

    fun selectTranslatorTone(tone: String) {
        _translatorState.update { it.copy(selectedTone = tone) }
    }

    fun swapTranslatorLanguages() {
        _translatorState.update { state ->
            if (state.sourceLanguage == "Automático") {
                state.copy(
                    sourceLanguage = state.targetLanguage,
                    targetLanguage = "Português"
                )
            } else {
                state.copy(
                    sourceLanguage = state.targetLanguage,
                    targetLanguage = state.sourceLanguage
                )
            }
        }
    }

    fun translateText() {
        val state = _translatorState.value
        val text = state.sourceText.trim()
        if (text.isEmpty()) return

        viewModelScope.launch {
            _translatorState.update { it.copy(resultState = AsyncUiState.Loading) }
            try {
                val result = aiRepository.translateStructured(
                    text = text,
                    sourceLanguage = state.sourceLanguage,
                    targetLanguage = state.targetLanguage,
                    tone = state.selectedTone
                )
                _translatorState.update {
                    it.copy(resultState = AsyncUiState.Success(result))
                }
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Translation timed out", e)
                _translatorState.update {
                    it.copy(
                        resultState = AsyncUiState.Error(
                            "A tradução expirou. Tente novamente."
                        )
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Translation failed", e)
                _translatorState.update {
                    it.copy(
                        resultState = AsyncUiState.Error(
                            e.localizedMessage ?: "Não foi possível traduzir."
                        )
                    )
                }
            }
        }
    }

    // --- Vision ---
    fun selectVisionImage(uri: Uri?) {
        if (uri == null) return
        viewModelScope.launch {
            val bitmap = decodeScaledBitmap(uri)
            if (bitmap != null) {
                _visionState.update {
                    it.copy(
                        selectedImageUri = uri,
                        selectedBitmap = bitmap,
                        resultState = AsyncUiState.Idle
                    )
                }
            } else {
                _visionState.update {
                    it.copy(
                        resultState = AsyncUiState.Error("Não foi possível carregar a imagem selecionada.")
                    )
                }
            }
        }
    }

    fun updateVisionPrompt(prompt: String) {
        _visionState.update { it.copy(prompt = prompt) }
    }

    fun analyzeVisionImage(overridePrompt: String? = null) {
        val state = _visionState.value
        val bitmap = state.selectedBitmap ?: return
        val effectivePrompt = (overridePrompt ?: state.prompt).trim()
            .ifEmpty { "Descreva detalhadamente esta imagem, identifique qualquer texto e contextualize cultural ou tecnicamente." }

        if (overridePrompt != null) {
            _visionState.update { it.copy(prompt = overridePrompt) }
        }

        viewModelScope.launch {
            _visionState.update { it.copy(resultState = AsyncUiState.Loading) }
            try {
                val fullText = aiRepository.streamVisionAnalysis(
                    bitmap = bitmap,
                    prompt = effectivePrompt,
                    responseLanguage = settings.value.defaultLanguage
                ) { partial ->
                    _visionState.update {
                        it.copy(resultState = AsyncUiState.Streaming(partial))
                    }
                }
                if (fullText.isNotBlank()) {
                    _visionState.update {
                        it.copy(resultState = AsyncUiState.Success(fullText))
                    }
                } else {
                    _visionState.update {
                        it.copy(resultState = AsyncUiState.Error("O modelo retornou uma análise vazia."))
                    }
                }
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Vision timed out", e)
                _visionState.update {
                    it.copy(resultState = AsyncUiState.Error("A análise visual expirou. Tente novamente."))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Vision analysis failed", e)
                _visionState.update {
                    it.copy(
                        resultState = AsyncUiState.Error(
                            e.localizedMessage ?: "Falha na análise visual."
                        )
                    )
                }
            }
        }
    }

    // --- Briefing ---
    fun updateBriefingTopic(topic: String) {
        _briefingState.update { it.copy(customTopic = topic) }
    }

    fun selectBriefingPreset(preset: String) {
        _briefingState.update { it.copy(selectedPreset = preset, customTopic = preset) }
        generateBriefing(preset)
    }

    fun generateBriefing(explicitTopic: String? = null) {
        val topic = (explicitTopic ?: _briefingState.value.customTopic)
            .ifBlank { _briefingState.value.selectedPreset }
            .trim()

        viewModelScope.launch {
            _briefingState.update { it.copy(resultState = AsyncUiState.Loading) }
            try {
                val briefing = aiRepository.generateBriefing(
                    topic = topic,
                    responseLanguage = settings.value.defaultLanguage
                )
                _briefingState.update {
                    it.copy(resultState = AsyncUiState.Success(briefing))
                }
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Briefing timed out", e)
                _briefingState.update {
                    it.copy(resultState = AsyncUiState.Error("O briefing expirou. Tente novamente."))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Briefing generation failed", e)
                _briefingState.update {
                    it.copy(
                        resultState = AsyncUiState.Error(
                            e.localizedMessage ?: "Falha ao gerar briefing."
                        )
                    )
                }
            }
        }
    }

    private suspend fun decodeScaledBitmap(uri: Uri): Bitmap? = withContext(Dispatchers.IO) {
        try {
            val raw = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val source = ImageDecoder.createSource(appContext.contentResolver, uri)
                ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                    val maxDim = maxOf(info.size.width, info.size.height)
                    if (maxDim > MAX_IMAGE_DIMENSION) {
                        val scale = MAX_IMAGE_DIMENSION.toFloat() / maxDim.toFloat()
                        decoder.setTargetSize(
                            (info.size.width * scale).toInt().coerceAtLeast(1),
                            (info.size.height * scale).toInt().coerceAtLeast(1)
                        )
                    }
                    decoder.isMutableRequired = true
                }
            } else {
                @Suppress("DEPRECATION")
                val original = MediaStore.Images.Media.getBitmap(appContext.contentResolver, uri)
                val maxDim = maxOf(original.width, original.height)
                if (maxDim > MAX_IMAGE_DIMENSION) {
                    val scale = MAX_IMAGE_DIMENSION.toFloat() / maxDim.toFloat()
                    Bitmap.createScaledBitmap(
                        original,
                        (original.width * scale).toInt().coerceAtLeast(1),
                        (original.height * scale).toInt().coerceAtLeast(1),
                        true
                    )
                } else {
                    original
                }
            }
            raw
        } catch (e: Exception) {
            Log.e(TAG, "Failed to decode bitmap from URI", e)
            null
        }
    }

    companion object {
        fun provideFactory(context: Context): ViewModelProvider.Factory {
            val appCtx = context.applicationContext
            return object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return MagnosViewModel(
                        appContext = appCtx,
                        aiRepository = MagnosAiRepository(appCtx),
                        preferencesRepository = MagnosPreferencesRepository(appCtx)
                    ) as T
                }
            }
        }
    }
}
