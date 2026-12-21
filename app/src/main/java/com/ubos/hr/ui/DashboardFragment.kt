package com.ubos.hr.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import com.ubos.hr.AppContainer
import com.ubos.hr.MainActivity
import com.ubos.hr.MainViewModel
import com.ubos.hr.R
import com.ubos.hr.databinding.FragmentDashboardBinding
import java.util.concurrent.Executors

class DashboardFragment : Fragment() {
    private lateinit var binding: FragmentDashboardBinding
    private val vm: MainViewModel by activityViewModels()

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        binding = FragmentDashboardBinding.inflate(inflater, container, false)

        vm.stats.observe(viewLifecycleOwner) { render(it) }
        binding.quickPeople.setOnClickListener { host().showFragment(R.id.nav_people) }
        binding.quickAttendance.setOnClickListener { host().showFragment(R.id.nav_attendance) }
        binding.quickPayroll.setOnClickListener { host().showFragment(R.id.nav_payroll) }
        binding.quickSync.setOnClickListener { host().showFragment(R.id.nav_sync) }
        binding.btnAttest.setOnClickListener { showAttestDialog() }

        vm.refresh()
        return binding.root
    }

    override fun onResume() {
        super.onResume()
        vm.refresh()
    }

    private fun host(): MainActivity = requireActivity() as MainActivity

    private fun render(s: com.ubos.hr.DashboardStats) {
        binding.dashUser.text = if (s.actorName.isBlank()) "Welcome back" else "Welcome, ${s.actorName}"
        binding.dashRole.text = if (s.roleName == com.ubos.hr.domain.RbacPolicy.SUPERUSER)
            "SUPERUSER · full unrestricted access"
        else "${s.roleName} · ${com.ubos.hr.domain.RbacPolicy.role(s.roleName).scope}"
        binding.kpiEmployees.text = s.employees.toString()
        binding.kpiScope.text = s.inScope.toString()
        binding.kpiPunches.text = s.pendingPunches.toString()
        binding.kpiOutbox.text = s.outboxPending.toString()
        binding.kpiAudit.text = s.auditEvents.toString()
        binding.kpiPayroll.text = s.payrollRuns.toString()
        binding.statusChart.submit(s.statusCounts.toList())
        binding.ruleProgress.progress = if (s.ruleVerified) 100 else 30
        binding.ruleStatus.text = if (s.ruleVerified)
            "UNLOCKED · Maharashtra PT/LWF pack ${s.ruleVersion} attested by ${s.actorName}. Payroll finalization is available."
        else "UNVERIFIED · Payroll finalization is blocked until an official source is attached in Payroll or here."
    }

    private fun showAttestDialog() {
        val input = EditText(requireContext()).apply {
            hint = "Official notification URL / document ID"
            setText("MH-PT-LWF-2026-04-01-GAZETTE")
            isSingleLine = true
            setTextColor(resources.getColor(R.color.ubos_ink, null))
            textSize = 14f
        }
        val dialog = AlertDialog.Builder(requireContext())
            .setTitle("Superuser statutory verification")
            .setMessage("Unlock the Maharashtra PT/LWF rule pack for payroll finalization. A real official source reference is required.")
            .setView(input)
            .setPositiveButton("Verify & unlock", null)
            .setNegativeButton("Cancel", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val source = input.text?.toString()?.trim().orEmpty()
                if (source.length < 12) {
                    input.error = "Enter a valid official source reference"
                    return@setOnClickListener
                }
                Executors.newSingleThreadExecutor().execute {
                    val result = runCatching { AppContainer.payroll.attestRulePack(source) }
                    activity?.runOnUiThread {
                        result.onSuccess { pack ->
                            vm.notify("Rule pack ${pack.version} verified and unlocked")
                            vm.refresh()
                            dialog.dismiss()
                        }.onFailure {
                            Toast.makeText(requireContext(), it.message ?: "Unlock failed", Toast.LENGTH_LONG).show()
                        }
                    }
                }
            }
        }
        dialog.show()
    }
}
