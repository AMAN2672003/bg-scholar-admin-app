package com.bgscholar.school

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.security.MessageDigest
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.TimeUnit
import kotlin.random.Random

// BG Scholar School app — website school panel jaisa hi data.
// Login website server (/api/auth/login, type=school) se hota hai,
// Bearer token milta hai aur har database request /api/db-proxy se
// jaati hai, isliye database lock SQL ke baad bhi app chalega.
// Server proxy configured na ho (503) to transition ke liye purana
// direct anon tarika chalega; lock ke baad woh apne aap fail hoga.
// No school password is stored in the app.
object Api {
    const val SITE_BASE = "https://bg-scholar-program.vercel.app"
    private const val BASE = "https://xxgorrahchzipoiyfxkd.supabase.co/rest/v1"
    @Volatile private var authToken: String = ""
    fun setToken(token: String) { authToken = token.trim() }
    fun token(): String = authToken

    // Public anon key — website mein bhi yahi hai, sirf lock se pehle
    // ke transition fallback ke liye. Lock ke baad isse database
    // nahi khulega, proxy hi chalega.
    private const val ANON_KEY =
        "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJpc3MiOiJzdXBhYmFzZSIsInJlZiI6Inh4Z29ycmFoY2h6aXBvaXlmeGtkIiwicm9sZSI6ImFub24iLCJpYXQiOjE3OTgwNTgxNjgsImV4cCI6MjExMzYzNDE2OH0.1iRLmEEHqi9aP0wM_EJfccFBymuqI6p7819X2jkQXsU"

    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    fun sha256(text: String): String =
        MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    private fun enc(v: String) = URLEncoder.encode(v, "UTF-8")

    private suspend fun request(
        path: String, method: String = "GET",
        body: JSONObject? = null, prefer: String = "return=representation"
    ): String = withContext(Dispatchers.IO) {
        if (authToken.isNotEmpty()) {
            val payload = JSONObject()
                .put("method", method)
                .put("path", "/rest/v1/$path")
                .put("headers", JSONObject()
                    .put("accept", "application/json")
                    .put("prefer", prefer))
            if (body != null) payload.put("body", body)
            val req = Request.Builder()
                .url("$SITE_BASE/api/db-proxy")
                .header("Authorization", "Bearer $authToken")
                .header("Accept", "application/json")
                .post(payload.toString().toRequestBody("application/json".toMediaType()))
                .build()
            client.newCall(req).execute().use { resp ->
                val text = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    val detail = try { JSONObject(text).optString("message") } catch (e: Exception) { "" }
                    throw Exception("Server error ${resp.code}" + if (detail.isNotEmpty()) ": $detail" else ". Try again.")
                }
                text
            }
        } else {
            val builder = Request.Builder()
                .url("$BASE/$path")
                .header("apikey", ANON_KEY)
                .header("Authorization", "Bearer $ANON_KEY")
                .header("Accept", "application/json")
            if (body != null) {
                builder.header("Prefer", prefer)
                builder.method(method, body.toString().toRequestBody("application/json".toMediaType()))
            } else if (method != "GET") {
                builder.header("Prefer", prefer)
                builder.method(method, "".toRequestBody("application/json".toMediaType()))
            }
            client.newCall(builder.build()).execute().use { resp ->
                val text = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) throw Exception("Server error ${resp.code}: $text")
                text
            }
        }
    }

    private suspend fun getArray(path: String): JSONArray = JSONArray(request(path))

    private fun JSONArray.toList(): List<JSONObject> =
        (0 until length()).map { getJSONObject(it) }

    // School login: School ID (SCHXXXXX) + password.
    // Return session JSONObject {school_id, school_code, name, token}
    // ya {error} ya null (galat ID/password).
    suspend fun login(schoolCode: String, password: String): JSONObject? =
        withContext(Dispatchers.IO) {
            val code = schoolCode.trim().uppercase()
            try {
                val payload = JSONObject().put("type", "school")
                    .put("id", code)
                    .put("password", password)
                val req = Request.Builder().url("$SITE_BASE/api/auth/login")
                    .header("Accept", "application/json")
                    .post(payload.toString().toRequestBody("application/json".toMediaType()))
                    .build()
                client.newCall(req).execute().use { resp ->
                    val text = resp.body?.string().orEmpty()
                    when {
                        resp.isSuccessful -> {
                            val data = JSONObject(text)
                            val session = data.optJSONObject("session") ?: JSONObject()
                            val tok = data.optString("token")
                            if (tok.isNotEmpty()) authToken = tok
                            if (tok.isNotEmpty()) session.put("token", tok)
                            return@withContext session
                        }
                        resp.code == 401 || resp.code == 403 || resp.code == 429 -> {
                            val msg = try { JSONObject(text).optString("error") } catch (e: Exception) { "" }
                            return@withContext JSONObject().put("error",
                                msg.ifEmpty { "School ID or password is wrong." })
                        }
                        else -> Unit // 503 / server atka — direct try karo
                    }
                }
            } catch (e: Exception) { /* website nahi mili — direct try */ }
            // Transition fallback: purana direct anon login.
            authToken = ""
            val hash = sha256(password)
            val rows = getArray(
                "schools?select=id,school_code,name,is_active" +
                    "&school_code=eq.${enc(code)}&password_hash=eq.$hash"
            )
            if (rows.length() == 0) null
            else {
                val r = rows.getJSONObject(0)
                if (!r.optBoolean("is_active", true)) {
                    JSONObject().put("error",
                        "This school account is closed. Please contact the admin.")
                } else JSONObject()
                    .put("school_id", r.str("id"))
                    .put("school_code", r.str("school_code"))
                    .put("name", r.str("name"))
            }
        }

    suspend fun school(schoolId: String): JSONObject? {
        val rows = getArray(
            "schools?select=id,school_code,name,owner_name,mobile,email,address," +
                "commission_rate,is_active,created_at&id=eq.${enc(schoolId)}"
        )
        return if (rows.length() > 0) rows.getJSONObject(0) else null
    }

    // Apne school ke students (deleted nahi). Optional approval column
    // na ho to bina unke lao — Paid = approved, baaki pending.
    suspend fun myStudents(schoolId: String): List<JSONObject> {
        val base = "id,roll_number,name,class,mobile,fee_status,fee_amount," +
            "registration_source,referred_by_school_id,is_deleted,exam_year,created_at"
        var optional = listOf("approval_status", "approval_at", "approval_by")
        var last: Exception? = null
        repeat(5) {
            val cols = (listOf(base) + optional).joinToString(",")
            try {
                val rows = getArray(
                    "students?select=$cols&referred_by_school_id=eq.${enc(schoolId)}" +
                        "&is_deleted=not.is.true&order=created_at.desc&limit=2000"
                ).toList().filter { !it.optBoolean("is_deleted", false) }
                if (!optional.contains("approval_status")) {
                    rows.forEach {
                        it.put("approval_status",
                            if (it.str("fee_status") == "paid") "approved" else "pending")
                    }
                }
                return rows
            } catch (e: Exception) {
                last = e
                val msg = e.message ?: ""
                val missing = optional.firstOrNull { msg.contains(it) }
                    ?: throw e
                optional = optional - missing
            }
        }
        throw last ?: Exception("Students could not load.")
    }

    suspend fun commissionEntries(schoolId: String): List<JSONObject> {
        return try {
            getArray(
                "commission_entries?select=id,school_id,amount,entry_type,note," +
                    "created_at,student_id,commission_rate,created_by" +
                    "&school_id=eq.${enc(schoolId)}&order=created_at.desc&limit=2000"
            ).toList()
        } catch (e: Exception) {
            // Frozen column (student_id/commission_rate) abhi na bane hon.
            getArray(
                "commission_entries?select=id,school_id,amount,entry_type,note,created_at,created_by" +
                    "&school_id=eq.${enc(schoolId)}&order=created_at.desc&limit=2000"
            ).toList()
        }
    }

    suspend fun settings(): JSONObject {
        val rows = getArray("exam_settings?select=*&id=eq.1")
        return if (rows.length() > 0) rows.getJSONObject(0) else JSONObject()
    }

    // Result page ke liye: sab students (sirf roll/class/school),
    // results aur attendance. Result band ho to proxy results khaali
    // deta hai — app mein bhi marks nahi dikhenge.
    suspend fun allStudentsLite(): List<JSONObject> = try {
        getArray(
            "students?select=roll_number,class,exam_category,referred_by_school_id,is_deleted,exam_year" +
                "&is_deleted=not.is.true&order=roll_number&limit=10000"
        ).toList().filter { !it.optBoolean("is_deleted", false) }
    } catch (e: Exception) {
        getArray(
            "students?select=roll_number,class,referred_by_school_id,is_deleted,exam_year" +
                "&is_deleted=not.is.true&order=roll_number&limit=10000"
        ).toList().filter { !it.optBoolean("is_deleted", false) }
    }

    suspend fun results(): List<JSONObject> = try {
        getArray("results?select=roll_number,marks,total_marks,exam_year&order=roll_number&limit=10000").toList()
    } catch (e: Exception) {
        getArray("results?select=roll_number,marks,total_marks&order=roll_number&limit=10000").toList()
    }

    suspend fun attendance(): List<JSONObject> = try {
        getArray("attendance?select=roll_number,exam_year&order=roll_number&limit=10000").toList()
    } catch (e: Exception) {
        getArray("attendance?select=roll_number&order=roll_number&limit=10000").toList()
    }

    // Duplicate jaanch: wahi mobile + DOB wale form (naam UI mein milaya
    // jayega). DOB select mein nahi aata — filter mein hai.
    suspend fun sameMobileDob(mobile: String, dob: String): List<JSONObject> {
        return try {
            getArray(
                "students?select=roll_number,name,is_deleted,exam_year" +
                    "&mobile=eq.${enc(mobile)}&dob=eq.${enc(dob)}"
            ).toList()
        } catch (e: Exception) {
            getArray(
                "students?select=roll_number,name,is_deleted" +
                    "&mobile=eq.${enc(mobile)}&dob=eq.${enc(dob)}"
            ).toList()
        }
    }

    // Naya student form save. Roll takraaye to naya number bana kar
    // dobara try. Optional column na hon to unhe chhod kar save.
    // Return saved student JSONObject (roll_number ke saath).
    suspend fun addStudent(payload: JSONObject, category: String, examYear: Int): JSONObject {
        var last: Exception? = null
        repeat(8) {
            val roll = generateRoll(category, examYear)
            payload.put("roll_number", roll)
            try {
                val rows = JSONArray(request("students", "POST", payload))
                if (rows.length() > 0) return rows.getJSONObject(0)
                return JSONObject(payload.toString())
            } catch (e: Exception) {
                last = e
                val msg = e.message ?: ""
                when {
                    msg.contains("duplicate", true) || msg.contains("unique", true) -> Unit
                    listOf("password_hash", "fee_status", "fee_amount", "exam_year",
                        "exam_category", "approval_status").any { payload.has(it) && msg.contains(it) } -> {
                        val rest = JSONObject(payload.toString())
                        listOf("password_hash", "fee_status", "fee_amount", "exam_year",
                            "exam_category", "approval_status").forEach { rest.remove(it) }
                        val rows = JSONArray(request("students", "POST", rest))
                        val saved = if (rows.length() > 0) rows.getJSONObject(0)
                            else JSONObject(rest.toString())
                        // Hisaab ke liye asal values wapas rakho.
                        saved.put("fee_status", payload.optString("fee_status"))
                        saved.put("fee_amount", payload.optInt("fee_amount", 0))
                        saved.put("approval_status", payload.optString("approval_status"))
                        return saved
                    }
                    else -> throw e
                }
            }
        }
        throw last ?: Exception("Registration number could not be created. Try again.")
    }

    private fun generateRoll(category: String, examYear: Int): String {
        val code = when (category) {
            "Class 3-5" -> "A"; "Class 6-8" -> "B"
            "Class 9-10" -> "C"; "Class 11-12" -> "D"; else -> "A"
        }
        val digits = (100000 + Random.nextInt(900000)).toString()
        return "BG$examYear$code$digits"
    }

    // Commission freeze (website jaisa): paid form ka commission us
    // din ke rate par band. Pehle se entry ho to kuch nahi badalta.
    private suspend fun freezeCommission(
        studentId: String, roll: String, schoolId: String,
        rate: Double, by: String, knownFrozenIds: Set<String>
    ): Boolean {
        if (studentId.isEmpty() || schoolId.isEmpty()) return false
        if (knownFrozenIds.contains(studentId)) return true
        return try {
            try {
                request("commission_entries", "POST", JSONObject()
                    .put("school_id", schoolId).put("entry_type", "form")
                    .put("student_id", studentId).put("commission_rate", rate)
                    .put("amount", rate)
                    .put("note", "Paid form commission — $roll")
                    .put("created_by", by))
                true
            } catch (e: Exception) {
                val msg = e.message ?: ""
                if (msg.contains("duplicate", true) || msg.contains("unique", true)) true
                else {
                    request("commission_entries", "POST", JSONObject()
                        .put("school_id", schoolId).put("entry_type", "manual")
                        .put("amount", rate)
                        .put("note", "form-commission:$studentId:$roll")
                        .put("created_by", by))
                    true
                }
            }
        } catch (e: Exception) { false }
    }

    private suspend fun patchStudents(path: String, body: JSONObject): JSONArray {
        val optional = listOf(
            "approval_by", "approval_note", "approval_at",
            "fee_paid_at", "approval_status"
        )
        var last: Exception? = null
        repeat(optional.size + 1) {
            try {
                return JSONArray(request(path, "PATCH", body))
            } catch (e: Exception) {
                last = e
                val msg = e.message ?: ""
                val col = optional.firstOrNull { body.has(it) && msg.contains(it) }
                    ?: throw e
                body.remove(col)
            }
        }
        throw last ?: Exception("Save nahi hua.")
    }

    // All Payment Approve / ek form approve (website
    // approveSchoolStudents jaisa): pending form + approved-but-unpaid
    // form payment received + approved. Rejected form kabhi approve
    // nahi; pehle se paid nahi badlega; double-tap par dusri baar 0
    // naye approve honge (database filter sirf pending/unpaid par).
    // eligible ke fee_amount mein asal (effective) fee honi chahiye.
    // Return: (kitne approve hue, kul payment ₹, commission fail kitne)
    suspend fun approveStudents(
        school: JSONObject, eligible: List<JSONObject>
    ): Triple<Int, Int, Int> {
        val schoolId = school.str("id")
        val actor = "school:${school.str("school_code")}"
        val rows = eligible.filter { s ->
            val approval = approvalOf(s)
            approval != "rejected" &&
                (approval == "pending" ||
                    (s.str("fee_status").lowercase() != "paid" &&
                        s.optInt("fee_amount", 0) > 0))
        }
        if (schoolId.isEmpty() || rows.isEmpty()) return Triple(0, 0, 0)
        val now = Instant.now().toString()
        val groups = rows.groupBy { s ->
            val amount = maxOf(0, s.optInt("fee_amount", 0))
            val kind = when {
                approvalOf(s) == "approved" -> 2
                amount > 0 -> 0
                else -> 1
            }
            kind to amount
        }
        val updated = mutableListOf<JSONObject>()
        for ((key, groupRows) in groups) {
            val (kind, amount) = key
            val ids = groupRows.joinToString(",") { it.str("id") }
            val base = "students?referred_by_school_id=eq.${enc(schoolId)}&id=in.($ids)"
            val path = if (kind == 2) {
                "$base&approval_status=eq.approved&fee_status=neq.paid"
            } else {
                "$base&or=(approval_status.eq.pending,approval_status.is.null)"
            }
            val body = JSONObject()
            if (kind == 2) {
                body.put("fee_status", "paid")
                    .put("fee_amount", amount).put("fee_paid_at", now)
            } else {
                body.put("approval_status", "approved")
                    .put("approval_at", now)
                    .put("approval_by", actor)
                    .put("approval_note",
                        "Approved by $actor after school-level payment")
                    .put("fee_status", if (kind == 0) "paid" else "free")
                if (kind == 0) body.put("fee_amount", amount)
                    .put("fee_paid_at", now)
            }
            try {
                val result = patchStudents(path, body)
                for (i in 0 until result.length()) updated.add(result.getJSONObject(i))
            } catch (e: Exception) {
                if (kind != 0) throw e
                // approval_status column hi na ho: fee pending wale hi
                // paid honge, dobara tap par kuch nahi badlega.
                val result = patchStudents(
                    "$base&fee_status=eq.pending",
                    JSONObject().put("fee_status", "paid").put("fee_amount", amount)
                )
                for (i in 0 until result.length()) updated.add(result.getJSONObject(i))
            }
        }
        val count = updated.size
        val totalFee = updated
            .filter { it.str("fee_status").lowercase() == "paid" }
            .sumOf { maxOf(0, it.optInt("fee_amount", 0)) }
        var commissionFailures = 0
        if (count > 0) {
            try {
                val frozenIds = commissionEntries(schoolId)
                    .filter { isFrozenEntry(it) }
                    .map { frozenStudentId(it) }
                    .filter { it.isNotEmpty() }.toMutableSet()
                val rate = maxOf(0.0, school.optDouble("commission_rate", 0.0))
                updated.filter {
                    it.str("fee_status").lowercase() == "paid" &&
                        it.optInt("fee_amount", 0) > 0
                }.forEach { s ->
                    if (freezeCommission(s.str("id"), s.str("roll_number"),
                            schoolId, rate, actor, frozenIds)
                    ) frozenIds.add(s.str("id")) else commissionFailures++
                }
            } catch (e: Exception) {
                commissionFailures = updated.count {
                    it.str("fee_status").lowercase() == "paid"
                }
            }
            try {
                val rolls = updated.map { it.str("roll_number") }.filter { it.isNotEmpty() }
                val rollText = if (rolls.size > 50)
                    rolls.take(50).joinToString(", ") + " and ${rolls.size - 50} more"
                else rolls.joinToString(", ")
                request("activity_log", "POST", JSONObject()
                    .put("admin_login", actor)
                    .put("action", "School Forms Approved")
                    .put("details",
                        "${school.str("name")} (${school.str("school_code")}): " +
                            "$count form(s) approved after school-level payment" +
                            (if (totalFee > 0) " — ₹$totalFee" else "") +
                            (if (rollText.isEmpty()) "" else " — $rollText")))
            } catch (e: Exception) { /* record best-effort hai */ }
        }
        return Triple(count, totalFee, commissionFailures)
    }

    // Helpdesk ticket bhejo / apne ticket dekho.
    suspend fun myTickets(schoolId: String): List<JSONObject> =
        getArray(
            "helpdesk_tickets?select=*&requester_type=eq.school" +
                "&requester_id=eq.${enc(schoolId)}&order=created_at.desc&limit=20"
        ).toList()

    suspend fun sendTicket(school: JSONObject, category: String, subject: String, message: String) {
        request("helpdesk_tickets", "POST", JSONObject()
            .put("requester_type", "school")
            .put("requester_id", school.str("id"))
            .put("requester_name", school.str("name"))
            .put("school_code", school.str("school_code"))
            .put("mobile", school.str("mobile").ifEmpty { JSONObject.NULL })
            .put("category", category)
            .put("subject", subject.trim())
            .put("message", message.trim())
            .put("status", "open"))
    }
}

// ---------------- Shared hisaab (website lib jaisa) ----------------

val CATEGORIES = listOf("Class 3-5", "Class 6-8", "Class 9-10", "Class 11-12")
val CATEGORY_CLASSES = mapOf(
    "Class 3-5" to listOf("Class 3", "Class 4", "Class 5"),
    "Class 6-8" to listOf("Class 6", "Class 7", "Class 8"),
    "Class 9-10" to listOf("Class 9", "Class 10"),
    "Class 11-12" to listOf("Class 11", "Class 12")
)
val SUFFIX = mapOf(
    "Class 3-5" to "3_5", "Class 6-8" to "6_8",
    "Class 9-10" to "9_10", "Class 11-12" to "11_12"
)

fun JSONObject.str(key: String): String =
    if (isNull(key)) "" else optString(key, "")

fun classGroupOf(studentClass: String): String {
    val n = Regex("\\d+").find(studentClass)?.value?.toIntOrNull() ?: return "All"
    return when (n) {
        in 3..5 -> "Class 3-5"
        in 6..8 -> "Class 6-8"
        in 9..10 -> "Class 9-10"
        in 11..12 -> "Class 11-12"
        else -> "All"
    }
}

fun categoryOf(student: JSONObject): String {
    val saved = student.str("exam_category").trim()
    return if (saved in CATEGORIES) saved else classGroupOf(student.str("class"))
}

fun omrRoll(roll: String): String {
    val digits = roll.filter { it.isDigit() }
    return if (digits.isEmpty()) "" else digits.takeLast(6).padStart(6, '0')
}

fun feeForGroup(group: String, settings: JSONObject?): Int {
    if (settings == null) return 0
    val key = when (group) {
        "Class 3-5" -> "fee_class_3_5"
        "Class 6-8" -> "fee_class_6_8"
        "Class 9-10" -> "fee_class_9_10"
        "Class 11-12" -> "fee_class_11_12"
        else -> null
    }
    if (key != null && !settings.isNull(key) && settings.str(key) != "") {
        return maxOf(0, settings.optDouble(key, 0.0).toInt())
    }
    return maxOf(0, settings.optDouble("fee_amount", 0.0).toInt())
}

fun feeForClass(studentClass: String, settings: JSONObject?): Int =
    feeForGroup(classGroupOf(studentClass), settings)

// Student ki asal fee: save ki hui, warna class ki settings fee.
fun effectiveFee(student: JSONObject, settings: JSONObject?): Int =
    if (!student.isNull("fee_amount") && student.str("fee_amount") != "")
        maxOf(0, student.optDouble("fee_amount", 0.0).toInt())
    else feeForClass(student.str("class"), settings)

fun feeStatusOf(student: JSONObject, settings: JSONObject?): String {
    var status = student.str("fee_status").lowercase().ifEmpty { "pending" }
    if (status == "pending" && effectiveFee(student, settings) <= 0) status = "free"
    return status
}

fun approvalOf(student: JSONObject): String {
    val a = student.str("approval_status").lowercase()
    return if (a == "approved" || a == "rejected") a else "pending"
}

fun feesAreFree(settings: JSONObject?): Boolean {
    if (settings == null) return false
    return CATEGORIES.all { feeForGroup(it, settings) <= 0 }
}

fun isFrozenEntry(entry: JSONObject): Boolean {
    if (entry.str("entry_type") == "form") return true
    return entry.str("entry_type") == "manual" &&
        entry.str("note").startsWith("form-commission:")
}

fun frozenStudentId(entry: JSONObject): String {
    val sid = entry.str("student_id")
    if (sid.isNotEmpty()) return sid
    val note = entry.str("note")
    return if (note.startsWith("form-commission:"))
        note.split(":").getOrNull(1) ?: "" else ""
}

// Double-tap duplicate entry ek hi gini jayegi (15 second ke andar
// ek hi school/type/amount/note/entry-by). Frozen entry par nahi.
fun dedupeEntries(entries: List<JSONObject>): List<JSONObject> {
    val sorted = entries.sortedBy { it.str("created_at") }
    val kept = mutableListOf<JSONObject>()
    val seen = mutableListOf<JSONObject>()
    fun millis(e: JSONObject): Long = try {
        Instant.parse(e.str("created_at")).toEpochMilli()
    } catch (ex: Exception) { 0L }
    for (e in sorted) {
        if (isFrozenEntry(e)) { kept.add(e); continue }
        val dup = seen.any { k ->
            !isFrozenEntry(k) &&
                k.str("school_id") == e.str("school_id") &&
                k.str("entry_type") == e.str("entry_type") &&
                k.optDouble("amount", 0.0) == e.optDouble("amount", 0.0) &&
                k.str("note") == e.str("note") &&
                k.str("created_by") == e.str("created_by") &&
                kotlin.math.abs(millis(e) - millis(k)) <= 15000
        }
        seen.add(e)
        if (!dup) kept.add(e)
    }
    return kept
}

data class Commission(
    val forms: Int, val paidForms: Int, val rate: Double,
    val effectiveRate: Double, val feesFree: Boolean,
    val formAmt: Double, val manual: Double, val paid: Double,
    val total: Double, val pending: Double, val overpaid: Double
)

// Website commissionSummary jaisa hisaab.
fun commissionSummary(
    school: JSONObject?, students: List<JSONObject>,
    entries: List<JSONObject>, settings: JSONObject?
): Commission {
    val rate = maxOf(0.0, school?.optDouble("commission_rate", 0.0) ?: 0.0)
    val free = feesAreFree(settings)
    val schoolId = school?.str("id") ?: ""
    val mine = if (schoolId.isEmpty()) emptyList() else students.filter {
        it.str("referred_by_school_id") == schoolId &&
            !it.optBoolean("is_deleted", false)
    }
    fun isPaidForm(s: JSONObject) =
        s.str("fee_status").lowercase() == "paid" && effectiveFee(s, settings) > 0
    val paidStudents = mine.filter { isPaidForm(it) }
    val myEntries = if (schoolId.isEmpty()) emptyList()
        else dedupeEntries(entries.filter { it.str("school_id") == schoolId })
    val frozenByStudent = mutableMapOf<String, JSONObject>()
    for (e in myEntries) {
        if (!isFrozenEntry(e)) continue
        val sid = frozenStudentId(e)
        if (sid.isNotEmpty() && !frozenByStudent.containsKey(sid)) {
            frozenByStudent[sid] = e
        }
    }
    val frozenAmt = mine.sumOf { s ->
        if (s.str("fee_status").lowercase() != "paid") 0.0
        else frozenByStudent[s.str("id")]
            ?.let { maxOf(0.0, it.optDouble("amount", 0.0)) } ?: 0.0
    }
    val unfrozenAmt = if (free) 0.0 else paidStudents.sumOf { s ->
        if (frozenByStudent.containsKey(s.str("id"))) 0.0 else rate
    }
    val formAmt = frozenAmt + unfrozenAmt
    val manual = myEntries
        .filter { it.str("entry_type") == "manual" && !isFrozenEntry(it) }
        .sumOf { it.optDouble("amount", 0.0) }
    val paid = myEntries
        .filter { it.str("entry_type") == "payment" }
        .sumOf { it.optDouble("amount", 0.0) }
    val total = formAmt + manual
    return Commission(
        forms = mine.size, paidForms = paidStudents.size, rate = rate,
        effectiveRate = if (free) 0.0 else rate, feesFree = free,
        formAmt = formAmt, manual = manual, paid = paid, total = total,
        pending = maxOf(0.0, total - paid),
        overpaid = maxOf(0.0, paid - total)
    )
}

// Result switch: common master OFF = sab band. Category switch OFF
// ya release date aage ho to woh category band.
fun resultOpenForGroup(group: String, settings: JSONObject?): Boolean {
    if (settings == null) return false
    if (!settings.optBoolean("result_published", false)) return false
    val sfx = SUFFIX[group] ?: return true
    val key = "result_published_class_$sfx"
    if (!settings.isNull(key) && !settings.optBoolean(key, false)) return false
    val date = settings.str("result_release_date_class_$sfx")
    if (Regex("^\\d{4}-\\d{2}-\\d{2}$").matches(date)) {
        val today = LocalDate.now(ZoneId.of("Asia/Kolkata")).toString()
        if (date > today) return false
    }
    return true
}

fun currentExamYear(settings: JSONObject?): Int {
    val y = settings?.optInt("current_exam_year", 0) ?: 0
    return if (y > 0) y else LocalDate.now(ZoneId.of("Asia/Kolkata")).year
}

fun rowExamYear(row: JSONObject, settings: JSONObject?): Int {
    val y = row.optInt("exam_year", 0)
    return if (y > 0) y else currentExamYear(settings)
}

// Registration chalu hai ya band (website registrationStatus jaisa).
fun registrationOpen(settings: JSONObject?): Boolean {
    if (settings == null) return true
    if (!settings.isNull("registration_open") &&
        !settings.optBoolean("registration_open", true)) return false
    val last = settings.str("registration_last_date")
    if (Regex("^\\d{4}-\\d{2}-\\d{2}$").matches(last)) {
        val today = LocalDate.now(ZoneId.of("Asia/Kolkata")).toString()
        if (today > last) return false
    }
    return true
}

fun money(v: Double): String =
    if (v == v.toLong().toDouble()) "₹${v.toLong()}" else "₹${"%.2f".format(v)}"
