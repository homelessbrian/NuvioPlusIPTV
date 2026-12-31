/*
 * Copyright (C) 2026 homelessbrian
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.tv.youtube

import android.content.Context
import com.liskovsoft.mediaserviceinterfaces.data.MediaItemFormatInfo
import com.liskovsoft.youtubeapi.videoinfo.V2.VideoInfoService

/**
 * Which kind of YouTube app the links are asked for as (a "client"). YouTube refuses one of them from time to time, so
 * every lookup starts with the one whose links worked last on this device. NuTube and Music share it.
 */
internal object YouTubeLinks {
    private const val PREFS = "nutube_links"
    private const val KEY = "client"

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Before a lookup that has nothing to avoid, and before the engine is reset. */
    fun start(context: Context) {
        runCatching { VideoInfoService.setFirstClient(prefs(context).getString(KEY, null)) }
    }

    /** [client]'s links replaced refused ones. When it's refused as well, the one after it takes its place. */
    fun worked(context: Context, client: String?) {
        if (!client.isNullOrBlank()) prefs(context).edit().putString(KEY, client).apply()
    }
}

/** The client that gave these links. The TV ones all share one YouTube name, so the engine's own name tells them apart. */
internal val MediaItemFormatInfo.client: String?
    get() = clientInfo?.let { (it as? Enum<*>)?.name ?: it.clientName }
