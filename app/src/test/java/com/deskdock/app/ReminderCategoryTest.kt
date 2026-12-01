package com.deskdock.app
import com.deskdock.app.util.ReminderCategory
import com.deskdock.app.data.QuickNote
import org.junit.Test
import org.junit.Assert.*
class ReminderCategoryTest {
 @Test fun oldNotesRemainGeneral(){assertEquals("general",QuickNote("x","teste").category);assertEquals(ReminderCategory.GENERAL,ReminderCategory.from(null));assertEquals(ReminderCategory.GENERAL,ReminderCategory.from("unknown"))}
 @Test fun stableKeys(){assertEquals(6,ReminderCategory.entries.map{it.key}.toSet().size);ReminderCategory.entries.forEach{assertEquals(it,ReminderCategory.from(it.key))}}
}
