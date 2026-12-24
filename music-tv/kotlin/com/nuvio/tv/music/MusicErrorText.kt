/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.tv.music

import java.net.UnknownHostException

/** Whether [error] came from a server name that couldn't be looked up, which is how being offline shows. */
internal fun isMusicOffline(error: Throwable?): Boolean =
    generateSequence(error) { it.cause }.take(12).any { it is UnknownHostException }
