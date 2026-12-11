package com.eastwest.hospicecare.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** US-14 / US-16 / SR-09: care record validation and the stored content format. Synthetic text only. */
class CareRecordRulesTest {

    private fun ValidationResult.assertInvalid() = assertTrue("expected Invalid", this is ValidationResult.Invalid)

    // ---- Pain score: whole numbers 0 to 10, or not assessed ------------------------------

    @Test
    fun painScore_boundaries() {
        assertTrue(CareRecordRules.validatePainScore(0).isValid)
        assertTrue(CareRecordRules.validatePainScore(10).isValid)
        assertTrue(CareRecordRules.validatePainScore(null).isValid)
        CareRecordRules.validatePainScore(-1).assertInvalid()
        CareRecordRules.validatePainScore(11).assertInvalid()
    }

    // ---- Content: required, at most 2000 characters ------------------------------------------

    @Test
    fun content_requiredAndAtMost2000() {
        CareRecordRules.validateContent("").assertInvalid()
        CareRecordRules.validateContent("   \n ").assertInvalid()
        assertTrue(CareRecordRules.validateContent("x".repeat(2000)).isValid)
        CareRecordRules.validateContent("x".repeat(2001)).assertInvalid()
    }

    @Test
    fun errorMessages_neverEchoTheContent() {
        val secret = "Zephyrine " + "q".repeat(2000)
        val message = (CareRecordRules.validateContent(secret) as ValidationResult.Invalid).message
        assertFalse(message.contains("Zephyrine"))
    }

    // ---- Observations ---------------------------------------------------------------------

    @Test
    fun observation_needsAPainScoreOrSomeText() {
        CareRecordRules.validateObservation(ObservationInput(painScore = null)).assertInvalid()
        assertTrue(CareRecordRules.validateObservation(ObservationInput(painScore = 0)).isValid)
        assertTrue(CareRecordRules.validateObservation(ObservationInput(null, breathing = "Comfortable")).isValid)
        CareRecordRules.validateObservation(ObservationInput(painScore = 11)).assertInvalid()
        CareRecordRules.validateObservation(ObservationInput(3, otherNotes = "x".repeat(2000))).assertInvalid() // labels count too
    }

    @Test
    fun observation_isStoredAsLabelledLines_andReadsBack() {
        val input = ObservationInput(4, "Comfortable at rest", "Small meals", "Settled overnight\nFamily visiting")
        val content = CareRecordRules.observationContent(input)
        assertEquals(
            "Pain score: 4\nBreathing: Comfortable at rest\nNutrition: Small meals\n" +
                "Other notes: Settled overnight\n  Family visiting",
            content,
        )
        assertEquals(input, CareRecordRules.readObservation(content, painScore = 4))
    }

    @Test
    fun observation_painNotAssessed_isWrittenOut() {
        val content = CareRecordRules.observationContent(ObservationInput(null, breathing = "Settled"))
        assertTrue(content.startsWith("Pain score: not assessed\n"))
        assertTrue(content.contains("\nNutrition:\n")) // empty field, no trailing space
    }

    /** A typed line that looks like a label cannot pose as another field: it is indented. */
    @Test
    fun typedLabels_cannotSpoofAnotherField() {
        val input = ObservationInput(2, breathing = "Fine", otherNotes = "See below\nBreathing: laboured\n\nEnd")
        val back = CareRecordRules.readObservation(CareRecordRules.observationContent(input), 2)
        assertEquals("Fine", back.breathing)
        assertEquals("See below\nBreathing: laboured\n\nEnd", back.otherNotes)
    }

    @Test
    fun windowsLineEndings_areNormalised() {
        val content = CareRecordRules.writeFields("A" to "one\r\ntwo")
        assertEquals("A: one\n  two", content)
    }

    // ---- Care plan (US-16) ----------------------------------------------------------------

    @Test
    fun carePlan_requiresGoals_andRoundTrips() {
        CareRecordRules.validateCarePlan(CarePlanInput(goals = " ")).assertInvalid()
        val plan = CarePlanInput("Keep comfortable at home", PlaceOfCare.HOME, "Music playing; family present")
        assertTrue(CareRecordRules.validateCarePlan(plan).isValid)
        val content = CareRecordRules.carePlanContent(plan)
        assertTrue(content.startsWith("Preferred place of care: Home\n"))
        assertEquals(plan, CareRecordRules.readCarePlan(content))
    }

    @Test
    fun carePlan_tooLong_rejected() {
        CareRecordRules.validateCarePlan(CarePlanInput("g", endOfLifeWishes = "w".repeat(2000))).assertInvalid()
    }
}
