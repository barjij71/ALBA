package com.alba.assistant

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.alba.assistant.settings.LanguageStore
import com.alba.assistant.theme.AlbaTheme
import com.alba.assistant.ui.chat.ChatScreen
import com.alba.assistant.ui.settings.SettingsScreen
import com.alba.assistant.ui.voice.VoiceScreen

/**
 * ALBA's single activity. The base context is wrapped with the
 * saved language before any resource loads, so the whole UI —
 * including Arabic RTL — follows the user's choice from the
 * first frame. Navigation is three real destinations (chat,
 * voice, settings); the chat header's voice-call button and the
 * bottom bar both lead to the same voice screen.
 */
class MainActivity : ComponentActivity() {

    companion object {
        /** Widget taps carry this: open straight into her voice screen. */
        const val EXTRA_OPEN_VOICE = "com.alba.assistant.OPEN_VOICE"
    }

    override fun attachBaseContext(newBase: Context) {
        val language = LanguageStore.current(newBase)
        super.attachBaseContext(LanguageStore.wrap(newBase, language))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handleShareIntent(intent)
        // Her routines speak through notifications — ask once,
        // at first launch, the way any assistant must.
        if (android.os.Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 7)
        }
        setContent {
            AlbaTheme {
                AlbaNavShell()
            }
        }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleShareIntent(intent)
    }

    /**
     * The share sheet lands here: text he shared becomes the
     * chat draft, an image becomes the pending attachment —
     * both through the graph's consume-once inbox, read by the
     * chat screen when it appears.
     */
    private fun handleShareIntent(intent: android.content.Intent?) {
        if (intent?.getBooleanExtra(EXTRA_OPEN_VOICE, false) == true) {
            AppGraph.get(this).offerOpenVoice()
        }
        if (intent?.action != android.content.Intent.ACTION_SEND) return
        val graph = AppGraph.get(this)
        when {
            intent.type?.startsWith("image/") == true -> {
                @Suppress("DEPRECATION")
                val uri = intent.getParcelableExtra<android.net.Uri>(
                    android.content.Intent.EXTRA_STREAM,
                )
                if (uri != null) graph.offerSharedImage(uri.toString())
            }
            intent.type == "text/plain" -> {
                intent.getStringExtra(android.content.Intent.EXTRA_TEXT)
                    ?.takeIf { it.isNotBlank() }
                    ?.let { graph.offerSharedText(it) }
            }
        }
    }
}

private object Routes {
    const val CHAT = "chat"
    const val VOICE = "voice"
    const val SETTINGS = "settings"
}

@Composable
private fun AlbaNavShell() {
    val navController = rememberNavController()
    val backStack by navController.currentBackStackEntryAsState()
    val currentRoute = backStack?.destination?.route
    val context = androidx.compose.ui.platform.LocalContext.current

    // A widget tap asks for her voice screen, once.
    androidx.compose.runtime.LaunchedEffect(Unit) {
        if (AppGraph.get(context).consumeOpenVoice()) {
            navController.navigateTo(Routes.VOICE)
        }
    }

    Scaffold(
        bottomBar = {
            NavigationBar(
                containerColor = com.alba.assistant.theme.NebulaSurface,
            ) {
                NavigationBarItem(
                    selected = currentRoute == Routes.CHAT,
                    onClick = { navController.navigateTo(Routes.CHAT) },
                    icon = { Icon(Icons.Filled.Chat, contentDescription = null) },
                    label = { Text(stringResource(R.string.nav_chat)) },
                )
                NavigationBarItem(
                    selected = currentRoute == Routes.VOICE,
                    onClick = { navController.navigateTo(Routes.VOICE) },
                    icon = { Icon(Icons.Filled.Call, contentDescription = null) },
                    label = { Text(stringResource(R.string.nav_voice)) },
                )
                NavigationBarItem(
                    selected = currentRoute == Routes.SETTINGS,
                    onClick = { navController.navigateTo(Routes.SETTINGS) },
                    icon = { Icon(Icons.Filled.Settings, contentDescription = null) },
                    label = { Text(stringResource(R.string.nav_settings)) },
                )
            }
        },
    ) { padding ->
        NavHost(
            navController = navController,
            startDestination = Routes.CHAT,
            modifier = Modifier.padding(padding),
            // Light, compositor-only transitions: a short fade
            // and a whisper of slide — no surface ever repaints
            // for beauty's sake.
            enterTransition = {
                androidx.compose.animation.fadeIn(
                    androidx.compose.animation.core.tween(200),
                ) + androidx.compose.animation.slideInHorizontally(
                    androidx.compose.animation.core.tween(200),
                ) { it / 14 }
            },
            exitTransition = {
                androidx.compose.animation.fadeOut(
                    androidx.compose.animation.core.tween(140),
                )
            },
            popEnterTransition = {
                androidx.compose.animation.fadeIn(
                    androidx.compose.animation.core.tween(200),
                )
            },
            popExitTransition = {
                androidx.compose.animation.fadeOut(
                    androidx.compose.animation.core.tween(140),
                )
            },
        ) {
            composable(Routes.CHAT) {
                ChatScreen(onVoiceCall = { navController.navigateTo(Routes.VOICE) })
            }
            composable(Routes.VOICE) {
                VoiceScreen(onClose = { navController.popBackStack() })
            }
            composable(Routes.SETTINGS) {
                SettingsScreen()
            }
        }
    }
}

private fun androidx.navigation.NavController.navigateTo(route: String) {
    navigate(route) {
        popUpTo(graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}
