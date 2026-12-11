package com.eastwest.hospicecare.data

import com.eastwest.hospicecare.data.entity.CareRecordType
import com.eastwest.hospicecare.data.entity.Role
import com.eastwest.hospicecare.domain.ObservationInput
import org.junit.Assert.assertTrue

/**
 * The appointment fixture's patients and teams (synthetic data), plus a Clinician:
 *  - onTeam: nurse-1, hca-1 and clinician-1
 *  - offTeam: nurse-2 only
 */
class CareRecordTestFixture {
    val base = AppointmentTestFixture()
    val env get() = base.env
    val repo get() = env.careRecords
    val onTeam get() = base.onTeam
    val offTeam get() = base.offTeam

    suspend fun setUp() {
        base.setUp()
        env.loginAs(Role.CLINICIAN, "clinician-1")
        env.loginAs(Role.ADMIN)
        env.repository.addToCareTeam(onTeam, "clinician-1")
    }

    suspend fun asNurse() = env.loginAs(Role.NURSE, "nurse-1")
    suspend fun asHca() = env.loginAs(Role.HCA, "hca-1")
    suspend fun asClinician() = env.loginAs(Role.CLINICIAN, "clinician-1")

    /** Adds a note as nurse-1 on onTeam and returns its id; leaves nurse-1 logged in. */
    suspend fun noteByNurse(text: String = "Synthetic note: settled after lunch"): String {
        asNurse()
        return saved(repo.addEntry(onTeam, CareRecordType.NOTE, text))
    }

    suspend fun observationByHca(pain: Int = 3): String {
        asHca()
        return saved(repo.addObservation(onTeam, ObservationInput(pain, breathing = "Comfortable")))
    }

    fun saved(result: CareRecordResult): String {
        assertTrue("expected Saved, got $result", result is CareRecordResult.Saved)
        return (result as CareRecordResult.Saved).recordId
    }
}
