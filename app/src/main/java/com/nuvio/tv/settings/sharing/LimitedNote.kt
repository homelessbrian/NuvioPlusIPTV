package com.nuvio.tv.settings.sharing

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.stringResource
import androidx.hilt.navigation.compose.hiltViewModel
import com.nuvio.tv.R

/** The words for a setting that stays on this TV, for the panels outside Settings that change it too. */
internal class LimitedNote(private val rules: SharingRules, private val profile: Int, private val syncing: Boolean, private val words: String) {
    /** "Only this TV" while syncing is on and none of [ids] is shared; else null. */
    fun of(vararg ids: String): String? {
        val fields = ids.mapNotNull(SharingCatalog.byId::get)
        return words.takeIf { syncing && fields.isNotEmpty() && fields.none { rules.canSync(it, profile) } }
    }

    /** [note] with the words in front of it when they apply. */
    fun with(note: String?, vararg ids: String): String? = listOfNotNull(of(*ids), note).joinToString(" · ").ifEmpty { null }
}

@Composable
internal fun rememberLimitedNote(viewModel: SharingViewModel = hiltViewModel()): LimitedNote {
    val rules by viewModel.rules.collectAsState()
    val profile by viewModel.profileManager.activeProfileId.collectAsState()
    val cloud by viewModel.cloud.collectAsState()
    return LimitedNote(rules, profile, cloud.enabled, stringResource(R.string.choice_only_this_tv))
}
