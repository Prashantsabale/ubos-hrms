package com.ubos.hr.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.fragment.app.Fragment
import com.ubos.hr.AppContainer
import com.ubos.hr.R
import com.ubos.hr.data.MasterField
import com.ubos.hr.databinding.FragmentPanelBinding
import com.ubos.hr.domain.Permission
import com.ubos.hr.domain.RbacPolicy
import com.ubos.hr.domain.SyncStrategy
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

abstract class PanelFragment : Fragment() {
    protected lateinit var panel: FragmentPanelBinding
    protected val executor = Executors.newSingleThreadExecutor()

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        panel = FragmentPanelBinding.inflate(inflater, container, false)
        val back = Button(requireContext()).apply {
            text = "← Back to Tools"
            setOnClickListener { parentFragmentManager.popBackStack() }
        }
        panel.panelControls.addView(back)
        build()
        return panel.root
    }

    protected abstract fun build()

    protected fun edit(hint: String, value: String = ""): EditText = EditText(requireContext()).apply {
        this.hint = hint; setText(value)
    }

    protected fun button(label: String, action: () -> Unit): Button = Button(requireContext()).apply {
        text = label; setOnClickListener { action() }
    }

    protected fun label(text: String): TextView = TextView(requireContext()).apply { this.text = text }

    protected fun spinner(items: List<String>): Spinner = Spinner(requireContext()).apply {
        adapter = ArrayAdapter(context, android.R.layout.simple_spinner_dropdown_item, items)
    }
}

class RetailAuditFragment : PanelFragment() {
    private lateinit var store: EditText
    private lateinit var day: EditText
    private lateinit var rows: LinearLayout

    override fun build() {
        panel.panelTitle.text = "Multi-store retail audit · 20-point checklist"
        store = edit("Store ID", "B1")
        day = edit("Date YYYY-MM-DD", SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()))
        panel.panelControls.addView(store); panel.panelControls.addView(day)
        rows = LinearLayout(requireContext()).apply { orientation = LinearLayout.VERTICAL }
        panel.panelControls.addView(rows)
        executor.execute {
            val items = AppContainer.retail.items()
            activity?.runOnUiThread {
                items.forEach { item ->
                    val row = LinearLayout(requireContext()).apply { orientation = LinearLayout.HORIZONTAL }
                    row.addView(TextView(requireContext()).apply {
                        text = "${item.seq}. ${item.title} [${item.severity}]"; layoutParams =
                            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                    })
                    listOf("PASS", "FAIL", "NA").forEach { status ->
                        row.addView(Button(requireContext()).apply {
                            text = status; textSize = 10f
                            setOnClickListener {
                                if (!RbacPolicy.can(AppContainer.prefs.roleName, Permission.EDIT_RETAIL_AUDIT)) {
                                    Toast.makeText(requireContext(), "Your role cannot record audit results", Toast.LENGTH_SHORT).show()
                                    return@setOnClickListener
                                }
                                executor.execute {
                                    AppContainer.retail.save(store.text.toString(), day.text.toString(),
                                        item.id, status, "mobile checklist", AppContainer.prefs.actorName)
                                    activity?.runOnUiThread { score() }
                                }
                            }
                        })
                    }
                    rows.addView(row)
                }
                score()
            }
        }
    }

    private fun score() {
        val s = AppContainer.retail.score(store.text.toString(), day.text.toString())
        panel.panelOutput.text = "Store ${store.text} · ${day.text}\nRecorded ${s.second} items · ${s.first} PASS"
    }
}

class MasterStudioFragment : PanelFragment() {
    private lateinit var defSpinner: Spinner
    private lateinit var fieldsBox: LinearLayout
    private var definitions = listOf<com.ubos.hr.data.MasterDefinition>()

    override fun build() {
        panel.panelTitle.text = "Master Studio · no-code dynamic masters"
        definitions = AppContainer.masters.definitions()
        defSpinner = spinner(definitions.map { it.name })
        panel.panelControls.addView(defSpinner)
        fieldsBox = LinearLayout(requireContext()).apply { orientation = LinearLayout.VERTICAL }
        panel.panelControls.addView(fieldsBox)
        panel.panelControls.addView(button("Add record", { save() }))
        renderFields()
        defSpinner.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: android.widget.AdapterView<*>?, v: View?, pos: Int, id: Long) = renderFields()
            override fun onNothingSelected(p: android.widget.AdapterView<*>?) {}
        }
        listRecords()
    }

    private fun renderFields() {
        fieldsBox.removeAllViews()
        val def = definitions.getOrNull(defSpinner.selectedItemPosition) ?: return
        def.fields.forEach { f ->
            fieldsBox.addView(label("${f.name} (${f.type})${if (f.required) " *" else ""}"))
            fieldsBox.addView(when (f.type) {
                "SELECT" -> spinner(f.options.ifEmpty { listOf("") })
                "BOOLEAN" -> spinner(listOf("false", "true"))
                else -> edit(f.name)
            })
        }
    }

    private fun save() {
        val def = definitions.getOrNull(defSpinner.selectedItemPosition) ?: return
        if (!RbacPolicy.can(AppContainer.prefs.roleName, Permission.MANAGE_MASTER_STUDIO)) {
            panel.panelOutput.text = "Your role cannot change Master Studio definitions/records"
            return
        }
        val json = org.json.JSONObject()
        def.fields.forEachIndexed { i, f ->
            val v = fieldsBox.getChildAt(i * 2 + 1)
            json.put(f.name, when (v) {
                is Spinner -> v.selectedItem.toString()
                is EditText -> v.text.toString()
                else -> ""
            })
        }
        executor.execute {
            AppContainer.masters.addRecord(def.id, json)
            activity?.runOnUiThread { listRecords() }
        }
    }

    private fun listRecords() {
        executor.execute {
            val def = definitions.getOrNull(defSpinner.selectedItemPosition) ?: return@execute
            val lines = AppContainer.masters.records(def.id).map { (id, obj) -> "#$id ${obj.toString().take(140)}" }
            activity?.runOnUiThread {
                panel.panelOutput.text = "Definition '${def.name}' fields: ${def.fields.joinToString { it.name }}\n\n" +
                    if (lines.isEmpty()) "No records yet" else lines.joinToString("\n")
            }
        }
    }
}

class SyncConsoleFragment : PanelFragment() {
    override fun build() {
        panel.panelTitle.text = "Offline sync · Postgres gateway adapter"
        val url = edit("Gateway HTTPS URL", AppContainer.prefs.gatewayUrl)
        val token = edit("Bearer token (stored locally)", AppContainer.prefs.token)
        val strategy = spinner(SyncStrategy.entries.map { it.name })
        strategy.setSelection(SyncStrategy.entries.indexOf(AppContainer.prefs.strategy))
        panel.panelControls.addView(url); panel.panelControls.addView(token); panel.panelControls.addView(strategy)
        panel.panelControls.addView(button("Save settings", {
            AppContainer.prefs.gatewayUrl = url.text.toString().trim()
            AppContainer.prefs.token = token.text.toString().trim()
            AppContainer.prefs.strategy = SyncStrategy.valueOf(strategy.selectedItem.toString())
            panel.panelOutput.text = "Settings saved. Credentials stay on this device."
        }))
        panel.panelControls.addView(button("Sync now", {
            panel.panelOutput.text = "Syncing…"
            executor.execute {
                val result = AppContainer.sync.syncOnce()
                val lines = AppContainer.sync.queue()
                activity?.runOnUiThread {
                    panel.panelOutput.text = result + "\n\nLast result: ${AppContainer.sync.lastResult()}\n\n" +
                        lines.joinToString("\n")
                }
            }
        }))
        executor.execute {
            val lines = AppContainer.sync.queue()
            activity?.runOnUiThread { panel.panelOutput.text = "Last: ${AppContainer.sync.lastResult()}\n\n" + lines.joinToString("\n") }
        }
    }
}

class AuditLogFragment : PanelFragment() {
    override fun build() {
        panel.panelTitle.text = "Immutable audit trail"
        panel.panelControls.addView(button("Refresh", { render() }))
        render()
    }

    private fun render() {
        executor.execute {
            val events = AppContainer.audit.recent(200)
            activity?.runOnUiThread {
                panel.panelOutput.text = events.joinToString("\n") {
                    "${java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date(it.ts))} " +
                        "${it.action} ${it.entity}:${it.entity_id} by ${it.actor} (${it.role}) — ${it.detail}"
                }.ifBlank { "No audit events recorded yet" }
            }
        }
    }
}

class RoleFragment : PanelFragment() {
    override fun build() {
        panel.panelTitle.text = "Roles & scoped access · privilege escalation safeguard"
        val names = RbacPolicy.ROLES.keys.toList()
        val role = spinner(names)
        role.setSelection(names.indexOf(AppContainer.prefs.roleName).coerceAtLeast(0))
        val actor = edit("Actor name", AppContainer.prefs.actorName)
        val branch = edit("Branch", AppContainer.prefs.branchId)
        val dept = edit("Department", AppContainer.prefs.departmentId)
        listOf(role, actor, branch, dept).forEach { panel.panelControls.addView(it) }
        panel.panelControls.addView(button("Apply role", {
            val target = role.selectedItem.toString()
            if (!RbacPolicy.canAssign(AppContainer.prefs.roleName, target)) {
                panel.panelOutput.text = "BLOCKED: ${AppContainer.prefs.roleName} does not hold all permissions of '$target'."
                return@button
            }
            AppContainer.prefs.roleName = target
            AppContainer.prefs.actorName = actor.text.toString().ifBlank { "Prashant Sabale" }
            AppContainer.prefs.branchId = branch.text.toString().ifBlank { "B1" }
            AppContainer.prefs.departmentId = dept.text.toString().ifBlank { "ADMIN" }
            panel.panelOutput.text = describe(target)
        }))
        panel.panelOutput.text = describe(AppContainer.prefs.roleName)
    }

    private fun describe(name: String): String {
        val r = RbacPolicy.role(name)
        return "Role: ${r.name}\nScope: ${r.scope}\nPermissions (implemented): ${r.permissions.size}\n" +
            "Captured permission count: ${r.capturedPermissionCount ?: "not captured"}\n" +
            "Captured users: ${r.capturedUserCount ?: "not captured"}\n${r.description}"
    }
}
