package com.ubos.hr.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.recyclerview.widget.LinearLayoutManager
import com.ubos.hr.AppContainer
import com.ubos.hr.EmployeeAdapter
import com.ubos.hr.MainViewModel
import com.ubos.hr.databinding.FragmentPeopleBinding

class PeopleFragment : Fragment(), AddHandler {
    private val vm: MainViewModel by activityViewModels()
    private lateinit var binding: FragmentPeopleBinding
    private lateinit var adapter: EmployeeAdapter

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        binding = FragmentPeopleBinding.inflate(inflater, container, false)
        adapter = EmployeeAdapter(
            onEdit = { AddEmployeeDialogFragment.newInstance(it).show(childFragmentManager, "edit") },
            onDelete = { e ->
                AlertDialog.Builder(requireContext())
                    .setTitle("Delete ${e.name}?")
                    .setMessage("This creates a reversible audit event and an outbox tombstone. No database row is silently overwritten.")
                    .setPositiveButton("Delete") { _, _ ->
                        vm.delete(e.id) { ok, msg -> if (!ok) Toast.makeText(requireContext(), msg, Toast.LENGTH_LONG).show() }
                    }
                    .setNegativeButton(android.R.string.cancel, null).show()
            })
        binding.employeeRecycler.layoutManager = LinearLayoutManager(requireContext())
        binding.employeeRecycler.adapter = adapter
        binding.searchInput.doAfterTextChanged { q ->
            val term = q?.toString()?.trim()?.lowercase() ?: ""
            adapter.submit(vm.employees.value.orEmpty().filter {
                it.name.lowercase().contains(term) || it.position.lowercase().contains(term) ||
                    it.employeeCode.lowercase().contains(term)
            })
        }
        vm.employees.observe(viewLifecycleOwner) { list ->
            val term = binding.searchInput.text?.toString()?.trim()?.lowercase() ?: ""
            adapter.submit(list.filter {
                it.name.lowercase().contains(term) || it.position.lowercase().contains(term) ||
                    it.employeeCode.lowercase().contains(term)
            })
            binding.peopleCount.text = "${list.size} employees in scope"
        }
        vm.message.observe(viewLifecycleOwner) { if (it.isNotBlank()) { Toast.makeText(requireContext(), it, Toast.LENGTH_SHORT).show(); vm.toastShown() } }
        vm.refresh()
        return binding.root
    }

    override fun openAddEmployee() {
        if (!com.ubos.hr.domain.RbacPolicy.can(AppContainer.prefs.roleName,
                com.ubos.hr.domain.Permission.CREATE_EMPLOYEE)) {
            Toast.makeText(requireContext(), "Your role cannot create employees", Toast.LENGTH_LONG).show()
            return
        }
        AddEmployeeDialogFragment.newInstance().show(childFragmentManager, "add")
    }
}
