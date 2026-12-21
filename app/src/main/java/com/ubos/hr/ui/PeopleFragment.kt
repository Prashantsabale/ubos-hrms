package com.ubos.hr.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.recyclerview.widget.LinearLayoutManager
import com.ubos.hr.AppContainer
import com.ubos.hr.EmployeeAdapter
import com.ubos.hr.MainViewModel
import com.ubos.hr.data.Employee
import com.ubos.hr.databinding.FragmentPeopleBinding
import com.ubos.hr.domain.Permission
import com.ubos.hr.domain.RbacPolicy

class PeopleFragment : Fragment(), AddHandler {
    private val vm: MainViewModel by activityViewModels()
    private lateinit var binding: FragmentPeopleBinding
    private lateinit var adapter: EmployeeAdapter
    private val filters = listOf("All employees", "Branch B1", "Branch B2", "Active only")

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        binding = FragmentPeopleBinding.inflate(inflater, container, false)
        adapter = EmployeeAdapter(
            onEdit = { AddEmployeeDialogFragment.newInstance(it).show(childFragmentManager, "edit") },
            onDelete = { e -> confirmDelete(e) }
        )
        binding.employeeRecycler.layoutManager = LinearLayoutManager(requireContext())
        binding.employeeRecycler.adapter = adapter

        binding.filterSpinner.adapter = ArrayAdapter(requireContext(), android.R.layout.simple_spinner_item, filters).apply {
            setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        }
        binding.filterSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) = renderList()
            override fun onNothingSelected(p: AdapterView<*>?) {}
        }
        binding.searchInput.doAfterTextChanged { renderList() }

        vm.employees.observe(viewLifecycleOwner) { renderList() }
        vm.message.observe(viewLifecycleOwner) {
            if (it.isNotBlank()) {
                Toast.makeText(requireContext(), it, Toast.LENGTH_SHORT).show()
                vm.toastShown()
            }
        }
        vm.refresh()
        return binding.root
    }

    override fun onResume() {
        super.onResume()
        vm.refresh()
    }

    private fun confirmDelete(e: Employee) {
        if (!RbacPolicy.can(AppContainer.prefs.roleName, Permission.DELETE_EMPLOYEE)) {
            Toast.makeText(requireContext(), "Your role cannot delete employees", Toast.LENGTH_LONG).show()
            return
        }
        AlertDialog.Builder(requireContext())
            .setTitle("Delete ${e.name}?")
            .setMessage("A reversible audit event and an outbox tombstone are created. No data is silently overwritten.")
            .setPositiveButton("Delete") { _, _ ->
                vm.delete(e.id) { _, _ -> Unit }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun renderList() {
        val term = binding.searchInput.text?.toString()?.trim()?.lowercase().orEmpty()
        val filter = binding.filterSpinner.selectedItemPosition
        val list = vm.employees.value.orEmpty().filter { e ->
            val matchesText = e.name.lowercase().contains(term) || e.position.lowercase().contains(term) ||
                e.employeeCode.lowercase().contains(term)
            val matchesFilter = when (filter) {
                1 -> e.branchId == "B1"
                2 -> e.branchId == "B2"
                3 -> e.active
                else -> true
            }
            matchesText && matchesFilter
        }
        adapter.submit(list)
        binding.peopleCount.text = "${list.size} of ${vm.employees.value.orEmpty().size} employees shown · " +
            if (RbacPolicy.can(AppContainer.prefs.roleName, Permission.CREATE_EMPLOYEE))
                "tap + to add, tap a card to edit" else "read-only for this role"
    }

    override fun openAddEmployee() {
        if (!RbacPolicy.can(AppContainer.prefs.roleName, Permission.CREATE_EMPLOYEE)) {
            Toast.makeText(requireContext(), "Your role cannot create employees", Toast.LENGTH_LONG).show()
            return
        }
        AddEmployeeDialogFragment.newInstance().show(childFragmentManager, "add")
    }
}
