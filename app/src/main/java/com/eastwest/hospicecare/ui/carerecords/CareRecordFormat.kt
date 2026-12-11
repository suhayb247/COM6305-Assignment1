package com.eastwest.hospicecare.ui.carerecords

import com.eastwest.hospicecare.data.entity.CareRecordRow
import com.eastwest.hospicecare.data.entity.CareRecordType
import com.eastwest.hospicecare.data.entity.Role
import com.eastwest.hospicecare.ui.appointments.formatDate
import com.eastwest.hospicecare.ui.appointments.formatTime
import com.eastwest.hospicecare.ui.common.label
import java.time.ZoneId

// Display helpers shared by the care record screens (US-14 to US-16).

fun CareRecordType.label(): String = when (this) {
    CareRecordType.OBSERVATION -> "Observation"
    CareRecordType.SYMPTOM -> "Symptom"
    CareRecordType.NOTE -> "Care note"
    CareRecordType.CARE_PLAN -> "Care plan"
}

/** "03/12/2026 14:05" in the phone's time zone. */
fun formatDateTime(millis: Long, zone: ZoneId): String = "${formatDate(millis, zone)} ${formatTime(millis, zone)}"

/** Who wrote this version and when: "Nina Sample (Nurse), 03/12/2026 14:05" (US-15: author and timestamp). */
fun CareRecordRow.byline(zone: ZoneId): String = "$authorName (${authorRole.label()}), ${formatDateTime(createdAt, zone)}"

/** Synthetic rows for the @Previews. Never real patient data. */
internal fun previewRow(
    id: String,
    type: CareRecordType,
    content: String,
    version: Int = 1,
    painScore: Int? = null,
    minutesAgo: Long = 0,
) = CareRecordRow(
    id = id, patientId = "preview", authorId = "s1", authorName = "Nina Sample",
    authorRole = Role.NURSE, type = type, content = content,
    painScore = painScore, version = version, supersedesId = if (version > 1) "older" else null,
    createdAt = 1_796_300_000_000L - minutesAgo * 60_000L,
)
