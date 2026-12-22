package com.ubos.hr.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import com.ubos.hr.AppContainer
import com.ubos.hr.MainViewModel
import com.ubos.hr.databinding.FragmentAttendanceBinding
import com.ubos.hr.domain.ShiftPolicy
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

class AttendanceFragment : Fragment() {
    private lateinit var binding: FragmentAttendanceBinding
    private val vm: MainViewModel by activityViewModels()
    private val executor = Executors.newSingleThreadExecutor()
    private var employeeIds = listOf<Long>()

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        binding = FragmentAttendanceBinding.inflate(inflater, container, false)
        binding.dayInput.setText(SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()))

        val employees = runCatching { AppContainer.employees.visible() }.getOrDefault(emptyList())
        employeeIds = employees.map { it.id }
        val names = employees.map { "${it.employeeCode} · ${it.name}" }
        binding.employeeSpinner.adapter = ArrayAdapter(requireContext(), android.R.layout.simple_spinner_item, names).apply {
            setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        }
        binding.employeeSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) = render()
            override fun onNothingSelected(p: AdapterView<*>?) {}
        }
        binding.punchInButton.setOnClickListener { punch("IN") }
        binding.punchOutButton.setOnClickListener { punch("OUT") }
        binding.evaluateButton.setOnClickListener { evaluate() }

        if (employeeIds.isEmpty()) {
            binding.resultText.text = "No employees in scope. Add an employee first."
        }
        render()
        return binding.root
    }

    override fun onResume() {
        super.onResume()
        render()
    }

    override fun onDestroyView() {
        super.onDestroyView()
    }

    private fun selectedId(): Long? = employeeIds.getOrNull(binding.employeeSpinner.selectedItemPosition)

    private fun punch(source: String) {
        val id = selectedId()
        if (id == null) {
            Toast.makeText(requireContext(), "Select an employee first", Toast.LENGTH_SHORT).show()
            return
        }
        val day = binding.dayInput.text?.toString()?.trim().orEmpty()
        if (!Regex("\\d{4}-\\d{2}-\\d{2}").matches(day)) {
            Toast.makeText(requireContext(), "Use a date in YYYY-MM-DD format", Toast.LENGTH_SHORT).show()
            return
        }
        executor.execute {
            val now = System.currentTimeMillis()
            val result = runCatching {
                val epoch = if (source == "OUT") {
                    val last = AppContainer.attendance.punches(id, day).maxOfOrNull { it.epochMillis } ?: 0L
                    maxOf(now, last + 60_000L)
                } else now
                AppContainer.attendance.addPunch(id, epoch, source, day)
            }
            activity?.runOnUiThread {
                result.onSuccess {
                    Toast.makeText(requireContext(), "$source punch saved locally and queued for sync", Toast.LENGTH_SHORT).show()
                }.onFailure {
                    Toast.makeText(requireContext(), "Blocked: ${it.message}", Toast.LENGTH_LONG).show()
                }
                vm.refresh()
                render()
            }
        }
    }

    private fun evaluate() {
        val id = selectedId()
        if (id == null) {
            Toast.makeText(requireContext(), "Select an employee first", Toast.LENGTH_SHORT).show()
            return
        }
        val day = binding.dayInput.text?.toString()?.trim().orEmpty()
        executor.execute {
            val result = runCatching { AppContainer.attendance.evaluate(id, day, ShiftPolicy()) }
            activity?.runOnUiThread {
                result.onSuccess { r ->
                    binding.resultText.text =
                        "Day: ${r.day}\nStatus: ${r.status}\nFirst in: ${r.firstIn}  Last out: ${r.lastOut}\n" +
                        "Worked: ${r.workedMinutes} min · Late: ${r.lateMinutes} · Early exit: ${r.earlyExitMinutes}\n" +
                        "OT: ${r.otMinutes} min · Paid days: ${r.paidDays}\nFlags: ${r.flags.joinToString()}"
                }.onFailure {
                    binding.resultText.text = "Evaluation failed: ${it.message}"
                }
                vm.refresh()
                render()
            }
        }
    }

    private fun render() {
        executor.execute {
            val loaded = runCatching {
                val id = selectedId() ?: -1L
                val punches = if (id > 0) AppContainer.attendance.punches(id, binding.dayInput.text?.toString().orEmpty()) else emptyList()
                val days = if (id > 0) AppContainer.attendance.days(id) else emptyList()
                Triple(punches, days, AppContainer.attendance.pendingPunches())
            }
            val outbox = AppContainer.sync.pending()
            activity?.runOnUiThread {
                loaded.onSuccess { (punches, days, pending) ->
                    binding.syncStatusText.text =
                        "Offline queue: $pending unsynced punches · $outbox outbox records · last: ${AppContainer.sync.lastResult()}"
                    binding.queueText.text =
                        "Selected day punches: " + (punches.joinToString { "${it.source}@${it.epochMillis}" }.ifBlank { "none" }) +
                        "\n\nRecent attendance (${days.size}):\n" +
                        days.joinToString("\n") { "${it.day}: ${it.status} paid=${it.paidDays} flags=${it.flags.joinToString()}" }
                            .ifBlank { "No evaluated days yet" }
                }.onFailure {
                    binding.syncStatusText.text = "Attendance access denied for role '${AppContainer.prefs.roleName}'."
                    binding.queueText.text = ""
                }
            }
        }
    }
}
