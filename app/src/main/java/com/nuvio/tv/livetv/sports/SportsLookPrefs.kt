package com.nuvio.tv.livetv.sports

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * The Sports Settings choice that drawing code reads straight away: the match card design. The repository copies it
 * from [SportsSettings] whenever it changes (see SportsRepository), so every card redraws without restarting anything.
 */
object SportsLookPrefs {
    /** "split", "color_fade", "stacked" or "tiles" (see CardStyle). */
    var cardDesign: String by mutableStateOf("split")
}
