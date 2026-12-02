package app.phone_usb_backup.settings

import android.app.Activity
import android.app.LocaleManager
import android.content.Context
import android.content.ContextWrapper
import android.content.res.Configuration
import android.content.res.Resources
import android.os.Build
import android.os.LocaleList
import app.phone_usb_backup.backup.Notifications
import java.util.Locale

/**
 * Per-app language. "" means follow the system language, which Android already resolves to the closest
 * language the app has and falls back to English (the default resources) when it has none.
 *
 * On Android 13+ the system stores the choice (and shows it in the system's per-app language settings).
 * Before that the choice lives in a small preferences file and is applied in `attachBaseContext`,
 * because it has to be known synchronously, before any screen is drawn.
 */
object AppLanguage {
    const val SYSTEM = ""

    /**
     * Language tags the app is translated into: the one list the Settings screen shows. Keep it in step with
     * `res/xml/locales_config.xml` (a unit test checks they match).
     */
    val supported = listOf("en", "es", "de", "fr", "it")

    /** A language in its own name, capitalised: "English", "Español" (never translated). */
    fun nativeName(tag: String): String {
        val locale = Locale.forLanguageTag(tag)
        return locale.getDisplayName(locale).replaceFirstChar { it.titlecase(locale) }
    }

    private const val PREFS = "language"
    private const val KEY = "tag"

    fun current(context: Context): String {
        val tag = if (Build.VERSION.SDK_INT >= 33) {
            val locales = context.getSystemService(LocaleManager::class.java).applicationLocales
            if (locales.isEmpty) SYSTEM else locales[0].language
        } else {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, SYSTEM) ?: SYSTEM
        }
        return if (tag in supported) tag else SYSTEM
    }

    /** Saves the choice. Then call [applyInPlace] to switch the open screen. */
    fun set(context: Context, tag: String) {
        if (Build.VERSION.SDK_INT >= 33) {
            context.getSystemService(LocaleManager::class.java).applicationLocales =
                if (tag == SYSTEM) LocaleList.getEmptyLocaleList() else LocaleList.forLanguageTags(tag)
        } else {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, tag).apply()
            applyToApp(context.applicationContext, tag)
        }
    }

    /**
     * Before Android 13 the application context keeps the language it started with, and notifications and the
     * default locale come from it: switch it too, so they follow the new choice without a restart.
     */
    private fun applyToApp(app: Context, tag: String) {
        val locale = if (tag == SYSTEM) Resources.getSystem().configuration.locales[0] else Locale.forLanguageTag(tag)
        Locale.setDefault(locale)
        val res = app.resources
        val config = Configuration(res.configuration).apply { setLocale(locale) }
        @Suppress("DEPRECATION") // the only way to change a running context's language before Android 13
        res.updateConfiguration(config, res.displayMetrics)
        Notifications.createChannels(app) // channel names follow the language
    }

    /**
     * Before Android 13, every configuration change (rotation, dark mode, font size, the system language) rebuilds the
     * resources with the language the process or screen started with. Call this from `onConfigurationChanged` of the
     * application ([context] is it) and of the activity (it is an [Activity]) to put the chosen language back.
     */
    fun reapply(context: Context) {
        if (Build.VERSION.SDK_INT >= 33) return
        val tag = current(context)
        if (context is Activity) applyInPlace(context, tag) else applyToApp(context.applicationContext, tag)
    }

    /** Implemented by the activity: redraw with the language its resources now hold (before Android 13). */
    interface Listener {
        fun onLanguageChanged()
    }

    /**
     * Switches the open screen to the new language without restarting it (a restart flashes a black screen).
     * Android 13+ does this itself through `onConfigurationChanged` (the activity declares `configChanges`).
     */
    fun applyInPlace(context: Context, tag: String) {
        if (Build.VERSION.SDK_INT >= 33) return
        var c = context
        while (c is ContextWrapper) {
            if (c is Activity) {
                val locale = if (tag == SYSTEM) Resources.getSystem().configuration.locales[0] else Locale.forLanguageTag(tag)
                val res = c.resources
                val config = Configuration(res.configuration).apply { setLocale(locale) }
                @Suppress("DEPRECATION") // the only way to change a running context's language before Android 13
                res.updateConfiguration(config, res.displayMetrics)
                (c as? Listener)?.onLanguageChanged()
                return
            }
            c = c.baseContext
        }
    }

    /** For `attachBaseContext` of the application and the activity. A no-op on Android 13+ and for "system". */
    fun wrap(base: Context): Context {
        if (Build.VERSION.SDK_INT >= 33) return base
        val tag = current(base)
        if (tag == SYSTEM) return base
        val locale = Locale.forLanguageTag(tag)
        Locale.setDefault(locale)
        val config = android.content.res.Configuration(base.resources.configuration)
        config.setLocale(locale)
        return base.createConfigurationContext(config)
    }
}
