package com.ubos.hr.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import com.ubos.hr.MainActivity
import com.ubos.hr.R
import com.ubos.hr.databinding.FragmentToolsBinding

class ToolsFragment : Fragment() {
    private lateinit var binding: FragmentToolsBinding

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        binding = FragmentToolsBinding.inflate(inflater, container, false)
        binding.cardRetail.setOnClickListener { open(R.id.nav_retail) }
        binding.cardMasters.setOnClickListener { open(R.id.nav_masters) }
        binding.cardSync.setOnClickListener { open(R.id.nav_sync) }
        binding.cardAudit.setOnClickListener { open(R.id.nav_audit) }
        binding.cardRoles.setOnClickListener { open(R.id.nav_roles) }
        return binding.root
    }

    private fun open(id: Int) {
        (requireActivity() as? MainActivity)?.showFragment(id)
    }
}
