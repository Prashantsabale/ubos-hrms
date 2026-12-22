package com.ubos.hr

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Toast
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.GravityCompat
import androidx.fragment.app.Fragment
import com.ubos.hr.databinding.ActivityMainBinding
import com.ubos.hr.domain.RbacPolicy
import com.ubos.hr.ui.AttendanceFragment
import com.ubos.hr.ui.AuditLogFragment
import com.ubos.hr.ui.DashboardFragment
import com.ubos.hr.ui.MasterStudioFragment
import com.ubos.hr.ui.PayrollFragment
import com.ubos.hr.ui.PeopleFragment
import com.ubos.hr.ui.RetailAuditFragment
import com.ubos.hr.ui.RoleFragment
import com.ubos.hr.ui.SyncConsoleFragment
import com.ubos.hr.ui.ToolsFragment

class MainActivity : AppCompatActivity() {
    private lateinit var binding: ActivityMainBinding
    private val vm: MainViewModel by viewModels()
    private var suppressBottomNav = false
    /** Authenticated role, not the currently inspected role, governs who may switch back. */
    private var sessionRole: String = RbacPolicy.SUPERUSER

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AppContainer.init(this)
        val session = AuthManager.current(this)
        if (session == null) {
            startActivity(Intent(this, AuthActivity::class.java))
            finish()
            return
        }
        sessionRole = session.roleName
        AppContainer.prefs.sessionActive = true
        AppContainer.prefs.roleName = session.roleName
        AppContainer.prefs.actorName = session.displayName

        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        setSupportActionBar(binding.toolbar)
        binding.toolbar.title = getString(R.string.toolbar_title)
        binding.toolbar.setNavigationOnClickListener { binding.drawerLayout.openDrawer(GravityCompat.START) }

        val header = binding.drawerNav.getHeaderView(0)
        header.findViewById<android.widget.TextView>(R.id.navUser).text = session.displayName
        header.findViewById<android.widget.TextView>(R.id.navRole).text =
            if (session.roleName == RbacPolicy.SUPERUSER) "SUPERUSER · full access" else session.roleName

        setupRoleSwitcher()
        setupNavigation()
        binding.addFab.setOnClickListener {
            (supportFragmentManager.findFragmentById(R.id.fragment_container) as? com.ubos.hr.ui.AddHandler)
                ?.openAddEmployee()
                ?: Toast.makeText(this, "Open Employees to add a record", Toast.LENGTH_SHORT).show()
        }
        vm.message.observe(this) { if (it.isNotBlank()) Toast.makeText(this, it, Toast.LENGTH_SHORT).show() }
        showFragment(R.id.nav_home)
    }

    private fun setupRoleSwitcher() {
        val roles = RbacPolicy.ROLES.keys.toList()
        binding.roleSpinner.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_item, roles).apply {
            setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        }
        binding.roleSpinner.setSelection(roles.indexOf(AppContainer.prefs.roleName).coerceAtLeast(0))
        binding.roleSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) {
                val target = roles[pos]
                if (target == AppContainer.prefs.roleName) return
                if (!RbacPolicy.canAssign(sessionRole, target)) {
                    binding.roleSpinner.setSelection(roles.indexOf(AppContainer.prefs.roleName).coerceAtLeast(0))
                    Toast.makeText(this@MainActivity,
                        "Escalation blocked: you do not hold every permission of $target", Toast.LENGTH_LONG).show()
                    return
                }
                AppContainer.prefs.roleName = target
                AppContainer.audit.log("SWITCH_ROLE", "session", target,
                    "Active role switched by ${AppContainer.prefs.actorName}")
                Toast.makeText(this@MainActivity, "Active role: $target", Toast.LENGTH_SHORT).show()
                vm.refresh()
            }
            override fun onNothingSelected(p: AdapterView<*>?) {}
        }
    }

    private fun setupNavigation() {
        binding.bottomNav.setOnItemSelectedListener { item ->
            if (!suppressBottomNav) showFragment(item.itemId)
            true
        }
        binding.drawerNav.setNavigationItemSelectedListener { item ->
            if (item.itemId == R.id.nav_change_password) {
                binding.drawerLayout.closeDrawers()
                showChangePasswordDialog()
                return@setNavigationItemSelectedListener true
            }
            if (item.itemId == R.id.nav_logout) {
                AppContainer.audit.log("LOGOUT", "auth", AuthManager.current(this)?.username ?: "unknown",
                    "User signed out")
                binding.drawerLayout.closeDrawers()
                AppContainer.prefs.sessionActive = false
                AuthManager.logout(this)
                startActivity(Intent(this, AuthActivity::class.java))
                finish()
                return@setNavigationItemSelectedListener true
            }
            showFragment(item.itemId)
            binding.drawerLayout.closeDrawers()
            true
        }
    }

    fun showFragment(id: Int) {
        val fragment: Fragment = when (id) {
            R.id.nav_people -> PeopleFragment()
            R.id.nav_attendance -> AttendanceFragment()
            R.id.nav_payroll -> PayrollFragment()
            R.id.nav_tools -> ToolsFragment()
            R.id.nav_retail -> RetailAuditFragment()
            R.id.nav_masters -> MasterStudioFragment()
            R.id.nav_sync -> SyncConsoleFragment()
            R.id.nav_audit -> AuditLogFragment()
            R.id.nav_roles -> RoleFragment()
            else -> DashboardFragment()
        }
        supportFragmentManager.beginTransaction()
            .replace(R.id.fragment_container, fragment)
            .commit()
        binding.toolbar.title = titleFor(id)
        binding.addFab.visibility = if (id == R.id.nav_people) View.VISIBLE else View.GONE
        if (id in BOTTOM_TABS && binding.bottomNav.selectedItemId != id) {
            suppressBottomNav = true
            binding.bottomNav.selectedItemId = id
            suppressBottomNav = false
        }
        if (binding.drawerNav.menu.findItem(id) != null) binding.drawerNav.setCheckedItem(id)
        vm.refresh()
    }

    fun openTools() = showFragment(R.id.nav_tools)

    private fun titleFor(id: Int): String = when (id) {
        R.id.nav_people -> getString(R.string.nav_people)
        R.id.nav_attendance -> getString(R.string.nav_attendance)
        R.id.nav_payroll -> getString(R.string.nav_payroll)
        R.id.nav_tools -> getString(R.string.nav_tools)
        R.id.nav_retail -> getString(R.string.nav_retail)
        R.id.nav_masters -> getString(R.string.nav_masters)
        R.id.nav_sync -> getString(R.string.nav_sync)
        R.id.nav_audit -> getString(R.string.nav_audit)
        R.id.nav_roles -> getString(R.string.nav_roles)
        else -> getString(R.string.nav_home)
    }

    fun notify(text: String) = vm.notify(text)

    override fun onResume() {
        super.onResume()
        if (isFinishing) return
        if (AuthManager.current(this) == null) {
            AppContainer.prefs.sessionActive = false
            startActivity(Intent(this, AuthActivity::class.java))
            finish()
        }
    }

    private fun showChangePasswordDialog() {
        val pad = (16 * resources.displayMetrics.density).toInt()
        val box = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            setPadding(pad, pad / 2, pad, 0)
        }
        fun field(hint: String): android.widget.EditText =
            android.widget.EditText(this).apply {
                this.hint = hint
                inputType = android.text.InputType.TYPE_CLASS_TEXT or
                    android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
                textSize = 14f
                setTextColor(androidx.core.content.ContextCompat.getColor(
                    this@MainActivity, com.ubos.hr.R.color.ubos_ink))
            }
        val current = field("Current password")
        val next = field("New password (min 8, letter + digit)")
        val confirm = field("Confirm new password")
        listOf(current, next, confirm).forEach(box::addView)
        val dialog = androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle(R.string.change_password)
            .setView(box)
            .setPositiveButton("Change", null)
            .setNegativeButton(android.R.string.cancel, null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener {
                    val cur = current.text?.toString()?.toCharArray() ?: CharArray(0)
                    val nxt = next.text?.toString()?.toCharArray() ?: CharArray(0)
                    val con = confirm.text?.toString()?.toCharArray() ?: CharArray(0)
                    val error = com.ubos.hr.domain.PasswordHasher.policyError(nxt, con)
                    if (error != null) {
                        Toast.makeText(this, error, Toast.LENGTH_LONG).show()
                        return@setOnClickListener
                    }
                    val ok = AuthManager.changeCredential(this, cur, nxt, con)
                    cur.fill('\u0000'); nxt.fill('\u0000'); con.fill('\u0000')
                    if (!ok) {
                        Toast.makeText(this, "Current password is incorrect", Toast.LENGTH_LONG).show()
                        return@setOnClickListener
                    }
                    dialog.dismiss()
                    AppContainer.prefs.sessionActive = false
                    Toast.makeText(this, R.string.password_changed, Toast.LENGTH_LONG).show()
                    startActivity(Intent(this, AuthActivity::class.java))
                    finish()
                }
        }
        dialog.show()
    }

    private companion object {
        val BOTTOM_TABS = setOf(R.id.nav_home, R.id.nav_people, R.id.nav_attendance, R.id.nav_payroll, R.id.nav_tools)
    }
}
