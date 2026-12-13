package com.fearmikey.parley.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.fearmikey.parley.ui.theme.ParleyTheme

/** Single activity; also opened from the system TTS, recognizer and keyboard settings gears. */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent { ParleyTheme { ParleyNavigation() } }
    }
}

private enum class Screen { HOME, GUIDE, CUSTOM_WORDS, DICTATION_OPTIONS, SERVER, VOICES, PRONUNCIATION, MORE_VOICE, APP_VOICES }

@Composable
private fun ParleyNavigation(vm: SetupViewModel = viewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    var screen by rememberSaveable { mutableStateOf(if (ui.settings.onboarded) Screen.HOME else Screen.GUIDE) }
    var guideStep by rememberSaveable { mutableIntStateOf(GUIDE_WELCOME) }
    BackHandler(enabled = screen != Screen.HOME && screen != Screen.GUIDE) {
        screen = if (screen == Screen.APP_VOICES) Screen.MORE_VOICE else Screen.HOME
    }
    when (screen) {
        Screen.HOME -> HomeScreen(
            ui, vm,
            onOpenServer = { screen = Screen.SERVER },
            onOpenDictation = { screen = if (it == DictationPage.WORDS) Screen.CUSTOM_WORDS else Screen.DICTATION_OPTIONS },
            onOpenVoices = { screen = Screen.VOICES },
            onOpenGuide = { guideStep = it; screen = Screen.GUIDE },
            onOpenPronunciation = { screen = Screen.PRONUNCIATION },
            onOpenMoreVoice = { screen = Screen.MORE_VOICE },
        )
        Screen.GUIDE -> OnboardingScreen(ui, vm, guideStep) { screen = Screen.HOME }
        Screen.CUSTOM_WORDS -> CustomWordsScreen(ui, vm) { screen = Screen.HOME }
        Screen.DICTATION_OPTIONS -> DictationOptionsScreen(ui, vm) { screen = Screen.HOME }
        Screen.SERVER -> ServerScreen(ui, vm) { screen = Screen.HOME }
        Screen.VOICES -> VoicesScreen(ui, vm, onBack = { screen = Screen.HOME }, onOpenServer = { screen = Screen.SERVER })
        Screen.PRONUNCIATION -> PronunciationScreen(ui, vm) { screen = Screen.HOME }
        Screen.MORE_VOICE -> MoreVoiceScreen(ui, vm, onBack = { screen = Screen.HOME }, onOpenAppVoices = { screen = Screen.APP_VOICES })
        Screen.APP_VOICES -> AppVoicesScreen(ui, vm) { screen = Screen.MORE_VOICE }
    }
}
