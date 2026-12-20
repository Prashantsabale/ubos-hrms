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
        holder.binding.employeeName.text = "${e.name}  ·  ${e.employeeCode}"
        holder.binding.employeePosition.text = "${e.position} · ${e.branchId}/${e.departmentId}"
        holder.binding.employeeSalary.text = "₹${e.salary.toPlainString()} · hired ${e.hireDate}"
        holder.binding.root.setOnClickListener { onEdit(e) }
        holder.binding.deleteButton.setOnClickListener { onDelete(e) }
    }

    override fun getItemCount(): Int = items.size
}
