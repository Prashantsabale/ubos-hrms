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

    /** Each metric is isolated: a permission denial yields a safe default, never a crash. */
    fun refresh() = executor.execute {
        fun <T> safe(default: T, block: () -> T): T = runCatching(block).getOrDefault(default)
        val rule = safe(null as com.ubos.hr.domain.RulePack?) { AppContainer.payroll.rulePack() }
        val statusCounts = safe(emptyMap<String, Int>()) { AppContainer.attendance.statusCounts() }
        val stats = DashboardStats(
            employees = safe(0) { AppContainer.employees.all().size },
            inScope = safe(0) { AppContainer.employees.visible().size },
            pendingPunches = safe(0) { AppContainer.attendance.pendingPunches() },
            outboxPending = AppContainer.sync.pending(),
            conflicts = AppContainer.sync.conflicts(),
            auditEvents = AppContainer.audit.count(),
            payrollRuns = safe(0) { AppContainer.payroll.runs().size },
            attendanceDays = statusCounts.values.sum(),
            ruleVerified = rule?.verified == true && rule.approvedBy.isNotBlank(),
            ruleVersion = rule?.version ?: "",
            statusCounts = statusCounts,
            roleName = AppContainer.prefs.roleName,
            actorName = AppContainer.prefs.actorName,
        )
        _stats.postValue(stats)
        _employees.postValue(safe(emptyList<Employee>()) { AppContainer.employees.visible() })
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
