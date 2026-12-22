package com.ubos.hr

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.ubos.hr.data.UbosDbHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class UbosDbHelperTest {
    @Test
    fun required_employee_contract_and_matrix_cursor_work() {
        val db = UbosDbHelper(InstrumentationRegistry.getInstrumentation().targetContext)
        val id = db.addEmployee("Test User", "Tester", 12345.5, "2026-12-20")
        assertTrue(id > 0)
        db.getAllEmployees().use { assertEquals(9, it.count) }
        db.getEmployee(id).use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("Test User", c.getString(c.getColumnIndexOrThrow("name")))
            assertEquals("Tester", c.getString(c.getColumnIndexOrThrow("position")))
            assertEquals("2026-12-20", c.getString(c.getColumnIndexOrThrow("hire_date")))
        }
        assertEquals(1, db.updateEmployee(id, "Renamed", "Lead", 20000.0, "2026-12-21"))
        assertEquals(1, db.deleteEmployee(id))
        db.getEmployee(id).use { assertEquals(0, it.count) }
    }
}
