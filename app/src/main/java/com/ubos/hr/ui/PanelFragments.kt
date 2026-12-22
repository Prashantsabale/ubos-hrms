package com.ubos.hr.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import com.ubos.hr.AppContainer
import com.ubos.hr.MainActivity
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
        panel.panelBack.setOnClickListener { (activity as? MainActivity)?.openTools() }
        build()
        return panel.root
    }

    protected abstract fun build()

    protected fun host(): MainActivity? = activity as? MainActivity

    protected fun edit(hint: String, value: String = ""): EditText = EditText(requireContext()).apply {
        this.hint = hint
        setText(value)
        setTextColor(ContextCompat.getColor(requireContext(), R.color.ubos_ink))
        setHintTextColor(ContextCompat.getColor(requireContext(), R.color.ubos_muted))
        textSize = 14f
        setPadding(10, 10, 10, 10)
    }

    protected fun button(label: String, action: () -> Unit): Button = Button(requireContext()).apply {
        text = label
        textSize = 12f
        setTextColor(ContextCompat.getColor(requireContext(), R.color.ubos_white))
        setBackgroundColor(ContextCompat.getColor(requireContext(), R.color.ubos_red))
        setPadding(16, 10, 16, 10)
        setOnClickListener { action() }
    }

    protected fun label(text: String): TextView = TextView(requireContext()).apply {
        this.text = text
        setTextColor(ContextCompat.getColor(requireContext(), R.color.ubos_ink))
        textSize = 13f
        setPadding(0, 8, 0, 2)
    }

    protected fun spinner(items: List<String>): Spinner = Spinner(requireContext()).apply {
        adapter = ArrayAdapter(context, android.R.layout.simple_spinner_item, items).apply {
            setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        }
        setBackgroundResource(R.drawable.spinner_bg)
    }
}

class RetailAuditFragment : PanelFragment() {
    private lateinit var store: EditText
    private lateinit var day: EditText
    private lateinit var rows: LinearLayout

    override fun build() {
        panel.panelTitle.text = "Retail audit · 20-point checklist"
        store = edit("Store ID", "B1")
        day = edit("Date YYYY-MM-DD", SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()))
        panel.panelControls.addView(store)
        panel.panelControls.addView(day)
        rows = LinearLayout(requireContext()).apply { orientation = LinearLayout.VERTICAL }
        panel.panelControls.addView(rows)
        executor.execute {
            val items = runCatching { AppContainer.retail.items() }.getOrDefault(emptyList())
            activity?.runOnUiThread {
                items.forEach { item ->
                    val row = LinearLayout(requireContext()).apply { orientation = LinearLayout.VERTICAL }
                    row.addView(label("${item.seq}. ${item.title} [${item.severity}]"))
                    val buttons = LinearLayout(requireContext()).apply { orientation = LinearLayout.HORIZONTAL }
                    listOf("PASS", "FAIL", "NA").forEach { status ->
                        buttons.addView(button(status) {
                            if (!RbacPolicy.can(AppContainer.prefs.roleName, Permission.EDIT_RETAIL_AUDIT)) {
                                Toast.makeText(requireContext(), "Your role cannot record results", Toast.LENGTH_SHORT).show()
                                return@button
                            }
                            executor.execute {
                                AppContainer.retail.save(store.text.toString(), day.text.toString(),
                                    item.id, status, "mobile checklist", AppContainer.prefs.actorName)
                                activity?.runOnUiThread { score() }
                            }
                        })
                    }
                    row.addView(buttons)
                    rows.addView(row)
                }
                score()
            }
        }
    }

    private fun score() {
        val s = runCatching { AppContainer.retail.score(store.text.toString(), day.text.toString()) }
        panel.panelOutput.text = s.map {
            "Store ${store.text} · ${day.text}\nRecorded ${it.second} items · ${it.first} PASS"
        }.getOrElse { "Retail audit access denied for role '${AppContainer.prefs.roleName}'." }
    }
}

class MasterStudioFragment : PanelFragment() {
    private lateinit var defSpinner: Spinner
    private lateinit var fieldsBox: LinearLayout
    private var definitions = listOf<com.ubos.hr.data.MasterDefinition>()

    override fun build() {
        panel.panelTitle.text = "Master Studio · no-code masters"
        val loaded = runCatching { AppContainer.masters.definitions() }
        definitions = loaded.getOrDefault(emptyList())
        if (loaded.isFailure) {
            panel.panelOutput.text = "Master Studio access denied for role '${AppContainer.prefs.roleName}'."
        }
        defSpinner = spinner(definitions.map { it.name })
        panel.panelControls.addView(defSpinner)
        fieldsBox = LinearLayout(requireContext()).apply { orientation = LinearLayout.VERTICAL }
        panel.panelControls.addView(fieldsBox)
        panel.panelControls.addView(button("Add record") { save() })
        renderFields()
        defSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) {
                renderFields()
                listRecords()
            }
            override fun onNothingSelected(p: AdapterView<*>?) {}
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
            panel.panelOutput.text = "Your role cannot change Master Studio records"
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
            val loaded = runCatching { AppContainer.masters.records(def.id) }
            activity?.runOnUiThread {
                loaded.onSuccess { records ->
                    val lines = records.map { (id, obj) -> "#$id ${obj.toString().take(140)}" }
                    panel.panelOutput.text = "Definition '${def.name}' fields: ${def.fields.joinToString { it.name }}\n\n" +
                        if (lines.isEmpty()) "No records yet" else lines.joinToString("\n")
                }.onFailure {
                    panel.panelOutput.text = "Master Studio access denied for role '${AppContainer.prefs.roleName}'."
                }
            }
        }
    }
}

class SyncConsoleFragment : PanelFragment() {
    override fun build() {
        panel.panelTitle.text = "Offline sync · Postgres gateway"
        val url = edit("Gateway HTTPS URL", AppContainer.prefs.gatewayUrl)
        val token = edit("Bearer token (stored locally)", AppContainer.prefs.token)
        val strategy = spinner(SyncStrategy.entries.map { it.name })
        strategy.setSelection(SyncStrategy.entries.indexOf(AppContainer.prefs.strategy).coerceAtLeast(0))
        panel.panelControls.addView(url)
        panel.panelControls.addView(token)
        panel.panelControls.addView(strategy)
        panel.panelControls.addView(button("Save settings") {
            runCatching {
                AppContainer.sync.configure(url.text.toString(), token.text.toString(),
                    SyncStrategy.valueOf(strategy.selectedItem.toString()))
            }.onSuccess {
                panel.panelOutput.text = "Settings saved locally. Credentials never leave this device."
            }.onFailure {
                panel.panelOutput.text = "Blocked: ${it.message}"
            }
        })
        panel.panelControls.addView(button("Sync now") {
            panel.panelOutput.text = "Syncing…"
            executor.execute {
                val result = AppContainer.sync.syncOnce()
                val lines = AppContainer.sync.queue()
                activity?.runOnUiThread {
                    panel.panelOutput.text = result + "\n\nLast result: ${AppContainer.sync.lastResult()}\n\n" +
                        lines.joinToString("\n")
                }
            }
        })
        executor.execute {
            val lines = runCatching { AppContainer.sync.queue() }
            activity?.runOnUiThread {
                panel.panelOutput.text = lines.map {
                    "Last: ${AppContainer.sync.lastResult()}\n\n" + it.joinToString("\n")
                }.getOrElse { "Sync queue access denied for role '${AppContainer.prefs.roleName}'." }
            }
        }
    }
}

class AuditLogFragment : PanelFragment() {
    override fun build() {
        panel.panelTitle.text = "Immutable audit trail"
        panel.panelControls.addView(button("Refresh") { render() })
        render()
    }

    private fun render() {
        executor.execute {
            val events = runCatching { AppContainer.audit.recent(200) }
            activity?.runOnUiThread {
                panel.panelOutput.text = events.map { list ->
                    list.joinToString("\n") {
                        "${SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date(it.ts))} " +
                            "${it.action} ${it.entity}:${it.entityId} by ${it.actor} (${it.role}) — ${it.detail}"
                    }.ifBlank { "No audit events recorded yet" }
                }.getOrElse { "Audit log access denied for role '${AppContainer.prefs.roleName}'." }
            }
        }
    }
}

class RoleFragment : PanelFragment() {
    override fun build() {
        panel.panelTitle.text = "Roles & scoped access"
        val names = RbacPolicy.ROLES.keys.toList()
        val role = spinner(names)
        role.setSelection(names.indexOf(AppContainer.prefs.roleName).coerceAtLeast(0))
        val actor = edit("Actor name", AppContainer.prefs.actorName)
        val branch = edit("Branch", AppContainer.prefs.branchId)
        val dept = edit("Department", AppContainer.prefs.departmentId)
        listOf(role, actor, branch, dept).forEach { panel.panelControls.addView(it) }
        panel.panelControls.addView(button("Apply role") {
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
            host()?.notify("Active role switched to $target")
        })
        panel.panelOutput.text = describe(AppContainer.prefs.roleName)
    }

    private fun describe(name: String): String {
        val r = RbacPolicy.role(name)
        return "Role: ${r.name}\nScope: ${r.scope}\nPermissions (implemented): ${r.permissions.size}\n" +
            "Captured permission count: ${r.capturedPermissionCount ?: "not captured"}\n" +
            "Captured users: ${r.capturedUserCount ?: "not captured"}\n${r.description}"
    }
}
