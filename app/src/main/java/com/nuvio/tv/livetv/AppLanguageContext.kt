package com.nuvio.tv.livetv

import android.content.Context
import com.nuvio.tv.LocaleCache
import com.nuvio.tv.core.util.withAppLocale

private class AppLanguage(val base: Context, val tag: String, val context: Context)

@Volatile private var last: AppLanguage? = null

/**
 * The context to read texts from outside a screen, in the app's own language. [withAppLocale] builds a
 * new context on every call, and these texts are read while drawing and in loops, so one is kept for
 * the current language.
 */
fun Context.inAppLanguage(): Context {
    val tag = LocaleCache.localeTag.takeIf { it != LocaleCache.UNSET && it.isNotEmpty() } ?: return this
    val base = applicationContext ?: this
    last?.let { if (it.base === base && it.tag == tag) return it.context }
    return base.withAppLocale().also { last = AppLanguage(base, tag, it) }
}
