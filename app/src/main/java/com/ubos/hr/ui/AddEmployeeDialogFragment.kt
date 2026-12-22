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
import com.ubos.hr.domain.RbacPolicy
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
        binding.exitDateInput.setText(e?.exitDate ?: "")
        var hireDate = e?.hireDate ?: "2026-01-01"
        binding.hireDateButton.text = hireDate
        binding.hireDateButton.setOnClickListener {
            val c = Calendar.getInstance()
            val parts = hireDate.split("-")
            if (parts.size == 3) {
                runCatching {
                    c.set(parts[0].toInt(), parts[1].toInt() - 1, parts[2].toInt())
                }
            }
            DatePickerDialog(requireContext(), { _, y, m, d ->
                hireDate = "%04d-%02d-%02d".format(y, m + 1, d)
                binding.hireDateButton.text = hireDate
            }, c.get(Calendar.YEAR), c.get(Calendar.MONTH), c.get(Calendar.DAY_OF_MONTH)).show()
        }

        val branches = listOf("B1", "B2")
        binding.branchInput.setAdapter(ArrayAdapter(requireContext(), android.R.layout.simple_dropdown_item_1line, branches))
        binding.branchInput.setText(e?.branchId ?: "B1", false)

        val departments = listOf("ADMIN", "RETAIL", "SALES", "FINANCE", "AUDIT")
        binding.departmentInput.setAdapter(ArrayAdapter(requireContext(), android.R.layout.simple_dropdown_item_1line, departments))
        binding.departmentInput.setText(e?.departmentId ?: "RETAIL", false)

        val roles = RbacPolicy.ROLES.keys.toList()
        binding.roleInput.setAdapter(ArrayAdapter(requireContext(), android.R.layout.simple_dropdown_item_1line, roles))
        binding.roleInput.setText(e?.roleName ?: "Employee (System)", false)

        return AlertDialog.Builder(requireContext())
            .setTitle(if (e == null) getString(R.string.fab_add) else "Edit employee")
            .setView(binding.root)
            .setPositiveButton(R.string.btn_save, null)
            .setNegativeButton(R.string.btn_cancel, null)
            .create().apply {
                setOnShowListener { dialog ->
                    getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                        val salary = binding.salaryInput.text?.toString()?.toDoubleOrNull()
                        if (binding.nameInput.text?.toString().isNullOrBlank() || salary == null || salary < 0) {
                            Toast.makeText(requireContext(), "Enter a name and a non-negative salary", Toast.LENGTH_SHORT).show()
                            return@setOnClickListener
                        }
                        val role = binding.roleInput.text?.toString()?.trim().orEmpty()
                        if (role.isNotBlank() && !RbacPolicy.canAssign(
                                com.ubos.hr.AppContainer.prefs.roleName, role)) {
                            Toast.makeText(requireContext(),
                                "You cannot assign a role with permissions you do not hold: $role", Toast.LENGTH_LONG).show()
                            return@setOnClickListener
                        }
                        val updated = (e ?: Employee(name = "", hireDate = hireDate)).copy(
                            name = binding.nameInput.text.toString().trim(),
                            position = binding.positionInput.text?.toString()?.trim().orEmpty(),
                            salary = Money.of(salary),
                            hireDate = hireDate,
                            exitDate = binding.exitDateInput.text?.toString()?.trim().orEmpty(),
                            branchId = binding.branchInput.text?.toString()?.ifBlank { "B1" } ?: "B1",
                            departmentId = binding.departmentInput.text?.toString()?.ifBlank { "RETAIL" } ?: "RETAIL",
                            roleName = role.ifBlank { "Employee (System)" },
                            employeeCode = e?.employeeCode ?: "EMP-${System.currentTimeMillis() % 100000}",
                            basic = Money.of(salary),
                        )
                        val done: (Boolean, String) -> Unit = { ok, msg ->
                            if (ok) dialog.dismiss()
                            else Toast.makeText(requireContext(), msg, Toast.LENGTH_LONG).show()
                        }
                        if (e == null) vm.add(updated, done) else vm.update(updated, done)
                    }
                }
            }
    }
}
