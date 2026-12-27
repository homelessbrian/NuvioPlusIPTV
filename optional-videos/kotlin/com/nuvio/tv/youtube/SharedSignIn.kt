/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.tv.youtube

/**
 * Where a profile's NuTube or Music sign-in is kept. It stays the profile's own until it is set to
 * apply to all profiles; a profile with a sign-in of its own keeps using that one.
 */
internal class SharedSignIn(
    private val read: (Int) -> String?,
    private val write: (Int, String?) -> Unit,
) {
    /** The slot [profile] reads and saves its sign-in in. Temporary (negative) profiles never share. */
    fun slotFor(profile: Int): Int =
        if (profile > 0 && read(profile) == null && read(SHARED) != null) SHARED else profile

    /**
     * Whether [profile] can change who its sign-in applies to. Only one sign-in is shared at a time, so a
     * profile with its own can't take that place from another.
     */
    fun canShare(profile: Int): Boolean =
        profile > 0 && (slotFor(profile) == SHARED || read(SHARED) == null)

    /** [profile]'s sign-in applies to every profile without one of its own. */
    fun share(profile: Int, signIn: String) {
        if (!canShare(profile)) return
        // Written before the profile's copy goes, so a failure in between loses nothing.
        write(SHARED, signIn)
        write(profile, null)
    }

    /** The shared sign-in belongs to [profile] alone again. */
    fun keep(profile: Int, signIn: String) {
        write(profile, signIn)
        write(SHARED, null)
    }

    companion object {
        /** Profiles are numbered from 1. */
        const val SHARED = 0
    }
}
