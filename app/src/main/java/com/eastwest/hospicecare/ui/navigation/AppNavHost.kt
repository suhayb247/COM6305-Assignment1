package com.eastwest.hospicecare.ui.navigation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.eastwest.hospicecare.AppContainer
import com.eastwest.hospicecare.data.entity.CareRecordType
import com.eastwest.hospicecare.ui.appointments.AppointmentDetailScreen
import com.eastwest.hospicecare.ui.appointments.AppointmentDetailViewModel
import com.eastwest.hospicecare.ui.appointments.AppointmentFormScreen
import com.eastwest.hospicecare.ui.appointments.AppointmentFormViewModel
import com.eastwest.hospicecare.ui.appointments.AppointmentListScreen
import com.eastwest.hospicecare.ui.appointments.AppointmentListViewModel
import com.eastwest.hospicecare.ui.audit.AuditLogScreen
import com.eastwest.hospicecare.ui.audit.AuditLogViewModel
import com.eastwest.hospicecare.ui.carerecords.CarePlanScreen
import com.eastwest.hospicecare.ui.carerecords.CarePlanViewModel
import com.eastwest.hospicecare.ui.carerecords.CareRecordEditorScreen
import com.eastwest.hospicecare.ui.carerecords.CareRecordEditorViewModel
import com.eastwest.hospicecare.ui.carerecords.CareRecordHistoryScreen
import com.eastwest.hospicecare.ui.carerecords.CareRecordHistoryViewModel
import com.eastwest.hospicecare.ui.carerecords.CareRecordsActions
import com.eastwest.hospicecare.ui.carerecords.CareRecordsScreen
import com.eastwest.hospicecare.ui.carerecords.CareRecordsViewModel
import com.eastwest.hospicecare.ui.login.LoginScreen
import com.eastwest.hospicecare.ui.login.LoginViewModel
import com.eastwest.hospicecare.ui.patients.PatientDetailScreen
import com.eastwest.hospicecare.ui.patients.PatientDetailViewModel
import com.eastwest.hospicecare.ui.patients.PatientFormScreen
import com.eastwest.hospicecare.ui.patients.PatientFormViewModel
import com.eastwest.hospicecare.ui.patients.PatientListScreen
import com.eastwest.hospicecare.ui.patients.PatientListViewModel
import com.eastwest.hospicecare.ui.setup.FirstRunSetupScreen
import com.eastwest.hospicecare.ui.setup.FirstRunSetupViewModel
import com.eastwest.hospicecare.ui.staff.StaffFormScreen
import com.eastwest.hospicecare.ui.staff.StaffFormViewModel
import com.eastwest.hospicecare.ui.staff.StaffListScreen
import com.eastwest.hospicecare.ui.staff.StaffListViewModel

/** Route names. Patient IDs are UUIDs, so they are safe to put in a route. */
object Routes {
    const val START = "start"
    const val SETUP = "setup"
    const val LOGIN = "login"
    const val PATIENTS = "patients"
    const val PATIENT_DETAIL = "patient/{id}"
    const val PATIENT_FORM = "patientForm?id={id}"
    const val STAFF = "staff"
    const val STAFF_FORM = "staffForm"
    const val APPOINTMENTS = "appointments?patientId={patientId}"
    const val APPOINTMENT_DETAIL = "appointment/{id}"
    const val APPOINTMENT_FORM = "appointmentForm?id={id}&patientId={patientId}"
    const val AUDIT = "audit"
    const val CARE_RECORDS = "careRecords/{patientId}"
    const val CARE_RECORD_FORM = "careRecordForm/{patientId}?type={type}&amendId={amendId}"
    const val CARE_RECORD_HISTORY = "careRecordHistory/{id}"
    const val CARE_PLAN = "carePlan/{patientId}"

    fun patientDetail(id: String) = "patient/$id"
    fun patientForm(id: String? = null) = if (id == null) "patientForm" else "patientForm?id=$id"
    fun appointments(patientId: String? = null) =
        if (patientId == null) "appointments" else "appointments?patientId=$patientId"
    fun appointmentDetail(id: String) = "appointment/$id"
    fun appointmentForm(id: String? = null, patientId: String? = null): String {
        val query = listOfNotNull(id?.let { "id=$it" }, patientId?.let { "patientId=$it" }).joinToString("&")
        return if (query.isEmpty()) "appointmentForm" else "appointmentForm?$query"
    }
    fun careRecords(patientId: String) = "careRecords/$patientId"
    fun newCareRecord(patientId: String, type: CareRecordType) = "careRecordForm/$patientId?type=${type.name}"
    fun amendCareRecord(patientId: String, recordId: String) = "careRecordForm/$patientId?amendId=$recordId"
    fun careRecordHistory(recordId: String) = "careRecordHistory/$recordId"
    fun carePlan(patientId: String) = "carePlan/$patientId"

    /** Screens that show patient or staff data and so need someone logged in. */
    val protectedRoutes = setOf(
        PATIENTS, PATIENT_DETAIL, PATIENT_FORM, STAFF, STAFF_FORM, APPOINTMENTS, APPOINTMENT_DETAIL, APPOINTMENT_FORM,
        AUDIT, CARE_RECORDS, CARE_RECORD_FORM, CARE_RECORD_HISTORY, CARE_PLAN,
    )
}

/**
 * The app's screens: FirstRunSetup -> Login -> PatientList -> PatientDetail / PatientForm.
 *
 * Each `viewModel(factory = …)` builds the ViewModel from AppContainer (manual DI).
 * A ViewModel belongs to its back-stack entry: when the entry is removed (Back, or
 * the logout below), the ViewModel and any patient data it holds are cleared.
 */
@Composable
fun AppNavHost(container: AppContainer, navController: NavHostController = rememberNavController()) {

    // ---- Logout / no-session guard ---------------------------------------------
    // If there is no session while a protected screen is showing (after Logout, or
    // after Android restores the screen stack in a new process where the in-memory
    // session no longer exists), remove EVERY screen from the back stack and show
    // Login. With the stack empty, Back cannot return to patient data.
    val session by container.sessionManager.current.collectAsState()
    val entry by navController.currentBackStackEntryAsState()
    val route = entry?.destination?.route
    LaunchedEffect(session, route) {
        if (session == null && route in Routes.protectedRoutes) {
            navController.navigate(Routes.LOGIN) {
                popUpTo(navController.graph.id) { inclusive = true }
            }
        }
    }

    NavHost(navController = navController, startDestination = Routes.START) {

        // Decides between first-run setup and login, then removes itself from the stack.
        composable(Routes.START) {
            LaunchedEffect(Unit) {
                val next = if (container.authService.isFirstRun()) Routes.SETUP else Routes.LOGIN
                navController.navigate(next) { popUpTo(Routes.START) { inclusive = true } }
            }
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        }

        composable(Routes.SETUP) {
            val vm: FirstRunSetupViewModel = viewModel(
                factory = viewModelFactory {
                    initializer { FirstRunSetupViewModel(container.authService, container.passwordPolicy) }
                },
            )
            FirstRunSetupScreen(vm, onCompleted = {
                // Setup can never be reached again with Back.
                navController.navigate(Routes.LOGIN) { popUpTo(Routes.SETUP) { inclusive = true } }
            })
        }

        composable(Routes.LOGIN) {
            val vm: LoginViewModel = viewModel(
                factory = viewModelFactory {
                    initializer { LoginViewModel(container.authService, container.sessionManager, container.clock) }
                },
            )
            // SR-16: the warning banner follows the integrity result, which may arrive
            // a moment after this screen first appears.
            val integrity by container.integrityMonitor.decision.collectAsState()
            LoginScreen(vm, integrity, onLoggedIn = {
                // Remove Login, so Back from the patient list leaves the app instead.
                navController.navigate(Routes.PATIENTS) { popUpTo(Routes.LOGIN) { inclusive = true } }
            })
        }

        composable(Routes.PATIENTS) {
            val vm: PatientListViewModel = viewModel(
                factory = viewModelFactory {
                    initializer {
                        PatientListViewModel(container.patientRepository, container.sessionManager, container.policyCheck)
                    }
                },
            )
            PatientListScreen(
                viewModel = vm,
                onOpenPatient = { navController.navigate(Routes.patientDetail(it)) },
                onRegister = { navController.navigate(Routes.patientForm()) },
                onManageStaff = { navController.navigate(Routes.STAFF) },
                onAppointments = { navController.navigate(Routes.appointments()) },
                onAuditLog = { navController.navigate(Routes.AUDIT) },
            )
        }

        // Audit trail (US-18). Only shown to Admins; AuditRepository refuses anyone else.
        composable(Routes.AUDIT) {
            val vm: AuditLogViewModel = viewModel(
                factory = viewModelFactory {
                    initializer { AuditLogViewModel(container.auditRepository, container.clock) }
                },
            )
            AuditLogScreen(viewModel = vm, onBack = { navController.popBackStack() })
        }

        // Appointments and visits (US-11, US-12, US-13). Every role can open the list;
        // AppointmentRepository decides which appointments each one sees.
        composable(
            Routes.APPOINTMENTS,
            arguments = listOf(optionalString("patientId")),
        ) { backStackEntry ->
            val patientId = backStackEntry.arguments?.getString("patientId")
            val vm: AppointmentListViewModel = viewModel(
                factory = viewModelFactory {
                    initializer {
                        AppointmentListViewModel(
                            container.appointmentRepository, container.patientRepository, container.sessionManager,
                            container.policyCheck, container.clock, patientId,
                        )
                    }
                },
            )
            AppointmentListScreen(
                viewModel = vm,
                onBack = { navController.popBackStack() },
                onOpen = { navController.navigate(Routes.appointmentDetail(it)) },
                onBook = { navController.navigate(Routes.appointmentForm(patientId = it)) },
            )
        }

        composable(
            Routes.APPOINTMENT_DETAIL,
            arguments = listOf(navArgument("id") { type = NavType.StringType }),
        ) { backStackEntry ->
            val id = backStackEntry.arguments?.getString("id").orEmpty()
            val vm: AppointmentDetailViewModel = viewModel(
                factory = viewModelFactory {
                    initializer {
                        AppointmentDetailViewModel(
                            container.appointmentRepository, container.visitRepository, id,
                            container.policyCheck, container.sessionManager, container.clock,
                        )
                    }
                },
            )
            AppointmentDetailScreen(
                viewModel = vm,
                onBack = { navController.popBackStack() },
                onEdit = { navController.navigate(Routes.appointmentForm(id = id)) },
            )
        }

        composable(
            Routes.APPOINTMENT_FORM,
            arguments = listOf(optionalString("id"), optionalString("patientId")),
        ) { backStackEntry ->
            val id = backStackEntry.arguments?.getString("id")
            val patientId = backStackEntry.arguments?.getString("patientId")
            val vm: AppointmentFormViewModel = viewModel(
                factory = viewModelFactory {
                    initializer {
                        AppointmentFormViewModel(
                            container.appointmentRepository, container.patientRepository, container.clock,
                            id, patientId, container.policyCheck, container.sessionManager,
                        )
                    }
                },
            )
            AppointmentFormScreen(
                viewModel = vm,
                onBack = { navController.popBackStack() },
                onSaved = { savedId ->
                    if (id == null) {
                        // New booking: show it; Back then returns to the list, not the form.
                        navController.navigate(Routes.appointmentDetail(savedId)) {
                            popUpTo(Routes.APPOINTMENT_FORM) { inclusive = true }
                        }
                    } else {
                        navController.popBackStack() // back to the detail screen, which reloads
                    }
                },
            )
        }

        // Staff management (US-08, US-09). Only shown to Admins, but if anyone else
        // reaches it, StaffRepository refuses and the screen shows "no access".
        composable(Routes.STAFF) {
            val vm: StaffListViewModel = viewModel(
                factory = viewModelFactory {
                    initializer { StaffListViewModel(container.staffRepository, container.sessionManager) }
                },
            )
            StaffListScreen(
                viewModel = vm,
                onBack = { navController.popBackStack() },
                onAddStaff = { navController.navigate(Routes.STAFF_FORM) },
            )
        }

        composable(Routes.STAFF_FORM) {
            val vm: StaffFormViewModel = viewModel(
                factory = viewModelFactory {
                    initializer { StaffFormViewModel(container.staffRepository, container.passwordPolicy) }
                },
            )
            StaffFormScreen(
                viewModel = vm,
                onBack = { navController.popBackStack() },
                onCreated = { navController.popBackStack() }, // back to the list, which updates itself
            )
        }

        composable(
            Routes.PATIENT_DETAIL,
            arguments = listOf(navArgument("id") { type = NavType.StringType }),
        ) { backStackEntry ->
            val id = backStackEntry.arguments?.getString("id").orEmpty()
            val vm: PatientDetailViewModel = viewModel(
                factory = viewModelFactory {
                    initializer {
                        PatientDetailViewModel(container.patientRepository, id, container.policyCheck, container.sessionManager)
                    }
                },
            )
            PatientDetailScreen(
                viewModel = vm,
                onBack = { navController.popBackStack() },
                onEdit = { navController.navigate(Routes.patientForm(id)) },
                onAppointments = { navController.navigate(Routes.appointments(id)) },
                onCareRecords = { navController.navigate(Routes.careRecords(id)) },
                onCarePlan = { navController.navigate(Routes.carePlan(id)) },
                onArchived = { navController.popBackStack(Routes.PATIENTS, inclusive = false) },
            )
        }

        // ---- Care records (US-14, US-15, US-16) -----------------------------------
        // Reached from the patient's "Care records" section. Typing the route by hand
        // gets no further: CareRecordRepository refuses Receptionist and Admin, and
        // anyone off the patient's care team, and the screen shows "no access".

        composable(Routes.CARE_RECORDS, arguments = listOf(requiredString("patientId"))) { backStackEntry ->
            val patientId = backStackEntry.arguments?.getString("patientId").orEmpty()
            val vm: CareRecordsViewModel = viewModel(
                factory = viewModelFactory {
                    initializer {
                        CareRecordsViewModel(
                            container.careRecordRepository, patientId, container.policyCheck, container.sessionManager,
                            container.clock,
                        )
                    }
                },
            )
            CareRecordsScreen(
                viewModel = vm,
                actions = CareRecordsActions(
                    onBack = { navController.popBackStack() },
                    onAdd = { type -> navController.navigate(Routes.newCareRecord(patientId, type)) },
                    onOpen = { recordId -> navController.navigate(Routes.careRecordHistory(recordId)) },
                    onCarePlan = { navController.navigate(Routes.carePlan(patientId)) },
                ),
            )
        }

        composable(
            Routes.CARE_RECORD_FORM,
            arguments = listOf(requiredString("patientId"), optionalString("type"), optionalString("amendId")),
        ) { backStackEntry ->
            val args = backStackEntry.arguments
            val patientId = args?.getString("patientId").orEmpty()
            val amendId = args?.getString("amendId")
            // An unknown type name in a hand-typed route falls back to a note; the repository still checks.
            val type = args?.getString("type")?.let { name -> CareRecordType.entries.firstOrNull { it.name == name } }
                ?: if (amendId == null) CareRecordType.NOTE else null
            val vm: CareRecordEditorViewModel = viewModel(
                factory = viewModelFactory {
                    initializer { CareRecordEditorViewModel(container.careRecordRepository, patientId, type, amendId) }
                },
            )
            CareRecordEditorScreen(
                viewModel = vm,
                onBack = { navController.popBackStack() },
                onSaved = { navController.popBackStack() }, // the timeline or history updates itself
            )
        }

        composable(Routes.CARE_RECORD_HISTORY, arguments = listOf(requiredString("id"))) { backStackEntry ->
            val id = backStackEntry.arguments?.getString("id").orEmpty()
            val vm: CareRecordHistoryViewModel = viewModel(
                factory = viewModelFactory {
                    initializer {
                        CareRecordHistoryViewModel(
                            container.careRecordRepository, id, container.policyCheck, container.sessionManager,
                            container.clock,
                        )
                    }
                },
            )
            CareRecordHistoryScreen(
                viewModel = vm,
                onBack = { navController.popBackStack() },
                onAmend = { latestId ->
                    val patientId = vm.state.value.current?.patientId ?: return@CareRecordHistoryScreen
                    navController.navigate(Routes.amendCareRecord(patientId, latestId))
                },
            )
        }

        composable(Routes.CARE_PLAN, arguments = listOf(requiredString("patientId"))) { backStackEntry ->
            val patientId = backStackEntry.arguments?.getString("patientId").orEmpty()
            val vm: CarePlanViewModel = viewModel(
                factory = viewModelFactory {
                    initializer {
                        CarePlanViewModel(
                            container.careRecordRepository, patientId, container.policyCheck, container.sessionManager,
                            container.clock,
                        )
                    }
                },
            )
            CarePlanScreen(
                viewModel = vm,
                onBack = { navController.popBackStack() },
                onHistory = { recordId -> navController.navigate(Routes.careRecordHistory(recordId)) },
            )
        }

        composable(
            Routes.PATIENT_FORM,
            arguments = listOf(
                navArgument("id") {
                    type = NavType.StringType
                    nullable = true // no id = register a new patient
                    defaultValue = null
                },
            ),
        ) { backStackEntry ->
            val id = backStackEntry.arguments?.getString("id")
            val vm: PatientFormViewModel = viewModel(
                factory = viewModelFactory {
                    initializer {
                        PatientFormViewModel(
                            container.patientRepository, container.clock, id, container.policyCheck, container.sessionManager,
                        )
                    }
                },
            )
            PatientFormScreen(
                viewModel = vm,
                onBack = { navController.popBackStack() },
                onSaved = { savedId ->
                    if (id == null) {
                        // New patient: show their record; Back then returns to the list, not the form.
                        navController.navigate(Routes.patientDetail(savedId)) {
                            popUpTo(Routes.PATIENTS) { inclusive = false }
                        }
                    } else {
                        navController.popBackStack() // back to the detail screen, which reloads
                    }
                },
            )
        }
    }
}

/** A route argument that must be present. */
private fun requiredString(name: String) = navArgument(name) { type = NavType.StringType }

/** A route argument that may be left out (null when absent). */
private fun optionalString(name: String) = navArgument(name) {
    type = NavType.StringType
    nullable = true
    defaultValue = null
}
