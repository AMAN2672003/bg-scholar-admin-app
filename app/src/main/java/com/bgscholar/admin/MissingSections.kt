package com.bgscholar.admin

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.net.URLEncoder
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID

// Website admin ke woh section jo app mein nahi the. Grouping aur naam
// website menu (menu.js) jaise hi: 1 Preparation, 2 Exam Day, 3 Result,
// 4 Money & Schools, 5 More. Print / upload / backup website se hoga,
// app mein list + add/edit + hisaab milega.
//
// Padhna-likhna dono Api se hota hai (v2.0 proxy login ke baad
// /api/db-proxy, lock SQL ke baad bhi yahi chalega).

private object Mx {
    fun enc(v: String): String = URLEncoder.encode(v, "UTF-8")

    // v2.0: likhna bhi Api ke raaste se — login token ho to /api/db-proxy,
    // warna (lock se pehle transition) purana direct. Alag anon client nahi.
    suspend fun req(path: String, method: String, body: JSONObject? = null): String =
        Api.rawRequest(path, method, body)

    suspend fun rows(path: String): List<JSONObject> {
        val arr = Api.getArray(path)
        return (0 until arr.length()).map { arr.getJSONObject(it) }
    }

    suspend fun insert(table: String, payload: JSONObject) { req(table, "POST", payload) }
    suspend fun patch(table: String, id: String, payload: JSONObject) {
        req("$table?id=eq.${enc(id)}", "PATCH", payload)
    }
    suspend fun delete(table: String, id: String) {
        req("$table?id=eq.${enc(id)}", "DELETE")
    }
}

// ---- Ops record (Duty / OMR Bundle / Prize) ----
// Website opsShared.js jaisa: asal table ho to wahi, table na bani ho to
// record activity_log (Work Record) mein JSON bankar save hota hai.

private data class OpsData(val records: List<JSONObject>, val fallback: Boolean)

private fun isMissingTable(e: Exception): Boolean =
    Regex("PGRST205|42P01|does not exist|schema cache|relation", RegexOption.IGNORE_CASE)
        .containsMatchIn(e.message ?: "")

private suspend fun loadOps(table: String, action: String): OpsData {
    try {
        return OpsData(
            Mx.rows("$table?select=*&order=created_at.desc&order=id.desc&limit=2000"), false
        )
    } catch (e: Exception) {
        if (!isMissingTable(e)) throw e
    }
    val rows = Mx.rows(
        "activity_log?select=id,details,created_at&action=eq.${Mx.enc(action)}" +
            "&order=created_at.desc&order=id.desc&limit=2000"
    )
    val deleted = try {
        Mx.rows(
            "activity_log?select=details&action=eq.${Mx.enc("$action Deleted")}&limit=2000"
        ).mapNotNull {
            try { JSONObject(it.str("details")).optString("deleted_id").ifEmpty { null } }
            catch (e: Exception) { null }
        }.toSet()
    } catch (e: Exception) { emptySet() }
    val seen = mutableSetOf<String>()
    val records = mutableListOf<JSONObject>()
    for (row in rows) {
        val rec = try { JSONObject(row.str("details")) } catch (e: Exception) { null } ?: continue
        val id = rec.optString("_id")
        if (id.isEmpty() || id in deleted || id in seen) continue
        seen.add(id)
        rec.put("id", id)
        if (rec.str("created_at").isEmpty()) rec.put("created_at", row.str("created_at"))
        records.add(rec)
    }
    return OpsData(records, true)
}

private suspend fun addOps(
    table: String, action: String, loginId: String,
    record: JSONObject, fallback: Boolean
) {
    if (!fallback) {
        try { Mx.insert(table, record); return }
        catch (e: Exception) { if (!isMissingTable(e)) throw e }
    }
    val local = JSONObject(record.toString())
        .put("_id", UUID.randomUUID().toString())
        .put("created_at", Instant.now().toString())
    Mx.insert("activity_log", JSONObject()
        .put("admin_login", loginId.ifEmpty { "unknown" })
        .put("action", action)
        .put("details", local.toString()))
}

private suspend fun removeOps(
    table: String, action: String, loginId: String,
    record: JSONObject, fallback: Boolean
) {
    if (!fallback) {
        try { Mx.delete(table, record.str("id")); return }
        catch (e: Exception) { if (!isMissingTable(e)) throw e }
    }
    Mx.insert("activity_log", JSONObject()
        .put("admin_login", loginId.ifEmpty { "unknown" })
        .put("action", "$action Deleted")
        .put("details", JSONObject().put("deleted_id", record.str("id")).toString()))
}

private suspend fun updateOps(
    table: String, action: String, loginId: String,
    record: JSONObject, patch: JSONObject, fallback: Boolean
) {
    if (!fallback) {
        try { Mx.patch(table, record.str("id"), patch); return }
        catch (e: Exception) { if (!isMissingTable(e)) throw e }
    }
    // Fallback mein usi _id ki nayi copy — purani apne aap chhup jayegi.
    val local = JSONObject(record.toString())
    local.remove("id")
    patch.keys().forEach { k -> local.put(k, patch.get(k)) }
    if (local.str("_id").isEmpty()) local.put("_id", record.str("id"))
    Mx.insert("activity_log", JSONObject()
        .put("admin_login", loginId.ifEmpty { "unknown" })
        .put("action", action)
        .put("details", local.toString()))
}

// ---- Chhote madadgar ----

private class MxRunner(private val scope: CoroutineScope) {
    var message by mutableStateOf("")
    fun run(label: String, after: () -> Unit = {}, block: suspend () -> Unit) {
        scope.launch {
            try { block(); message = "$label done."; after() }
            catch (e: Exception) { message = "Could not save. Check internet / details." }
        }
    }
}

@Composable
private fun rememberMxRunner(): MxRunner {
    val scope = rememberCoroutineScope()
    return remember { MxRunner(scope) }
}

@Composable
private fun MxMessage(runner: MxRunner) {
    if (runner.message.isNotEmpty())
        Text(
            runner.message, Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
            color = if (runner.message.startsWith("Could")) Red else Green,
            fontWeight = FontWeight.SemiBold
        )
}

@Composable
private fun MxNote(text: String) {
    Text(text, Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
        color = Color.Gray, fontSize = 13.sp)
}

@Composable
private fun MxLoading() {
    Box(Modifier.fillMaxWidth().heightIn(min = 240.dp), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(color = RoyalBlue)
    }
}

@Composable
private fun MxEmpty(text: String) {
    Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
        Text(text, color = Color.Gray, fontSize = 15.sp)
    }
}

@Composable
private fun MxAddButton(label: String, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp).height(50.dp),
        shape = RoundedCornerShape(14.dp)
    ) {
        Icon(Icons.Filled.Add, null); Spacer(Modifier.width(8.dp))
        Text(label, fontWeight = FontWeight.Bold, fontSize = 16.sp)
    }
}

@Composable
private fun MxCard(content: @Composable ColumnScope.() -> Unit) {
    Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp)) {
        Column(Modifier.padding(14.dp), content = content)
    }
}

@Composable
private fun MxField(
    label: String, value: String, onChange: (String) -> Unit, singleLine: Boolean = true
) {
    OutlinedTextField(
        value, onChange, label = { Text(label) }, singleLine = singleLine,
        modifier = Modifier.fillMaxWidth()
    )
}

@Composable
private fun MxChips(options: List<String>, selected: String, onPick: (String) -> Unit) {
    Row(
        Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        options.forEach { opt ->
            FilterChip(selected = selected == opt, onClick = { onPick(opt) }, label = { Text(opt) })
        }
    }
}

@Composable
private fun MxCentreChips(
    centres: List<JSONObject>, selectedId: String,
    allLabel: String? = null, onPick: (String) -> Unit
) {
    Row(
        Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (allLabel != null)
            FilterChip(selected = selectedId.isEmpty(), onClick = { onPick("") },
                label = { Text(allLabel) })
        centres.forEach { c ->
            FilterChip(selected = selectedId == c.str("id"),
                onClick = { onPick(c.str("id")) }, label = { Text(c.str("name")) })
        }
    }
}

@Composable
private fun MxEditDeleteRow(onEdit: (() -> Unit)?, onDelete: () -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (onEdit != null) TextButton(onClick = onEdit) {
            Icon(Icons.Filled.Edit, null, Modifier.size(18.dp))
            Spacer(Modifier.width(4.dp)); Text("Edit")
        }
        TextButton(onClick = onDelete) {
            Icon(Icons.Filled.Delete, null, Modifier.size(18.dp), tint = Red)
            Spacer(Modifier.width(4.dp)); Text("Delete", color = Red)
        }
    }
}

@Composable
private fun MxConfirm(
    title: String, text: String, confirmLabel: String = "Delete",
    onClose: () -> Unit, onConfirm: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = {
            Button(
                onClick = { onConfirm(); onClose() },
                colors = ButtonDefaults.buttonColors(containerColor = Red)
            ) { Text(confirmLabel) }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("Cancel") } }
    )
}

@Composable
private fun MxFormDialog(
    title: String, saveLabel: String, error: String = "",
    onClose: () -> Unit, onSave: () -> Unit,
    content: @Composable ColumnScope.() -> Unit
) {
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(title) },
        text = {
            Column(
                Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                content()
                if (error.isNotEmpty()) Text(error, color = Red, fontSize = 14.sp)
            }
        },
        confirmButton = { Button(onClick = onSave) { Text(saveLabel) } },
        dismissButton = { TextButton(onClick = onClose) { Text("Cancel") } }
    )
}

private fun mxToday(): String = LocalDate.now().toString()

private fun mxDate(value: String): String {
    val d = value.take(10)
    return try {
        LocalDate.parse(d).format(DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH))
    } catch (e: Exception) { d }
}

private fun mxTime(value: String): String =
    value.replace("T", " ").take(16)

private fun mxRs(amount: Double): String {
    val n = amount.toLong()
    val s = n.toString()
    if (s.length <= 3) return "Rs $s"
    val last3 = s.takeLast(3)
    var rest = s.dropLast(3)
    val parts = mutableListOf<String>()
    while (rest.length > 2) { parts.add(0, rest.takeLast(2)); rest = rest.dropLast(2) }
    if (rest.isNotEmpty()) parts.add(0, rest)
    return "Rs " + (parts + last3).joinToString(",") +
        if (amount % 1.0 != 0.0) ".${((amount % 1.0) * 100).toInt()}" else ""
}

private fun mxExamYear(state: AppState): Int =
    state.settings?.optInt("exam_year", 0)?.takeIf { it > 0 } ?: LocalDate.now().year

// Student ki asal shift: category ki shift set ho to wahi, warna allot
// hui shift, woh bhi na ho to Shift 1 (website effectiveStudentShift).
private fun mxShiftOf(student: JSONObject, settings: JSONObject?): Int {
    val catShift = settings?.optInt("exam_shift_class_${SUFFIX[categoryOf(student)]}", 0) ?: 0
    if (catShift in 1..3) return catShift
    val own = student.optInt("exam_shift", 0)
    return if (own in 1..3) own else 1
}

// Paper set: allot hua set, na ho to roll ke anko ke jod se (website jaisa).
private fun mxSetOf(student: JSONObject): String {
    val saved = student.str("paper_set").uppercase()
    if (saved in listOf("A", "B", "C")) return saved
    val sum = student.str("roll_number").filter { it.isDigit() }.sumOf { it.digitToInt() }
    return listOf("A", "B", "C")[sum % 3]
}

private fun mxRoomKey(room: String): String =
    room.trim().replace(Regex("\\s+"), " ").lowercase()

private data class MxGroup(
    val centreId: String, val centreName: String, val room: String,
    val shift: Int, val category: String, val students: List<JSONObject>
)

private fun mxGroups(
    students: List<JSONObject>, settings: JSONObject?, centres: List<JSONObject>
): List<MxGroup> {
    val map = linkedMapOf<String, MutableList<JSONObject>>()
    val meta = mutableMapOf<String, MxGroup>()
    for (s in students) {
        if (s.str("centre_id").isEmpty()) continue
        val room = s.str("room_number")
        val shift = mxShiftOf(s, settings)
        val cat = categoryOf(s)
        val key = "${s.str("centre_id")}|${mxRoomKey(room)}|$shift|$cat"
        map.getOrPut(key) { mutableListOf() }.add(s)
        if (key !in meta) meta[key] = MxGroup(
            s.str("centre_id"),
            centres.firstOrNull { it.str("id") == s.str("centre_id") }?.str("name")
                ?: "Unknown centre",
            room, shift, cat, emptyList()
        )
    }
    return map.entries.map { (key, list) -> meta.getValue(key).copy(students = list) }
        .sortedWith(compareBy({ it.centreName }, { it.shift }, { it.room }, { it.category }))
}

// Students exam_shift ke saath (Api.students mein woh column nahi hai).
private suspend fun mxStudentsFull(): List<JSONObject> {
    val cols = "id,roll_number,name,class,exam_category,school_name,mobile,centre_id," +
        "seat_number,room_number,paper_set,exam_shift,fee_status,fee_amount,is_deleted"
    val rows = try {
        Mx.rows("students?select=$cols&order=name.asc&limit=5000")
    } catch (e: Exception) {
        return Api.students()
    }
    return rows.filter { !it.optBoolean("is_deleted", false) }
}

// ================= 1. Preparation =================

@Composable
fun SyllabusSection() {
    val runner = rememberMxRunner()
    var rows by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var tick by remember { mutableStateOf(0) }
    var showAdd by remember { mutableStateOf(false) }
    var edit by remember { mutableStateOf<JSONObject?>(null) }
    var delete by remember { mutableStateOf<JSONObject?>(null) }
    LaunchedEffect(tick) {
        loading = true
        rows = try {
            Mx.rows("syllabus?select=id,class,subject,topics,file_name,sort_order,created_at&order=sort_order.asc&limit=500")
        } catch (e: Exception) {
            try {
                Mx.rows("syllabus?select=id,class,subject,topics,sort_order,created_at&order=sort_order.asc&limit=500")
            } catch (e2: Exception) { emptyList() }
        }
        loading = false
    }
    fun catOf(r: JSONObject): String {
        val raw = r.str("class")
        return if (raw in CATEGORIES) raw else "All"
    }
    Column(Modifier.fillMaxSize()) {
        MxMessage(runner)
        MxAddButton("Add Syllabus") { showAdd = true }
        MxNote("File upload website panel se hoga. Yahan subject, topics aur PDF link add/edit hoga.")
        if (loading) { MxLoading(); return@Column }
        LazyColumn(
            Modifier.fillMaxSize().padding(horizontal = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                MxCard {
                    Text("Syllabus Checklist — All 4 Categories",
                        fontWeight = FontWeight.Bold, color = RoyalBlue, fontSize = 16.sp)
                    Spacer(Modifier.height(6.dp))
                    CATEGORIES.forEach { cat ->
                        val n = rows.count { catOf(it) == cat }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                if (n > 0) Icons.Filled.CheckCircle else Icons.Filled.Warning,
                                null, Modifier.size(18.dp),
                                tint = if (n > 0) Green else Red
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("$cat — ${if (n > 0) "$n subject(s) added" else "missing"}",
                                color = if (n > 0) Green else Red, fontWeight = FontWeight.SemiBold)
                        }
                    }
                    val common = rows.count { catOf(it) == "All" }
                    if (common > 0) Text("All Categories (common) — $common subject(s)",
                        color = Color.Gray, fontSize = 13.sp)
                }
            }
            if (rows.isEmpty()) item { MxEmpty("No syllabus yet.") }
            items(rows.sortedWith(compareBy(
                { CATEGORIES.indexOf(catOf(it)).let { i -> if (i < 0) 9 else i } },
                { it.optInt("sort_order", 0) }
            ))) { r ->
                MxCard {
                    Text(r.str("subject"), fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                    Text(
                        (if (catOf(r) == "All") "All Categories" else catOf(r)) +
                            if (r.str("file_name").isNotEmpty()) "  •  File: ${r.str("file_name")}" else "",
                        color = Color.Gray, fontSize = 13.sp
                    )
                    if (r.str("topics").isNotEmpty())
                        Text(r.str("topics"), color = Color.Gray, fontSize = 13.sp)
                    MxEditDeleteRow({ edit = r }) { delete = r }
                }
            }
            item { Spacer(Modifier.height(8.dp)) }
        }
    }
    if (showAdd) SyllabusDialog(null, { showAdd = false }) { payload ->
        runner.run("Syllabus added", { tick++ }) { Mx.insert("syllabus", payload) }
        showAdd = false
    }
    edit?.let { r ->
        SyllabusDialog(r, { edit = null }) { payload ->
            runner.run("Syllabus saved", { tick++ }) { Mx.patch("syllabus", r.str("id"), payload) }
            edit = null
        }
    }
    delete?.let { r ->
        MxConfirm("Delete Syllabus", "Delete syllabus \"${r.str("subject")}\"?",
            onClose = { delete = null }) {
            runner.run("Syllabus deleted", { tick++ }) { Mx.delete("syllabus", r.str("id")) }
        }
    }
}

@Composable
private fun SyllabusDialog(
    existing: JSONObject?, onClose: () -> Unit, onSave: (JSONObject) -> Unit
) {
    var cat by remember { mutableStateOf(existing?.str("class")?.takeIf { it in CATEGORIES } ?: "All") }
    var subject by remember { mutableStateOf(existing?.str("subject") ?: "") }
    var topics by remember { mutableStateOf(existing?.str("topics") ?: "") }
    var link by remember { mutableStateOf("") }
    var order by remember { mutableStateOf(existing?.optInt("sort_order", 0)?.toString() ?: "0") }
    var err by remember { mutableStateOf("") }
    MxFormDialog(
        if (existing == null) "Add Syllabus" else "Edit Syllabus",
        "Save Syllabus", err, onClose,
        onSave = {
            if (subject.isBlank()) err = "Subject likho."
            else {
                val p = JSONObject()
                    .put("class", cat).put("subject", subject.trim())
                    .put("topics", topics.trim())
                    .put("sort_order", order.trim().toIntOrNull() ?: 0)
                // Link khaali chhoda to purani file/link waise hi rahegi.
                if (link.isNotBlank()) p.put("file_url", link.trim())
                else if (existing == null) p.put("file_url", JSONObject.NULL)
                onSave(p)
            }
        }
    ) {
        Text("Category", fontWeight = FontWeight.Bold)
        MxChips(CATEGORIES + "All", cat) { cat = it }
        MxField("Subject *", subject, { subject = it })
        MxField("Topics", topics, { topics = it }, singleLine = false)
        MxField("PDF Link (optional)", link, { link = it })
        MxField("Order (smaller shows first)", order, { order = it })
    }
}

@Composable
fun SamplePapersSection() {
    val runner = rememberMxRunner()
    var rows by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var tick by remember { mutableStateOf(0) }
    var showAdd by remember { mutableStateOf(false) }
    var delete by remember { mutableStateOf<JSONObject?>(null) }
    LaunchedEffect(tick) {
        loading = true
        rows = try {
            Mx.rows("sample_papers?select=id,class_group,title,file_name,created_at&order=created_at.desc&limit=500")
        } catch (e: Exception) {
            try {
                Mx.rows("sample_papers?select=id,class_group,title,created_at&order=created_at.desc&limit=500")
            } catch (e2: Exception) { emptyList() }
        }
        loading = false
    }
    Column(Modifier.fillMaxSize()) {
        MxMessage(runner)
        MxAddButton("Add Sample Paper") { showAdd = true }
        MxNote("File upload website panel se hoga. Yahan title aur PDF link add hoga.")
        if (loading) { MxLoading(); return@Column }
        if (rows.isEmpty()) MxEmpty("No sample papers yet.")
        LazyColumn(
            Modifier.fillMaxSize().padding(horizontal = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(rows) { r ->
                MxCard {
                    Text(r.str("title"), fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                    Text(
                        r.str("class_group").ifEmpty { "All" } +
                            if (r.str("file_name").isNotEmpty()) "  •  File: ${r.str("file_name")}" else "",
                        color = Color.Gray, fontSize = 13.sp
                    )
                    MxEditDeleteRow(null) { delete = r }
                }
            }
            item { Spacer(Modifier.height(8.dp)) }
        }
    }
    if (showAdd) {
        var cat by remember { mutableStateOf("Class 6-8") }
        var title by remember { mutableStateOf("") }
        var link by remember { mutableStateOf("") }
        var err by remember { mutableStateOf("") }
        MxFormDialog("Add Sample Paper", "Save Sample Paper", err, { showAdd = false }, onSave = {
            if (title.isBlank()) err = "Title likho."
            else {
                runner.run("Sample paper added", { tick++ }) {
                    Mx.insert("sample_papers", JSONObject()
                        .put("class_group", cat).put("title", title.trim())
                        .put("file_url", if (link.isBlank()) JSONObject.NULL else link.trim()))
                }
                showAdd = false
            }
        }) {
            Text("Class Group", fontWeight = FontWeight.Bold)
            MxChips(CATEGORIES + "All", cat) { cat = it }
            MxField("Title *", title, { title = it })
            MxField("PDF Link (optional)", link, { link = it })
        }
    }
    delete?.let { r ->
        MxConfirm("Delete Sample Paper", "Delete sample paper \"${r.str("title")}\"?",
            onClose = { delete = null }) {
            runner.run("Sample paper deleted", { tick++ }) {
                Mx.delete("sample_papers", r.str("id"))
            }
        }
    }
}

@Composable
fun RewardsSection() {
    val runner = rememberMxRunner()
    var rows by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var tick by remember { mutableStateOf(0) }
    var showAdd by remember { mutableStateOf(false) }
    var edit by remember { mutableStateOf<JSONObject?>(null) }
    var delete by remember { mutableStateOf<JSONObject?>(null) }
    LaunchedEffect(tick) {
        loading = true
        rows = try {
            Mx.rows("rewards?select=id,rank_label,prize,description,sort_order,exam_category&order=sort_order.asc&order=id.asc&limit=500")
        } catch (e: Exception) {
            try {
                Mx.rows("rewards?select=id,rank_label,prize,description,sort_order&order=sort_order.asc&order=id.asc&limit=500")
            } catch (e2: Exception) { emptyList() }
        }
        loading = false
    }
    fun catOf(r: JSONObject): String =
        r.str("exam_category").takeIf { it in CATEGORIES } ?: "All"
    // exam_category column na ho to bina uske save karo (website jaisa).
    suspend fun saveReward(existing: JSONObject?, payload: JSONObject) {
        try {
            if (existing == null) Mx.insert("rewards", payload)
            else Mx.patch("rewards", existing.str("id"), payload)
        } catch (e: Exception) {
            if ((e.message ?: "").contains("exam_category")) {
                payload.remove("exam_category")
                if (existing == null) Mx.insert("rewards", payload)
                else Mx.patch("rewards", existing.str("id"), payload)
            } else throw e
        }
    }
    Column(Modifier.fillMaxSize()) {
        MxMessage(runner)
        MxAddButton("Add Reward") { showAdd = true }
        if (loading) { MxLoading(); return@Column }
        if (rows.isEmpty()) MxEmpty("No rewards yet.")
        LazyColumn(
            Modifier.fillMaxSize().padding(horizontal = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(rows) { r ->
                MxCard {
                    Text("${r.str("rank_label")} — ${r.str("prize")}",
                        fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                    Text(if (catOf(r) == "All") "All Categories" else catOf(r),
                        color = RoyalBlue, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    if (r.str("description").isNotEmpty())
                        Text(r.str("description"), color = Color.Gray, fontSize = 13.sp)
                    MxEditDeleteRow({ edit = r }) { delete = r }
                }
            }
            item { Spacer(Modifier.height(8.dp)) }
        }
    }
    if (showAdd) RewardDialog(null, { showAdd = false }) { payload ->
        runner.run("Reward added", { tick++ }) { saveReward(null, payload) }
        showAdd = false
    }
    edit?.let { r ->
        RewardDialog(r, { edit = null }) { payload ->
            runner.run("Reward saved", { tick++ }) { saveReward(r, payload) }
            edit = null
        }
    }
    delete?.let { r ->
        MxConfirm("Delete Reward", "Delete reward \"${r.str("rank_label")} — ${r.str("prize")}\"?",
            onClose = { delete = null }) {
            runner.run("Reward deleted", { tick++ }) { Mx.delete("rewards", r.str("id")) }
        }
    }
}

@Composable
private fun RewardDialog(
    existing: JSONObject?, onClose: () -> Unit, onSave: (JSONObject) -> Unit
) {
    var cat by remember {
        mutableStateOf(existing?.str("exam_category")?.takeIf { it in CATEGORIES } ?: "All")
    }
    var rank by remember { mutableStateOf(existing?.str("rank_label") ?: "") }
    var prize by remember { mutableStateOf(existing?.str("prize") ?: "") }
    var desc by remember { mutableStateOf(existing?.str("description") ?: "") }
    var order by remember { mutableStateOf(existing?.optInt("sort_order", 0)?.toString() ?: "0") }
    var err by remember { mutableStateOf("") }
    MxFormDialog(
        if (existing == null) "Add Reward" else "Edit Reward",
        "Save Reward", err, onClose,
        onSave = {
            if (rank.isBlank() || prize.isBlank()) err = "Rank aur Prize dono likho."
            else onSave(JSONObject()
                .put("rank_label", rank.trim()).put("prize", prize.trim())
                .put("description", desc.trim())
                .put("sort_order", order.trim().toIntOrNull() ?: 0)
                .put("exam_category", if (cat == "All") JSONObject.NULL else cat))
        }
    ) {
        Text("Category", fontWeight = FontWeight.Bold)
        MxChips(listOf("All") + CATEGORIES, cat) { cat = it }
        MxField("Rank * (1st Rank / Top 10)", rank, { rank = it })
        MxField("Prize * (Rs 51,000 Scholarship)", prize, { prize = it })
        MxField("Description", desc, { desc = it }, singleLine = false)
        MxField("Order (smaller shows first)", order, { order = it })
    }
}

// ================= 2. Exam Day =================

@Composable
fun AttendanceCentreAllowSection(state: AppState, loginId: String) {
    val runner = rememberMxRunner()
    var admins by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var assigned by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var draft by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var search by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(true) }
    var tick by remember { mutableStateOf(0) }
    LaunchedEffect(tick) {
        loading = true
        try {
            admins = Api.adminsList().filter { it.str("role") == "attendance_admin" }
            // Website jaisa: admins.centre_id bhara ho to wahi, warna
            // activity_log ka sabse taaza assignment.
            val logMap = mutableMapOf<String, String>()
            try {
                val logs = Mx.rows(
                    "activity_log?select=details&action=eq." +
                        Mx.enc("Attendance Centre Assignment") +
                        "&order=created_at.desc&limit=1000"
                )
                for (row in logs) {
                    val m = Regex("\\[attendance-centre:([^:\\]]+):([^\\]]+)\\]")
                        .find(row.str("details")) ?: continue
                    if (m.groupValues[1] !in logMap)
                        logMap[m.groupValues[1]] =
                            if (m.groupValues[2] == "none") "" else m.groupValues[2]
                }
            } catch (e: Exception) { /* column wala assignment chalega */ }
            assigned = admins.associate { a ->
                val col = a.str("centre_id")
                a.str("id") to if (col.isNotEmpty()) col else (logMap[a.str("id")] ?: "")
            }
            draft = emptyMap()
        } catch (e: Exception) { admins = emptyList() }
        loading = false
    }
    fun centreName(id: String): String =
        state.centres.firstOrNull { it.str("id") == id }?.str("name") ?: ""
    Column(Modifier.fillMaxSize()) {
        MxMessage(runner)
        MxNote("One centre per Attendance Admin. No centre = cannot mark attendance.")
        if (loading) { MxLoading(); return@Column }
        if (state.centres.isEmpty()) MxEmpty("No centre yet — Centres & Seats mein centre banao.")
        if (admins.isEmpty()) MxEmpty("No Attendance Admin yet — Admin Users mein banao.")
        SearchField(search, { search = it }, "Search admin name / login ID")
        val notAllowed = admins.count { (assigned[it.str("id")] ?: "").isEmpty() }
        Text(
            "Total ${admins.size} Attendance Admins  •  Allowed: ${admins.size - notAllowed}" +
                "  •  Not allowed: $notAllowed",
            Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            fontWeight = FontWeight.Bold, color = RoyalBlue
        )
        val list = admins.filter {
            search.isBlank() || it.str("name").contains(search, true) ||
                it.str("login_id").contains(search, true)
        }
        LazyColumn(
            Modifier.fillMaxSize().padding(horizontal = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(list) { a ->
                val current = assigned[a.str("id")] ?: ""
                val chosen = draft[a.str("id")] ?: current
                MxCard {
                    Text(a.str("name").ifEmpty { a.str("login_id") },
                        fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                    Text("Login ID: ${a.str("login_id")}" +
                        if (!a.optBoolean("is_active", true)) "  •  Account closed" else "",
                        color = Color.Gray, fontSize = 13.sp)
                    Text(
                        if (current.isNotEmpty()) "Allowed centre: ${centreName(current)}"
                        else "No centre allowed — cannot mark attendance yet.",
                        color = if (current.isNotEmpty()) Green else Red,
                        fontWeight = FontWeight.Bold, fontSize = 14.sp
                    )
                    MxCentreChips(state.centres, chosen, allLabel = "No centre") { id ->
                        draft = draft + (a.str("id") to id)
                    }
                    Button(
                        onClick = {
                            runner.run(
                                if (chosen.isEmpty()) "Centre allow removed"
                                else "Allowed: ${centreName(chosen)}",
                                { tick++ }
                            ) {
                                var saved = false
                                try {
                                    Mx.patch("admins", a.str("id"), JSONObject().put(
                                        "centre_id",
                                        if (chosen.isEmpty()) JSONObject.NULL else chosen
                                    ))
                                    saved = true
                                } catch (e: Exception) { /* log wala record chalega */ }
                                try {
                                    val details = if (chosen.isNotEmpty())
                                        "Attendance Admin ${a.str("login_id")} assigned to centre " +
                                            "${centreName(chosen)} [attendance-centre:${a.str("id")}:$chosen]"
                                    else
                                        "Attendance Admin ${a.str("login_id")} centre assignment " +
                                            "removed [attendance-centre:${a.str("id")}:none]"
                                    Mx.insert("activity_log", JSONObject()
                                        .put("admin_login", loginId.ifEmpty { "unknown" })
                                        .put("action", "Attendance Centre Assignment")
                                        .put("details", details))
                                    saved = true
                                } catch (e: Exception) { /* column save ho gaya hoga */ }
                                if (!saved) throw Exception("save failed")
                            }
                        },
                        enabled = chosen != current,
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(
                            if (chosen.isEmpty()) "Remove Allow" else "Allow This Centre",
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
            item { Spacer(Modifier.height(8.dp)) }
        }
    }
}

@Composable
fun AttendanceListSection(state: AppState) {
    val runner = rememberMxRunner()
    var rows by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var tick by remember { mutableStateOf(0) }
    var view by remember { mutableStateOf("Present") }
    var centreId by remember { mutableStateOf("") }
    var search by remember { mutableStateOf("") }
    var remove by remember { mutableStateOf<JSONObject?>(null) }
    LaunchedEffect(tick) {
        loading = true
        rows = try {
            Mx.rows("attendance?select=id,roll_number,student_name,status,centre_id,marked_at,marked_by&order=marked_at.desc&limit=10000")
        } catch (e: Exception) {
            try { Api.attendanceAll() } catch (e2: Exception) { emptyList() }
        }
        loading = false
    }
    val presentRolls = rows.map { it.str("roll_number") }.toSet()
    val studentByRoll = state.students.associateBy { it.str("roll_number") }
    fun centreName(id: String): String =
        state.centres.firstOrNull { it.str("id") == id }?.str("name") ?: ""
    Column(Modifier.fillMaxSize()) {
        MxMessage(runner)
        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            ScanWebButton("Chrome se Scan Attendance",
                "https://bg-scholar-program.vercel.app/admin/scan-attendance")
        }
        Text(
            "Present: ${state.students.count { it.str("roll_number") in presentRolls }}" +
                "  •  Absent: ${state.students.count { it.str("roll_number") !in presentRolls }}" +
                "  •  Total: ${state.students.size}",
            Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            fontWeight = FontWeight.Bold, color = RoyalBlue
        )
        MxChips(listOf("Present", "Absent"), view) { view = it }
        MxCentreChips(state.centres, centreId, allLabel = "All Centres") { centreId = it }
        SearchField(search, { search = it }, "Search name / roll")
        if (loading) { MxLoading(); return@Column }
        LazyColumn(
            Modifier.fillMaxSize().padding(horizontal = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (view == "Present") {
                val list = rows.filter { r ->
                    (centreId.isEmpty() || r.str("centre_id") == centreId ||
                        studentByRoll[r.str("roll_number")]?.str("centre_id") == centreId) &&
                        (search.isBlank() ||
                            r.str("roll_number").contains(search, true) ||
                            (studentByRoll[r.str("roll_number")]?.str("name") ?: r.str("student_name"))
                                .contains(search, true))
                }
                if (list.isEmpty()) item { MxEmpty("No attendance marked yet.") }
                items(list) { r ->
                    val s = studentByRoll[r.str("roll_number")]
                    MxCard {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(s?.str("name")?.ifEmpty { r.str("student_name") }
                                    ?: r.str("student_name").ifEmpty { r.str("roll_number") },
                                    fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                                Text(
                                    "${r.str("roll_number")}  •  ${s?.let { categoryOf(it) } ?: ""}" +
                                        "  •  ${centreName(r.str("centre_id").ifEmpty { s?.str("centre_id") ?: "" })}",
                                    color = Color.Gray, fontSize = 13.sp
                                )
                                Text(
                                    "${mxTime(r.str("marked_at"))}" +
                                        if (r.str("marked_by").isNotEmpty())
                                            "  •  Marked by ${r.str("marked_by")}" else "",
                                    color = Color.Gray, fontSize = 13.sp
                                )
                            }
                            Text("Present", color = Green, fontWeight = FontWeight.ExtraBold)
                        }
                        TextButton(onClick = { remove = r }) {
                            Text("Remove Attendance", color = Red, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            } else {
                val list = state.students.filter { s ->
                    s.str("roll_number") !in presentRolls &&
                        (centreId.isEmpty() || s.str("centre_id") == centreId) &&
                        (search.isBlank() || s.str("name").contains(search, true) ||
                            s.str("roll_number").contains(search, true))
                }
                if (list.isEmpty()) item { MxEmpty("No one is absent — everyone is present!") }
                items(list) { s ->
                    MxCard {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(s.str("name"), fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                                Text("${categoryOf(s)}  •  ${s.str("roll_number")}  •  ${s.str("school_name")}",
                                    color = Color.Gray, fontSize = 13.sp)
                                Text(
                                    "${centreName(s.str("centre_id")).ifEmpty { "Not allotted" }}" +
                                        if (s.str("seat_number").isNotEmpty())
                                            "  •  Seat ${s.str("seat_number")}" else "",
                                    color = Color.Gray, fontSize = 13.sp
                                )
                            }
                            Text("Absent", color = Red, fontWeight = FontWeight.ExtraBold)
                        }
                    }
                }
            }
            item { Spacer(Modifier.height(8.dp)) }
        }
    }
    remove?.let { r ->
        MxConfirm(
            "Remove Attendance",
            "Remove attendance of ${r.str("roll_number")}? Student Absent ho jayega.",
            confirmLabel = "Remove", onClose = { remove = null }
        ) {
            runner.run("Attendance removed", { tick++ }) {
                Api.removeAttendance(r.str("roll_number"))
            }
        }
    }
}

@Composable
fun OmrSheetSection(state: AppState) {
    var search by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize()) {
        MxNote("OMR sheet print / PDF website panel se hoga. Yahan har student ka set aur centre dekho.")
        LazyColumn(
            Modifier.fillMaxSize().padding(horizontal = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                MxCard {
                    Text("OMR Sheets — Category-wise", fontWeight = FontWeight.Bold,
                        color = RoyalBlue, fontSize = 16.sp)
                    Spacer(Modifier.height(6.dp))
                    CATEGORIES.forEach { cat ->
                        val mine = state.students.filter { categoryOf(it) == cat }
                        val sets = listOf("A", "B", "C").joinToString("  •  ") { set ->
                            "Set $set: ${mine.count { mxSetOf(it) == set }}"
                        }
                        DetailRow(cat, "${mine.size} students")
                        Text(sets, color = Color.Gray, fontSize = 13.sp)
                    }
                    DetailRow("Total students", "${state.students.size}")
                    DetailRow("Centre allotted",
                        "${state.students.count { it.str("centre_id").isNotEmpty() }}")
                }
            }
            item {
                MxCard {
                    Text("Centre-wise OMR", fontWeight = FontWeight.Bold,
                        color = RoyalBlue, fontSize = 16.sp)
                    Spacer(Modifier.height(6.dp))
                    if (state.centres.isEmpty()) Text("No centres yet.", color = Color.Gray)
                    state.centres.forEach { c ->
                        DetailRow(c.str("name"),
                            "${state.students.count { it.str("centre_id") == c.str("id") }} sheets")
                    }
                }
            }
            item { SearchField(search, { search = it }, "Search student / roll for OMR set") }
            val list = if (search.isBlank()) emptyList() else state.students.filter {
                it.str("name").contains(search, true) ||
                    it.str("roll_number").contains(search, true)
            }.take(50)
            items(list) { s ->
                MxCard {
                    Text(s.str("name"), fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                    Text("${categoryOf(s)}  •  ${s.str("roll_number")}  •  Set ${mxSetOf(s)}",
                        color = RoyalBlue, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    Text(
                        (state.centres.firstOrNull { it.str("id") == s.str("centre_id") }
                            ?.str("name") ?: "Centre not allotted") +
                            if (s.str("seat_number").isNotEmpty())
                                "  •  Seat ${s.str("seat_number")}" else "",
                        color = Color.Gray, fontSize = 13.sp
                    )
                }
            }
            item { Spacer(Modifier.height(8.dp)) }
        }
    }
}

@Composable
fun PaperPacketsSection(state: AppState) {
    var students by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var extraText by remember { mutableStateOf("2") }
    var centreId by remember { mutableStateOf("") }
    LaunchedEffect(Unit) {
        students = try { mxStudentsFull() } catch (e: Exception) { state.students }
        loading = false
    }
    val extra = (extraText.toIntOrNull() ?: 0).coerceIn(0, 50)
    // Packet = centre + room + shift + category. Extra paper set ke
    // anupaat mein bantta hai (website jaisa), kul Set A+B+C = Total.
    val packets = mxGroups(students, state.settings, state.centres)
        .mapIndexed { index, g ->
            val counts = mutableMapOf("A" to 0, "B" to 0, "C" to 0)
            g.students.forEach { counts[mxSetOf(it)] = (counts[mxSetOf(it)] ?: 0) + 1 }
            if (extra > 0) {
                val total = g.students.size
                val shares = listOf("A", "B", "C").mapIndexed { order, set ->
                    val quota = if (total > 0) extra * (counts[set] ?: 0).toDouble() / total
                        else extra / 3.0
                    Triple(set, order, quota)
                }
                val base = shares.associate { it.first to kotlin.math.floor(it.third).toInt() }
                    .toMutableMap()
                var left = extra - base.values.sum()
                val ranked = shares.sortedWith(
                    compareByDescending<Triple<String, Int, Double>> {
                        it.third - kotlin.math.floor(it.third)
                    }.thenByDescending { counts[it.first] ?: 0 }.thenBy { it.second }
                )
                for (sh in ranked) { if (left <= 0) break; base[sh.first] = (base[sh.first] ?: 0) + 1; left-- }
                base.forEach { (set, n) -> counts[set] = (counts[set] ?: 0) + n }
            }
            MxPacket(g, index + 1, counts)
        }
        .filter { centreId.isEmpty() || it.group.centreId == centreId }
    Column(Modifier.fillMaxSize()) {
        MxNote("Packet list print website panel se hoga. Yahan packet-wise paper ginti dekho.")
        if (loading) { MxLoading(); return@Column }
        val unallotted = students.count { it.str("centre_id").isEmpty() }
        if (unallotted > 0)
            Text("$unallotted students have no centre allotted — unke paper is list mein nahi hain.",
                Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                color = Red, fontWeight = FontWeight.Bold)
        Row(
            Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OutlinedTextField(
                extraText, { extraText = it.filter { c -> c.isDigit() }.take(2) },
                label = { Text("Extra papers / packet") }, singleLine = true,
                modifier = Modifier.width(180.dp)
            )
            Column {
                Text("Packets: ${packets.size}", fontWeight = FontWeight.Bold, color = RoyalBlue)
                Text("Total papers: ${packets.sumOf { it.group.students.size + extra }}",
                    fontWeight = FontWeight.Bold, color = RoyalBlue)
            }
        }
        MxCentreChips(state.centres, centreId, allLabel = "All Centres") { centreId = it }
        if (packets.isEmpty()) MxEmpty("No packet to make. Pehle centre/room allot karo.")
        LazyColumn(
            Modifier.fillMaxSize().padding(horizontal = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(packets) { p ->
                MxCard {
                    Text("Packet ${p.no} — ${p.group.centreName}",
                        fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                    Text(
                        "${p.group.room.ifEmpty { "All rooms" }}  •  Shift ${p.group.shift}" +
                            "  •  ${p.group.category}",
                        color = Color.Gray, fontSize = 13.sp
                    )
                    Text(
                        "Set A: ${p.sets["A"]}  •  Set B: ${p.sets["B"]}  •  Set C: ${p.sets["C"]}" +
                            "  •  Students: ${p.group.students.size}  •  Extra: $extra",
                        fontSize = 14.sp
                    )
                    Text("Total Papers: ${p.group.students.size + extra}",
                        color = RoyalBlue, fontWeight = FontWeight.ExtraBold)
                }
            }
            item { Spacer(Modifier.height(8.dp)) }
        }
    }
}

@Composable
fun RoomDutySection(state: AppState, loginId: String) {
    val runner = rememberMxRunner()
    var data by remember { mutableStateOf<OpsData?>(null) }
    var loading by remember { mutableStateOf(true) }
    var tick by remember { mutableStateOf(0) }
    var showAdd by remember { mutableStateOf(false) }
    var delete by remember { mutableStateOf<JSONObject?>(null) }
    var centreId by remember { mutableStateOf("") }
    LaunchedEffect(tick) {
        loading = true
        data = try { loadOps("duty_assignments", "Room Duty Assigned") }
            catch (e: Exception) { OpsData(emptyList(), false) }
        loading = false
    }
    val year = mxExamYear(state)
    val duties = (data?.records ?: emptyList())
        .filter { it.optInt("exam_year", 0) == 0 || it.optInt("exam_year", 0) == year }
        .sortedWith(compareBy(
            { it.str("centre_name") }, { it.optInt("shift", 1) },
            { it.str("room_number") }, { it.str("staff_name") }
        ))
    // Students wale room/shift jahan invigilator duty nahi lagi.
    val covering = setOf("room invigilator", "centre superintendent", "assistant superintendent")
    val roomsWithout = run {
        val seen = linkedMapOf<String, MxGroup>()
        val counts = mutableMapOf<String, Int>()
        for (g in mxGroups(state.students, state.settings, state.centres)) {
            val examDate = state.settings
                ?.str("exam_date_class_${SUFFIX[g.category]}")?.take(10) ?: ""
            val key = "${g.centreId}|${mxRoomKey(g.room)}|${g.shift}|$examDate"
            if (key !in seen) seen[key] = g
            counts[key] = (counts[key] ?: 0) + g.students.size
        }
        seen.entries.filter { (key, g) ->
            val examDate = key.substringAfterLast("|")
            duties.none { d ->
                d.str("centre_id") == g.centreId &&
                    d.optInt("shift", 1) == g.shift &&
                    d.str("duty_role").lowercase() in covering &&
                    (d.str("duty_date").take(10).isEmpty() || examDate.isEmpty() ||
                        d.str("duty_date").take(10) == examDate) &&
                    (d.str("room_number").isBlank() ||
                        mxRoomKey(d.str("room_number")) == mxRoomKey(g.room))
            }
        }.map { (key, g) -> g to (counts[key] ?: 0) }
    }
    Column(Modifier.fillMaxSize()) {
        MxMessage(runner)
        MxAddButton("Add Room Duty") { showAdd = true }
        MxNote("Duty list print website panel se hoga.")
        if (data?.fallback == true)
            MxNote("Note: duty record abhi Work Record mein save ho rahe hain — hisaab sahi chalega.")
        if (loading) { MxLoading(); return@Column }
        MxCentreChips(state.centres, centreId, allLabel = "All Centres") { centreId = it }
        LazyColumn(
            Modifier.fillMaxSize().padding(horizontal = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (roomsWithout.isNotEmpty()) item {
                MxCard {
                    Text("Rooms without duty: ${roomsWithout.size}",
                        fontWeight = FontWeight.Bold, color = Red, fontSize = 16.sp)
                    Spacer(Modifier.height(4.dp))
                    roomsWithout.take(20).forEach { (g, n) ->
                        Text("• ${g.centreName} — ${g.room.ifEmpty { "All rooms" }}," +
                            " Shift ${g.shift} ($n students)",
                            color = Red, fontSize = 13.sp)
                    }
                    if (roomsWithout.size > 20)
                        Text("…aur ${roomsWithout.size - 20} room", color = Red, fontSize = 13.sp)
                }
            }
            val list = duties.filter { centreId.isEmpty() || it.str("centre_id") == centreId }
            if (list.isEmpty()) item { MxEmpty("No duty assigned yet.") }
            items(list) { d ->
                MxCard {
                    Text(d.str("staff_name"), fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                    Text(
                        "${d.str("duty_role")}  •  ${d.str("centre_name")}" +
                            "  •  ${d.str("room_number").ifEmpty { "All rooms" }}" +
                            "  •  Shift ${d.optInt("shift", 1)}",
                        color = Color.Gray, fontSize = 13.sp
                    )
                    val extra = listOf(
                        d.str("staff_mobile"),
                        if (d.str("duty_date").isNotEmpty()) mxDate(d.str("duty_date")) else "",
                        d.str("note")
                    ).filter { it.isNotEmpty() }.joinToString("  •  ")
                    if (extra.isNotEmpty()) Text(extra, color = Color.Gray, fontSize = 13.sp)
                    MxEditDeleteRow(null) { delete = d }
                }
            }
            item { Spacer(Modifier.height(8.dp)) }
        }
    }
    if (showAdd) {
        var name by remember { mutableStateOf("") }
        var mobile by remember { mutableStateOf("") }
        var role by remember { mutableStateOf("Room Invigilator") }
        var centre by remember { mutableStateOf(state.centres.firstOrNull()?.str("id") ?: "") }
        var room by remember { mutableStateOf("") }
        var shift by remember { mutableStateOf("1") }
        var date by remember { mutableStateOf("") }
        var note by remember { mutableStateOf("") }
        var err by remember { mutableStateOf("") }
        MxFormDialog("Add Room Duty", "Save Duty", err, { showAdd = false }, onSave = {
            val digits = mobile.filter { it.isDigit() }
                .let { if (it.length == 12 && it.startsWith("91")) it.drop(2) else it }
            when {
                name.isBlank() -> err = "Staff name likho."
                centre.isEmpty() -> err = "Centre chuno."
                mobile.isNotBlank() && digits.length != 10 ->
                    err = "Mobile 10 digit ka likho, ya khaali chhodo."
                date.isNotBlank() && !Regex("\\d{4}-\\d{2}-\\d{2}").matches(date.trim()) ->
                    err = "Date is format mein: 2027-03-20"
                else -> {
                    runner.run("Duty saved", { tick++ }) {
                        addOps("duty_assignments", "Room Duty Assigned", loginId, JSONObject()
                            .put("staff_name", name.trim())
                            .put("staff_mobile", if (mobile.isBlank()) JSONObject.NULL else mobile.trim())
                            .put("duty_role", role)
                            .put("centre_id", centre)
                            .put("centre_name",
                                state.centres.firstOrNull { it.str("id") == centre }?.str("name") ?: "")
                            .put("room_number", if (room.isBlank()) JSONObject.NULL else room.trim())
                            .put("shift", shift.toIntOrNull() ?: 1)
                            .put("duty_date", if (date.isBlank()) JSONObject.NULL else date.trim())
                            .put("note", if (note.isBlank()) JSONObject.NULL else note.trim())
                            .put("exam_year", year)
                            .put("created_by", if (loginId.isEmpty()) JSONObject.NULL else loginId),
                            data?.fallback ?: false)
                    }
                    showAdd = false
                }
            }
        }) {
            MxField("Staff Name *", name, { name = it })
            MxField("Staff Mobile", mobile, { mobile = it })
            Text("Duty Role", fontWeight = FontWeight.Bold)
            MxChips(listOf(
                "Room Invigilator", "Centre Superintendent", "Assistant Superintendent",
                "Attendance Duty", "OMR Collection Duty", "Peon / Helper", "Other"
            ), role) { role = it }
            Text("Exam Centre *", fontWeight = FontWeight.Bold)
            MxCentreChips(state.centres, centre) { centre = it }
            MxField("Room (empty = whole centre)", room, { room = it })
            Text("Shift", fontWeight = FontWeight.Bold)
            MxChips(listOf("1", "2", "3"), shift) { shift = it }
            MxField("Duty Date (YYYY-MM-DD, optional)", date, { date = it })
            MxField("Note", note, { note = it })
        }
    }
    delete?.let { d ->
        MxConfirm("Remove Duty",
            "Remove duty of ${d.str("staff_name")} (${d.str("centre_name")}, Shift ${d.optInt("shift", 1)})?",
            confirmLabel = "Remove", onClose = { delete = null }) {
            runner.run("Duty removed", { tick++ }) {
                removeOps("duty_assignments", "Room Duty Assigned", loginId, d,
                    data?.fallback ?: false)
            }
        }
    }
}

@Composable
fun ExamDayStatusSection(state: AppState) {
    var presentRolls by remember { mutableStateOf<Set<String>>(emptySet()) }
    var loading by remember { mutableStateOf(true) }
    var tick by remember { mutableStateOf(0) }
    LaunchedEffect(tick) {
        loading = true
        presentRolls = try {
            Api.attendanceAll().map { it.str("roll_number") }.toSet()
        } catch (e: Exception) { emptySet() }
        loading = false
    }
    val allotted = state.students.filter { it.str("centre_id").isNotEmpty() }
    val present = allotted.count { it.str("roll_number") in presentRolls }
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(Modifier.weight(1f)) {
                ScanWebButton("Chrome se Scan Attendance",
                    "https://bg-scholar-program.vercel.app/admin/scan-attendance")
            }
            IconButton(onClick = { tick++ }) {
                Icon(Icons.Filled.Refresh, "Refresh", tint = RoyalBlue)
            }
        }
        if (loading) { MxLoading(); return@Column }
        LazyColumn(
            Modifier.fillMaxSize().padding(horizontal = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    StatCard("Allotted", "${allotted.size}", RoyalBlue, Modifier.weight(1f))
                    StatCard("Present", "$present", Green, Modifier.weight(1f))
                    StatCard("Absent / Left", "${allotted.size - present}", Red, Modifier.weight(1f))
                }
            }
            item {
                MxCard {
                    val pct = if (allotted.isEmpty()) 0 else present * 100 / allotted.size
                    Text("Total Attendance: $pct%", fontWeight = FontWeight.ExtraBold,
                        color = RoyalBlue, fontSize = 18.sp)
                    Spacer(Modifier.height(8.dp))
                    LinearProgressIndicator(
                        progress = { if (allotted.isEmpty()) 0f else present.toFloat() / allotted.size },
                        modifier = Modifier.fillMaxWidth().height(10.dp),
                        color = Green
                    )
                    val unallotted = state.students.size - allotted.size
                    if (unallotted > 0) {
                        Spacer(Modifier.height(8.dp))
                        Text("$unallotted students not allotted — Centres & Seats se allot karo.",
                            color = Red, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    }
                }
            }
            if (state.centres.isEmpty()) item { MxEmpty("No centre yet.") }
            items(state.centres) { c ->
                val mine = allotted.filter { it.str("centre_id") == c.str("id") }
                val p = mine.count { it.str("roll_number") in presentRolls }
                MxCard {
                    Text(c.str("name"), fontWeight = FontWeight.Bold, color = RoyalBlue,
                        fontSize = 16.sp)
                    if (c.str("address").isNotEmpty())
                        Text(c.str("address"), color = Color.Gray, fontSize = 13.sp)
                    DetailRow("Allotted", "${mine.size} / ${c.optInt("capacity", 0)} capacity")
                    DetailRow("Present", "$p")
                    DetailRow("Absent / Left", "${mine.size - p}")
                    DetailRow("Attendance",
                        "${if (mine.isEmpty()) 0 else p * 100 / mine.size}%")
                    Spacer(Modifier.height(6.dp))
                    LinearProgressIndicator(
                        progress = { if (mine.isEmpty()) 0f else p.toFloat() / mine.size },
                        modifier = Modifier.fillMaxWidth().height(8.dp),
                        color = Green
                    )
                }
            }
            item { Spacer(Modifier.height(8.dp)) }
        }
    }
}

@Composable
fun OmrBundleSection(state: AppState, loginId: String) {
    val runner = rememberMxRunner()
    var data by remember { mutableStateOf<OpsData?>(null) }
    var presentRolls by remember { mutableStateOf<Set<String>>(emptySet()) }
    var loading by remember { mutableStateOf(true) }
    var tick by remember { mutableStateOf(0) }
    var showAdd by remember { mutableStateOf(false) }
    var delete by remember { mutableStateOf<JSONObject?>(null) }
    LaunchedEffect(tick) {
        loading = true
        data = try { loadOps("omr_bundles", "OMR Bundle Received") }
            catch (e: Exception) { OpsData(emptyList(), false) }
        presentRolls = try {
            Api.attendanceAll().map { it.str("roll_number") }.toSet()
        } catch (e: Exception) { emptySet() }
        loading = false
    }
    val year = mxExamYear(state)
    val bundles = (data?.records ?: emptyList())
        .filter { it.optInt("exam_year", 0) == 0 || it.optInt("exam_year", 0) == year }
    val checkedRolls = state.results.map { it.str("roll_number") }.toSet()
    val received = bundles.sumOf { it.optInt("sheet_count", 0) }
    Column(Modifier.fillMaxSize()) {
        MxMessage(runner)
        MxAddButton("Add OMR Bundle") { showAdd = true }
        if (data?.fallback == true)
            MxNote("Note: bundle record abhi Work Record mein save ho rahe hain — hisaab sahi chalega.")
        if (loading) { MxLoading(); return@Column }
        LazyColumn(
            Modifier.fillMaxSize().padding(horizontal = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    StatCard("Present (OMR expected)",
                        "${state.students.count { it.str("roll_number") in presentRolls }}",
                        RoyalBlue, Modifier.weight(1f))
                    StatCard("Received", "$received", BrightBlue, Modifier.weight(1f))
                    StatCard("Checked",
                        "${state.students.count { it.str("roll_number") in checkedRolls }}",
                        Green, Modifier.weight(1f))
                }
            }
            item {
                Text("Centre / Room / Shift / Category hisaab",
                    fontWeight = FontWeight.Bold, color = RoyalBlue, fontSize = 16.sp)
            }
            val groups = mxGroups(state.students, state.settings, state.centres)
            if (groups.isEmpty() && bundles.isEmpty())
                item { MxEmpty("No bundle yet. Pehle centre allot karo, phir bundle add karo.") }
            items(groups) { g ->
                val got = bundles.filter { b ->
                    b.str("centre_id") == g.centreId &&
                        mxRoomKey(b.str("room_number")) == mxRoomKey(g.room) &&
                        b.optInt("shift", 1) == g.shift &&
                        b.str("category") == g.category
                }.sumOf { it.optInt("sheet_count", 0) }
                val present = g.students.count { it.str("roll_number") in presentRolls }
                val checked = g.students.count { it.str("roll_number") in checkedRolls }
                MxCard {
                    Text("${g.centreName} — ${g.room.ifEmpty { "All rooms" }}",
                        fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                    Text("Shift ${g.shift}  •  ${g.category}",
                        color = Color.Gray, fontSize = 13.sp)
                    Text(
                        "Allotted: ${g.students.size}  •  Present: $present" +
                            "  •  Received: $got  •  Checked: $checked" +
                            "  •  Left to check: ${got - checked}",
                        fontSize = 14.sp
                    )
                    val warn = when {
                        checked > got -> "Checked is more than received — bundle entry missing hai."
                        got > present && present > 0 ->
                            "Received is more than present — attendance / bundle count check karo."
                        got > 0 && present == 0 -> "Is group ki attendance abhi nahi lagi."
                        else -> ""
                    }
                    if (warn.isNotEmpty())
                        Text(warn, color = Red, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                }
            }
            item {
                Text("Bundle Entries (${bundles.size})", fontWeight = FontWeight.Bold,
                    color = RoyalBlue, fontSize = 16.sp)
            }
            if (bundles.isEmpty()) item { MxEmpty("No bundle entry yet.") }
            items(bundles) { b ->
                MxCard {
                    Text("${b.optInt("sheet_count", 0)} sheets — ${b.str("centre_name")}",
                        fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                    Text(
                        "${b.str("room_number").ifEmpty { "All rooms" }}  •  Shift ${b.optInt("shift", 1)}" +
                            "  •  ${b.str("category")}" +
                            if (b.str("bundle_label").isNotEmpty())
                                "  •  Bundle ${b.str("bundle_label")}" else "",
                        color = Color.Gray, fontSize = 13.sp
                    )
                    val extra = listOf(
                        if (b.str("received_date").isNotEmpty())
                            mxDate(b.str("received_date")) else "",
                        b.str("received_from"), b.str("note")
                    ).filter { it.isNotEmpty() }.joinToString("  •  ")
                    if (extra.isNotEmpty()) Text(extra, color = Color.Gray, fontSize = 13.sp)
                    MxEditDeleteRow(null) { delete = b }
                }
            }
            item { Spacer(Modifier.height(8.dp)) }
        }
    }
    if (showAdd) {
        var centre by remember { mutableStateOf(state.centres.firstOrNull()?.str("id") ?: "") }
        var room by remember { mutableStateOf("") }
        var shift by remember { mutableStateOf("1") }
        var cat by remember { mutableStateOf("Class 6-8") }
        var label by remember { mutableStateOf("") }
        var count by remember { mutableStateOf("") }
        var from by remember { mutableStateOf("") }
        var err by remember { mutableStateOf("") }
        MxFormDialog("Add OMR Bundle", "Save Bundle", err, { showAdd = false }, onSave = {
            val n = count.trim().toIntOrNull()
            when {
                centre.isEmpty() -> err = "Centre chuno."
                n == null || n < 1 -> err = "Bundle mein kitni sheet hain, poora number likho."
                else -> {
                    runner.run("Bundle saved", { tick++ }) {
                        addOps("omr_bundles", "OMR Bundle Received", loginId, JSONObject()
                            .put("centre_id", centre)
                            .put("centre_name",
                                state.centres.firstOrNull { it.str("id") == centre }?.str("name") ?: "")
                            .put("room_number", if (room.isBlank()) JSONObject.NULL else room.trim())
                            .put("shift", shift.toIntOrNull() ?: 1)
                            .put("category", cat)
                            .put("bundle_label", if (label.isBlank()) JSONObject.NULL else label.trim())
                            .put("sheet_count", n)
                            .put("received_date", mxToday())
                            .put("received_from", if (from.isBlank()) JSONObject.NULL else from.trim())
                            .put("exam_year", year)
                            .put("created_by", if (loginId.isEmpty()) JSONObject.NULL else loginId),
                            data?.fallback ?: false)
                    }
                    showAdd = false
                }
            }
        }) {
            Text("Exam Centre *", fontWeight = FontWeight.Bold)
            MxCentreChips(state.centres, centre) { centre = it }
            MxField("Room (empty = whole centre)", room, { room = it })
            Text("Shift", fontWeight = FontWeight.Bold)
            MxChips(listOf("1", "2", "3"), shift) { shift = it }
            Text("Category", fontWeight = FontWeight.Bold)
            MxChips(CATEGORIES, cat) { cat = it }
            MxField("Bundle Label / Number", label, { label = it })
            MxField("Sheets in Bundle *", count, { count = it })
            MxField("Received From", from, { from = it })
        }
    }
    delete?.let { b ->
        MxConfirm("Delete Bundle Entry",
            "Delete this bundle entry? ${b.optInt("sheet_count", 0)} sheets — ${b.str("centre_name")}",
            onClose = { delete = null }) {
            runner.run("Bundle entry deleted", { tick++ }) {
                removeOps("omr_bundles", "OMR Bundle Received", loginId, b,
                    data?.fallback ?: false)
            }
        }
    }
}

// ================= 3. Result =================

@Composable
fun ObjectionsSection() {
    val runner = rememberMxRunner()
    var rows by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var students by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var tick by remember { mutableStateOf(0) }
    var filter by remember { mutableStateOf("All") }
    var accept by remember { mutableStateOf<JSONObject?>(null) }
    LaunchedEffect(tick) {
        loading = true
        rows = try {
            Mx.rows("answer_challenges?select=id,roll_number,mobile,class_group,set_code,question_no,claimed_answer,message,status,created_at&order=created_at.desc&limit=1000")
        } catch (e: Exception) { emptyList() }
        students = try { Api.students() } catch (e: Exception) { emptyList() }
        loading = false
    }
    fun statusOf(r: JSONObject): String = r.str("status").ifEmpty { "pending" }
    fun setStatus(r: JSONObject, status: String) {
        runner.run("Objection ${status.replaceFirstChar { it.uppercase() }}", { tick++ }) {
            Mx.patch("answer_challenges", r.str("id"), JSONObject().put("status", status))
        }
    }
    val pending = rows.count { statusOf(it) == "pending" }
    val accepted = rows.count { statusOf(it) == "accepted" }
    Column(Modifier.fillMaxSize()) {
        MxMessage(runner)
        Text(
            "Objections: ${rows.size}  •  Pending: $pending  •  Accepted: $accepted",
            Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
            fontWeight = FontWeight.Bold, color = RoyalBlue
        )
        if (accepted > 0)
            MxNote("$accepted objection(s) accepted. Answer Key theek karke OMR dobara check karo.")
        MxChips(listOf("All", "Pending", "Accepted", "Rejected"), filter) { filter = it }
        if (loading) { MxLoading(); return@Column }
        val list = rows.filter { filter == "All" || statusOf(it) == filter.lowercase() }
        if (list.isEmpty()) MxEmpty("No objections.")
        LazyColumn(
            Modifier.fillMaxSize().padding(horizontal = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(list) { r ->
                val s = students.firstOrNull { it.str("roll_number") == r.str("roll_number") }
                MxCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(s?.str("name")?.ifEmpty { r.str("roll_number") }
                                ?: r.str("roll_number"),
                                fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                            Text(
                                "${r.str("roll_number")}  •  ${r.str("class_group")}" +
                                    "  •  Set ${r.str("set_code").uppercase()}" +
                                    "  •  Q${r.str("question_no")}" +
                                    "  •  Student answer: ${r.str("claimed_answer")}",
                                color = Color.Gray, fontSize = 13.sp
                            )
                            if (r.str("message").isNotEmpty())
                                Text(r.str("message"), fontSize = 14.sp)
                            Text(
                                listOf(r.str("mobile"), mxDate(r.str("created_at")))
                                    .filter { it.isNotEmpty() }.joinToString("  •  "),
                                color = Color.Gray, fontSize = 13.sp
                            )
                        }
                        Text(
                            statusOf(r).replaceFirstChar { it.uppercase() },
                            color = when (statusOf(r)) {
                                "accepted" -> Green; "rejected" -> Red; else -> RoyalBlue
                            },
                            fontWeight = FontWeight.ExtraBold
                        )
                    }
                    MxChips(listOf("Pending", "Accepted", "Rejected"),
                        statusOf(r).replaceFirstChar { it.uppercase() }) { pick ->
                        val st = pick.lowercase()
                        if (st == "accepted" && statusOf(r) != "accepted") accept = r
                        else if (st != statusOf(r)) setStatus(r, st)
                    }
                }
            }
            item { Spacer(Modifier.height(8.dp)) }
        }
    }
    accept?.let { r ->
        MxConfirm(
            "Accept Objection",
            "Accept objection for Roll ${r.str("roll_number")} (Q${r.str("question_no")})? " +
                "Phir Answer Key theek karke OMR dobara check karna hoga.",
            confirmLabel = "Accept", onClose = { accept = null }
        ) { setStatus(r, "accepted") }
    }
}

// Category mein rank (barabar marks = barabar rank).
private fun mxRanks(
    state: AppState, category: String
): List<Triple<Int, JSONObject, JSONObject?>> {
    val studentByRoll = state.students.associateBy { it.str("roll_number") }
    val mine = state.results
        .filter { r ->
            val s = studentByRoll[r.str("roll_number")]
            s != null && categoryOf(s) == category
        }
        .sortedByDescending { it.optDouble("marks", 0.0) }
    var rank = 0
    var prevMarks = Double.NaN
    return mine.mapIndexed { i, r ->
        val marks = r.optDouble("marks", 0.0)
        if (marks != prevMarks) { rank = i + 1; prevMarks = marks }
        Triple(rank, r, studentByRoll[r.str("roll_number")])
    }
}

@Composable
fun MeritToppersSection(state: AppState) {
    val runner = rememberMxRunner()
    var cat by remember { mutableStateOf(CATEGORIES[0]) }
    var toppers by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var tick by remember { mutableStateOf(0) }
    var showAdd by remember { mutableStateOf(false) }
    var edit by remember { mutableStateOf<JSONObject?>(null) }
    var delete by remember { mutableStateOf<JSONObject?>(null) }
    LaunchedEffect(tick) {
        loading = true
        toppers = try {
            Mx.rows("toppers?select=id,name,class,school_name,rank_label,marks,year,sort_order,created_at&order=sort_order.asc&order=created_at.desc&limit=500")
        } catch (e: Exception) { emptyList() }
        loading = false
    }
    Column(Modifier.fillMaxSize()) {
        MxMessage(runner)
        MxChips(CATEGORIES, cat) { cat = it }
        LazyColumn(
            Modifier.fillMaxSize().padding(horizontal = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                Text("Merit List — $cat", fontWeight = FontWeight.Bold,
                    color = RoyalBlue, fontSize = 16.sp)
            }
            val ranks = mxRanks(state, cat)
            if (ranks.isEmpty()) item { MxEmpty("No results yet for $cat.") }
            items(ranks.take(20)) { (rank, r, s) ->
                MxCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("$rank", fontWeight = FontWeight.ExtraBold, color = BrightBlue,
                            fontSize = 18.sp, modifier = Modifier.width(40.dp))
                        Column(Modifier.weight(1f)) {
                            Text(s?.str("name") ?: r.str("roll_number"),
                                fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                            Text("${r.str("roll_number")}  •  ${s?.str("school_name") ?: ""}",
                                color = Color.Gray, fontSize = 13.sp)
                        }
                        Text("${fmtNum(r.optDouble("marks", 0.0))} / ${r.optInt("total_marks", 0)}",
                            fontWeight = FontWeight.ExtraBold, color = RoyalBlue)
                    }
                }
            }
            if (ranks.size > 20) item {
                Text("Top 20 dikh rahe hain — kul ${ranks.size} students.",
                    color = Color.Gray, fontSize = 13.sp)
            }
            item {
                Spacer(Modifier.height(6.dp))
                Text("Toppers Gallery (website par dikhta hai)", fontWeight = FontWeight.Bold,
                    color = RoyalBlue, fontSize = 16.sp)
                MxNote("Topper photo upload website panel se hoga.")
            }
            item { MxAddButton("Add Topper") { showAdd = true } }
            if (loading) item { MxLoading() }
            if (!loading && toppers.isEmpty()) item { MxEmpty("No toppers yet.") }
            items(toppers) { t ->
                MxCard {
                    Text(t.str("name"), fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                    Text(
                        listOf(t.str("rank_label"), t.str("class"), t.str("school_name"))
                            .filter { it.isNotEmpty() }.joinToString("  •  "),
                        color = Color.Gray, fontSize = 13.sp
                    )
                    Text(
                        listOf(
                            if (!t.isNull("marks")) "Marks: ${fmtNum(t.optDouble("marks", 0.0))}" else "",
                            if (!t.isNull("year")) "Year: ${t.optInt("year", 0)}" else ""
                        ).filter { it.isNotEmpty() }.joinToString("  •  "),
                        color = Color.Gray, fontSize = 13.sp
                    )
                    MxEditDeleteRow({ edit = t }) { delete = t }
                }
            }
            item { Spacer(Modifier.height(8.dp)) }
        }
    }
    if (showAdd) TopperDialog(null, { showAdd = false }) { payload ->
        runner.run("Topper added", { tick++ }) { Mx.insert("toppers", payload) }
        showAdd = false
    }
    edit?.let { t ->
        TopperDialog(t, { edit = null }) { payload ->
            runner.run("Topper saved", { tick++ }) { Mx.patch("toppers", t.str("id"), payload) }
            edit = null
        }
    }
    delete?.let { t ->
        MxConfirm("Delete Topper", "Delete topper \"${t.str("name")}\"?",
            onClose = { delete = null }) {
            runner.run("Topper deleted", { tick++ }) { Mx.delete("toppers", t.str("id")) }
        }
    }
}

@Composable
private fun TopperDialog(
    existing: JSONObject?, onClose: () -> Unit, onSave: (JSONObject) -> Unit
) {
    var name by remember { mutableStateOf(existing?.str("name") ?: "") }
    var cls by remember { mutableStateOf(existing?.str("class") ?: "") }
    var school by remember { mutableStateOf(existing?.str("school_name") ?: "") }
    var rank by remember { mutableStateOf(existing?.str("rank_label") ?: "") }
    var marks by remember {
        mutableStateOf(
            if (existing != null && !existing.isNull("marks"))
                fmtNum(existing.optDouble("marks", 0.0)) else ""
        )
    }
    var year by remember {
        mutableStateOf(
            if (existing != null && !existing.isNull("year"))
                existing.optInt("year", 0).toString() else ""
        )
    }
    var order by remember { mutableStateOf(existing?.optInt("sort_order", 0)?.toString() ?: "0") }
    var err by remember { mutableStateOf("") }
    MxFormDialog(
        if (existing == null) "Add Topper" else "Edit Topper",
        "Save Topper", err, onClose,
        onSave = {
            if (name.isBlank()) err = "Topper ka naam likho."
            else onSave(JSONObject()
                .put("name", name.trim())
                .put("class", if (cls.isBlank()) JSONObject.NULL else cls.trim())
                .put("school_name", if (school.isBlank()) JSONObject.NULL else school.trim())
                .put("rank_label", if (rank.isBlank()) JSONObject.NULL else rank.trim())
                .put("marks", marks.trim().toDoubleOrNull() ?: JSONObject.NULL)
                .put("year", year.trim().toIntOrNull() ?: JSONObject.NULL)
                .put("sort_order", order.trim().toIntOrNull() ?: 0))
        }
    ) {
        MxField("Name *", name, { name = it })
        MxField("Class", cls, { cls = it })
        MxField("School Name", school, { school = it })
        MxField("Rank (1st Rank)", rank, { rank = it })
        MxField("Marks", marks, { marks = it })
        MxField("Year", year, { year = it })
        MxField("Order (smaller shows first)", order, { order = it })
    }
}

private fun mxMaskDetail(detail: String): String {
    if (detail.isBlank()) return ""
    return Regex("\\d[\\d\\s-]{7,}\\d").replace(detail) { m ->
        val digits = m.value.filter { it.isDigit() }
        if (digits.length >= 9) "****${digits.takeLast(4)}" else m.value
    }
}

@Composable
fun PrizePaymentsSection(state: AppState, loginId: String) {
    val runner = rememberMxRunner()
    var data by remember { mutableStateOf<OpsData?>(null) }
    var loading by remember { mutableStateOf(true) }
    var tick by remember { mutableStateOf(0) }
    var showAdd by remember { mutableStateOf(false) }
    var delete by remember { mutableStateOf<JSONObject?>(null) }
    var markPaid by remember { mutableStateOf<JSONObject?>(null) }
    var filter by remember { mutableStateOf("All") }
    LaunchedEffect(tick) {
        loading = true
        data = try { loadOps("prize_payments", "Prize Payment Recorded") }
            catch (e: Exception) { OpsData(emptyList(), false) }
        loading = false
    }
    val year = mxExamYear(state)
    val payments = (data?.records ?: emptyList())
        .filter { it.optInt("exam_year", 0) == 0 || it.optInt("exam_year", 0) == year }
    fun statusOf(p: JSONObject): String = p.str("status").ifEmpty { "paid" }
    val paidList = payments.filter { statusOf(it) == "paid" }
    val pendingList = payments.filter { statusOf(it) == "pending" }
    Column(Modifier.fillMaxSize()) {
        MxMessage(runner)
        MxAddButton("Add Prize Payment") { showAdd = true }
        MxNote("Prize receipt print website panel se hoga.")
        if (data?.fallback == true)
            MxNote("Note: prize record abhi Work Record mein save ho rahe hain — hisaab sahi chalega.")
        if (loading) { MxLoading(); return@Column }
        Row(
            Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            StatCard("Prize Given", mxRs(paidList.sumOf { it.optDouble("amount", 0.0) }),
                Green, Modifier.weight(1f))
            StatCard("Pending", mxRs(pendingList.sumOf { it.optDouble("amount", 0.0) }),
                Red, Modifier.weight(1f))
        }
        Text(
            "Students given prize: ${paidList.map { it.str("roll_number") }.toSet().size}" +
                "  •  Pending entries: ${pendingList.size}",
            Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            fontWeight = FontWeight.Bold, color = RoyalBlue
        )
        MxChips(listOf("All", "Paid", "Pending"), filter) { filter = it }
        val list = payments.filter { filter == "All" || statusOf(it) == filter.lowercase() }
        if (list.isEmpty()) MxEmpty("No prize payment yet.")
        LazyColumn(
            Modifier.fillMaxSize().padding(horizontal = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(list) { p ->
                MxCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(p.str("student_name").ifEmpty { p.str("roll_number") },
                                fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                            Text(
                                "${p.str("roll_number")}  •  ${p.str("category")}" +
                                    if (p.str("prize_title").isNotEmpty())
                                        "  •  ${p.str("prize_title")}" else "",
                                color = Color.Gray, fontSize = 13.sp
                            )
                            Text(
                                listOf(
                                    p.str("payment_mode"),
                                    mxMaskDetail(p.str("payment_detail")),
                                    if (p.str("paid_date").isNotEmpty())
                                        mxDate(p.str("paid_date")) else ""
                                ).filter { it.isNotEmpty() }.joinToString("  •  "),
                                color = Color.Gray, fontSize = 13.sp
                            )
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(mxRs(p.optDouble("amount", 0.0)),
                                fontWeight = FontWeight.ExtraBold, color = RoyalBlue)
                            Text(
                                if (statusOf(p) == "paid") "Paid" else "Pending",
                                color = if (statusOf(p) == "paid") Green else Red,
                                fontWeight = FontWeight.ExtraBold, fontSize = 13.sp
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (statusOf(p) == "pending")
                            TextButton(onClick = { markPaid = p }) {
                                Text("Mark Paid", color = Green, fontWeight = FontWeight.Bold)
                            }
                        TextButton(onClick = { delete = p }) {
                            Icon(Icons.Filled.Delete, null, Modifier.size(18.dp), tint = Red)
                            Spacer(Modifier.width(4.dp)); Text("Delete", color = Red)
                        }
                    }
                }
            }
            item { Spacer(Modifier.height(8.dp)) }
        }
    }
    if (showAdd) {
        var pick by remember { mutableStateOf("") }
        var picked by remember { mutableStateOf<JSONObject?>(null) }
        var title by remember { mutableStateOf("") }
        var amount by remember { mutableStateOf("") }
        var mode by remember { mutableStateOf("Bank Transfer") }
        var detail by remember { mutableStateOf("") }
        var txn by remember { mutableStateOf("") }
        var status by remember { mutableStateOf("Paid") }
        var err by remember { mutableStateOf("") }
        MxFormDialog("Add Prize Payment", "Save Prize", err, { showAdd = false }, onSave = {
            val amt = amount.trim().toIntOrNull()
            when {
                picked == null -> err = "Student chuno — naam/roll likhkar list se tap karo."
                amt == null || amt <= 0 -> err = "Prize amount poore rupaye mein likho."
                else -> {
                    val s = picked!!
                    runner.run("Prize saved", { tick++ }) {
                        addOps("prize_payments", "Prize Payment Recorded", loginId, JSONObject()
                            .put("roll_number", s.str("roll_number"))
                            .put("student_name", s.str("name"))
                            .put("student_class",
                                if (s.str("class").isEmpty()) JSONObject.NULL else s.str("class"))
                            .put("school_name",
                                if (s.str("school_name").isEmpty()) JSONObject.NULL
                                else s.str("school_name"))
                            .put("category", categoryOf(s))
                            .put("prize_title",
                                if (title.isBlank()) JSONObject.NULL else title.trim())
                            .put("amount", amt)
                            .put("payment_mode", mode)
                            .put("payment_detail",
                                if (detail.isBlank()) JSONObject.NULL else detail.trim())
                            .put("transaction_id",
                                if (txn.isBlank()) JSONObject.NULL else txn.trim())
                            .put("status", status.lowercase())
                            .put("paid_date",
                                if (status == "Paid") mxToday() else JSONObject.NULL)
                            .put("exam_year", year)
                            .put("created_by", if (loginId.isEmpty()) JSONObject.NULL else loginId),
                            data?.fallback ?: false)
                    }
                    showAdd = false
                }
            }
        }) {
            MxField("Student Name / Roll — search", pick, { pick = it; picked = null })
            if (picked != null)
                Text("Selected: ${picked!!.str("name")} (${picked!!.str("roll_number")})",
                    color = Green, fontWeight = FontWeight.Bold)
            else if (pick.isNotBlank()) {
                state.students.filter {
                    it.str("name").contains(pick, true) ||
                        it.str("roll_number").contains(pick, true)
                }.take(5).forEach { s ->
                    TextButton(onClick = { picked = s; pick = s.str("name") }) {
                        Text("${s.str("roll_number")} — ${s.str("name")} (${categoryOf(s)})")
                    }
                }
            }
            MxField("Prize Title (1st Prize)", title, { title = it })
            MxField("Amount (Rs) *", amount, { amount = it })
            Text("Payment Mode", fontWeight = FontWeight.Bold)
            MxChips(listOf("Bank Transfer", "UPI", "Cash", "Cheque"), mode) { mode = it }
            MxField(
                when (mode) {
                    "UPI" -> "UPI ID"; "Cash" -> "Given To / Witness Name"
                    "Cheque" -> "Cheque Number / Bank"; else -> "Bank Account / IFSC"
                }, detail, { detail = it }
            )
            MxField("Transaction ID", txn, { txn = it })
            Text("Status", fontWeight = FontWeight.Bold)
            MxChips(listOf("Paid", "Pending"), status) { status = it }
        }
    }
    markPaid?.let { p ->
        MxConfirm(
            "Mark Prize Paid",
            "Mark this prize as Paid? ${p.str("student_name")} — ${mxRs(p.optDouble("amount", 0.0))}. " +
                "Aaj ki date save hogi.",
            confirmLabel = "Mark Paid", onClose = { markPaid = null }
        ) {
            runner.run("Prize marked Paid", { tick++ }) {
                updateOps("prize_payments", "Prize Payment Recorded", loginId, p,
                    JSONObject().put("status", "paid").put("paid_date", mxToday()),
                    data?.fallback ?: false)
            }
        }
    }
    delete?.let { p ->
        MxConfirm("Delete Prize Record",
            "Delete this prize record? ${p.str("student_name")} (${p.str("roll_number")}) — " +
                mxRs(p.optDouble("amount", 0.0)),
            onClose = { delete = null }) {
            runner.run("Prize record deleted", { tick++ }) {
                removeOps("prize_payments", "Prize Payment Recorded", loginId, p,
                    data?.fallback ?: false)
            }
        }
    }
}

@Composable
fun CertificatesSection(state: AppState) {
    var cat by remember { mutableStateOf(CATEGORIES[0]) }
    var search by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf<Triple<Int, JSONObject, JSONObject?>?>(null) }
    val settings = state.settings
    fun passPct(category: String): Double {
        val sfx = SUFFIX[category]
        val raw = settings?.opt("passing_percentage_class_$sfx")
        val v = if (raw != null && raw != JSONObject.NULL && raw.toString().isNotBlank())
            raw.toString().toDoubleOrNull()
        else settings?.optDouble("passing_percentage", Double.NaN)
            ?.takeIf { !it.isNaN() }
        return (v ?: 33.0).coerceIn(0.0, 100.0)
    }
    Column(Modifier.fillMaxSize()) {
        MxNote("Certificate print / PDF website panel se hoga. Yahan certificate dekho.")
        MxChips(CATEGORIES, cat) { cat = it }
        SearchField(search, { search = it }, "Search student / roll")
        val ranks = mxRanks(state, cat).filter { (_, r, s) ->
            search.isBlank() || r.str("roll_number").contains(search, true) ||
                (s?.str("name") ?: "").contains(search, true)
        }
        if (ranks.isEmpty()) MxEmpty("No results yet for $cat.")
        LazyColumn(
            Modifier.fillMaxSize().padding(horizontal = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(ranks.take(100)) { item ->
                val (rank, r, s) = item
                MxCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(s?.str("name") ?: r.str("roll_number"),
                                fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                            Text("Rank $rank  •  ${r.str("roll_number")}  •  " +
                                "${fmtNum(r.optDouble("marks", 0.0))}/${r.optInt("total_marks", 0)}",
                                color = Color.Gray, fontSize = 13.sp)
                        }
                        Button(
                            onClick = { selected = item },
                            shape = RoundedCornerShape(12.dp)
                        ) { Text("Certificate", fontSize = 13.sp) }
                    }
                }
            }
            item { Spacer(Modifier.height(8.dp)) }
        }
    }
    selected?.let { (rank, r, s) ->
        val total = r.optInt("total_marks", 0)
        val marks = r.optDouble("marks", 0.0)
        val passed = total > 0 && marks * 100 / total >= passPct(cat)
        AlertDialog(
            onDismissRequest = { selected = null },
            title = {
                Text(if (passed) "Certificate of Achievement" else "Certificate of Participation")
            },
            text = {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(settings?.str("exam_name")?.ifEmpty { "B.G. Scholar Program" }
                        ?: "B.G. Scholar Program",
                        fontWeight = FontWeight.ExtraBold, color = RoyalBlue, fontSize = 18.sp)
                    Text(s?.str("name") ?: r.str("roll_number"),
                        fontWeight = FontWeight.ExtraBold, fontSize = 20.sp)
                    Text(
                        listOf(s?.str("class") ?: "", s?.str("school_name") ?: "")
                            .filter { it.isNotEmpty() }.joinToString(", ") +
                            " (Roll Number: ${r.str("roll_number")})",
                        color = Color.Gray, fontSize = 13.sp
                    )
                    Text(
                        "Scored ${fmtNum(marks)}/$total marks in $cat" +
                            " and secured Rank $rank.",
                        fontSize = 15.sp
                    )
                    Text("Certificate print website panel se hoga.",
                        color = Color.Gray, fontSize = 13.sp)
                }
            },
            confirmButton = { Button(onClick = { selected = null }) { Text("Close") } }
        )
    }
}

// ================= 5. More =================

@Composable
fun ReportsBackupSection(state: AppState) {
    var counts by remember { mutableStateOf<List<Pair<String, Int>>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var tick by remember { mutableStateOf(0) }
    LaunchedEffect(tick) {
        loading = true
        suspend fun count(table: String): Int = try {
            Mx.rows("$table?select=id&limit=10000").size
        } catch (e: Exception) { -1 }
        counts = listOf(
            "Students" to state.students.size,
            "Schools" to count("schools"),
            "Admin Users" to count("admins"),
            "Centres" to state.centres.size,
            "Attendance (Present)" to count("attendance"),
            "Results" to state.results.size,
            "Notices" to count("notices"),
            "Syllabus" to count("syllabus"),
            "Sample Papers" to count("sample_papers"),
            "Rewards" to count("rewards"),
            "Toppers" to count("toppers"),
            "Objections" to count("answer_challenges"),
            "Work Record entries" to count("activity_log")
        )
        loading = false
    }
    val paid = state.students.filter { it.str("fee_status").lowercase() == "paid" }
    val pending = state.students.filter { it.str("fee_status").lowercase() == "pending" }
    Column(Modifier.fillMaxSize()) {
        MxNote("CSV download, full backup aur restore website panel se hoga. " +
            "Backup hafte mein ek baar website se zaroor lo.")
        Row(
            Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Data Summary — Year ${mxExamYear(state)}", fontWeight = FontWeight.Bold,
                color = RoyalBlue, fontSize = 16.sp, modifier = Modifier.weight(1f))
            IconButton(onClick = { tick++ }) {
                Icon(Icons.Filled.Refresh, "Refresh", tint = RoyalBlue)
            }
        }
        if (loading) { MxLoading(); return@Column }
        LazyColumn(
            Modifier.fillMaxSize().padding(horizontal = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                MxCard {
                    Text("Fees Collection", fontWeight = FontWeight.Bold, color = RoyalBlue,
                        fontSize = 16.sp)
                    Spacer(Modifier.height(6.dp))
                    DetailRow("Paid students", "${paid.size}")
                    DetailRow("Collected", mxRs(paid.sumOf { it.optInt("fee_amount", 0) }.toDouble()))
                    DetailRow("Pending students", "${pending.size}")
                    DetailRow("Free students",
                        "${state.students.count { it.str("fee_status").lowercase() == "free" }}")
                }
            }
            item {
                MxCard {
                    Text("Records in Database", fontWeight = FontWeight.Bold, color = RoyalBlue,
                        fontSize = 16.sp)
                    Spacer(Modifier.height(6.dp))
                    counts.forEach { (label, n) ->
                        DetailRow(label, if (n < 0) "—" else if (n >= 10000) "10000+" else "$n")
                    }
                }
            }
            item {
                MxCard {
                    Text("Website se hoga", fontWeight = FontWeight.Bold, color = RoyalBlue,
                        fontSize = 16.sp)
                    Spacer(Modifier.height(6.dp))
                    listOf(
                        "Download Full Backup (JSON)",
                        "Restore Backup",
                        "Student List CSV",
                        "Fees Report CSV",
                        "Centre Allotment List CSV",
                        "Attendance List CSV",
                        "Result List CSV"
                    ).forEach { Text("• $it", fontSize = 14.sp) }
                }
            }
            item { Spacer(Modifier.height(8.dp)) }
        }
    }
}

@Composable
fun WorkRecordSection() {
    var rows by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var tick by remember { mutableStateOf(0) }
    var search by remember { mutableStateOf("") }
    var adminFilter by remember { mutableStateOf("All Admins") }
    LaunchedEffect(tick) {
        loading = true
        rows = try {
            Mx.rows("activity_log?select=id,admin_login,action,details,created_at&order=created_at.desc&limit=300")
        } catch (e: Exception) { emptyList() }
        loading = false
    }
    val admins = listOf("All Admins") +
        rows.map { it.str("admin_login") }.filter { it.isNotEmpty() }.distinct().sorted()
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Work Record (${rows.size})", fontWeight = FontWeight.Bold,
                color = RoyalBlue, fontSize = 16.sp, modifier = Modifier.weight(1f))
            IconButton(onClick = { tick++ }) {
                Icon(Icons.Filled.Refresh, "Refresh", tint = RoyalBlue)
            }
        }
        MxChips(admins, adminFilter) { adminFilter = it }
        SearchField(search, { search = it }, "Search action / detail")
        if (loading) { MxLoading(); return@Column }
        val list = rows.filter { r ->
            (adminFilter == "All Admins" || r.str("admin_login") == adminFilter) &&
                (search.isBlank() || r.str("action").contains(search, true) ||
                    r.str("details").contains(search, true))
        }
        if (list.isEmpty()) MxEmpty("No records found.")
        LazyColumn(
            Modifier.fillMaxSize().padding(horizontal = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(list) { r ->
                MxCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(r.str("action").ifEmpty { "Work" },
                            fontWeight = FontWeight.SemiBold, fontSize = 15.sp,
                            modifier = Modifier.weight(1f))
                        Text(r.str("admin_login"), color = RoyalBlue,
                            fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    }
                    val details = r.str("details")
                    if (details.isNotEmpty() && !details.startsWith("{"))
                        Text(details, color = Color.Gray, fontSize = 13.sp)
                    Text(mxTime(r.str("created_at")), color = Color.Gray, fontSize = 12.sp)
                }
            }
            item { Spacer(Modifier.height(8.dp)) }
        }
    }
}

@Composable
fun HelpGuideSection() {
    val cards: List<Pair<String, List<String>>> = listOf(
        "Who does what" to listOf(
            "Super Admin — manages everything: settings, centres, admit cards, answer key, result, other admins.",
            "Attendance Admin — scans admit card QR on exam day, marks Present. Only the allowed centre.",
            "School Onboarding Admin — adds new schools, gives School ID and password.",
            "OMR Check Admin — uploads filled OMR sheet photos. Marks are added automatically.",
            "School — fills student forms, shares referral link, sees commission.",
            "Student — fills form, downloads admit card, gives exam, sees result on website."
        ),
        "11 Steps of the Exam" to listOf(
            "1. Fill Exam Settings — 1. Preparation → Exam Settings. Date, time, fees, contact.",
            "2. Create Centres and Rooms — 1. Preparation → Centres & Seats.",
            "3. Add Schools — 4. Money & Schools → Add New School.",
            "4. Open Registration Form — students/schools fill forms, roll number is given.",
            "5. Allot Seats — one click; sets A/B/C in rotation, neighbours never get the same set. Room number is on the centre notice board, not on the admit card.",
            "6. Release Admit Cards — 1. Preparation → Admit Card. Student downloads inside student login.",
            "7. Print OMR Sheets — 2. Exam Day → OMR Sheet (website se print). Print at 100% size.",
            "8. Mark Attendance — scan QR; wrong mark removed from Attendance List.",
            "9. Fill Answer Key — 2. Exam Day → Answer Key, every category and set A/B/C.",
            "10. Check OMR Sheets — photo upload, match answers, then save. Doubtful sheets shown separately.",
            "11. Publish Result — 3. Result → Results. Result shows inside student login only. No SMS."
        ),
        "Work on Exam Day" to listOf(
            "Scan the admit card QR — student becomes Present. Camera na chale to roll number haath se likho.",
            "Give the OMR sheet with the student name and roll number. Set A/B/C is printed on it.",
            "Student fills only one bubble per question, fully, with a black pen.",
            "While taking the sheet, check bubbles are filled fully and sheet is not torn.",
            "OMR photo: full sheet in frame, four corner marks visible, good light, straight and clear, no shadow.",
            "After upload, match the answers shown with the sheet, only then tap Save."
        ),
        "Common Mistakes" to listOf(
            "Login says account closed — Super Admin se Admin Users mein account start karwao.",
            "Blank page on Print — page refresh karke Print dobara dabao; popup block ho to allow karo.",
            "Result saved but not showing — Result publish karo; student login ke andar Result khulega.",
            "OMR doubtful — bubble halka bhara hai ya do bubble bhare hain. Haath se check karke sahi answer chuno.",
            "Student cannot see admit card — Admit Card release check karo; room number notice board par hai.",
            "Attendance marked by mistake — Attendance List mein Remove Attendance dabao.",
            "Panel stuck — refresh karo, doosre browser (Chrome) mein kholo, internet check karo."
        ),
        "Please Remember" to listOf(
            "Login stays until you tap Logout. Doosre ke phone par kaam ke baad Logout zaroor karo.",
            "Always print OMR at 100% size — smaller/bigger print scan galat padhega.",
            "Admit Card and Result open only inside student login (mobile + date of birth).",
            "Room number never comes on admit card or student panel — centre notice board par dekho.",
            "Backup hafte mein ek baar website panel (Reports / Backup) se lo."
        ),
        "Meaning of Difficult Words" to listOf(
            "Publish — sabko dikhana. Publish Result = result students ko dikhne lagega.",
            "Allotment — baant kar dena. Centre Allotment = har student ko centre aur seat dena.",
            "Commission — school ka hissa, paid form par milta hai.",
            "Syllabus — padhne wale subjects ki list.",
            "OMR Sheet — bubble wali answer sheet, photo se marks padhe jate hain.",
            "Paid / Pending — fees aa gayi / fees baaki hai.",
            "Backup — data ki copy download karke surakshit rakhna."
        )
    )
    LazyColumn(
        Modifier.fillMaxSize().padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        items(cards) { (title, lines) ->
            MxCard {
                Text(title, fontWeight = FontWeight.Bold, color = RoyalBlue, fontSize = 16.sp)
                Spacer(Modifier.height(6.dp))
                lines.forEach { line ->
                    Text("• $line", fontSize = 14.sp)
                    Spacer(Modifier.height(4.dp))
                }
            }
        }
        item { Spacer(Modifier.height(8.dp)) }
    }
}

private data class MxPacket(val group: MxGroup, val no: Int, val sets: Map<String, Int>)
