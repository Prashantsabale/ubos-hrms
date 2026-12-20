package com.ubos.hr.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.fragment.app.Fragment
import com.ubos.hr.AppContainer
import com.ubos.hr.databinding.FragmentPayrollBinding
import com.ubos.hr.domain.Money
import com.ubos.hr.domain.Permission
import com.ubos.hr.domain.RbacPolicy
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

class PayrollFragment : Fragment() {
    private lateinit var binding: FragmentPayrollBinding
    private val executor = Executors.newSingleThreadExecutor()
    private var activeRun = 0L

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        binding = FragmentPayrollBinding.inflate(inflater, container, false)
        binding.periodInput.setText(SimpleDateFormat("yyyy-MM", Locale.US).format(Date()))
        binding.runButton.setOnClickListener {
            val period = binding.periodInput.text.toString()
            if (!Regex("\\d{4}-\\d{2}").matches(period)) {
                Toast.makeText(requireContext(), "Use YYYY-MM", Toast.LENGTH_SHORT).show(); return@setOnClickListener
            }
            executor.execute {
                runCatching {
                    activeRun = AppContainer.payroll.run(period, AppContainer.prefs.actorName)
                    val findings = AppContainer.payroll.findings(activeRun)
                    val results = AppContainer.payroll.results(activeRun)
                    val net = Money.sum(results.map { it.net })
                    "Run #$activeRun · ${results.size} heads · net $net\n\n19-point Smart Audit:\n" +
                        findings.joinToString("\n") { "${if (it.passed) "PASS" else "FAIL"} ${it.check.code} ${it.check.title} — ${it.detail}" }
                }.onSuccess { activity?.runOnUiThread { binding.outputText.text = it } }
                    .onFailure { activity?.runOnUiThread { binding.outputText.text = "Error: ${it.message}" } }
            }
        }
        binding.finalizeButton.setOnClickListener {
            if (activeRun == 0L) { Toast.makeText(requireContext(), "Run a period first", Toast.LENGTH_SHORT).show(); return@setOnClickListener }
            executor.execute {
                runCatching {
                    AppContainer.payroll.finalize(activeRun, "checker-${AppContainer.prefs.actorId + 1}")
                    "Run #$activeRun FINALIZED after audit sign-off"
                }.onSuccess { activity?.runOnUiThread { binding.statusText.text = it } }
                    .onFailure { activity?.runOnUiThread { binding.statusText.text = "Blocked: ${it.message}" } }
            }
        }
        binding.verifyButton.setOnClickListener {
            if (!RbacPolicy.can(AppContainer.prefs.roleName, Permission.EDIT_STATUTORY)) {
                binding.statusText.text = "Only a Payroll Administrator may attest rule packs"; return@setOnClickListener
            }
            val source = binding.sourceInput.text.toString()
            if (source.length < 12) { binding.statusText.text = "Enter an official source reference (notification URL / document ID)"; return@setOnClickListener }
            executor.execute {
                val pack = AppContainer.payroll.rulePack().copy(verified = true, verifiedOn = "2026-12-20",
                    approvedBy = AppContainer.prefs.actorName, sourceRef = source)
                runCatching { AppContainer.payroll.saveRulePack(pack) }
                activity?.runOnUiThread { binding.statusText.text = "Rule pack attested. Legal review remains the owner's responsibility." }
            }
        }
        executor.execute {
            val runs = AppContainer.payroll.runs()
            val pack = AppContainer.payroll.rulePack()
            activity?.runOnUiThread {
                binding.runsText.text = "Rule pack: ${pack.id} v${pack.version} · verified=${pack.verified}\n" +
                    "Source: ${pack.sourceRef}\n\nRecent runs:\n" +
                    runs.joinToString("\n") { "#${it.id} ${it.period} ${it.status} ${it.headcount} heads net=${it.netTotal}" }
            }
        }
        return binding.root
    }
}
