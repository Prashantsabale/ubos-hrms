package com.ubos.hr.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import com.ubos.hr.AppContainer
import com.ubos.hr.MainViewModel
import com.ubos.hr.databinding.FragmentPayrollBinding
import com.ubos.hr.domain.PayrollInput
import com.ubos.hr.domain.PayrollEngine
import com.ubos.hr.domain.RbacPolicy
import java.math.BigDecimal
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

class PayrollFragment : Fragment() {
    private lateinit var binding: FragmentPayrollBinding
    private val vm: MainViewModel by activityViewModels()
    private val executor = Executors.newSingleThreadExecutor()
    private var activeRun = 0L

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        binding = FragmentPayrollBinding.inflate(inflater, container, false)
        binding.periodInput.setText(SimpleDateFormat("yyyy-MM", Locale.US).format(Date()))

        binding.runButton.setOnClickListener { runPayroll() }
        binding.finalizeButton.setOnClickListener { finalizeRun() }
        binding.calcButton.setOnClickListener { calculate() }
        binding.attestButton.setOnClickListener { attest() }

        load()
        return binding.root
    }

    override fun onResume() {
        super.onResume()
        load()
    }

    private fun runPayroll() {
        val period = binding.periodInput.text?.toString()?.trim().orEmpty()
        if (!Regex("\\d{4}-\\d{2}").matches(period)) {
            Toast.makeText(requireContext(), "Use YYYY-MM", Toast.LENGTH_SHORT).show()
            return
        }
        executor.execute {
            val result = runCatching {
                activeRun = AppContainer.payroll.run(period, AppContainer.prefs.actorName)
                val findings = AppContainer.payroll.findings(activeRun)
                val pass = findings.count { it.passed }
                "Run #$activeRun · $period\n19-point Smart Audit: $pass/${findings.size} checks passed\n\n" +
                    findings.joinToString("\n") {
                        "${if (it.passed) "PASS" else "FAIL"} ${it.check.code} ${it.check.title} — ${it.detail}"
                    }
            }
            activity?.runOnUiThread {
                result.onSuccess { binding.auditOutput.text = it }
                    .onFailure { binding.auditOutput.text = "Error: ${it.message}" }
                vm.refresh()
                load()
            }
        }
    }

    private fun finalizeRun() {
        if (activeRun == 0L) {
            binding.statusText.text = "Run a period first."
            return
        }
        if (!RbacPolicy.can(AppContainer.prefs.roleName, com.ubos.hr.domain.Permission.FINALIZE_PAYROLL)) {
            binding.statusText.text = "Your role cannot finalize payroll."
            return
        }
        executor.execute {
            val result = runCatching {
                AppContainer.payroll.finalize(activeRun, "${AppContainer.prefs.actorName}-checker")
                "Run #$activeRun FINALIZED after 19-point audit sign-off"
            }
            activity?.runOnUiThread {
                result.onSuccess { binding.statusText.text = it }
                    .onFailure { binding.statusText.text = "Blocked: ${it.message}" }
                vm.refresh()
                load()
            }
        }
    }

    private fun calculate() {
        val basic = binding.calcBasic.text?.toString()?.toBigDecimalOrNull() ?: BigDecimal.ZERO
        val allowances = binding.calcHra.text?.toString()?.toBigDecimalOrNull() ?: BigDecimal.ZERO
        val ot = binding.calcOtHours.text?.toString()?.toBigDecimalOrNull() ?: BigDecimal.ZERO
        if (basic <= BigDecimal.ZERO) {
            binding.calcResult.text = "Enter a positive basic salary."
            return
        }
        executor.execute {
            val result = runCatching {
                AppContainer.payroll.calculate(
                    PayrollInput(
                        employeeId = 0L, employeeCode = "CALC", basic = basic, hra = allowances,
                        paidDays = 31, denominatorDays = 31, otHours = ot,
                        rule = AppContainer.payroll.rulePack(),
                    )
                )
            }
            activity?.runOnUiThread {
                result.onSuccess { r ->
                    binding.calcResult.text =
                        "Gross: ₹${r.gross.toPlainString()}\nOT amount: ₹${r.otAmount.toPlainString()}\n" +
                        "PF (employee): ₹${r.pfEmployee.toPlainString()}\nESI (employee): ₹${r.esiEmployee.toPlainString()}\n" +
                        "Professional tax: ₹${r.professionalTax.toPlainString()}\nLWF: ₹${r.lwf.toPlainString()}\n" +
                        "Total deductions: ₹${r.totalDeductions.toPlainString()}\nNET PAY: ₹${r.net.toPlainString()}\n" +
                        "Employer cost: ₹${r.employerCost.toPlainString()}\nWarnings: ${r.warnings.joinToString()}"
                }.onFailure { binding.calcResult.text = "Calculation failed: ${it.message}" }
            }
        }
    }

    private fun attest() {
        if (!RbacPolicy.can(AppContainer.prefs.roleName, com.ubos.hr.domain.Permission.EDIT_STATUTORY)) {
            binding.statusText.text = "Only the superuser or Payroll Administrator may attest statutory rules."
            return
        }
        val source = binding.sourceInput.text?.toString()?.trim().orEmpty()
        if (source.length < 12) {
            binding.statusText.text = "Enter an official notification URL or document ID (at least 12 characters)."
            return
        }
        executor.execute {
            val result = runCatching { AppContainer.payroll.attestRulePack(source) }
            activity?.runOnUiThread {
                result.onSuccess {
                    binding.statusText.text = "Rule pack ${it.version} verified and unlocked by ${it.approvedBy}."
                    vm.notify("Statutory rules unlocked for payroll finalization")
                }.onFailure { binding.statusText.text = "Blocked: ${it.message}" }
                vm.refresh()
                load()
            }
        }
    }

    private fun load() {
        executor.execute {
            val runs = AppContainer.payroll.runs()
            val pack = AppContainer.payroll.rulePack()
            activity?.runOnUiThread {
                binding.runsText.text =
                    "Rule pack: ${pack.id} v${pack.version} · verified=${pack.verified}\n" +
                    "Approved by: ${pack.approvedBy.ifBlank { "—" }}\nSource: ${pack.sourceRef}\n\nRecent runs:\n" +
                    runs.joinToString("\n") { "#${it.id} ${it.period} ${it.status} ${it.headcount} heads net=${it.netTotal}" }
                        .ifBlank { "No runs yet" }
                binding.statusText.text = if (!pack.verified)
                    "STATUTORY RULES UNVERIFIED — finalization is blocked." else "Statutory rules verified and unlocked."
            }
        }
    }
}
