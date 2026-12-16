package commanderpepper.labophase.screens.roundentry

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import commanderpepper.labophase.data.EntryRepository
import commanderpepper.labophase.data.OpponentRepository
import commanderpepper.labophase.logic.LeaderOrderDecider
import commanderpepper.labophase.logic.PunkRecordCreator
import commanderpepper.labophase.models.Leader
import commanderpepper.labophase.models.Round
import commanderpepper.labophase.models.DEFAULT_META
import commanderpepper.labophase.models.DEFAULT_PLAYER_LEADER
import commanderpepper.labophase.models.LOCATIONS_LIST
import commanderpepper.labophase.models.leaderByCardId
import commanderpepper.labophase.models.locationById
import java.time.LocalDate
import commanderpepper.labophase.screens.roundentry.models.RoundDraft
import commanderpepper.labophase.screens.roundentry.models.RoundEntryUIState
import commanderpepper.labophase.screens.roundentry.models.RoundUI
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber

class RoundEntryViewModelImpl(
    private val leaderOrderDecider: LeaderOrderDecider,
    private val entryRepository: EntryRepository,
    private val punkRecordCreator: PunkRecordCreator,
    private val opponentRepository: OpponentRepository,
    private val entryId: Int? = null,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) : RoundEntryViewModel, ViewModel() {

    private var roundId: Int = 0
    private var roundsMap: Map<Int, Round> = emptyMap()

    // Autosave: each change asks for a save; one collector writes them in order.
    // While a save runs, further requests collapse into one, and that save reads the
    // newest state, so the last change always wins and a new entry is inserted once.
    private val saveRequests = MutableSharedFlow<Unit>(
        extraBufferCapacity = 1,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    // Title saves wait for typing to pause; this is the pending wait, if any
    private var pendingTitleSave: Job? = null

    private val TAG = "RoundEntryViewModelImpl"
    private val TITLE_SAVE_DELAY_MS = 500L
    private var savedEntryId: Int? = null

    private val _uiState = MutableStateFlow(RoundEntryUIState(isLoading = true))
    override val uiState: StateFlow<RoundEntryUIState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            saveRequests.collect { persist() }
        }

        viewModelScope.launch {
            opponentRepository.getOpponents().collect { opponents ->
                // Opponent nicknames appear in the Punk Record, so rebuild it too
                _uiState.update { it.copy(opponentList = opponents) }
                refreshPunkRecord()
            }
        }

        viewModelScope.launch {
            withContext(ioDispatcher) {
                try {
                    var loadedLeader: Leader = DEFAULT_PLAYER_LEADER
                    var loadedTitle: String? = null
                    var loadedLocationId: Int? = null
                    var loadedMetaId: Int = DEFAULT_META.id
                    var loadedDate: String = LocalDate.now().toString()
                    if (entryId != null) {
                        val existing = entryRepository.getEntryById(entryId)
                        if (existing != null) {
                            loadedLeader = leaderByCardId(existing.entry.leaderCardId)
                            loadedTitle = existing.entry.title
                            loadedLocationId = existing.entry.locationId
                            loadedMetaId = existing.entry.metaId ?: DEFAULT_META.id
                            loadedDate = existing.entry.date ?: LocalDate.now().toString()
                            val loaded = existing.rounds.mapIndexed { index, r ->
                                Round(
                                    roundId = index,
                                    roundNumber = r.roundNumber,
                                    leader = leaderByCardId(r.leaderCardId),
                                    roundResult = r.roundResult,
                                    turnOrder = r.turnOrder,
                                    dieRoll = r.dieRoll,
                                    opponentId = r.opponentId,
                                    notes = r.notes
                                )
                            }
                            roundsMap = loaded.associateBy { it.roundId }
                            roundId = loaded.size
                        }
                    }
                    val allEntries = entryRepository.getEntries()
                    val locationCountById = allEntries
                        .mapNotNull { it.entry.locationId }
                        .groupingBy { it }
                        .eachCount()
                    val sortedLocations = LOCATIONS_LIST.sortedByDescending { locationCountById[it.id] ?: 0 }

                    val playerList = leaderOrderDecider.getPlayerLeaderSelect(loadedMetaId)
                    val roundList = leaderOrderDecider.getRoundLeaderSelect(loadedMetaId)
                    _uiState.update {
                        it.copy(
                            leaderSelected = loadedLeader,
                            rounds = roundsMap.values.map { r -> r.toRoundUI() },
                            playerLeaderList = playerList,
                            roundLeaderList = roundList,
                            locationList = sortedLocations,
                            title = loadedTitle,
                            locationId = loadedLocationId,
                            metaId = loadedMetaId,
                            date = loadedDate,
                            isLoading = false,
                            errorMessage = null
                        )
                    }
                    refreshPunkRecord()
                } catch (e: Exception) {
                    _uiState.update { it.copy(isLoading = false, errorMessage = "Something went wrong") }
                }
            }
        }
    }

    /** Asks for a save now. Cancels a pending title save, since this one includes the title. */
    private fun requestSave() {
        pendingTitleSave?.cancel()
        pendingTitleSave = null
        refreshPunkRecord()
        saveRequests.tryEmit(Unit)
    }

    private suspend fun persist() {
        val state = _uiState.value
        val rounds = roundsMap.values.toList()
        try {
            val effectiveEntryId = entryId ?: savedEntryId
            if (effectiveEntryId == null) {
                savedEntryId = entryRepository.saveEntry(
                    leader = state.leaderSelected,
                    rounds = rounds,
                    title = state.title,
                    locationId = state.locationId,
                    metaId = state.metaId,
                    date = state.date
                )
            } else {
                entryRepository.updateEntry(
                    entryId = effectiveEntryId,
                    leader = state.leaderSelected,
                    rounds = rounds,
                    title = state.title,
                    locationId = state.locationId,
                    metaId = state.metaId,
                    date = state.date
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.tag(TAG).e(e, "Failed to save entry")
            _uiState.update { it.copy(errorMessage = "Failed to save entry") }
        }
    }

    /** The Punk Record follows the entry; it stays empty until there is a round to report. */
    private fun refreshPunkRecord() {
        val rounds = roundsMap.values.toList()
        _uiState.update { state ->
            val punkRecord = if (rounds.isEmpty()) "" else {
                val prLocation = locationById(state.locationId)?.punkRecordAbbreviation ?: "other"
                punkRecordCreator.createForRoundEntry(prLocation, state.leaderSelected, rounds, state.opponentList)
            }
            state.copy(punkRecordEntry = punkRecord)
        }
    }

    override fun chooseLeader(leader: Leader) {
        _uiState.update { it.copy(leaderSelected = leader) }
        requestSave()
    }

    override fun saveRound(roundId: Int?, draft: RoundDraft) {
        val existing = if (roundId == null) null else roundsMap[roundId] ?: return
        val id = existing?.roundId ?: this.roundId++
        val round = Round(
            roundId = id,
            roundNumber = existing?.roundNumber ?: 1,
            leader = draft.leader,
            roundResult = draft.roundResult,
            turnOrder = draft.turnOrder,
            dieRoll = draft.dieRoll,
            opponentId = draft.opponentId,
            notes = draft.notes.takeIf { it.isNotBlank() }
        )
        // Replacing a key keeps its position, so an edited round stays where it was
        roundsMap = roundsMap + (id to round)
        _uiState.update { it.copy(rounds = roundsMap.values.map { r -> r.toRoundUI() }) }
        requestSave()
    }

    override fun removeRound(roundId: Int) {
        if (roundId !in roundsMap) return
        roundsMap = roundsMap.minus(roundId)
        _uiState.update { it.copy(rounds = roundsMap.values.map { r -> r.toRoundUI() }) }
        requestSave()
    }

    override fun setTitle(title: String?) {
        _uiState.update { it.copy(title = title) }
        // Save once typing pauses rather than on every keystroke
        pendingTitleSave?.cancel()
        pendingTitleSave = viewModelScope.launch {
            delay(TITLE_SAVE_DELAY_MS)
            pendingTitleSave = null
            saveRequests.tryEmit(Unit)
        }
    }

    override fun setLocationId(locationId: Int?) {
        _uiState.update { it.copy(locationId = locationId) }
        requestSave()
    }

    override fun setMetaId(metaId: Int) {
        _uiState.update { it.copy(metaId = metaId) }
        requestSave()
        viewModelScope.launch {
            withContext(ioDispatcher) {
                try {
                    val playerList = leaderOrderDecider.getPlayerLeaderSelect(metaId)
                    val roundList = leaderOrderDecider.getRoundLeaderSelect(metaId)
                    _uiState.update { it.copy(playerLeaderList = playerList, roundLeaderList = roundList) }
                } catch (e: Exception) {
                    Timber.tag(TAG).e(e, "Failed to refresh leader lists for meta $metaId")
                }
            }
        }
    }

    override fun setDate(date: String) {
        _uiState.update { it.copy(date = date) }
        requestSave()
    }

    override fun onCleared() {
        // Leaving the screen with a title still waiting to save: save it now. viewModelScope is
        // already cancelled here, so this runs in its own short-lived scope.
        if (pendingTitleSave != null) {
            pendingTitleSave = null
            CoroutineScope(SupervisorJob() + ioDispatcher).launch { persist() }
        }
        super.onCleared()
    }

    private fun Round.toRoundUI() = RoundUI(
        roundId = roundId,
        leader = leader,
        summary = singleLine(),
        roundResult = roundResult,
        turnOrder = turnOrder,
        dieRoll = dieRoll,
        opponentId = opponentId,
        notes = notes
    )
}
