package com.ubos.hr

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.ubos.hr.data.Employee
import com.ubos.hr.databinding.EmployeeItemBinding

class EmployeeAdapter(
    private val onEdit: (Employee) -> Unit,
    private val onDelete: (Employee) -> Unit,
) : RecyclerView.Adapter<EmployeeAdapter.ViewHolder>() {

    private var items: List<Employee> = emptyList()

    fun submit(list: List<Employee>) {
        items = list
        notifyDataSetChanged()
    }

    class ViewHolder(val binding: EmployeeItemBinding) : RecyclerView.ViewHolder(binding.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder =
        ViewHolder(EmployeeItemBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val e = items[position]
        val initials = e.name.split(" ").filter { it.isNotBlank() }
            .take(2).joinToString("") { it.first().uppercase() }
            .ifBlank { "?" }
        holder.binding.employeeAvatar.text = initials
        holder.binding.employeeName.text = e.name
        holder.binding.employeePosition.text = "${e.position} · ${e.employeeCode}"
        holder.binding.employeeSalary.text = "₹${e.salary.toPlainString()} · ${e.branchId}/${e.departmentId}"
        holder.binding.employeeRole.text = "${e.roleName} · hired ${e.hireDate}"
        holder.binding.root.setOnClickListener { onEdit(e) }
        holder.binding.deleteButton.setOnClickListener { onDelete(e) }
    }

    override fun getItemCount(): Int = items.size
}
