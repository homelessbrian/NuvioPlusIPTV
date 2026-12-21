/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.tv.youtube;

import com.liskovsoft.youtubeapi.service.internal.FormatInfoWrapper;

/** Narrow bridge to the pinned media engine. ServiceManager.invalidateCache also resets sign-in data. */
public final class PlaybackFormats {
    private PlaybackFormats() {}

    public static void forgetLastFormat() {
        FormatInfoWrapper.invalidateCache();
    }
}
