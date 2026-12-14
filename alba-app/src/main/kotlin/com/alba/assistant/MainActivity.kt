package com.alba.assistant

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Assignment
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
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
 * voice, settings) reached from her slide-in side drawer;
 * the chat header's voice-call button leads to the same
 * voice screen. There is no bottom bar.
 */
class MainActivity : ComponentActivity() {

    /**
     * Whether the software keyboard is up, watched at the
     * window (the Compose WindowInsets.ime property does not
     * resolve in this Compose version; the platform listener
     * is unambiguous). The bottom bar reads this and steps
     * aside while he types.
     */
    val imeVisibleState = androidx.compose.runtime.mutableStateOf(false)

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
        // Her black box starts before anything else: if the
        // app dies, the crash lands in the log he can send.
        com.alba.assistant.diag.AlbaLog.init(this)
        com.alba.assistant.diag.AlbaLog.installCrashHandler()
        com.alba.assistant.diag.AlbaLog.info("App", "started")
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(window.decorView) { _, insets ->
            imeVisibleState.value =
                insets.isVisible(androidx.core.view.WindowInsetsCompat.Type.ime())
            insets
        }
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
                // App lock (Phase 5): when he turned it on, she
                // asks for his fingerprint / device credential
                // before showing anything of his.
                val lockOn = androidx.compose.runtime.remember {
                    com.alba.assistant.settings.LockStore(this).enabled()
                }
                var unlocked by androidx.compose.runtime.remember {
                    androidx.compose.runtime.mutableStateOf(!lockOn)
                }
                var lockError by androidx.compose.runtime.remember {
                    androidx.compose.runtime.mutableStateOf<String?>(null)
                }
                if (unlocked) {
                    AlbaNavShell()
                } else {
                    LockScreen(
                        error = lockError,
                        onUnlock = {
                            promptUnlock(
                                onSuccess = { unlocked = true },
                                onError = { lockError = it },
                            )
                        },
                    )
                    androidx.compose.runtime.LaunchedEffect(Unit) {
                        promptUnlock(
                            onSuccess = { unlocked = true },
                            onError = { lockError = it },
                        )
                    }
                }
            }
        }
    }

    /**
     * The system biometric / device-credential prompt — the
     * FRAMEWORK prompt (android.hardware.biometrics), on
     * purpose: the androidx prompt forces the activity to be a
     * FragmentActivity, and a FragmentActivity host breaks
     * every ActivityResult launcher in the app ("Can only use
     * lower 16 bits for requestCode" — the attach picker died
     * on tap, proven on the rig 2026-12-09). The framework
     * prompt needs no special activity at all.
     */
    private fun promptUnlock(onSuccess: () -> Unit, onError: (String) -> Unit) {
        val builder = android.hardware.biometrics.BiometricPrompt.Builder(this)
            .setTitle(getString(R.string.lock_title))
            .setSubtitle(getString(R.string.lock_subtitle))
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            builder.setAllowedAuthenticators(
                android.hardware.biometrics.BiometricManager.Authenticators.BIOMETRIC_STRONG or
                    android.hardware.biometrics.BiometricManager.Authenticators.DEVICE_CREDENTIAL,
            )
        } else {
            @Suppress("DEPRECATION")
            builder.setDeviceCredentialAllowed(true)
        }
        val prompt = builder.build()
        val executor = java.util.concurrent.Executor { command -> runOnUiThread(command) }
        prompt.authenticate(
            android.os.CancellationSignal(),
            executor,
            object : android.hardware.biometrics.BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(
                    result: android.hardware.biometrics.BiometricPrompt.AuthenticationResult?,
                ) {
                    onSuccess()
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence?) {
                    onError(errString?.toString() ?: getString(R.string.lock_failed))
                }
            },
        )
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
    const val HOME = "home"
    const val CHAT = "chat"
    const val VOICE = "voice"
    const val TASKS = "tasks"
    const val AUTOMATIONS = "automations"
    const val NOTIFICATIONS = "notifications"
    const val SETTINGS = "settings"
}

/**
 * Her locked face: portrait, a line, and the unlock button.
 * Nothing of his conversations exists behind this but the
 * system prompt itself.
 */
@Composable
private fun LockScreen(error: String?, onUnlock: () -> Unit) {
    androidx.compose.foundation.layout.Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally,
        verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
    ) {
        androidx.compose.foundation.Image(
            painter = androidx.compose.ui.res.painterResource(R.drawable.alba_portrait),
            contentDescription = null,
            modifier = Modifier
                .size(120.dp)
                .clip(androidx.compose.foundation.shape.CircleShape),
            contentScale = androidx.compose.ui.layout.ContentScale.Crop,
        )
        Text(
            text = stringResource(R.string.lock_title),
            style = androidx.compose.material3.MaterialTheme.typography.headlineSmall,
            modifier = Modifier.padding(top = 20.dp),
        )
        Text(
            text = stringResource(R.string.lock_subtitle),
            style = androidx.compose.material3.MaterialTheme.typography.bodyMedium,
            color = androidx.compose.material3.MaterialTheme.colorScheme.onSurface
                .copy(alpha = 0.7f),
            modifier = Modifier.padding(top = 6.dp),
        )
        if (error != null) {
            Text(
                text = error,
                style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
                color = androidx.compose.material3.MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(top = 10.dp),
            )
        }
        androidx.compose.material3.Button(
            onClick = onUnlock,
            modifier = Modifier.padding(top = 18.dp),
        ) {
            Text(stringResource(R.string.lock_unlock))
        }
    }
}

/** Keyboard visibility, shared with screens that must step aside while he types. */
val LocalImeVisible = androidx.compose.runtime.compositionLocalOf { false }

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

    // Phase 10 navigation: a bottom bar — Home, Chat, her
    // voice as a raised neon matte orb in the center, Tasks (with
    // Automations as its segmented sibling), Settings. The
    // drawer is retired; every destination is one tap away
    // and the current one is always visible.
    // While he types, the bar steps aside: it must never ride
    // above the keyboard and squeeze the input out of reach
    // (proven on the rig, 2026-12-10: with the bar and the
    // briefing both present, the chat input vanished entirely
    // on a short screen).
    val imeVisible = (context as? MainActivity)?.imeVisibleState?.value ?: false
    Scaffold(
        containerColor = Color.Transparent,
        bottomBar = {
            if (!imeVisible) {
                NeonMatteBottomBar(
                    currentRoute = currentRoute,
                    onNavigate = { navController.navigateTo(it) },
                )
            }
        },
    ) { padding ->
        androidx.compose.runtime.CompositionLocalProvider(
            LocalImeVisible provides imeVisible,
            androidx.compose.material3.LocalContentColor provides
                androidx.compose.material3.MaterialTheme.colorScheme.onBackground,
        ) {
        NavHost(
            navController = navController,
            startDestination = Routes.HOME,
            // imePadding is the keyboard fix on his Android
            // 15+ phone (2026-12-09): at targetSdk 36 the
            // system draws edge-to-edge and no longer resizes
            // the window for the keyboard, so adjustResize
            // alone left the input bar buried under it. The
            // IME inset now lifts the whole content; on older
            // Android the resized window reports a zero IME
            // inset, so nothing double-counts.
            modifier = Modifier
                .padding(padding)
                .imePadding()
                .background(com.alba.assistant.theme.neonMatteBackdrop()),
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
            composable(Routes.HOME) {
                com.alba.assistant.ui.home.HomeScreen(
                    onOpenChat = { navController.navigateTo(Routes.CHAT) },
                    onOpenVoice = { navController.navigateTo(Routes.VOICE) },
                    onOpenTasks = { navController.navigateTo(Routes.TASKS) },
                    onOpenAutomations = { navController.navigateTo(Routes.AUTOMATIONS) },
                    onOpenSettings = { navController.navigateTo(Routes.SETTINGS) },
                )
            }
            composable(Routes.CHAT) {
                ChatScreen(
                    onVoiceCall = { navController.navigateTo(Routes.VOICE) },
                )
            }
            composable(Routes.VOICE) {
                VoiceScreen(
                    onClose = { navController.popBackStack() },
                    onOpenSettings = { navController.navigateTo(Routes.SETTINGS) },
                )
            }
            composable(Routes.TASKS) {
                com.alba.assistant.ui.tasks.TasksScreen(
                    onOpenAutomations = { navController.navigateTo(Routes.AUTOMATIONS) },
                    onOpenNotifications = { navController.navigateTo(Routes.NOTIFICATIONS) },
                )
            }
            composable(Routes.AUTOMATIONS) {
                com.alba.assistant.ui.automation.AutomationsScreen(
                    onOpenTasks = { navController.navigateTo(Routes.TASKS) },
                    onOpenNotifications = { navController.navigateTo(Routes.NOTIFICATIONS) },
                )
            }
            composable(Routes.NOTIFICATIONS) {
                com.alba.assistant.ui.notifications.NotificationsScreen(
                    onOpenTasks = { navController.navigateTo(Routes.TASKS) },
                    onOpenAutomations = { navController.navigateTo(Routes.AUTOMATIONS) },
                )
            }
            composable(Routes.SETTINGS) {
                SettingsScreen()
            }
        }
        }
    }
}

/**
 * The NeonMatte bottom bar: four quiet destinations and her voice
 * raised in the middle on the neon matte gradient — the one
 * signature object in the navigation, everything else
 * whispers.
 */
@Composable
private fun NeonMatteBottomBar(
    currentRoute: String?,
    onNavigate: (String) -> Unit,
) {
    androidx.compose.material3.Surface(color = Color.Transparent) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp)
                .clip(RoundedCornerShape(26.dp))
                .background(MaterialTheme.colorScheme.surface)
                .padding(horizontal = 4.dp, vertical = 7.dp),
            horizontalArrangement = Arrangement.SpaceAround,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            NeonMatteNavItem(
                icon = Icons.Filled.Home,
                label = stringResource(R.string.nav_home),
                selected = currentRoute == Routes.HOME,
                onClick = { onNavigate(Routes.HOME) },
            )
            NeonMatteNavItem(
                icon = Icons.Filled.Chat,
                label = stringResource(R.string.nav_chat),
                selected = currentRoute == Routes.CHAT,
                onClick = { onNavigate(Routes.CHAT) },
            )
            // Voice is the primary action, elevated by shape and color rather than size alone.
            Box(
                modifier = Modifier
                    .size(50.dp)
                    .clip(CircleShape)
                    .background(com.alba.assistant.theme.holoLinearBrush())
                    .clickable { onNavigate(Routes.VOICE) },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Filled.Mic,
                    contentDescription = stringResource(R.string.nav_voice),
                    tint = Color(0xFF241632),
                    modifier = Modifier.size(24.dp),
                )
            }
            NeonMatteNavItem(
                icon = Icons.Filled.Assignment,
                label = stringResource(R.string.nav_tasks),
                selected = currentRoute == Routes.TASKS ||
                    currentRoute == Routes.AUTOMATIONS ||
                    currentRoute == Routes.NOTIFICATIONS,
                onClick = { onNavigate(Routes.TASKS) },
            )
            NeonMatteNavItem(
                icon = Icons.Filled.Settings,
                label = stringResource(R.string.nav_settings),
                selected = currentRoute == Routes.SETTINGS,
                onClick = { onNavigate(Routes.SETTINGS) },
            )
        }
    }
}

@Composable
private fun NeonMatteNavItem(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(16.dp))
            .background(
                if (selected) {
                    MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                } else {
                    Color.Transparent
                },
            )
            .clickable { onClick() }
            .padding(horizontal = 10.dp, vertical = 7.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = if (selected) {
                androidx.compose.material3.MaterialTheme.colorScheme.primary
            } else {
                androidx.compose.material3.MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f)
            },
            modifier = Modifier.size(21.dp),
        )
        Text(
            text = label,
            style = androidx.compose.material3.MaterialTheme.typography.labelSmall,
            color = if (selected) {
                androidx.compose.material3.MaterialTheme.colorScheme.primary
            } else {
                androidx.compose.material3.MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f)
            },
        )
    }
}

private fun androidx.navigation.NavController.navigateTo(route: String) {
    navigate(route) {
        popUpTo(graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}
