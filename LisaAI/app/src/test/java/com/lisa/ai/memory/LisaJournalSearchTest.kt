package com.lisa.ai.memory

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LisaJournalSearchTest {

    private val sampleEntries = listOf(
        LisaMemoryEntry(id = "1", category = "Journal", text = "Aaj FlipKart order pack kiya", createdAtEpochMs = 1L),
        LisaMemoryEntry(id = "2", category = "Yaadein", text = "Amit ke saath chess khela", createdAtEpochMs = 2L),
        LisaMemoryEntry(id = "3", category = "Journal", text = "Hey Lisa wake pack pending hai", createdAtEpochMs = 3L),
    )

    @Test
    fun filterEntries_returnsAllWhenQueryBlank() {
        val result = LisaJournalSearch.filterEntries(sampleEntries, "   ")
        assertEquals(3, result.size)
    }

    @Test
    fun filterEntries_matchesTextAndCategoryCaseInsensitive() {
        val byText = LisaJournalSearch.filterEntries(sampleEntries, "CHESS")
        assertEquals(1, byText.size)
        assertEquals("2", byText.first().id)

        val byCategory = LisaJournalSearch.filterEntries(sampleEntries, "yaadein")
        assertEquals(1, byCategory.size)
        assertTrue(byCategory.first().text.contains("Amit"))
    }
}
