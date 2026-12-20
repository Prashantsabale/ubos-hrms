package com.ubos.hr.ui

import android.app.DatePickerDialog
import android.app.Dialog
import android.os.Bundle
import android.view.LayoutInflater
import android.widget.ArrayAdapter
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.DialogFragment
import androidx.fragment.app.activityViewModels
import com.ubos.hr.MainViewModel
import com.ubos.hr.R
import com.ubos.hr.data.Employee
import com.ubos.hr.databinding.AddEmployeeDialogBinding
import com.ubos.hr.domain.Money
import java.util.Calendar

class AddEmployeeDialogFragment : DialogFragment() {
    private val vm: MainViewModel by activityViewModels()
    private var existing: Employee? = null

    companion object {
        fun newInstance(employee: Employee? = null): AddEmployeeDialogFragment {
            val f = AddEmployeeDialogFragment()
            f.existing = employee
            return f
        }
    }

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val binding = AddEmployeeDialogBinding.inflate(LayoutInflater.from(requireContext()))
        val e = existing
        binding.nameInput.setText(e?.name ?: "")
        binding.positionInput.setText(e?.position ?: "")
        binding.salaryInput.setText(e?.salary?.toPlainString() ?: "")
        var hireDate = e?.hireDate ?: "2026-01-01"
        binding.hireDateButton.text = hireDate
        binding.hireDateButton.setOnClickListener {
            val c = Calendar.getInstance()
            val parts = hireDate.split("-")
            if (parts.size == 3) c.set(parts[0].toInt(), parts[1].toInt() - 1, parts[2].toInt())
            DatePickerDialog(requireContext(), { _, y, m, d -> hireDate = "%04d-%02d-%02d".format(y, m + 1, d)
                binding.hireDateButton.text = hireDate }, c.get(Calendar.YEAR), c.get(Calendar.MONTH),
                c.get(Calendar.DAY_OF_MONTH)).show()
        }
        val branches = listOf("B1", "B2")
        binding.branchInput.setAdapter(ArrayAdapter(requireContext(), android.R.layout.simple_dropdown_item_1line, branches))
        binding.branchInput.setText(e?.branchId ?: "B1", false)

        return AlertDialog.Builder(requireContext())
            .setTitle(if (e == null) getString(R.string.fab_add) else "Edit employee")
            .setView(binding.root)
            .setPositiveButton(R.string.btn_save, null)
            .setNegativeButton(R.string.btn_cancel, null)
            .create().apply {
                setOnShowListener { dialog ->
                    getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                        val salary = binding.salaryInput.text.toString().toDoubleOrNull()
                        if (binding.nameInput.text.isBlank() || salary == null || salary < 0) {
                            Toast.makeText(requireContext(), "Enter a name and a non-negative salary", Toast.LENGTH_SHORT).show()
                            return@setOnClickListener
                        }
                        val updated = (e ?: Employee(name = "", hireDate = hireDate)).copy(
                            name = binding.nameInput.text.toString().trim(),
                            position = binding.positionInput.text.toString().trim(),
                            salary = Money.of(salary), hireDate = hireDate,
                            branchId = binding.branchInput.text.toString().ifBlank { "B1" },
                            employeeCode = e?.employeeCode ?: "EMP-${System.currentTimeMillis() % 100000}",
                            basic = Money.of(salary),
                        )
                        val done: (Boolean, String) -> Unit = { ok, msg ->
                            if (ok) dialog.dismiss() else Toast.makeText(requireContext(), msg, Toast.LENGTH_LONG).show()
                        }
                        if (e == null) vm.add(updated, done) else vm.update(updated, done)
                    }
                }
            }
    }
}
