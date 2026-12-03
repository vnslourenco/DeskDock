package com.deskdock.app
import com.deskdock.app.data.SettingsBackup
import com.deskdock.app.data.LocalConfigHttp
import com.deskdock.app.util.DashboardLayout
import org.junit.Assert.*
import org.junit.Test
class SettingsFormTest {
    private fun data()=SettingsBackup.fields.associate{f->f.key to when(val d=f.default){is Boolean->if(d)"1" else "0";else->d.toString()}}.toMutableMap().apply{put("module_order",DashboardLayout.defaultOrder.joinToString(","){it.name})}
    @Test fun completeFormWithUncheckedControls(){
        val form=data();form.remove("camera_mini");form["rotate_page_0"]="25";form["rotate_page_1"]="90"
        val values=SettingsBackup.formValues(form)
        assertEquals(false,values["camera_mini"]);assertEquals(25,values["rotate_page_0"]);assertEquals(90,values["rotate_page_1"])
        assertEquals(SettingsBackup.fields.size+1,values.size)
    }
    @Test fun invalidSettingNamed(){val form=data();form["day_brightness"]="999";try{SettingsBackup.formValues(form);fail("Expected validation failure")}catch(e:IllegalArgumentException){assertTrue(e.message.orEmpty().contains("Brilho"))}}
    @Test fun invalidOrder(){val form=data();form["module_order"]="CLOCK,CLOCK";try{SettingsBackup.formValues(form);fail("Expected validation failure")}catch(e:IllegalArgumentException){assertTrue(e.message.orEmpty().contains("Ordem"))}}
}
