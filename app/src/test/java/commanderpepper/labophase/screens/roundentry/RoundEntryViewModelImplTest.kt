package commanderpepper.labophase.screens.roundentry

import commanderpepper.labophase.data.entity.EntryEntity
import commanderpepper.labophase.data.EntryRepository
import commanderpepper.labophase.data.EntryWithRounds
import commanderpepper.labophase.data.OpponentRepository
import commanderpepper.labophase.data.entity.RoundEntity
import commanderpepper.labophase.models.Opponent
import commanderpepper.labophase.models.RoundResult
import commanderpepper.labophase.models.TurnOrder
import commanderpepper.labophase.logic.LeaderOrderDecider
import commanderpepper.labophase.logic.PunkRecordCreatorImpl
import commanderpepper.labophase.models.DEFAULT_META
import commanderpepper.labophase.models.DEFAULT_PLAYER_LEADER
import commanderpepper.labophase.models.Leader
import commanderpepper.labophase.models.Location
import commanderpepper.labophase.models.Meta
import commanderpepper.labophase.models.LOCATIONS_LIST
import commanderpepper.labophase.screens.roundentry.models.RoundDraft
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class RoundEntryViewModelImplTest {

    private val testDispatcher = UnconfinedTestDispatcher()
    private val leaderOrderDecider: LeaderOrderDecider = mockk()
    private val entryRepository: EntryRepository = mockk(relaxed = true)
    private val opponentRepository: OpponentRepository = mockk()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        coEvery { leaderOrderDecider.getPlayerLeaderSelect(any()) } returns emptyList()
        coEvery { leaderOrderDecider.getRoundLeaderSelect(any()) } returns emptyList()
        coEvery { entryRepository.getEntries() } returns emptyList()
        every { opponentRepository.getOpponents() } returns flowOf(emptyList())
    }

    private fun makeEntry(locationId: Int? = null) =
        EntryWithRounds(entry = EntryEntity(leaderCardId = Leader.UGLuffy.cardId, locationId = locationId), rounds = emptyList())

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun createViewModel(entryId: Int? = null) =
        RoundEntryViewModelImpl(leaderOrderDecider, entryRepository, PunkRecordCreatorImpl(), opponentRepository, entryId, testDispatcher)

    @Test
    fun `initial leader selected is DEFAULT_PLAYER_LEADER`() = runTest {
        val vm = createViewModel()
        assertEquals(DEFAULT_PLAYER_LEADER, vm.uiState.value.leaderSelected)
    }

    @Test
    fun `initial rounds list is empty`() = runTest {
        val vm = createViewModel()
        assertTrue(vm.uiState.value.rounds.isEmpty())
    }

    @Test
    fun `initial punk record is empty`() = runTest {
        val vm = createViewModel()
        assertTrue(vm.uiState.value.punkRecordEntry.isEmpty())
    }

    @Test
    fun `chooseLeader updates leaderSelected`() = runTest {
        val vm = createViewModel()

        vm.chooseLeader(Leader.RShanks)

        assertEquals(Leader.RShanks, vm.uiState.value.leaderSelected)
    }

    @Test
    fun `removeRound removes the correct round`() = runTest {
        val vm = createViewModel()
        vm.saveRound(null, RoundDraft())
        vm.saveRound(null, RoundDraft())
        val roundIdToRemove = vm.uiState.value.rounds.first().roundId

        vm.removeRound(roundIdToRemove)

        assertEquals(1, vm.uiState.value.rounds.size)
        assertTrue(vm.uiState.value.rounds.none { it.roundId == roundIdToRemove })
    }

    @Test
    fun `removeRound on non-existent id leaves list unchanged`() = runTest {
        val vm = createViewModel()
        vm.saveRound(null, RoundDraft())

        vm.removeRound(999)

        assertEquals(1, vm.uiState.value.rounds.size)
    }

    // region — Punk Record (kept up to date automatically)

    @Test
    fun `punk record starts with PR add once there is a round`() = runTest {
        val vm = createViewModel()

        vm.saveRound(null, RoundDraft())

        assertTrue(vm.uiState.value.punkRecordEntry.startsWith("!PR add"))
    }

    @Test
    fun `punk record third line is the player's leader`() = runTest {
        val vm = createViewModel()
        vm.saveRound(null, RoundDraft())

        vm.chooseLeader(Leader.RShanks)

        assertEquals(Leader.RShanks.name, vm.uiState.value.punkRecordEntry.lines()[2])
    }

    @Test
    fun `punk record clears when the last round is removed`() = runTest {
        val vm = createViewModel()
        vm.saveRound(null, RoundDraft())

        vm.removeRound(vm.uiState.value.rounds.single().roundId)

        assertTrue(vm.uiState.value.punkRecordEntry.isEmpty())
    }

    @Test
    fun `punk record is built when an existing entry with rounds loads`() = runTest {
        coEvery { entryRepository.getEntryById(1) } returns EntryWithRounds(
            entry = EntryEntity(id = 1, leaderCardId = Leader.UGLuffy.cardId),
            rounds = listOf(
                RoundEntity(
                    entryId = 1, roundNumber = 1,
                    leaderCardId = Leader.RShanks.cardId,
                    roundResult = RoundResult.Win, turnOrder = TurnOrder.First
                )
            )
        )

        val vm = createViewModel(entryId = 1)
        advanceUntilIdle()

        assertTrue(vm.uiState.value.punkRecordEntry.startsWith("!PR add"))
    }

    // endregion

    // region — Autosave

    private fun verifyNoSaves() {
        coVerify(exactly = 0) { entryRepository.saveEntry(any(), any(), any(), any(), any(), any()) }
        coVerify(exactly = 0) { entryRepository.updateEntry(any(), any(), any(), any(), any(), any(), any()) }
    }

    @Test
    fun `opening a new entry saves nothing`() = runTest {
        createViewModel(entryId = null)
        advanceUntilIdle()

        verifyNoSaves()
    }

    @Test
    fun `loading an existing entry saves nothing`() = runTest {
        coEvery { entryRepository.getEntryById(5) } returns makeEntry()
        createViewModel(entryId = 5)
        advanceUntilIdle()

        verifyNoSaves()
    }

    @Test
    fun `first change on a new entry creates it`() = runTest {
        val vm = createViewModel(entryId = null)
        advanceUntilIdle()

        vm.chooseLeader(Leader.RShanks)
        advanceUntilIdle()

        coVerify(exactly = 1) {
            entryRepository.saveEntry(Leader.RShanks, emptyList(), any(), any(), any(), any())
        }
    }

    @Test
    fun `later changes on a new entry update it instead of creating another`() = runTest {
        val savedId = 42
        coEvery { entryRepository.saveEntry(any(), any(), any(), any(), any(), any()) } returns savedId
        val vm = createViewModel(entryId = null)
        advanceUntilIdle()

        vm.chooseLeader(Leader.RShanks)
        advanceUntilIdle()
        vm.saveRound(null, RoundDraft())
        advanceUntilIdle()
        vm.setLocationId(Location.ChronosGamesAndGifts.id)
        advanceUntilIdle()

        coVerify(exactly = 1) { entryRepository.saveEntry(any(), any(), any(), any(), any(), any()) }
        coVerify(exactly = 2) { entryRepository.updateEntry(savedId, any(), any(), any(), any(), any(), any()) }
    }

    @Test
    fun `changes on an existing entry update it`() = runTest {
        coEvery { entryRepository.getEntryById(5) } returns makeEntry()
        val vm = createViewModel(entryId = 5)
        advanceUntilIdle()

        vm.saveRound(null, RoundDraft(leader = Leader.RShanks))
        advanceUntilIdle()

        coVerify(exactly = 1) {
            entryRepository.updateEntry(5, any(), match { it.single().leader == Leader.RShanks }, any(), any(), any(), any())
        }
        coVerify(exactly = 0) { entryRepository.saveEntry(any(), any(), any(), any(), any(), any()) }
    }

    @Test
    fun `removing a round saves`() = runTest {
        coEvery { entryRepository.getEntryById(5) } returns makeEntry()
        val vm = createViewModel(entryId = 5)
        advanceUntilIdle()
        vm.saveRound(null, RoundDraft())
        advanceUntilIdle()

        vm.removeRound(vm.uiState.value.rounds.single().roundId)
        advanceUntilIdle()

        coVerify { entryRepository.updateEntry(5, any(), emptyList(), any(), any(), any(), any()) }
    }

    @Test
    fun `removing an unknown round does not save`() = runTest {
        val vm = createViewModel(entryId = null)
        advanceUntilIdle()

        vm.removeRound(999)
        advanceUntilIdle()

        verifyNoSaves()
    }

    @Test
    fun `date, meta and location changes each save`() = runTest {
        coEvery { entryRepository.getEntryById(5) } returns makeEntry()
        val vm = createViewModel(entryId = 5)
        advanceUntilIdle()

        vm.setDate("2026-12-01")
        advanceUntilIdle()
        vm.setMetaId(Meta.OP16.id)
        advanceUntilIdle()
        vm.setLocationId(Location.ChronosGamesAndGifts.id)
        advanceUntilIdle()

        coVerify(exactly = 3) { entryRepository.updateEntry(5, any(), any(), any(), any(), any(), any()) }
        coVerify {
            entryRepository.updateEntry(5, any(), any(), any(), Location.ChronosGamesAndGifts.id, Meta.OP16.id, "2026-12-01")
        }
    }

    @Test
    fun `title saves only after typing pauses`() = runTest {
        coEvery { entryRepository.getEntryById(5) } returns makeEntry()
        val vm = createViewModel(entryId = 5)
        advanceUntilIdle()

        vm.setTitle("S")
        advanceTimeBy(300)
        vm.setTitle("Se")
        advanceTimeBy(300)
        vm.setTitle("Sea")
        advanceTimeBy(499)
        coVerify(exactly = 0) { entryRepository.updateEntry(any(), any(), any(), any(), any(), any(), any()) }

        advanceTimeBy(2)

        coVerify(exactly = 1) { entryRepository.updateEntry(5, any(), any(), "Sea", any(), any(), any()) }
    }

    @Test
    fun `another change saves a pending title right away`() = runTest {
        coEvery { entryRepository.getEntryById(5) } returns makeEntry()
        val vm = createViewModel(entryId = 5)
        advanceUntilIdle()

        vm.setTitle("Regional")
        vm.setLocationId(Location.ChronosGamesAndGifts.id)
        advanceUntilIdle()

        // One save covers both: the pending title save is cancelled, not repeated
        coVerify(exactly = 1) { entryRepository.updateEntry(5, any(), any(), "Regional", any(), any(), any()) }
    }

    @Test
    fun `a failed save shows an error`() = runTest {
        coEvery { entryRepository.saveEntry(any(), any(), any(), any(), any(), any()) } throws RuntimeException("disk full")
        val vm = createViewModel(entryId = null)
        advanceUntilIdle()

        vm.chooseLeader(Leader.RShanks)
        advanceUntilIdle()

        assertEquals("Failed to save entry", vm.uiState.value.errorMessage)
    }

    // endregion

    @Test
    fun `existing entry loads correct leader on init`() = runTest {
        val existingEntry = EntryWithRounds(
            entry = EntryEntity(id = 1, leaderCardId = Leader.RShanks.cardId),
            rounds = emptyList()
        )
        coEvery { entryRepository.getEntryById(1) } returns existingEntry

        val vm = createViewModel(entryId = 1)
        advanceUntilIdle()

        assertEquals(Leader.RShanks, vm.uiState.value.leaderSelected)
    }

    @Test
    fun `existing entry loads rounds on init`() = runTest {
        val existingEntry = EntryWithRounds(
            entry = EntryEntity(id = 1, leaderCardId = Leader.UGLuffy.cardId),
            rounds = listOf(
                RoundEntity(
                    entryId = 1, roundNumber = 1,
                    leaderCardId = Leader.RShanks.cardId,
                    roundResult = RoundResult.Win, turnOrder = TurnOrder.First
                )
            )
        )
        coEvery { entryRepository.getEntryById(1) } returns existingEntry

        val vm = createViewModel(entryId = 1)
        advanceUntilIdle()

        assertEquals(1, vm.uiState.value.rounds.size)
        assertEquals(Leader.RShanks, vm.uiState.value.rounds.first().leader)
        assertEquals(RoundResult.Win, vm.uiState.value.rounds.first().roundResult)
    }

    @Test
    fun `isLoading is false and errorMessage is null after init completes`() = runTest {
        val vm = createViewModel()
        advanceUntilIdle()
        assertFalse(vm.uiState.value.isLoading)
        assertNull(vm.uiState.value.errorMessage)
    }

    @Test
    fun `error message is set and isLoading is false when repository throws`() = runTest {
        coEvery { leaderOrderDecider.getPlayerLeaderSelect(any()) } throws RuntimeException("db error")
        val vm = createViewModel()
        advanceUntilIdle()
        assertFalse(vm.uiState.value.isLoading)
        assertNotNull(vm.uiState.value.errorMessage)
    }

    @Test
    fun `location list contains all locations when no previous entries`() = runTest {
        val vm = createViewModel()
        advanceUntilIdle()
        assertEquals(LOCATIONS_LIST.size, vm.uiState.value.locationList.size)
        assertTrue(vm.uiState.value.locationList.containsAll(LOCATIONS_LIST))
    }

    @Test
    fun `location list preserves LOCATIONS_LIST order when all counts are equal`() = runTest {
        val vm = createViewModel()
        advanceUntilIdle()
        assertEquals(LOCATIONS_LIST, vm.uiState.value.locationList)
    }

    @Test
    fun `most frequently used location appears first`() = runTest {
        coEvery { entryRepository.getEntries() } returns listOf(
            makeEntry(locationId = Location.TheClubhouse.id),
            makeEntry(locationId = Location.TheClubhouse.id),
            makeEntry(locationId = Location.ChronosGamesAndGifts.id)
        )
        val vm = createViewModel()
        advanceUntilIdle()
        assertEquals(Location.TheClubhouse, vm.uiState.value.locationList.first())
    }

    @Test
    fun `location list is sorted by frequency descending`() = runTest {
        coEvery { entryRepository.getEntries() } returns listOf(
            makeEntry(locationId = Location.TOTLGames.id),
            makeEntry(locationId = Location.TOTLGames.id),
            makeEntry(locationId = Location.TOTLGames.id),
            makeEntry(locationId = Location.TheClubhouse.id),
            makeEntry(locationId = Location.TheClubhouse.id),
            makeEntry(locationId = Location.ChronosGamesAndGifts.id)
        )
        val vm = createViewModel()
        advanceUntilIdle()
        val list = vm.uiState.value.locationList
        assertEquals(Location.TOTLGames, list[0])
        assertEquals(Location.TheClubhouse, list[1])
        assertTrue(list.indexOf(Location.ChronosGamesAndGifts) > list.indexOf(Location.TheClubhouse))
    }

    @Test
    fun `location list always contains all locations regardless of frequency`() = runTest {
        coEvery { entryRepository.getEntries() } returns listOf(
            makeEntry(locationId = Location.ChronosGamesAndGifts.id)
        )
        val vm = createViewModel()
        advanceUntilIdle()
        assertEquals(LOCATIONS_LIST.size, vm.uiState.value.locationList.size)
        assertTrue(vm.uiState.value.locationList.containsAll(LOCATIONS_LIST))
    }

    @Test
    fun `entries without a location do not affect location ordering`() = runTest {
        coEvery { entryRepository.getEntries() } returns listOf(
            makeEntry(locationId = null),
            makeEntry(locationId = null),
            makeEntry(locationId = Location.ChronosGamesAndGifts.id)
        )
        val vm = createViewModel()
        advanceUntilIdle()
        assertEquals(Location.ChronosGamesAndGifts, vm.uiState.value.locationList.first())
    }

    @Test
    fun `punk record round line includes opponent nickname when set`() = runTest {
        every { opponentRepository.getOpponents() } returns flowOf(listOf(Opponent(6, "commanderpepper", "Pepper")))
        val vm = createViewModel()
        advanceUntilIdle()

        vm.saveRound(null, RoundDraft(leader = Leader.RShanks, opponentId = 6))

        val lines = vm.uiState.value.punkRecordEntry.lines()
        assertTrue(lines[3].endsWith("Pepper"))
    }

    @Test
    fun `punk record round line omits opponent when not set`() = runTest {
        val vm = createViewModel()

        vm.saveRound(null, RoundDraft(leader = Leader.RShanks))

        val lines = vm.uiState.value.punkRecordEntry.lines()
        assertTrue(lines[3].endsWith("1st"))
    }

    @Test
    fun `existing entry loads opponentId on init`() = runTest {
        val existingEntry = EntryWithRounds(
            entry = EntryEntity(id = 1, leaderCardId = Leader.UGLuffy.cardId),
            rounds = listOf(
                RoundEntity(
                    entryId = 1, roundNumber = 1,
                    leaderCardId = Leader.RShanks.cardId,
                    roundResult = RoundResult.Win, turnOrder = TurnOrder.First,
                    opponentId = 6
                )
            )
        )
        coEvery { entryRepository.getEntryById(1) } returns existingEntry

        val vm = createViewModel(entryId = 1)
        advanceUntilIdle()

        assertEquals(6, vm.uiState.value.rounds.first().opponentId)
    }

    @Test
    fun `setMetaId refreshes player and round leader lists for new meta`() = runTest {
        val op16PlayerList = listOf(Leader.UGLuffy, Leader.RShanks)
        val op16RoundList = listOf(Leader.RShanks, Leader.UGLuffy)
        coEvery { leaderOrderDecider.getPlayerLeaderSelect(Meta.OP16.id) } returns op16PlayerList
        coEvery { leaderOrderDecider.getRoundLeaderSelect(Meta.OP16.id) } returns op16RoundList

        val vm = createViewModel()
        advanceUntilIdle()

        vm.setMetaId(Meta.OP16.id)
        advanceUntilIdle()

        assertEquals(op16PlayerList, vm.uiState.value.playerLeaderList)
        assertEquals(op16RoundList, vm.uiState.value.roundLeaderList)
    }

    @Test
    fun `setMetaId updates stored metaId`() = runTest {
        val vm = createViewModel()
        advanceUntilIdle()

        vm.setMetaId(Meta.OP16.id)
        advanceUntilIdle()

        assertEquals(Meta.OP16.id, vm.uiState.value.metaId)
    }

    // region — round notes

    @Test
    fun `new round has no notes`() = runTest {
        val vm = createViewModel()
        vm.saveRound(null, RoundDraft())

        assertNull(vm.uiState.value.rounds.first().notes)
    }

    @Test
    fun `round notes are saved`() = runTest {
        val vm = createViewModel()
        advanceUntilIdle()

        vm.saveRound(null, RoundDraft(notes = "Opponent bricked"))
        advanceUntilIdle()

        coVerify {
            entryRepository.saveEntry(any(), match { it.single().notes == "Opponent bricked" }, any(), any(), any(), any())
        }
    }

    @Test
    fun `punk record does not include notes`() = runTest {
        val vm = createViewModel()

        vm.saveRound(null, RoundDraft(leader = Leader.RShanks, notes = "Secret note"))

        assertTrue(vm.uiState.value.punkRecordEntry.isNotEmpty())
        assertTrue("Secret note" !in vm.uiState.value.punkRecordEntry)
    }

    @Test
    fun `existing entry loads notes on init`() = runTest {
        val existingEntry = EntryWithRounds(
            entry = EntryEntity(id = 1, leaderCardId = Leader.UGLuffy.cardId),
            rounds = listOf(
                RoundEntity(
                    entryId = 1, roundNumber = 1,
                    leaderCardId = Leader.RShanks.cardId,
                    roundResult = RoundResult.Win, turnOrder = TurnOrder.First,
                    notes = "Top-decked the counter"
                )
            )
        )
        coEvery { entryRepository.getEntryById(1) } returns existingEntry

        val vm = createViewModel(entryId = 1)
        advanceUntilIdle()

        assertEquals("Top-decked the counter", vm.uiState.value.rounds.first().notes)
    }

    // endregion

    // region — saveRound (round editor sheet)

    private val sampleDraft = RoundDraft(
        leader = Leader.RShanks,
        roundResult = RoundResult.Loss,
        turnOrder = TurnOrder.Second,
        dieRoll = "Win",
        opponentId = 3,
        notes = "Missed lethal"
    )

    @Test
    fun `saveRound with null id adds a round with the draft values`() = runTest {
        val vm = createViewModel()

        vm.saveRound(null, sampleDraft)

        val round = vm.uiState.value.rounds.single()
        assertEquals(Leader.RShanks, round.leader)
        assertEquals(RoundResult.Loss, round.roundResult)
        assertEquals(TurnOrder.Second, round.turnOrder)
        assertEquals("Win", round.dieRoll)
        assertEquals(3, round.opponentId)
        assertEquals("Missed lethal", round.notes)
    }

    @Test
    fun `saveRound with null id twice adds two rounds with distinct ids`() = runTest {
        val vm = createViewModel()

        vm.saveRound(null, sampleDraft)
        vm.saveRound(null, RoundDraft())

        val rounds = vm.uiState.value.rounds
        assertEquals(2, rounds.size)
        assertEquals(2, rounds.map { it.roundId }.toSet().size)
    }

    @Test
    fun `saveRound with an existing id replaces that round in place`() = runTest {
        val vm = createViewModel()
        vm.saveRound(null, RoundDraft())
        vm.saveRound(null, RoundDraft())
        val firstId = vm.uiState.value.rounds.first().roundId

        vm.saveRound(firstId, sampleDraft)

        val rounds = vm.uiState.value.rounds
        assertEquals(2, rounds.size)
        assertEquals(firstId, rounds.first().roundId)
        assertEquals(Leader.RShanks, rounds.first().leader)
    }

    @Test
    fun `saveRound with an unknown id changes nothing`() = runTest {
        val vm = createViewModel()
        vm.saveRound(null, RoundDraft())
        val before = vm.uiState.value.rounds

        vm.saveRound(999, sampleDraft)

        assertEquals(before, vm.uiState.value.rounds)
    }

    @Test
    fun `saveRound stores blank notes as null`() = runTest {
        val vm = createViewModel()

        vm.saveRound(null, RoundDraft(notes = "   "))

        assertNull(vm.uiState.value.rounds.single().notes)
    }

    @Test
    fun `saveRound updates the round summary`() = runTest {
        val vm = createViewModel()

        vm.saveRound(null, sampleDraft)

        assertEquals("R Shanks, L, 2, 🎲", vm.uiState.value.rounds.single().summary)
    }

    // endregion

    // region — meta defaults

    @Test
    fun `initial metaId defaults to DEFAULT_META`() = runTest {
        val vm = createViewModel()
        advanceUntilIdle()

        assertEquals(DEFAULT_META.id, vm.uiState.value.metaId)
    }

    @Test
    fun `init calls getPlayerLeaderSelect with DEFAULT_META id when no existing entry`() = runTest {
        createViewModel()
        advanceUntilIdle()

        coVerify { leaderOrderDecider.getPlayerLeaderSelect(DEFAULT_META.id) }
    }

    @Test
    fun `init calls getRoundLeaderSelect with DEFAULT_META id when no existing entry`() = runTest {
        createViewModel()
        advanceUntilIdle()

        coVerify { leaderOrderDecider.getRoundLeaderSelect(DEFAULT_META.id) }
    }

    @Test
    fun `setMetaId with OP17 refreshes player and round leader lists for OP17`() = runTest {
        val op17PlayerList = listOf(Leader.BLuffyOP17, Leader.GShanks)
        val op17RoundList = listOf(Leader.GShanks, Leader.BLuffyOP17)
        coEvery { leaderOrderDecider.getPlayerLeaderSelect(Meta.OP17.id) } returns op17PlayerList
        coEvery { leaderOrderDecider.getRoundLeaderSelect(Meta.OP17.id) } returns op17RoundList

        val vm = createViewModel()
        advanceUntilIdle()

        vm.setMetaId(Meta.OP17.id)
        advanceUntilIdle()

        assertEquals(op17PlayerList, vm.uiState.value.playerLeaderList)
        assertEquals(op17RoundList, vm.uiState.value.roundLeaderList)
    }

    @Test
    fun `existing entry with OP17 meta loads OP17 metaId`() = runTest {
        val existingEntry = EntryWithRounds(
            entry = EntryEntity(id = 1, leaderCardId = Leader.BLuffyOP17.cardId, metaId = Meta.OP17.id),
            rounds = emptyList()
        )
        coEvery { entryRepository.getEntryById(1) } returns existingEntry

        val vm = createViewModel(entryId = 1)
        advanceUntilIdle()

        assertEquals(Meta.OP17.id, vm.uiState.value.metaId)
        assertEquals(Leader.BLuffyOP17, vm.uiState.value.leaderSelected)
    }

    // endregion
}
