package com.nuvio.tv.livetv.sports

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Two Sports Settings choices that drawing code reads straight away: the match card design and the logo provider.
 * The repository copies them from [SportsSettings] whenever those change (see SportsRepository), so every card
 * redraws and the logo resolver re-resolves without restarting anything.
 */
object SportsLookPrefs {
    /** "gradient", "split", "ghost" or "studio". */
    var cardDesign: String by mutableStateOf("gradient")
    /** "auto", "tsdb", "footballlogos", "sdv" or "espn". */
    var logoProvider: String by mutableStateOf("auto")
}
