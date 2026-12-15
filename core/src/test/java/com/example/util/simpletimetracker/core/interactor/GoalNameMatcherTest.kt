package com.example.util.simpletimetracker.core.interactor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GoalNameMatcherTest {

    private val subject = GoalNameMatcher()

    private fun matches(query: String, candidate: String): Boolean {
        return subject.findClosest(query, listOf(candidate), { it }).isNotEmpty()
    }

    @Test
    fun sameNameIgnoringCaseAndPunctuation() {
        assertEquals(1.0, subject.similarity("Puppy", "puppy!"), 0.0)
        assertTrue(matches("read  a book", "Read a book"))
    }

    @Test
    fun oneNameInsideTheOther() {
        assertTrue(matches("workout", "Gym workout"))
        assertTrue(matches("Gym workout today", "Gym workout"))
    }

    @Test
    fun sharedWordsAndWordForms() {
        assertTrue(matches("Read news", "Read a book"))
        assertTrue(matches("Reading", "Read a book"))
        assertTrue(matches("Spanish practice", "Learn Spanish"))
        assertTrue(matches("Walking the dog", "Walk"))
    }

    @Test
    fun smallTypos() {
        assertTrue(matches("pupy", "puppy"))
        assertTrue(matches("Learn Spansih", "Learn Spanish"))
    }

    @Test
    fun unrelatedNamesDoNotMatch() {
        assertTrue(!matches("Gym", "Gin"))
        assertTrue(!matches("Read a book", "Gym workout"))
        assertTrue(!matches("Invest and email", "puppy"))
        // Only stop words in common.
        assertTrue(!matches("Daily stretching", "Daily journal"))
    }

    @Test
    fun shortQueriesAreIgnored() {
        assertTrue(!matches("pu", "puppy"))
    }

    @Test
    fun closestFirstAndAtMostThree() {
        val result = subject.findClosest(
            query = "Read",
            candidates = listOf("Read a book", "Read", "Reading news", "Read papers", "Gym"),
            name = { it },
        )
        assertEquals(3, result.size)
        assertEquals("Read", result.first().item)
        assertTrue(result.none { it.item == "Gym" })
    }
}
