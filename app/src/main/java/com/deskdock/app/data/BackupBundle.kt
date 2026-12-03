package com.deskdock.app.data

import android.content.Context
import com.deskdock.app.util.ProductivityLogic
import com.deskdock.app.util.ReminderCategory
import com.deskdock.app.util.ReminderSchedule
import org.json.JSONArray
import org.json.JSONObject
import java.net.URL
import java.time.LocalDate

/**
 * 3.16: backup completo, sem segredos. Inclui configurações, cidades, fontes RSS, tarefas, lembretes,
 * reuniões ignoradas e histórico de hidratação. Exclui câmeras (Keystore), senha web, sessões,
 * histórico de falhas, banco de energia e estado do temporizador.
 */
object BackupBundle {
    const val FORMAT = "DeskDock-backup"
    data class Bundle(
        val settings: JSONObject?, val zones: String?, val rss: String?,
        val tasks: List<DockTask>?, val notes: List<QuickNote>?, val skips: Set<String>?, val water: JSONObject?
    ) {
        fun summary(): String = listOfNotNull(
            settings?.let { "configurações" },
            tasks?.let { "${it.size} tarefa(s)" },
            notes?.let { "${it.size} lembrete(s)/anotação(ões)" },
            skips?.let { "${it.size} reunião(ões) ignorada(s)" },
            water?.let { "histórico de hidratação" },
            zones?.let { "relógios internacionais" },
            rss?.let { "fontes RSS" }
        ).joinToString(", ")
    }

    fun encode(c: Context): String {
        val prefs = c.getSharedPreferences("deskdock", Context.MODE_PRIVATE)
        val root = JSONObject().put("format", FORMAT).put("schema", 1).put("created", System.currentTimeMillis())
        root.put("settings", SettingsBackup.snapshot(prefs))
        root.put("world_zones", prefs.getString("world_zones", ProductivityLogic.DEFAULT_ZONES))
        root.put("rss_urls", prefs.getString("rss_urls", ProductivityLogic.DEFAULT_RSS))
        root.put("tasks", JSONArray().apply { TaskStore(c).load().forEach { put(JSONObject().put("id", it.id).put("title", it.title).put("priority", it.priority).put("due", it.due).put("done", it.done)) } })
        root.put("notes", JSONArray().apply { NotesStore(c).load().forEach { n -> put(JSONObject().put("id", n.id).put("text", n.text).put("due", n.due).put("notified", n.notified).put("repeat", n.repeat).put("days", n.days).put("sound", n.sound).put("visual", n.visual).put("anchor", n.anchor).put("category", n.category)) } })
        root.put("skips", JSONArray(MeetingSkips(c).keys().toList()))
        root.put("hydration", runCatching { JSONObject(c.getSharedPreferences("deskdock_hydration", Context.MODE_PRIVATE).getString("days", "{}").orEmpty()) }.getOrDefault(JSONObject()))
        return root.toString(2)
    }

    /** Aceita o backup completo e também o arquivo antigo só de configurações (DeskDock-settings). */
    fun decode(raw: String, now: Long = System.currentTimeMillis()): Bundle {
        require(raw.length <= 400_000) { "Arquivo grande demais para um backup do DeskDock." }
        val j = JSONObject(raw)
        if (j.optString("format") == "DeskDock-settings") return Bundle(SettingsBackup.decode(raw), null, null, null, null, null, null)
        require(j.optString("format") == FORMAT && j.optInt("schema") == 1) { "Este arquivo não é um backup do DeskDock." }
        val settings = j.optJSONObject("settings")?.let { SettingsBackup.validate(it) }
        val zones = j.optString("world_zones").takeIf { j.has("world_zones") }?.also { ProductivityLogic.validZones(it) }
        val rss = j.optString("rss_urls").takeIf { j.has("rss_urls") }?.also { v ->
            val urls = v.lines().map { it.trim() }.filter { it.isNotBlank() }
            require(urls.size <= 5 && urls.all { u -> runCatching { val x = URL(u); x.protocol == "https" && x.userInfo == null && x.host.isNotBlank() && u.length <= 2048 }.getOrDefault(false) }) { "Fontes RSS inválidas no backup." }
        }
        val tasks = j.optJSONArray("tasks")?.let { a ->
            require(a.length() <= 200) { "Backup com tarefas demais." }
            (0 until a.length()).map { i ->
                val t = a.getJSONObject(i)
                val title = t.getString("title").trim(); val due = t.optString("due"); val priority = t.optInt("priority", 1)
                require(title.isNotEmpty() && title.length <= 240 && priority in 0..2 && (due.isEmpty() || runCatching { LocalDate.parse(due); due.length == 10 }.getOrDefault(false))) { "Tarefa inválida no backup." }
                DockTask(t.getString("id").take(64).ifBlank { java.util.UUID.randomUUID().toString() }, title, priority, due, t.optBoolean("done"))
            }.distinctBy { it.id }
        }
        val notes = j.optJSONArray("notes")?.let { a ->
            require(a.length() <= 50) { "Backup com lembretes demais." }
            (0 until a.length()).map { i ->
                val n = a.getJSONObject(i)
                val text = n.getString("text").trim(); val repeat = n.optString("repeat", "once"); val days = n.optInt("days", 127)
                ReminderSchedule.validate(text, repeat, days)
                val due = n.optLong("due")
                // Não dispara de uma vez todos os alertas antigos: vencidos únicos ficam encerrados; recorrentes vão para a próxima ocorrência.
                val anchor = n.optInt("anchor")
                val next = if (due in 1..now && repeat != "once") ReminderSchedule.next(due, now, repeat, days, anchor) else null
                QuickNote(n.getString("id").take(64).ifBlank { java.util.UUID.randomUUID().toString() }, text, next ?: due,
                    n.optBoolean("notified") || (due in 1..now && next == null), repeat, days, n.optBoolean("sound", true), n.optBoolean("visual", true),
                    0, 0, anchor, ReminderCategory.from(n.optString("category")).key)
            }.distinctBy { it.id }
        }
        val skips = j.optJSONArray("skips")?.let { a ->
            require(a.length() <= 500) { "Backup com reuniões ignoradas demais." }
            (0 until a.length()).map { a.getString(it) }.filter { it.isNotBlank() && it.length <= 128 }.toSet()
        }
        val water = j.optJSONObject("hydration")?.let { o ->
            val clean = JSONObject()
            o.keys().forEach { k -> val v = o.optInt(k, -1); if (runCatching { LocalDate.parse(k) }.isSuccess && v in 0..20000) clean.put(k, v) }
            clean
        }
        val bundle = Bundle(settings, zones, rss, tasks, notes, skips, water)
        require(bundle.summary().isNotBlank()) { "O backup não contém dados reconhecidos." }
        return bundle
    }

    fun apply(c: Context, b: Bundle) {
        val prefs = c.getSharedPreferences("deskdock", Context.MODE_PRIVATE)
        b.settings?.let { check(SettingsBackup.apply(prefs, it)) }
        val edit = prefs.edit()
        b.zones?.let { edit.putString("world_zones", it) }
        b.rss?.let { edit.putString("rss_urls", it) }
        check(edit.commit())
        b.tasks?.let { TaskStore(c).replaceAll(it) }
        b.notes?.let { NotesStore(c).save(it) }
        b.skips?.let { s -> check(c.getSharedPreferences("deskdock_skips", Context.MODE_PRIVATE).edit().putStringSet("instances", s).commit()) }
        b.water?.let { w -> check(c.getSharedPreferences("deskdock_hydration", Context.MODE_PRIVATE).edit().putString("days", w.toString()).commit()) }
    }
}
