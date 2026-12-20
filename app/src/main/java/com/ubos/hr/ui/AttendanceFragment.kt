package com.ubos.hr.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.Toast
import androidx.fragment.app.Fragment
import com.ubos.hr.AppContainer
import com.ubos.hr.databinding.FragmentAttendanceBinding
import com.ubos.hr.domain.ShiftPolicy
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

class AttendanceFragment : Fragment() {
    private lateinit var binding: FragmentAttendanceBinding
    private val executor = Executors.newSingleThreadExecutor()
    private var employeeIds = listOf<Long>()

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        binding = FragmentAttendanceBinding.inflate(inflater, container, false)
        val names = AppContainer.employees.visible().map { "${it.employeeCode} · ${it.name}" }
        employeeIds = AppContainer.employees.visible().map { it.id }
        binding.employeeSpinner.adapter = ArrayAdapter(requireContext(), android.R.layout.simple_spinner_dropdown_item, names)
        binding.dayInput.setText(SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()))
        binding.punchButton.setOnClickListener {
            val pos = binding.employeeSpinner.selectedItemPosition
            if (employeeIds.isEmpty() || pos !in employeeIds.indices) return@setOnClickListener
            executor.execute {
                AppContainer.attendance.addPunch(employeeIds[pos], System.currentTimeMillis(), "MANUAL")
                activity?.runOnUiThread {
                    Toast.makeText(requireContext(), "Punch saved locally and queued for sync", Toast.LENGTH_SHORT).show()
                    render(employeeIds[pos])
                }
            }
        }
        binding.evaluateButton.setOnClickListener {
            val pos = binding.employeeSpinner.selectedItemPosition
            if (employeeIds.isEmpty() || pos !in employeeIds.indices) return@setOnClickListener
            val day = binding.dayInput.text.toString()
            executor.execute {
                runCatching {
                    AppContainer.attendance.evaluate(employeeIds[pos], day, ShiftPolicy())
                }.onSuccess { r ->
                    activity?.runOnUiThread {
                        binding.resultText.text = "Status: ${r.status}\nFirst in: ${r.firstIn}  Last out: ${r.lastOut}\n" +
                            "Worked: ${r.workedMinutes} min · Late: ${r.lateMinutes} · Early: ${r.earlyExitMinutes}\n" +
                            "OT: ${r.otMinutes} min · Paid days: ${r.paidDays}\nFlags: ${r.flags.joinToString()}"
                    }
                }.onFailure { activity?.runOnUiThread { binding.resultText.text = it.message } }
            }
        }
        if (employeeIds.isNotEmpty()) render(employeeIds[0])
        return binding.root
    }

    private fun render(id: Long) {
        executor.execute {
            val days = AppContainer.attendance.days(id)
            val pending = AppContainer.attendance.pendingPunches()
            activity?.runOnUiThread {
                binding.queueText.text = "Pending punches (all employees): $pending\n\nRecent attendance:\n" +
                    days.joinToString("\n") { "${it.day}: ${it.status} paid=${it.paidDays} flags=${it.flags.joinToString()}" }
            }
        }
    }
}
