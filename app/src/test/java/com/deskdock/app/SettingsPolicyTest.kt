package com.deskdock.app
import com.deskdock.app.data.SettingsBackup
import com.deskdock.app.util.DockModule
import org.junit.Assert.*
import org.junit.Test
class SettingsPolicyTest {
    @Test fun schemaExcludesSensitiveAndPrivilegedFields() {
        val keys=SettingsBackup.fields.map{it.key}
        assertEquals(keys.size,keys.toSet().size)
        listOf("camera_rtsp_url","camera_list","camera_vault","start_on_boot","sleep_screen","wake_screen","force_lock","timer_end","last_auto_lock").forEach{assertFalse(keys.contains(it))}
        DockModule.entries.forEach{assertTrue(keys.contains("right_"+it.name));assertTrue(keys.contains("size_"+it.name))}
    }
    @Test fun boundsAndDefaults() {
        SettingsBackup.fields.filter{it.default is Int}.forEach{assertTrue((it.default as Int) in it.min..it.max)}
    }
}
