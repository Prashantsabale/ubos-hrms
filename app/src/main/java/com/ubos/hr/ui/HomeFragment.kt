package com.ubos.hr.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import com.ubos.hr.AppContainer
import com.ubos.hr.databinding.FragmentHomeBinding
import com.ubos.hr.domain.RbacPolicy
import java.util.concurrent.Executors

class HomeFragment : Fragment() {
    private lateinit var binding: FragmentHomeBinding

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        binding = FragmentHomeBinding.inflate(inflater, container, false)
        val role = AppContainer.prefs.roleName
        binding.homeRole.text = "Active role: $role  ·  Scope: ${RbacPolicy.role(role).scope}"
        binding.homeOwner.text = "UBOS · authored by Prashant Sabale · internal evaluation build"
        Executors.newSingleThreadExecutor().execute {
            val employees = AppContainer.employees.visible().size
            val pending = AppContainer.sync.pending()
            val conflicts = AppContainer.sync.conflicts()
            val punches = AppContainer.attendance.pendingPunches()
            val rule = AppContainer.payroll.rulePack()
            val events = AppContainer.audit.count()
            activity?.runOnUiThread {
                binding.homeStats.text = "Employees in scope: $employees\nOffline punches queued: $punches\n" +
                    "Outbox pending: $pending · conflicts: $conflicts\nAudit events: $events"
                binding.homeRuleWarning.text = if (rule.verified)
                    "Statutory pack ${rule.id} v${rule.version} attested by ${rule.approvedBy}"
                else "STATUTORY RULES UNVERIFIED\n${rule.sourceRef}\nPayroll finalization is blocked until a reviewer attaches an official source."
            }
        }
        return binding.root
    }
}
