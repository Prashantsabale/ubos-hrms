package com.ubos.hr

import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import com.ubos.hr.data.Employee
import java.util.concurrent.Executors

data class DashboardStats(
    val employees: Int = 0,
    val inScope: Int = 0,
    val pendingPunches: Int = 0,
    val outboxPending: Int = 0,
    val conflicts: Int = 0,
    val auditEvents: Int = 0,
    val payrollRuns: Int = 0,
    val attendanceDays: Int = 0,
    val ruleVerified: Boolean = false,
    val ruleVersion: String = "",
    val statusCounts: Map<String, Int> = emptyMap(),
    val roleName: String = "",
    val actorName: String = "",
)

class MainViewModel : ViewModel() {
    private val executor = Executors.newSingleThreadExecutor()

    private val _employees = MutableLiveData<List<Employee>>(emptyList())
    val employees: LiveData<List<Employee>> = _employees

    private val _stats = MutableLiveData(DashboardStats())
    val stats: LiveData<DashboardStats> = _stats

    private val _message = MutableLiveData<String>("")
    val message: LiveData<String> = _message

    private val _busy = MutableLiveData(false)
    val busy: LiveData<Boolean> = _busy

    fun refresh() = executor.execute {
        runCatching {
            val rule = AppContainer.payroll.rulePack()
            DashboardStats(
                employees = AppContainer.employees.all().size,
                inScope = AppContainer.employees.visible().size,
                pendingPunches = AppContainer.attendance.pendingPunches(),
                outboxPending = AppContainer.sync.pending(),
                conflicts = AppContainer.sync.conflicts(),
                auditEvents = AppContainer.audit.count(),
                payrollRuns = AppContainer.payroll.runs().size,
                attendanceDays = AppContainer.attendance.statusCounts().values.sum(),
                ruleVerified = rule.verified && rule.approvedBy.isNotBlank(),
                ruleVersion = rule.version,
                statusCounts = AppContainer.attendance.statusCounts(),
                roleName = AppContainer.prefs.roleName,
                actorName = AppContainer.prefs.actorName,
            )
        }.onSuccess { stats ->
            _stats.postValue(stats)
            _employees.postValue(AppContainer.employees.visible())
        }.onFailure { _message.postValue(it.message ?: "Could not refresh dashboard") }
    }

    fun setBusy(value: Boolean) { _busy.postValue(value) }

    fun notify(text: String) { _message.postValue(text) }

    fun add(employee: Employee, onDone: (Boolean, String) -> Unit) = executor.execute {
        val result = runCatching { AppContainer.employees.add(employee) }
        val ok = result.isSuccess
        val msg = if (ok) "Employee added (id=${result.getOrNull()})"
        else result.exceptionOrNull()?.message ?: "Could not add employee"
        _message.postValue(msg)
        refresh()
        onDone(ok, msg)
    }

    fun update(employee: Employee, onDone: (Boolean, String) -> Unit) = executor.execute {
        val result = runCatching { AppContainer.employees.update(employee) }
        val ok = result.isSuccess
        val msg = if (ok) "Employee updated" else result.exceptionOrNull()?.message ?: "Could not update"
        _message.postValue(msg)
        refresh()
        onDone(ok, msg)
    }

    fun delete(id: Long, onDone: (Boolean, String) -> Unit) = executor.execute {
        val result = runCatching { AppContainer.employees.delete(id) }
        val ok = result.isSuccess
        val msg = if (ok) "Employee deleted" else result.exceptionOrNull()?.message ?: "Could not delete"
        _message.postValue(msg)
        refresh()
        onDone(ok, msg)
    }

    fun toastShown() { _message.postValue("") }

    override fun onCleared() {
        executor.shutdown()
        super.onCleared()
    }
}
