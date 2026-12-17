/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.nuvio.tv.core.webhook

import android.content.Context
import com.nuvio.vpn.android.VpnHttpClient
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import okhttp3.Call
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

// Keep the secret out of generated toString methods, sync, diagnostics and backup exports.
internal class HookConfig(val url: String, val options: WebhookOptions)

internal object PlaybackHooks {
    private val config = MutableStateFlow<HookConfig?>(null)
    val liveEnabled = config.map { it != null && it.options.enabled && it.options.live }.distinctUntilChanged()
    val options get() = config.value?.options ?: disabled
    private val disabled = WebhookOptions()
    private fun prefs(context: Context) =
        context.getSharedPreferences("local_playback_webhook", Context.MODE_PRIVATE)

    @Synchronized fun load(context: Context): HookConfig {
        config.value?.let { return it }
        val p = prefs(context)
        return HookConfig(p.getString("url", "").orEmpty(), WebhookOptions(
            enabled = p.getBoolean("enabled", false),
            movies = p.getBoolean("movies", true),
            episodes = p.getBoolean("episodes", true),
            live = p.getBoolean("live", false),
            chapters = p.getBoolean("chapters", true),
            credits = p.getBoolean("credits", true),
            continuous = p.getBoolean("continuous", true)
        )).also { config.value = it }
    }

    @Synchronized fun save(context: Context, config: HookConfig) {
        val o = config.options
        prefs(context).edit().putString("url", config.url).putBoolean("enabled", o.enabled)
            .putBoolean("movies", o.movies).putBoolean("episodes", o.episodes).putBoolean("live", o.live)
            .putBoolean("chapters", o.chapters).putBoolean("credits", o.credits)
            .putBoolean("continuous", o.continuous).apply()
        this.config.value = config
    }

    private class Pending(val config: HookConfig, val event: PlaybackEvent)
    private val client by lazy { VpnHttpClient.wrap(webhookClient()) }
    private val queue by lazy {
        // Serial, bounded and deliberately transient. Never replay old lighting commands on restart.
        val channel = Channel<Pending>(12, BufferOverflow.DROP_OLDEST)
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            for (pending in channel) {
                if (config.value === pending.config && System.currentTimeMillis() - pending.event.time < 5000) {
                    postWebhook(client, pending.config.url, pending.event)
                }
            }
        }
        channel
    }

    fun enqueue(event: PlaybackEvent) {
        val config = config.value ?: return
        if (event.item?.allowed(config.options) == true) queue.trySend(Pending(config, event))
    }

    suspend fun test(config: HookConfig): Boolean = withContext(Dispatchers.IO) {
        postWebhook(client, config.url, PlaybackEvent("webhook_test", null))
    }
}

internal fun validWebhook(url: String): Boolean {
    if (url.length > 2048 || url.any { it.isWhitespace() || it.isISOControl() }) return false
    val parsed = url.toHttpUrlOrNull() ?: return false
    if (parsed.username.isNotEmpty() || parsed.password.isNotEmpty() || parsed.fragment != null) return false
    if (parsed.isHttps) return true
    val host = parsed.host
    if (host == "localhost" || host == "::1" || host.endsWith(".local") || host.endsWith(".home.arpa")) return true
    val parts = host.split('.').map { it.toIntOrNull() ?: return false }
    if (parts.size != 4 || parts.any { it !in 0..255 } || parts.joinToString(".") != host) return false
    return parts[0] == 10 || parts[0] == 127 || (parts[0] == 172 && parts[1] in 16..31) ||
        (parts[0] == 192 && parts[1] == 168)
}

internal fun webhookClient() = OkHttpClient.Builder()
    .followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false)
    .callTimeout(3, TimeUnit.SECONDS).connectTimeout(2, TimeUnit.SECONDS)
    .build()

internal fun postWebhook(client: Call.Factory, url: String, event: PlaybackEvent): Boolean {
    if (!validWebhook(url)) return false
    return try {
        val request = Request.Builder().url(url)
            .post(event.json().toRequestBody("application/json".toMediaType())).build()
        client.newCall(request).execute().use { it.isSuccessful }
    } catch (_: Exception) {
        // A network exception can contain the complete secret webhook address.
        false
    }
}
