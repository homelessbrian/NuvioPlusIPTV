package com.nuvio.tv.livetv.parental

import com.nuvio.tv.livetv.model.ChannelGroup
import com.nuvio.tv.livetv.model.LiveTvSettings
import java.io.IOException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.retryWhen

/**
 * Parental controls: groups (and On Demand categories) that need the PIN. Adult groups can be
 * locked automatically by name. Once unlocked with the PIN, a group stays open until the app is
 * opened again, the profile or the PIN changes, or the group is locked again.
 */
object ParentalControls {
    private val ADULT = Regex(
        """(?i)(\bxxx\b|\badults?\b|\bporn|\b18\s*\+|\+\s*18\b|\berotic|\bplayboy\b|\bhustler\b|\bbrazzers\b|\bredlight\b|\bsexy?\b|\bnsfw\b)"""
    )

    private val _unlocked = MutableStateFlow<Set<String>>(emptySet())
    /** Group ids unlocked with the PIN since the app started. */
    val unlocked: StateFlow<Set<String>> = _unlocked.asStateFlow()

    // Ordinary labels that only contain the word "adult": "Adult Animation(s)" (Archer, BoJack),
    // "Animation (Adult)", "Cartoons for Adults", "Adult Swim", "Young Adult" and the like aren't adult content.
    private val NOT_ADULT = Regex(
        """(?i)\b(adults?\s*[-:|/]?\s*(animations?|animated|anime|cartoons?|toons?|swim|comed(y|ies)|dramas?|education|contemporary|fiction)""" +
            """|(animations?|animated|anime|cartoons?|toons?)\s*[-:|/(\[]*\s*(for\s+)?adults?|(young|new)\s+adults?)\b"""
    )

    fun isAdult(name: String): Boolean = ADULT.containsMatchIn(NOT_ADULT.replace(name, " "))

    private val ADULT_TITLE = Regex(
        """(?i)(\bxxx\b|\bporn|\[\s*18\s*\+\s*]|\(\s*18\s*\+\s*\)|\berotic|\bnsfw\b|\bbrazzers\b|\bhustler\b|\bplayboy\b)"""
    )

    /**
     * A single movie or show that is adult content, by its own name or the provider's genre
     * text ("Adult", "XXX"). Stricter than [isAdult] for names, so "Sex Education" isn't caught.
     * [known] = a regular movie or show the genre file knows (XXX, Zack and Miri Make a Porno,
     * American Playboy): its name alone never makes it adult.
     */
    fun isAdultTitle(name: String, genre: String?, known: Boolean = false): Boolean =
        (!known && ADULT_TITLE.containsMatchIn(name)) || (!genre.isNullOrBlank() && isAdult(genre))

    /** Whether a watched channel is listed under Recently Watched: adult ones never are. */
    fun listedAsRecent(name: String, group: String): Boolean = !isAdult(name) && !isAdult(group)

    fun enabled(s: LiveTvSettings): Boolean = s.parentalPin.length >= 4

    /** Whether [id] (named [name]) needs the PIN right now. */
    fun isLocked(id: String, name: String, s: LiveTvSettings, lockedIds: Set<String>): Boolean {
        if (id in _unlocked.value) return false
        // On Demand's adult content, opened with the PIN (Tidy View's Adult card).
        if (_adultUnlocked.value && id.startsWith("vod:") && isAdult(name)) return false
        return needsPin(id, name, s, lockedIds)
    }

    /** Whether [id] is a locked one, entered PIN or not: for places outside the app. */
    fun needsPin(id: String, name: String, s: LiveTvSettings, lockedIds: Set<String>): Boolean =
        enabled(s) && (id in lockedIds || (s.lockAdultContent && (isAdult(name) || isAdultGroupId(id))))

    /**
     * A playlist group's id holds the provider's own name ("playlist::name" with several
     * playlists), which stays when the group is renamed.
     */
    private fun isAdultGroupId(id: String): Boolean =
        !id.startsWith("vod:") && !id.startsWith(ChannelGroup.CUSTOM_PREFIX) && isAdult(id.substringAfter("::"))

    /** Locks [id] again, if it was opened with the PIN. */
    fun relock(id: String) { _unlocked.value = _unlocked.value - id }

    /** Locks everything opened with the PIN again. */
    fun relockAll() {
        _unlocked.value = emptySet()
        _adultUnlocked.value = false
        _loginsUnlocked.value = false
        _recordingsUnlocked.value = false
    }

    /**
     * [relockAll] each time [keys] changes (the profile, the PIN), but not for its first value.
     * Settings that can't be read for a moment are read again, so the watching never stops.
     */
    suspend fun relockOnChange(keys: Flow<Any>) {
        keys.retryWhen { error, _ -> (error is IOException).also { if (it) delay(READ_AGAIN_MS) } }
            .distinctUntilChanged().drop(1).collect { relockAll() }
    }

    private const val READ_AGAIN_MS = 1_000L

    /** True (and the group stays open) if [pin] is right. */
    fun unlock(id: String, pin: String, s: LiveTvSettings): Boolean {
        if (pin.trim() != s.parentalPin) return false
        _unlocked.value = _unlocked.value + id
        return true
    }

    fun checkPin(pin: String, s: LiveTvSettings): Boolean = pin.trim() == s.parentalPin

    // On Demand's adult content (adult groups and adult titles) behind the PIN: once entered it
    // stays open until the app is closed, in Tidy View and the normal On Demand page alike.
    private val _adultUnlocked = MutableStateFlow(false)
    val adultUnlocked: StateFlow<Boolean> = _adultUnlocked.asStateFlow()

    /** Whether On Demand's adult content needs the PIN right now. */
    fun adultLocked(s: LiveTvSettings): Boolean = enabled(s) && s.lockAdultContent && !_adultUnlocked.value

    /** True (and adult content stays open) if [pin] is right. */
    fun unlockAdult(pin: String, s: LiveTvSettings): Boolean {
        if (!checkPin(pin, s)) return false
        _adultUnlocked.value = true
        return true
    }

    // Recordings held back by the lock, all shown once the PIN is entered on the Recordings page.
    private val _recordingsUnlocked = MutableStateFlow(false)
    val recordingsUnlocked: StateFlow<Boolean> = _recordingsUnlocked.asStateFlow()

    /** True (and recordings stay open) if [pin] is right. */
    fun unlockRecordings(pin: String, s: LiveTvSettings): Boolean {
        if (!checkPin(pin, s)) return false
        _recordingsUnlocked.value = true
        return true
    }

    // Playlist logins (server, username, password, playlist and guide links, backups) behind the
    // PIN. Off unless the user turns it on; once the PIN is entered they stay open until the app
    // is closed, like locked groups.
    private val _loginsUnlocked = MutableStateFlow(false)

    /** Whether showing or handing out playlist logins needs the PIN right now. */
    fun loginsLocked(s: LiveTvSettings): Boolean = enabled(s) && s.lockLogins && !_loginsUnlocked.value

    /** Whether login fields should show as dots (the lock is on, even once opened). */
    fun hideLogins(s: LiveTvSettings): Boolean = enabled(s) && s.lockLogins

    /** True (and logins stay open) if [pin] is right. */
    fun unlockLogins(pin: String, s: LiveTvSettings): Boolean {
        if (!checkPin(pin, s)) return false
        _loginsUnlocked.value = true
        return true
    }
}
