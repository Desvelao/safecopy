package app.phone_usb_backup

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import android.graphics.Color
import androidx.compose.foundation.isSystemInDarkTheme
import app.phone_usb_backup.core.settings.ThemeMode
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import app.phone_usb_backup.backup.Notifications
import app.phone_usb_backup.data.SettingsRepository
import app.phone_usb_backup.settings.AppLanguage
import app.phone_usb_backup.ui.folders.FoldersScreen
import app.phone_usb_backup.ui.freeup.FreeUpScreen
import app.phone_usb_backup.ui.browse.BrowseScreen
import app.phone_usb_backup.ui.drives.DrivesScreen
import app.phone_usb_backup.ui.history.HistoryScreen
import app.phone_usb_backup.ui.home.HomeScreen
import app.phone_usb_backup.ui.home.HomeViewModel
import app.phone_usb_backup.ui.settings.SettingsScreen
import app.phone_usb_backup.ui.setup.SetupScreen
import app.phone_usb_backup.ui.theme.AppTheme
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity(), AppLanguage.Listener {
    @Inject lateinit var settingsRepo: SettingsRepository

    /** Set when the "Back up now?" notification opened the app. */
    private var promptBackup by mutableStateOf(false)

    /** Bumped when the language is switched by hand (before Android 13), so Compose reads the new strings. */
    private var languageVersion by mutableIntStateOf(0)

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLanguage.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        promptBackup = savedInstanceState == null && intent.getBooleanExtra(Notifications.EXTRA_PROMPT_BACKUP, false)
        setContent {
            val settings by settingsRepo.settings.collectAsStateWithLifecycle()
            val s = settings
            val mode = s?.theme ?: ThemeMode.SYSTEM
            val dark = mode == ThemeMode.DARK || (mode == ThemeMode.SYSTEM && isSystemInDarkTheme())
            // System bar icons follow the app's theme choice, not only the system's.
            LaunchedEffect(dark) {
                val style = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark }
                enableEdgeToEdge(style, style)
            }
            // Before Android 13 a language change only updates the resources (no configuration callback):
            // languageVersion makes Compose read them again. On 13+ LocalConfiguration changes by itself.
            val systemConfig = LocalConfiguration.current
            val version = languageVersion
            val config = remember(systemConfig, version) { Configuration(resources.configuration) }
            CompositionLocalProvider(LocalConfiguration provides config) {
                AppTheme(mode, s?.largeText ?: false, s?.highContrast ?: false) {
                    // The surface fills the whole window (including behind the system bars); screens inset their content.
                    Surface(Modifier.fillMaxSize()) {
                        when {
                            s == null -> {}
                            !s.setupDone -> SetupScreen()
                            else -> AppNav(promptBackup) { promptBackup = false }
                        }
                    }
                }
            }
        }
    }

    override fun onLanguageChanged() {
        languageVersion++
    }

    /** A language change (the app's or the system's) arrives here instead of restarting the screen. */
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        // Before Android 13 the resources go back to the language the screen started with: put the chosen one back.
        AppLanguage.reapply(this)
        Notifications.createChannels(applicationContext) // channel names follow the language
    }

    override fun onStart() {
        super.onStart()
        Notifications.appVisible = true
    }

    override fun onStop() {
        Notifications.appVisible = false
        super.onStop()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.getBooleanExtra(Notifications.EXTRA_PROMPT_BACKUP, false)) promptBackup = true
    }
}

@androidx.compose.runtime.Composable
private fun AppNav(promptBackup: Boolean, onPromptShown: () -> Unit) {
    val nav = rememberNavController()
    NavHost(nav, startDestination = "home") {
        composable("home") {
            val vm: HomeViewModel = hiltViewModel()
            LaunchedEffect(promptBackup) {
                if (promptBackup) {
                    vm.showPrompt()
                    onPromptShown()
                }
            }
            HomeScreen(
                onSettings = { nav.navigate("settings") },
                onHistory = { nav.navigate("history") },
                onUseOtherDrive = { nav.navigate("drives") },
                viewModel = vm,
            )
        }
        composable("history") { HistoryScreen(onBack = { nav.popBackStack() }) }
        composable("drives") {
            DrivesScreen(
                onBack = { nav.popBackStack() },
                onBrowse = { nav.navigate("browse") },
                // The check's progress is shown on the main screen, like a backup's.
                onCheckStarted = { nav.popBackStack("home", inclusive = false) },
            )
        }
        composable("browse") { BrowseScreen(onBack = { nav.popBackStack() }) }
        composable("settings") {
            SettingsScreen(onBack = { nav.popBackStack() }, onFolders = { nav.navigate("folders") }, onDrives = { nav.navigate("drives") }, onFreeUp = { nav.navigate("freeup") })
        }
        composable("freeup") { FreeUpScreen(onBack = { nav.popBackStack() }) }
        composable("folders") { FoldersScreen(onBack = { nav.popBackStack() }) }
    }
}
