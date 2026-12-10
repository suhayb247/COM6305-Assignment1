package com.eastwest.hospicecare.data.entity

// Fixed value sets from 05-architecture-data-model.md. Room saves an enum as its
// name in a TEXT column (for example "NURSE"), so the table matches the design
// doc, and Kotlin rejects a misspelt role at compile time instead of at runtime.

/** Roles from the RBAC matrix (04-rbac-matrix.md). */
enum class Role { ADMIN, CLINICIAN, NURSE, HCA, RECEPTIONIST }

/** LOCKED is set by the lockout rule (US-02); DISABLED by an admin (US-09). */
enum class StaffStatus { ACTIVE, DISABLED, LOCKED }

/** DISCHARGED and DECEASED are the "archived" states for US-05. Nothing is hard-deleted. */
enum class PatientStatus { ACTIVE, DISCHARGED, DECEASED }

/** BOOKED until the visit is checked out (COMPLETED) or the booking is CANCELLED. Never deleted. */
enum class AppointmentStatus { BOOKED, COMPLETED, CANCELLED }

/** Kinds of appointment a community hospice team books. */
enum class AppointmentType { HOME_VISIT, CLINIC, PHONE_CALL }
