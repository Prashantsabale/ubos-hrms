package com.ubos.hr

import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import com.ubos.hr.data.Employee
import java.util.concurrent.Executors

class MainViewModel : ViewModel() {
    private val executor = Executors.newSingleThreadExecutor()
    private val _employees = MutableLiveData<List<Employee>>(emptyList())
    val employees: LiveData<List<Employee>> = _employees
    private val _message = MutableLiveData<String>("")
    val message: LiveData<String> = _message

    fun refresh() = executor.execute {
        runCatching { AppContainer.employees.visible() }
            .onSuccess { _employees.postValue(it) }
            .onFailure { _message.postValue(it.message ?: "Unknown error") }
    }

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
