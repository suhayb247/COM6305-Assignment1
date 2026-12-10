package com.eastwest.hospicecare.ui.audit

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.eastwest.hospicecare.data.AuditRepository
import com.eastwest.hospicecare.data.entity.AuditOutcome
import com.eastwest.hospicecare.data.entity.AuditRow
import com.eastwest.hospicecare.domain.AccessDeniedException
import com.eastwest.hospicecare.ui.appointments.Choice
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import java.time.Clock
import java.time.Instant
import java.time.format.DateTimeFormatter

/** One audit entry as the screen shows it, already formatted. */
data class AuditLogItem(
    val id: Long,
    val time: String,
    val actor: String,
    val action: String,
    val entity: String,
    val outcome: AuditOutcome,
)

/**
 * The Administrator's audit viewer (US-18): newest first, filter by action and by
 * actor, read-only. There is no function here that changes anything, because
 * there is nothing in the layers below that could.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class AuditLogViewModel(
    private val repository: AuditRepository,
    private val clock: Clock,
) : ViewModel() {

    private val _accessDenied = MutableStateFlow(false)
    val accessDenied: StateFlow<Boolean> = _accessDenied.asStateFlow()

    // null = no filter.
    private val _action = MutableStateFlow<String?>(null)
    val action: StateFlow<String?> = _action.asStateFlow()
    private val _actor = MutableStateFlow<String?>(null)
    val actor: StateFlow<String?> = _actor.asStateFlow()

    /**
     * The list. flatMapLatest: when a filter changes, stop the old query and start
     * one for the new filters. The filters go to the DAO as bound parameters.
     */
    val items: StateFlow<List<AuditLogItem>> =
        combine(_action, _actor) { a, b -> a to b }
            .flatMapLatest { (a, b) -> repository.observe(a, b) }
            .map { rows -> rows.map { it.toItem() } }
            .catch { e ->
                if (e !is AccessDeniedException) throw e
                _accessDenied.value = true
                emit(emptyList())
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val actionChoices: StateFlow<List<Choice>> = repository.observeActions()
        .map { codes -> listOf(Choice(ANY, "All actions")) + codes.map { Choice(it, it) } }
        .catch { emit(emptyList()) } // denied: items shows the message
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val actorChoices: StateFlow<List<Choice>> = repository.observeActors()
        .map { actors -> listOf(Choice(ANY, "All users")) + actors.map { Choice(it.id, it.name ?: it.id) } }
        .catch { emit(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun onActionFilter(id: String) { _action.value = id.takeIf { it != ANY } }
    fun onActorFilter(id: String) { _actor.value = id.takeIf { it != ANY } }

    private fun AuditRow.toItem() = AuditLogItem(
        id = id,
        time = Instant.ofEpochMilli(timestamp).atZone(clock.zone).format(TIME),
        // A failed login has no actor: nothing proves who typed it.
        actor = actorName ?: actorId ?: "Not signed in",
        action = action,
        entity = if (entityType == null) "—" else "${entityType.name} ${entityId.orEmpty()}",
        outcome = outcome,
    )

    companion object {
        /** The "All …" choice in a filter. Not a valid action code or staff ID. */
        const val ANY = ""
        private val TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss")
    }
}
