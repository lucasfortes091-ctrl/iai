package com.example.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChatBubble
import androidx.compose.material.icons.filled.Insights
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.outlined.AddComment
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Insights
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.R
import com.example.ui.components.LanguageSelectorPill
import com.example.ui.screens.BriefingScreen
import com.example.ui.screens.ChatScreen
import com.example.ui.screens.TranslatorScreen
import com.example.ui.screens.VisionScreen
import com.example.ui.theme.MagnosTheme
import kotlinx.coroutines.launch

enum class MagnosDestination(
    val route: String,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
) {
    CHAT("chat", R.string.nav_chat, Icons.Filled.ChatBubble, Icons.Outlined.ChatBubbleOutline),
    TRANSLATOR("translator", R.string.nav_translator, Icons.Filled.Translate, Icons.Outlined.Translate),
    VISION("vision", R.string.nav_vision, Icons.Filled.Visibility, Icons.Outlined.Visibility),
    BRIEFING("briefing", R.string.nav_briefing, Icons.Filled.Insights, Icons.Outlined.Insights)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MagnosApp() {
    val context = LocalContext.current
    val viewModel: MagnosViewModel = viewModel(
        factory = MagnosViewModel.provideFactory(context)
    )
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val chatState by viewModel.chatState.collectAsStateWithLifecycle()
    val translatorState by viewModel.translatorState.collectAsStateWithLifecycle()
    val visionState by viewModel.visionState.collectAsStateWithLifecycle()
    val briefingState by viewModel.briefingState.collectAsStateWithLifecycle()

    val navController = rememberNavController()
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route ?: MagnosDestination.CHAT.route

    val snackbarHostState = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()
    val copiedMessage = stringResource(R.string.copied_feedback)
    var showSettingsDialog by remember { mutableStateOf(false) }

    val showCopiedSnackbar: () -> Unit = {
        coroutineScope.launch {
            snackbarHostState.showSnackbar(copiedMessage)
        }
    }

    MagnosTheme(darkTheme = settings.darkObsidianMode) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val useNavRail = maxWidth >= 600.dp

            Scaffold(
                modifier = Modifier.fillMaxSize(),
                contentWindowInsets = WindowInsets(0, 0, 0, 0),
                snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
                topBar = {
                    TopAppBar(
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = MaterialTheme.colorScheme.background
                        ),
                        title = {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Surface(
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.primaryContainer,
                                    modifier = Modifier.size(34.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = Icons.Outlined.Public,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }
                                Column {
                                    Text(
                                        text = stringResource(R.string.app_name),
                                        style = MaterialTheme.typography.titleLarge
                                    )
                                    Text(
                                        text = stringResource(R.string.app_subtitle),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        },
                        actions = {
                            if (currentRoute == MagnosDestination.CHAT.route && chatState.messages.isNotEmpty()) {
                                IconButton(
                                    onClick = viewModel::startNewChat,
                                    modifier = Modifier.testTag("new_chat_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.AddComment,
                                        contentDescription = stringResource(R.string.action_new_chat)
                                    )
                                }
                            }
                            IconButton(
                                onClick = { showSettingsDialog = true },
                                modifier = Modifier.testTag("settings_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Settings,
                                    contentDescription = stringResource(R.string.action_settings)
                                )
                            }
                        }
                    )
                },
                bottomBar = {
                    if (!useNavRail) {
                        NavigationBar {
                            MagnosDestination.entries.forEach { dest ->
                                val selected = currentRoute == dest.route
                                NavigationBarItem(
                                    selected = selected,
                                    onClick = {
                                        navController.navigate(dest.route) {
                                            popUpTo(navController.graph.findStartDestination().id) {
                                                saveState = true
                                            }
                                            launchSingleTop = true
                                            restoreState = true
                                        }
                                    },
                                    icon = {
                                        Icon(
                                            imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                            contentDescription = stringResource(dest.labelRes)
                                        )
                                    },
                                    label = { Text(text = stringResource(dest.labelRes)) },
                                    modifier = Modifier.testTag("nav_tab_${dest.route}")
                                )
                            }
                        }
                    }
                }
            ) { innerPadding ->
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    if (useNavRail) {
                        NavigationRail(modifier = Modifier.fillMaxHeight()) {
                            MagnosDestination.entries.forEach { dest ->
                                val selected = currentRoute == dest.route
                                NavigationRailItem(
                                    selected = selected,
                                    onClick = {
                                        navController.navigate(dest.route) {
                                            popUpTo(navController.graph.findStartDestination().id) {
                                                saveState = true
                                            }
                                            launchSingleTop = true
                                            restoreState = true
                                        }
                                    },
                                    icon = {
                                        Icon(
                                            imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                            contentDescription = stringResource(dest.labelRes)
                                        )
                                    },
                                    label = { Text(text = stringResource(dest.labelRes)) },
                                    modifier = Modifier.testTag("nav_rail_${dest.route}")
                                )
                            }
                        }
                    }

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .imePadding(),
                        contentAlignment = Alignment.TopCenter
                    ) {
                        NavHost(
                            navController = navController,
                            startDestination = MagnosDestination.CHAT.route,
                            modifier = Modifier
                                .fillMaxSize()
                                .widthIn(max = 760.dp)
                        ) {
                            composable(MagnosDestination.CHAT.route) {
                                ChatScreen(
                                    uiState = chatState,
                                    isFirebaseConfigured = viewModel.isFirebaseConfigured,
                                    onSelectPersona = viewModel::selectPersona,
                                    onSelectLanguage = viewModel::selectChatLanguage,
                                    onAttachImage = viewModel::attachChatImage,
                                    onClearPendingImage = viewModel::clearPendingChatImage,
                                    onSendMessage = viewModel::sendChatMessage,
                                    onDismissError = viewModel::dismissChatError,
                                    onCopiedFeedback = showCopiedSnackbar
                                )
                            }
                            composable(MagnosDestination.TRANSLATOR.route) {
                                TranslatorScreen(
                                    uiState = translatorState,
                                    isFirebaseConfigured = viewModel.isFirebaseConfigured,
                                    onInputChanged = viewModel::updateTranslatorInput,
                                    onSourceLanguageSelected = viewModel::selectTranslatorSourceLanguage,
                                    onTargetLanguageSelected = viewModel::selectTranslatorTargetLanguage,
                                    onToneSelected = viewModel::selectTranslatorTone,
                                    onSwapLanguages = viewModel::swapTranslatorLanguages,
                                    onTranslate = viewModel::translateText,
                                    onCopiedFeedback = showCopiedSnackbar
                                )
                            }
                            composable(MagnosDestination.VISION.route) {
                                VisionScreen(
                                    uiState = visionState,
                                    isFirebaseConfigured = viewModel.isFirebaseConfigured,
                                    onImageSelected = viewModel::selectVisionImage,
                                    onPromptChanged = viewModel::updateVisionPrompt,
                                    onAnalyze = viewModel::analyzeVisionImage,
                                    onCopiedFeedback = showCopiedSnackbar
                                )
                            }
                            composable(MagnosDestination.BRIEFING.route) {
                                BriefingScreen(
                                    uiState = briefingState,
                                    isFirebaseConfigured = viewModel.isFirebaseConfigured,
                                    onTopicChanged = viewModel::updateBriefingTopic,
                                    onPresetSelected = viewModel::selectBriefingPreset,
                                    onGenerate = { viewModel.generateBriefing() },
                                    onCopiedFeedback = showCopiedSnackbar
                                )
                            }
                        }
                    }
                }
            }

            if (showSettingsDialog) {
                AlertDialog(
                    onDismissRequest = { showSettingsDialog = false },
                    title = { Text(text = stringResource(R.string.settings_title)) },
                    text = {
                        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = stringResource(R.string.settings_dark_mode),
                                        style = MaterialTheme.typography.titleMedium
                                    )
                                    Text(
                                        text = stringResource(R.string.settings_dark_mode_desc),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Switch(
                                    checked = settings.darkObsidianMode,
                                    onCheckedChange = viewModel::setDarkObsidianMode,
                                    modifier = Modifier.testTag("settings_dark_mode_switch")
                                )
                            }

                            LanguageSelectorPill(
                                label = stringResource(R.string.settings_default_lang),
                                selectedLanguage = settings.defaultLanguage,
                                languages = MAGNOS_SUPPORTED_LANGUAGES,
                                onLanguageSelected = viewModel::setDefaultLanguage,
                                testTag = "settings_default_language_selector",
                                modifier = Modifier.fillMaxWidth()
                            )

                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = stringResource(R.string.settings_engine_info),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = if (viewModel.isFirebaseConfigured) {
                                        stringResource(R.string.status_engine_ready)
                                    } else {
                                        stringResource(R.string.status_engine_unprovisioned)
                                    },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = if (viewModel.isFirebaseConfigured) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.secondary
                                    }
                                )
                            }
                        }
                    },
                    confirmButton = {
                        TextButton(
                            onClick = { showSettingsDialog = false },
                            modifier = Modifier.testTag("settings_close_button")
                        ) {
                            Text(text = stringResource(R.string.settings_close))
                        }
                    }
                )
            }
        }
    }
}
