package com.eastwest.hospicecare.domain

/**
 * What a nurse or HCA enters for an observation (US-14). Every field is optional
 * on its own, but at least one must be filled in.
 */
data class ObservationInput(
    /** 0 to 10, or null if pain was not assessed this time. */
    val painScore: Int?,
    val breathing: String = "",
    val nutrition: String = "",
    val otherNotes: String = "",
) {
    override fun toString(): String = "ObservationInput(***)" // clinical content: never logged (SR-10)
}

/** Where the patient would prefer to be cared for at the end of life (US-16). */
enum class PlaceOfCare(val label: String) {
    NOT_DISCUSSED("Not yet discussed"),
    HOME("Home"),
    HOSPICE("Hospice"),
    HOSPITAL("Hospital"),
    CARE_HOME("Care home"),
}

/** The care plan as the clinician edits it (US-16). Goals are required; wishes are optional. */
data class CarePlanInput(
    val goals: String,
    val preferredPlaceOfCare: PlaceOfCare = PlaceOfCare.NOT_DISCUSSED,
    val endOfLifeWishes: String = "",
) {
    override fun toString(): String = "CarePlanInput(***)"
}

/**
 * Care record rules (US-14, US-15, US-16, SR-09). Plain Kotlin, so they run in
 * fast JVM tests. CareRecordRepository calls them, so the same rules apply
 * whatever screen or test calls it. Messages never echo what was typed.
 *
 * Content format: observations and the care plan have several fields, but the
 * data model has ONE content column. They are stored as labelled lines:
 *
 *     Pain score: 4
 *     Breathing: Comfortable at rest
 *     Nutrition: Small meals, fluids well
 *     Other notes: Settled overnight
 *       Family visiting this afternoon
 *
 * A value that runs over several lines has every extra line indented by two
 * spaces. So a line typed by the user can never start at column 0, and so can
 * never pretend to be another field's label: [readFields] can always split the
 * content back up exactly. The text is still readable as it is, for example in a
 * future export.
 *
 * For observations the pain score is ALSO stored in its own painScore column
 * (from the same input, in the same call), so it can be queried and charted. The
 * column is the one the app reads; the line in the content keeps the stored text
 * complete on its own.
 */
object CareRecordRules {

    const val CONTENT_MAX_LENGTH = 2000
    const val PAIN_MIN = 0
    const val PAIN_MAX = 10

    // Field labels. They are part of the stored format: do not rename them.
    const val PAIN = "Pain score"
    const val BREATHING = "Breathing"
    const val NUTRITION = "Nutrition"
    const val OTHER_NOTES = "Other notes"
    const val PLACE_OF_CARE = "Preferred place of care"
    const val GOALS = "Goals of care"
    const val WISHES = "End-of-life wishes"

    private const val NOT_ASSESSED = "not assessed"
    private const val INDENT = "  "

    // ---- Validation -------------------------------------------------------------

    /** Null (not assessed) is allowed; otherwise a whole number from 0 to 10. */
    fun validatePainScore(score: Int?): ValidationResult = when {
        score == null || score in PAIN_MIN..PAIN_MAX -> ValidationResult.Valid
        else -> ValidationResult.Invalid("Pain score must be from $PAIN_MIN to $PAIN_MAX")
    }

    /** What is actually stored: required, at most 2000 characters. */
    fun validateContent(content: String): ValidationResult = when {
        content.isBlank() -> ValidationResult.Invalid("Enter the details")
        content.length > CONTENT_MAX_LENGTH ->
            ValidationResult.Invalid("Too long: ${content.length} of $CONTENT_MAX_LENGTH characters")
        else -> ValidationResult.Valid
    }

    fun validateObservation(input: ObservationInput): ValidationResult {
        validatePainScore(input.painScore).let { if (it is ValidationResult.Invalid) return it }
        val anyText = listOf(input.breathing, input.nutrition, input.otherNotes).any { it.isNotBlank() }
        if (input.painScore == null && !anyText) {
            return ValidationResult.Invalid("Record a pain score or at least one observation")
        }
        return validateContent(observationContent(input))
    }

    fun validateCarePlan(input: CarePlanInput): ValidationResult {
        if (input.goals.isBlank()) return ValidationResult.Invalid("Enter the goals of care")
        return validateContent(carePlanContent(input))
    }

    // ---- Content format ---------------------------------------------------------

    fun observationContent(input: ObservationInput): String = writeFields(
        PAIN to (input.painScore?.toString() ?: NOT_ASSESSED),
        BREATHING to input.breathing,
        NUTRITION to input.nutrition,
        OTHER_NOTES to input.otherNotes,
    )

    /** Reads an observation back. The pain score comes from the painScore column, not the text. */
    fun readObservation(content: String, painScore: Int?): ObservationInput {
        val f = readFields(content)
        return ObservationInput(painScore, f[BREATHING].orEmpty(), f[NUTRITION].orEmpty(), f[OTHER_NOTES].orEmpty())
    }

    fun carePlanContent(input: CarePlanInput): String = writeFields(
        PLACE_OF_CARE to input.preferredPlaceOfCare.label,
        GOALS to input.goals,
        WISHES to input.endOfLifeWishes,
    )

    fun readCarePlan(content: String): CarePlanInput {
        val f = readFields(content)
        val place = PlaceOfCare.entries.firstOrNull { it.label == f[PLACE_OF_CARE] } ?: PlaceOfCare.NOT_DISCUSSED
        return CarePlanInput(f[GOALS].orEmpty(), place, f[WISHES].orEmpty())
    }

    /**
     * "Label: value" lines. Each value is trimmed; its extra lines are indented.
     * Windows line endings are turned into plain "\n" first.
     */
    fun writeFields(vararg fields: Pair<String, String>): String = fields.joinToString("\n") { (label, value) ->
        val lines = value.replace("\r\n", "\n").replace('\r', '\n').trim().lines().map { it.trimEnd() }
        val first = if (lines.first().isEmpty()) "$label:" else "$label: ${lines.first()}"
        // A blank line inside a value is kept as the indent alone, so it still belongs to the value.
        (listOf(first) + lines.drop(1).map { INDENT + it }).joinToString("\n")
    }

    /** The reverse of [writeFields]: label -> value. Lines that fit no field are ignored. */
    fun readFields(content: String): Map<String, String> {
        val result = linkedMapOf<String, String>()
        var current: String? = null
        for (line in content.lines()) {
            val label = line.substringBefore(':', missingDelimiterValue = "")
            when {
                line.startsWith(INDENT) && current != null ->
                    result[current] = result.getValue(current) + "\n" + line.removePrefix(INDENT)
                label.isNotEmpty() && !line.startsWith(" ") -> {
                    current = label
                    result[label] = line.substringAfter(':').removePrefix(" ")
                }
                else -> current = null
            }
        }
        return result
    }
}
