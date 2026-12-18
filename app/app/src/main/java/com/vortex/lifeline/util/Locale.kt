package com.vortex.lifeline.util

import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import java.util.Locale

/**
 * In-app language (English, Tamil, Hindi). Wrap every Context that shows text:
 * the activity in attachBaseContext, and receivers/workers before calling getString.
 * Until the user picks one, the phone's language is used when supported.
 */
object LocaleHelper {
    val languages = listOf("en" to "English", "ta" to "தமிழ்", "hi" to "हिन्दी")

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("lang", Context.MODE_PRIVATE)

    fun tag(ctx: Context): String {
        prefs(ctx).getString("tag", null)?.let { return it }
        val system = Resources.getSystem().configuration.locales[0].language
        return if (languages.any { it.first == system }) system else "en"
    }

    fun set(ctx: Context, tag: String) {
        prefs(ctx).edit().putString("tag", tag).apply()
    }

    fun wrap(ctx: Context): Context {
        val locale = Locale.forLanguageTag(tag(ctx))
        Locale.setDefault(locale)
        val config = Configuration(ctx.resources.configuration)
        config.setLocale(locale)
        return ctx.createConfigurationContext(config)
    }
}

/** Localized string for non-UI code (view model, workers, receivers). */
fun Context.tr(@androidx.annotation.StringRes id: Int, vararg args: Any): String =
    LocaleHelper.wrap(this).getString(id, *args)
