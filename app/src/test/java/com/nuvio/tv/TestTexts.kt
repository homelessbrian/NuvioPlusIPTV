package com.nuvio.tv

import android.content.Context
import android.content.ContextWrapper
import android.content.res.Configuration
import android.content.res.Resources
import org.robolectric.RuntimeEnvironment

/**
 * The Robolectric application, with a stand-in for every app text ("text-<id>"): host tests do not
 * package the app's own resources, so asking for one of its strings would throw.
 */
internal fun applicationWithTexts(): Context {
    val application = RuntimeEnvironment.getApplication()
    val texts = object : Resources(application.assets, application.resources.displayMetrics, application.resources.configuration) {
        override fun getText(id: Int): CharSequence = "text-$id"
    }
    return object : ContextWrapper(application) {
        override fun getApplicationContext(): Context = this
        override fun getResources(): Resources = texts
        override fun createConfigurationContext(configuration: Configuration): Context = this
    }
}
