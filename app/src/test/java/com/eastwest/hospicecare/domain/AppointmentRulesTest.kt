package com.eastwest.hospicecare.domain

import com.eastwest.hospicecare.data.entity.Role
import com.eastwest.hospicecare.data.entity.StaffStatus
import com.eastwest.hospicecare.ui.testStaff
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalTime

class AppointmentRulesTest {

    private val now = 1_000_000L

    @Test
    fun endMustBeAfterStart() {
        assertTrue(AppointmentRules.validateTimes(now + 10, now + 10, now, true).containsKey(AppointmentField.END))
        assertTrue(AppointmentRules.validateTimes(now + 10, now + 5, now, true).containsKey(AppointmentField.END))
        assertTrue(AppointmentRules.validateTimes(now + 10, now + 20, now, true).isEmpty())
    }

    @Test
    fun startInThePast_rejectedOnlyWhenChecked() {
        assertTrue(AppointmentRules.validateTimes(now - 1, now + 10, now, true).containsKey(AppointmentField.START))
        assertTrue(AppointmentRules.validateTimes(now - 1, now + 10, now, false).isEmpty())
    }

    @Test
    fun staffMustBeActiveCareRole() {
        assertNull(AppointmentRules.validateStaff(testStaff("n1", Role.NURSE)))
        assertNull(AppointmentRules.validateStaff(testStaff("h1", Role.HCA)))
        assertNotNull(AppointmentRules.validateStaff(testStaff("r1", Role.RECEPTIONIST)))
        assertNotNull(AppointmentRules.validateStaff(testStaff("a1", Role.ADMIN)))
        assertNotNull(AppointmentRules.validateStaff(testStaff("n2", Role.NURSE, StaffStatus.DISABLED)))
        assertNotNull(AppointmentRules.validateStaff(null))
    }

    @Test
    fun checkOutMustBeAfterCheckIn() {
        assertFalse(AppointmentRules.validateCheckOut(now, now).isValid)
        assertFalse(AppointmentRules.validateCheckOut(now, now - 1).isValid)
        assertTrue(AppointmentRules.validateCheckOut(now, now + 1).isValid)
    }

    @Test
    fun locationAndOutcome() {
        assertTrue(AppointmentRules.validateLocation("Patient's home, 1 Test St").isValid)
        assertFalse(AppointmentRules.validateLocation("  ").isValid)
        assertFalse(AppointmentRules.validateLocation("<script>").isValid)
        assertFalse(AppointmentRules.validateOutcome("").isValid)
        assertFalse(AppointmentRules.validateOutcome("x".repeat(AppointmentRules.OUTCOME_MAX_LENGTH + 1)).isValid)
        assertTrue(AppointmentRules.validateOutcome("Comfortable, pain settled.").isValid)
    }

    @Test
    fun parseTime() {
        assertEquals(LocalTime.of(9, 30), AppointmentRules.parseTime("9:30"))
        assertEquals(LocalTime.of(14, 0), AppointmentRules.parseTime("14:00"))
        assertNull(AppointmentRules.parseTime("24:00"))
        assertNull(AppointmentRules.parseTime("9.30"))
    }
}
