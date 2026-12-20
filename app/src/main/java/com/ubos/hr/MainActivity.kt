package com.ubos.hr

import android.os.Bundle
import android.widget.ArrayAdapter
import android.widget.Toast
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import com.ubos.hr.databinding.ActivityMainBinding
import com.ubos.hr.domain.RbacPolicy
import com.ubos.hr.ui.AddHandler
import com.ubos.hr.ui.AttendanceFragment
import com.ubos.hr.ui.HomeFragment
import com.ubos.hr.ui.PayrollFragment
import com.ubos.hr.ui.PeopleFragment
import com.ubos.hr.ui.ToolsFragment

class MainActivity : AppCompatActivity() {
    private lateinit var binding: ActivityMainBinding
    private val vm: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AppContainer.init(this)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        setSupportActionBar(binding.toolbar)
        binding.toolbar.title = getString(R.string.toolbar_title)

        val roles = RbacPolicy.ROLES.keys.toList()
        binding.roleSpinner.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, roles)
        binding.roleSpinner.setSelection(roles.indexOf(AppContainer.prefs.roleName).coerceAtLeast(0))
        binding.roleSpinner.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: android.widget.AdapterView<*>?, v: android.view.View?, pos: Int, id: Long) {
                val target = roles[pos]
                if (target != AppContainer.prefs.roleName) {
                    if (!RbacPolicy.canAssign(AppContainer.prefs.roleName, target)) {
                        binding.roleSpinner.setSelection(roles.indexOf(AppContainer.prefs.roleName))
                        Toast.makeText(this@MainActivity,
                            "Privilege escalation blocked: you do not hold all permissions of $target",
                            Toast.LENGTH_LONG).show()
                        return
                    }
                    AppContainer.prefs.roleName = target
                    Toast.makeText(this@MainActivity, "Active role: $target", Toast.LENGTH_SHORT).show()
                    vm.refresh()
                }
            }
            override fun onNothingSelected(p: android.widget.AdapterView<*>?) {}
        }

        binding.bottomNav.setOnItemSelectedListener { item ->
            val fragment = when (item.itemId) {
                R.id.nav_home -> HomeFragment()
                R.id.nav_people -> PeopleFragment()
                R.id.nav_attendance -> AttendanceFragment()
                R.id.nav_payroll -> PayrollFragment()
                R.id.nav_tools -> ToolsFragment()
                else -> HomeFragment()
            }
            supportFragmentManager.beginTransaction().replace(R.id.fragment_container, fragment).commit()
            binding.addFab.visibility = if (item.itemId == R.id.nav_people) android.view.View.VISIBLE else android.view.View.GONE
            true
        }
        binding.bottomNav.selectedItemId = R.id.nav_home
        binding.addFab.setOnClickListener {
            (supportFragmentManager.findFragmentById(R.id.fragment_container) as? AddHandler)?.openAddEmployee()
        }
        vm.message.observe(this) { if (it.isNotBlank()) Toast.makeText(this, it, Toast.LENGTH_SHORT).show() }
    }
}
