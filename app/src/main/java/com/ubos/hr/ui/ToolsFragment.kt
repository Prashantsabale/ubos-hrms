package com.ubos.hr.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import com.ubos.hr.databinding.FragmentToolsBinding

class ToolsFragment : Fragment() {
    private lateinit var binding: FragmentToolsBinding

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        binding = FragmentToolsBinding.inflate(inflater, container, false)
        binding.btnRetail.setOnClickListener { open(RetailAuditFragment()) }
        binding.btnMasters.setOnClickListener { open(MasterStudioFragment()) }
        binding.btnSync.setOnClickListener { open(SyncConsoleFragment()) }
        binding.btnAudit.setOnClickListener { open(AuditLogFragment()) }
        binding.btnRoles.setOnClickListener { open(RoleFragment()) }
        return binding.root
    }

    private fun open(f: Fragment) {
        parentFragmentManager.beginTransaction().replace(com.ubos.hr.R.id.fragment_container, f)
            .addToBackStack("tools").commit()
    }
}
