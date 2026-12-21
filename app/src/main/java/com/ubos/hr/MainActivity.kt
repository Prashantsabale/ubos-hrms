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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AppContainer.init(this)
        val session = AuthManager.current(this)
        if (session == null) {
            startActivity(Intent(this, AuthActivity::class.java))
            finish()
            return
        }
        AppContainer.prefs.roleName = session.roleName
        AppContainer.prefs.actorName = session.displayName

        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        setSupportActionBar(binding.toolbar)
        binding.toolbar.title = getString(R.string.toolbar_title)
        binding.toolbar.setNavigationOnClickListener { binding.drawerLayout.openDrawer(GravityCompat.START) }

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
                if (!RbacPolicy.canAssign(AppContainer.prefs.roleName, target)) {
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
            if (item.itemId == R.id.nav_logout) {
                AppContainer.audit.log("LOGOUT", "auth", AuthManager.current(this)?.username ?: "unknown",
                    "User signed out")
                binding.drawerLayout.closeDrawers()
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

    private companion object {
        val BOTTOM_TABS = setOf(R.id.nav_home, R.id.nav_people, R.id.nav_attendance, R.id.nav_payroll, R.id.nav_tools)
    }
}
