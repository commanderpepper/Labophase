package commanderpepper.labophase.screens.roundentry

import commanderpepper.labophase.models.Leader
import commanderpepper.labophase.screens.roundentry.models.RoundDraft
import commanderpepper.labophase.screens.roundentry.models.RoundEntryUIState
import kotlinx.coroutines.flow.StateFlow

/**
 * Every change saves the entry automatically. A new entry is written to the database on its
 * first change; the title saves once typing pauses.
 */
interface RoundEntryViewModel {

    val uiState: StateFlow<RoundEntryUIState>

    fun chooseLeader(leader: Leader)

    /** Adds the draft as a new round when [roundId] is null, otherwise replaces that round. */
    fun saveRound(roundId: Int?, draft: RoundDraft)

    fun removeRound(roundId: Int)

    fun setTitle(title: String?)

    fun setLocationId(locationId: Int?)

    fun setMetaId(metaId: Int)

    fun setDate(date: String)
}
