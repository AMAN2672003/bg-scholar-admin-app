package com.bgscholar.admin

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
import java.util.concurrent.TimeUnit

// v2.0 database lock: login website server (/api/auth/login) se hota hai,
// Bearer token milta hai, aur har database request /api/db-proxy se jaati
// hai. Isi liye lock SQL ke baad bhi app chalega — Supabase anon key se
// seedha database band ho jayega. Server proxy abhi configured na ho
// (503) to transition ke liye purana direct tarika chalega; lock ke baad
// woh apne aap fail hoga aur proxy hi ekmatra raasta rahega.
// No admin password is stored in the app.
object Api {
    const val SITE_BASE = "https://bg-scholar-program.vercel.app"
    private const val BASE = "https://xxgorrahchzipoiyfxkd.supabase.co/rest/v1"
    @Volatile private var authToken: String = ""
    fun setToken(token: String) { authToken = token.trim() }
    fun token(): String = authToken
    fun usingProxy(): Boolean = authToken.isNotEmpty()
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

    private suspend fun request(path: String, method: String = "GET", body: JSONObject? = null, prefer: String = "return=representation"): String =
        withContext(Dispatchers.IO) {
            if (authToken.isNotEmpty()) {
                // Proxy contract (website lib/supabaseClient.js jaisa):
                // POST /api/db-proxy {method,path:/rest/v1/...,headers,body}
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
                        // "Server error <code>" offline queue ke shouldQueue/
                        // isAlreadyMarked check ke liye zaroori hai.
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

    // MissingSections ke write helper ke liye wahi proxy/direct raasta.
    suspend fun rawRequest(path: String, method: String, body: JSONObject? = null): String =
        request(path, method, body)

    suspend fun getArray(path: String): JSONArray = JSONArray(request(path))

    suspend fun login(loginId: String, password: String): JSONObject? =
        withContext(Dispatchers.IO) {
            // 1) Server login bridge — token mile to proxy mode pakka.
            try {
                val payload = JSONObject().put("type", "admin")
                    .put("id", loginId.trim().lowercase())
                    .put("password", password.trim())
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
                            session.put("is_active", true)
                            if (tok.isNotEmpty()) session.put("token", tok)
                            // admin_uuid: server session mein id nahi aata;
                            // assigned centre login_id se bhi mil sakta hai,
                            // aur centre_id session mein pehle se hai.
                            return@withContext session
                        }
                        resp.code == 503 -> Unit // proxy env abhi set nahi — neeche direct
                        resp.code == 401 || resp.code == 403 -> {
                            val msg = try { JSONObject(text).optString("error") } catch (e: Exception) { "" }
                            return@withContext JSONObject().put("error",
                                msg.ifEmpty { "Login ID or password is wrong." })
                        }
                        else -> Unit // server atka — direct try karo (lock se pehle)
                    }
                }
            } catch (e: Exception) {
                // Website nahi mili — lock se pehle direct chal sakta hai.
                // Lock ke baad direct bhi fail hoga aur error saaf dikhega.
            }
            // 2) Transition fallback: purana direct anon login.
            authToken = ""
            val hash = sha256(password.trim())
            val where = "&login_id=eq.${enc(loginId.trim().lowercase())}&password_hash=eq.$hash"
            val rows = try {
                getArray("admins?select=id,login_id,name,role,is_active,centre_id$where")
            } catch (e: Exception) {
                getArray("admins?select=id,login_id,name,role,is_active$where")
            }
            if (rows.length() > 0) rows.getJSONObject(0) else null
        }

    // Attendance Admin ka assigned centre: admins.centre_id, warna
    // activity_log ka sabse taaza assignment (website jaisa hi).
    suspend fun assignedCentreId(adminUuid: String, savedCentreId: String): String {
        if (savedCentreId.isNotEmpty() && savedCentreId != "null") return savedCentreId
        if (adminUuid.isEmpty()) return ""
        return try {
            val rows = getArray(
                "activity_log?select=details&action=eq.${enc("Attendance Centre Assignment")}" +
                    "&order=created_at.desc&limit=200"
            )
            var found = ""
            for (i in 0 until rows.length()) {
                val d = rows.getJSONObject(i).str("details")
                val m = Regex("\\[attendance-centre:${Regex.escape(adminUuid)}:([^\\]]+)\\]").find(d)
                if (m != null) { found = m.groupValues[1]; break }
            }
            if (found == "none") "" else found
        } catch (e: Exception) { "" }
    }

    suspend fun studentsByCentre(centreId: String): List<JSONObject> {
        val cols = "id,roll_number,name,father_name,class,exam_category,school_name,mobile,centre_id,seat_number,paper_set,exam_shift,exam_year,is_deleted"
        val rows = try {
            getArray("students?select=$cols&centre_id=eq.${enc(centreId)}&order=name.asc&limit=2000")
        } catch (e: Exception) {
            getArray("students?select=${cols.replace("exam_category,", "").replace("exam_shift,", "").replace("approval_status,", "")}&centre_id=eq.${enc(centreId)}&order=name.asc&limit=2000")
        }
        return (0 until rows.length()).map { rows.getJSONObject(it) }
            .filter { !it.optBoolean("is_deleted", false) }
    }

    suspend fun attendanceRows(centreId: String): List<JSONObject> {
        val rows = try {
            getArray("attendance?select=roll_number,status,centre_id,marked_at,marked_by&centre_id=eq.${enc(centreId)}&limit=5000")
        } catch (e: Exception) {
            getArray("attendance?select=roll_number,status,marked_at,marked_by&limit=5000")
        }
        return (0 until rows.length()).map { rows.getJSONObject(it) }
    }

    suspend fun markPresent(roll: String, name: String, by: String, centreId: String, year: Int) {
        val p = JSONObject()
            .put("roll_number", roll).put("student_name", name)
            .put("status", "Present").put("marked_by", by)
        if (centreId.isNotEmpty()) p.put("centre_id", centreId)
        if (year > 0) p.put("exam_year", year)
        try { request("attendance", "POST", p) } catch (e: Exception) {
            // exam_year / centre_id column na ho to bina unke bhejo
            p.remove("exam_year"); p.remove("centre_id")
            request("attendance", "POST", p)
        }
    }

    suspend fun removeAttendance(roll: String) {
        request("attendance?roll_number=eq.${enc(roll)}", "DELETE")
    }

    suspend fun schools(): List<JSONObject> {
        val rows = try {
            getArray("schools?select=id,school_code,name,owner_name,mobile,email,address,commission_rate,is_active,created_at&order=name.asc&limit=1000")
        } catch (e: Exception) {
            getArray("schools?select=id,school_code,name,owner_name,mobile,email,address,commission_rate,is_active&order=name.asc&limit=1000")
        }
        return (0 until rows.length()).map { rows.getJSONObject(it) }
    }

    // School onboarding (website jaisa): SCH + 5 code, 12-char password,
    // sirf SHA-256 hash save hota hai. Return: school row + plain password.
    suspend fun addSchool(name: String, owner: String, mobile: String, email: String,
                          address: String, rate: Double): Pair<JSONObject, String> {
        val rnd = java.security.SecureRandom()
        fun pick(chars: String, n: Int) = (1..n).map { chars[rnd.nextInt(chars.length)] }.joinToString("")
        val password = pick("abcdefghjkmnpqrstuvwxyzABCDEFGHJKMNPQRSTUVWXYZ23456789", 12)
        var last: Exception? = null
        repeat(5) {
            val code = "SCH" + pick("ABCDEFGHJKLMNPQRSTUVWXYZ23456789", 5)
            val payload = JSONObject()
                .put("school_code", code).put("name", name)
                .put("owner_name", if (owner.isEmpty()) JSONObject.NULL else owner)
                .put("mobile", if (mobile.isEmpty()) JSONObject.NULL else mobile)
                .put("email", if (email.isEmpty()) JSONObject.NULL else email)
                .put("address", if (address.isEmpty()) JSONObject.NULL else address)
                .put("commission_rate", rate)
                .put("password_hash", sha256(password))
            try {
                val rows = JSONArray(request("schools", "POST", payload))
                if (rows.length() > 0) return rows.getJSONObject(0) to password
            } catch (e: Exception) { last = e }
        }
        throw last ?: Exception("Could not create school.")
    }

    suspend fun commissionEntries(): List<JSONObject> {
        // created_by duplicate-entry dedupe rule ke liye zaroori hai.
        val rows = try {
            getArray("commission_entries?select=id,school_id,amount,entry_type,note,student_id,created_by,created_at&order=created_at.desc&limit=5000")
        } catch (e: Exception) {
            try {
                getArray("commission_entries?select=id,school_id,amount,entry_type,note,created_by,created_at&order=created_at.desc&limit=5000")
            } catch (e2: Exception) {
                getArray("commission_entries?select=id,school_id,amount,entry_type,note,created_at&order=created_at.desc&limit=5000")
            }
        }
        return (0 until rows.length()).map { rows.getJSONObject(it) }
    }

    // Ek centre mein ek hi room ek hi baar: "Room 1" / "room  1" ek hi
    // hain. Duplicate row ho to list/count/seat do baar dikhta tha.
    fun normalizeRoomName(name: String) = name.trim().replace(Regex("\\s+"), " ")
    fun dedupeRooms(list: List<JSONObject>): List<JSONObject> {
        val byKey = LinkedHashMap<String, JSONObject>()
        for (r in list) {
            val nm = normalizeRoomName(r.optString("name"))
            if (nm.isEmpty()) continue
            val key = r.optString("centre_id") + "|" + nm.lowercase()
            val prev = byKey[key]
            if (prev == null) byKey[key] = JSONObject(r.toString()).put("name", nm)
            else if (r.optInt("capacity", 0) > prev.optInt("capacity", 0))
                prev.put("capacity", r.optInt("capacity", 0))
        }
        return byKey.values.toList()
    }

    suspend fun rooms(): List<JSONObject> {
        val rows = try {
            getArray("exam_rooms?select=id,centre_id,name,capacity,created_at&order=created_at.asc&limit=1000")
        } catch (e: Exception) { return emptyList() }
        return dedupeRooms((0 until rows.length()).map { rows.getJSONObject(it) })
    }

    suspend fun addCentre(name: String, address: String, capacity: Int): JSONObject {
        val rows = JSONArray(request("exam_centres", "POST", JSONObject()
            .put("name", name).put("address", if (address.isEmpty()) JSONObject.NULL else address)
            .put("capacity", capacity)))
        return if (rows.length() > 0) rows.getJSONObject(0) else JSONObject()
    }

    suspend fun updateCentre(id: String, name: String, address: String, capacity: Int) {
        request("exam_centres?id=eq.${enc(id)}", "PATCH", JSONObject()
            .put("name", name).put("address", if (address.isEmpty()) JSONObject.NULL else address)
            .put("capacity", capacity))
    }

    // Website deleteCentre jaisa: pehle current saal (exam_year null = current)
    // ke students ka centre/room/seat/shift saaf, phir centre delete.
    // Rooms exam_rooms ke on-delete-cascade se apne aap hat jate hain.
    // Purane saal ka allotment record nahi badalta.
    suspend fun deleteCentre(id: String, year: Int, allottedCount: Int) {
        if (allottedCount > 0) {
            val path = "students?centre_id=eq.${enc(id)}&or=(exam_year.eq.$year,exam_year.is.null)"
            val body = JSONObject()
                .put("centre_id", JSONObject.NULL).put("seat_number", JSONObject.NULL)
                .put("room_number", JSONObject.NULL).put("exam_shift", JSONObject.NULL)
            var cleared = -1
            var last: Exception? = null
            // exam_shift / room_number column na ho to use chhod kar saaf karo
            // (website clearStudentAllotment jaisa).
            for (drop in listOf<String?>(null, "exam_shift", "room_number")) {
                if (drop != null) body.remove(drop)
                try {
                    cleared = JSONArray(request(path, "PATCH", body)).length()
                    break
                } catch (e: Exception) { last = e }
            }
            if (cleared < 0) throw last ?: Exception("Could not clear allotment.")
            if (cleared == 0) throw Exception("Allotment could not be cleared. Nothing was deleted.")
        }
        request("exam_centres?id=eq.${enc(id)}", "DELETE")
    }

    // Room jude/badle/hate to centre ki kul seat room ke yog ke barabar
    // (website syncCentreCapacityFromRooms). Kisi ek shift ke allotted
    // students se kam kabhi nahi; galti ho to chupchaap chhodo (website jaisa).
    suspend fun syncCentreCapacity(centreId: String, total: Int, perShiftMax: Int) {
        if (total < 1 || total < perShiftMax) return
        try {
            request("exam_centres?id=eq.${enc(centreId)}", "PATCH",
                JSONObject().put("capacity", total))
        } catch (e: Exception) { /* room save ho gaya, capacity website par theek hogi */ }
    }

    suspend fun addRoom(centreId: String, name: String, capacity: Int,
                        syncTotal: Int = 0, perShiftMax: Int = 0) {
        val nm = normalizeRoomName(name)
        // Pehle se hai to dobara mat banao (double tap / website+app ek saath)
        if (rooms().any { it.optString("centre_id") == centreId &&
                normalizeRoomName(it.optString("name")).equals(nm, true) })
            throw Exception("A room named \"$nm\" already exists at this centre.")
        request("exam_rooms", "POST", JSONObject()
            .put("centre_id", centreId).put("name", nm).put("capacity", capacity))
        if (syncTotal > 0) syncCentreCapacity(centreId, syncTotal, perShiftMax)
    }

    // Website updateRoom jaisa: room naam/seat badlo; naam badla ho to
    // current saal ke students ka room_number bhi naya naam ho jaye.
    suspend fun updateRoom(id: String, centreId: String, oldName: String, newName: String,
                           capacity: Int, year: Int, studentCount: Int,
                           syncTotal: Int = 0, perShiftMax: Int = 0) {
        request("exam_rooms?id=eq.${enc(id)}", "PATCH", JSONObject()
            .put("name", newName).put("capacity", capacity))
        if (newName != oldName && studentCount > 0) {
            request(
                "students?centre_id=eq.${enc(centreId)}&room_number=eq.${enc(oldName)}" +
                    "&or=(exam_year.eq.$year,exam_year.is.null)",
                "PATCH", JSONObject().put("room_number", newName))
        }
        if (syncTotal > 0) syncCentreCapacity(centreId, syncTotal, perShiftMax)
    }

    // Website deleteRoom jaisa: current saal ke students ka room hatega
    // (centre allotment rahega), phir room delete.
    suspend fun deleteRoom(id: String, centreId: String, roomName: String,
                           year: Int, studentCount: Int,
                           syncTotal: Int = 0, perShiftMax: Int = 0) {
        if (studentCount > 0) {
            request(
                "students?centre_id=eq.${enc(centreId)}&room_number=eq.${enc(roomName)}" +
                    "&or=(exam_year.eq.$year,exam_year.is.null)",
                "PATCH", JSONObject().put("room_number", JSONObject.NULL))
        }
        request("exam_rooms?id=eq.${enc(id)}", "DELETE")
        if (syncTotal > 0) syncCentreCapacity(centreId, syncTotal, perShiftMax)
    }

    // Ek student ka centre/room/seat/set/shift save (website
    // saveStudentAllotment jaisa, column na ho to chhod kar).
    suspend fun saveAllotment(id: String, centreId: String, room: String?,
                              seat: String, paperSet: String, shift: Int) {
        val body = JSONObject()
            .put("centre_id", centreId)
            .put("room_number", if (room.isNullOrEmpty()) JSONObject.NULL else room)
            .put("seat_number", seat).put("paper_set", paperSet)
            .put("exam_shift", shift)
        var last: Exception? = null
        for (drop in listOf<String?>(null, "exam_shift", "room_number")) {
            if (drop != null) body.remove(drop)
            try { request("students?id=eq.${enc(id)}", "PATCH", body); return }
            catch (e: Exception) { last = e }
        }
        throw last ?: Exception("Allotment save nahi hua.")
    }

    suspend fun notices(): List<JSONObject> {
        val rows = getArray("notices?select=id,title,body,is_active,created_at&order=created_at.desc&limit=200")
        return (0 until rows.length()).map { rows.getJSONObject(it) }
    }

    suspend fun addNotice(title: String, body: String) {
        request("notices", "POST", JSONObject()
            .put("title", title).put("body", if (body.isEmpty()) JSONObject.NULL else body)
            .put("is_active", true))
    }

    suspend fun toggleNotice(id: String, active: Boolean) {
        request("notices?id=eq.${enc(id)}", "PATCH", JSONObject().put("is_active", active))
    }

    suspend fun adminsList(): List<JSONObject> {
        val rows = try {
            getArray("admins?select=id,login_id,name,role,is_active,centre_id&order=role.asc&limit=200")
        } catch (e: Exception) {
            getArray("admins?select=id,login_id,name,role,is_active&order=role.asc&limit=200")
        }
        return (0 until rows.length()).map { rows.getJSONObject(it) }
    }

    suspend fun attendanceAll(): List<JSONObject> {
        val rows = try {
            getArray("attendance?select=roll_number,status,centre_id,marked_at&limit=10000")
        } catch (e: Exception) {
            getArray("attendance?select=roll_number,status,marked_at&limit=10000")
        }
        return (0 until rows.length()).map { rows.getJSONObject(it) }
    }

    suspend fun saveAnswerKey(cat: String, set: String, answers: JSONObject) {
        val p = JSONObject().put("class_group", cat).put("set_code", set)
            .put("answers", answers).put("is_locked", false)
            .put("updated_at", java.time.Instant.now().toString())
        try {
            request("answer_key?on_conflict=class_group,set_code", "POST", p,
                "resolution=merge-duplicates,return=representation")
        } catch (e: Exception) {
            p.remove("is_locked")
            request("answer_key?on_conflict=class_group,set_code", "POST", p,
                "resolution=merge-duplicates,return=representation")
        }
    }

    // Commission freeze (website freezeFormCommission jaisa): paid form
    // ka commission us din ke rate par ek entry mein band ho jata hai.
    // Pehle se entry ho to kuch nahi badalta. Return: entry save hai ya nahi.
    private suspend fun freezeCommission(
        studentId: String, roll: String, schoolId: String,
        rate: Double, by: String, knownFrozenIds: Set<String>? = null
    ): Boolean {
        if (studentId.isEmpty() || schoolId.isEmpty()) return false
        return try {
            val existing = knownFrozenIds?.contains(studentId)
                ?: commissionEntries().any { e ->
                    (e.str("entry_type") == "form" && e.str("student_id") == studentId) ||
                        e.str("note").startsWith("form-commission:$studentId:")
                }
            if (existing) return true
            try {
                request("commission_entries", "POST", JSONObject()
                    .put("school_id", schoolId).put("entry_type", "form")
                    .put("student_id", studentId).put("commission_rate", rate)
                    .put("amount", rate)
                    .put("note", "Paid form commission — $roll")
                    .put("created_by", by))
                true
            } catch (e: Exception) {
                // Entry pehle se hai (unique) to wahi kaafi hai, dusri mat banao.
                if ((e.message ?: "").contains("duplicate", true) ||
                    (e.message ?: "").contains("unique", true)) return true
                // Database update pending: encoded manual entry (website jaisa).
                request("commission_entries", "POST", JSONObject()
                    .put("school_id", schoolId).put("entry_type", "manual")
                    .put("amount", rate)
                    .put("note", "form-commission:$studentId:$roll")
                    .put("created_by", by))
                true
            }
        } catch (e: Exception) { false }
    }

    // Frozen entry hatao jab form paid na rahe (website
    // removeFormCommission jaisa). Best-effort: hisaab mein frozen
    // commission sirf paid form par ginta hai, isliye entry reh bhi
    // jaye to pending commission galat nahi hoga.
    private suspend fun removeFrozenCommission(studentId: String) {
        if (studentId.isEmpty()) return
        try {
            val mine = commissionEntries().filter { e ->
                (e.str("entry_type") == "form" && e.str("student_id") == studentId) ||
                    e.str("note").startsWith("form-commission:$studentId:")
            }
            mine.forEach { e ->
                try {
                    request("commission_entries?id=eq.${enc(e.str("id"))}", "DELETE")
                } catch (ex: Exception) { /* upar wala note dekho */ }
            }
        } catch (e: Exception) { /* best-effort */ }
    }

    // Student patch: optional column (approval_by / fee_paid_at aadi)
    // database mein na ho to woh column chhod kar dobara save karo —
    // payment ka kaam kabhi na ruke (website setFeeStatus jaisa).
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

    suspend fun markFeesPaid(student: JSONObject, amount: Int, by: String) {
        request("students?id=eq.${enc(student.str("id"))}", "PATCH", JSONObject()
            .put("fee_status", "paid").put("fee_amount", amount))
        // School commission freeze (website jaisa), pehle se ho to chhodo
        val schoolId = student.str("referred_by_school_id")
        if (schoolId.isNotEmpty() && amount > 0) {
            val rate = try {
                maxOf(0.0, schools().firstOrNull { it.str("id") == schoolId }
                    ?.optDouble("commission_rate", 0.0) ?: 0.0)
            } catch (e: Exception) { 0.0 }
            freezeCommission(student.str("id"), student.str("roll_number"),
                schoolId, rate, by)
        }
    }

    // Ek student ka payment received / undo (website setFeeStatus jaisa):
    // Paid = fee paid + form approved (rejected form approve nahi hota)
    // + commission freeze. Undo (Pending) = fee pending + form wapas
    // pending (rejected / free school form ka approval nahi badalta)
    // + frozen commission entry delete.
    // Return: commission freeze save hua ya nahi (undo par hamesha true).
    suspend fun setStudentPayment(
        student: JSONObject, school: JSONObject,
        amount: Int, paid: Boolean, by: String
    ): Boolean {
        val now = java.time.Instant.now().toString()
        val approval = student.str("approval_status").lowercase()
        val body = JSONObject()
        if (paid) {
            body.put("fee_status", "paid")
            if (amount > 0) body.put("fee_amount", amount)
            body.put("fee_paid_at", now)
            if (approval != "rejected") {
                body.put("approval_status", "approved")
                    .put("approval_at", now)
                    .put("approval_by", by)
                    .put("approval_note",
                        "Approved by $by after payment confirmation")
            }
        } else {
            body.put("fee_status", "pending")
                .put("fee_paid_at", JSONObject.NULL)
            if (approval != "rejected" && amount > 0 && approval != "pending") {
                body.put("approval_status", "pending")
                    .put("approval_at", now)
                    .put("approval_by", by)
                    .put("approval_note", JSONObject.NULL)
            }
        }
        patchStudents("students?id=eq.${enc(student.str("id"))}", body)
        return if (paid) {
            if (amount > 0 && school.str("id").isNotEmpty()) {
                freezeCommission(
                    student.str("id"), student.str("roll_number"),
                    school.str("id"),
                    maxOf(0.0, school.optDouble("commission_rate", 0.0)), by
                )
            } else true
        } else {
            removeFrozenCommission(student.str("id"))
            true
        }
    }

    suspend fun addStudent(payload: JSONObject) {
        try { request("students", "POST", payload) } catch (e: Exception) {
            listOf("fee_status", "fee_amount", "exam_year", "exam_category").forEach { payload.remove(it) }
            request("students", "POST", payload)
        }
    }

    suspend fun saveMarks(roll: String, marks: Double, total: Int, by: String) {
        val p = JSONObject()
            .put("roll_number", roll).put("marks", marks)
            .put("total_marks", total).put("checked_by", by)
            .put("needs_review", false)
            .put("updated_at", java.time.Instant.now().toString())
        try {
            request("results?on_conflict=roll_number", "POST", p,
                "resolution=merge-duplicates,return=representation")
        } catch (e: Exception) {
            p.remove("needs_review")
            request("results?on_conflict=roll_number", "POST", p,
                "resolution=merge-duplicates,return=representation")
        }
    }

    suspend fun students(): List<JSONObject> {
        // registration_source: direct | school_panel | referral — Direct aur
        // School form alag-alag dikhane ke liye. approval_at: kab approve hua.
        val cols = "id,roll_number,name,father_name,class,exam_category,school_name,mobile,centre_id,seat_number,room_number,paper_set,exam_shift,fee_status,fee_amount,approval_status,approval_at,fee_paid_at,registration_source,referred_by_school_id,exam_year,is_deleted,created_at"
        // Purani database mein naye column na hon to unhe chhod kar lao
        // (website jaisa fallback), baaki data hamesha aayega.
        val dropSets = listOf(
            emptyList(),
            listOf("exam_category", "exam_shift"),
            listOf("exam_category", "exam_shift", "approval_at", "fee_paid_at"),
            listOf("exam_category", "exam_shift", "approval_at", "fee_paid_at",
                "approval_status", "registration_source")
        )
        var last: Exception? = null
        for (drop in dropSets) {
            var select = cols
            drop.forEach { select = select.replace("$it,", "") }
            try {
                val rows = getArray("students?select=$select&order=created_at.desc&limit=2000")
                return (0 until rows.length()).map { rows.getJSONObject(it) }
                    .filter { !it.optBoolean("is_deleted", false) }
            } catch (e: Exception) { last = e }
        }
        throw last ?: Exception("Students could not load.")
    }

    // All Payment Approve (website approveSchoolStudents jaisa):
    // pending form + approved-but-unpaid form ek click mein payment
    // received + approved. Rejected/correction form kabhi approve
    // nahi; pehle se paid form nahi badlega. Free pending form
    // 'free' hokar approve hoga, nakli ₹0 Paid nahi banega.
    // eligible students ke fee_amount mein asal (effective) fee honi
    // chahiye. Database filter sirf abhi-pending / abhi-unpaid row
    // par lagta hai, isliye double-tap ya do admin ek saath dabayein
    // to dusri baar 0 naye approve honge.
    // Return: (kitne form approve hue, kul payment ₹).
    // Who approved: approval_by column ho to wahan, aur hamesha
    // activity_log mein record (best-effort).
    suspend fun approveSchoolStudents(
        school: JSONObject, eligible: List<JSONObject>,
        byLogin: String, byName: String
    ): Pair<Int, Int> {
        val schoolId = school.str("id")
        val rows = eligible.filter { s ->
            val approval = s.str("approval_status").lowercase()
            approval != "rejected" &&
                (approval == "pending" || approval.isEmpty() ||
                    (s.str("fee_status").lowercase() != "paid" &&
                        s.optInt("fee_amount", 0) > 0))
        }
        if (schoolId.isEmpty() || rows.isEmpty()) return 0 to 0
        val now = java.time.Instant.now().toString()
        val actor = byLogin.ifEmpty { byName }
        // Group: 0 = pending + fee, 1 = pending free, 2 = approved unpaid.
        // Fee amount ke hisaab se bhi baanto taaki fee_amount sahi save ho.
        val groups = rows.groupBy { s ->
            val approval = s.str("approval_status").lowercase()
            val amount = maxOf(0, s.optInt("fee_amount", 0))
            val kind = when {
                approval == "approved" -> 2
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
                // approval_status column hi na ho (bahut purani database):
                // fee pending wale hi paid honge, dobara tap par kuch nahi.
                if (kind != 0) throw e
                val feePath = "$base&fee_status=eq.pending"
                val result = patchStudents(
                    feePath,
                    JSONObject().put("fee_status", "paid").put("fee_amount", amount)
                )
                for (i in 0 until result.length()) updated.add(result.getJSONObject(i))
            }
        }
        val count = updated.size
        val totalFee = updated
            .filter { it.str("fee_status").lowercase() == "paid" }
            .sumOf { maxOf(0, it.optInt("fee_amount", 0)) }
        if (count > 0) {
            // Naye paid formon ka commission freeze (ek baar entries lao).
            try {
                val frozenIds = commissionEntries()
                    .filter { e ->
                        e.str("entry_type") == "form" ||
                            e.str("note").startsWith("form-commission:")
                    }
                    .map { e ->
                        e.str("student_id").ifEmpty {
                            e.str("note").split(":").getOrNull(1) ?: ""
                        }
                    }
                    .filter { it.isNotEmpty() }.toMutableSet()
                val rate = maxOf(0.0, school.optDouble("commission_rate", 0.0))
                updated.filter {
                    it.str("fee_status").lowercase() == "paid" &&
                        it.optInt("fee_amount", 0) > 0
                }.forEach { s ->
                    if (freezeCommission(s.str("id"), s.str("roll_number"),
                            schoolId, rate, actor, frozenIds)
                    ) frozenIds.add(s.str("id"))
                }
            } catch (e: Exception) { /* approval ho gaya, commission website par check hoga */ }
            try {
                request("activity_log", "POST", JSONObject()
                    .put("admin_login", byLogin.ifEmpty { "unknown" })
                    .put("action", "School Payment Approved")
                    .put("details", "[school-approve:$schoolId] ${school.str("name")}" +
                        (if (school.str("school_code").isEmpty()) ""
                        else " (${school.str("school_code")})") +
                        " — $count form(s) approved, payment Rs $totalFee." +
                        " Approved by ${byName.ifEmpty { byLogin }}" +
                        (if (byLogin.isEmpty() || byLogin == byName) ""
                        else " ($byLogin)") + "."))
            } catch (e: Exception) { /* approval ho gaya, record best-effort hai */ }
        }
        return count to totalFee
    }

    // Kisne kab school approve kiya — activity_log ka record.
    // Table/record na ho to khaali list (screen par purana approval_at dikhega).
    suspend fun schoolApprovalLog(): List<JSONObject> {
        return try {
            val rows = getArray(
                "activity_log?select=admin_login,action,details,created_at" +
                    "&action=eq.${enc("School Payment Approved")}" +
                    "&order=created_at.desc&limit=500"
            )
            (0 until rows.length()).map { rows.getJSONObject(it) }
        } catch (e: Exception) { emptyList() }
    }

    suspend fun settings(): JSONObject {
        val rows = getArray("exam_settings?select=*&id=eq.1")
        return if (rows.length() > 0) rows.getJSONObject(0) else JSONObject()
    }

    suspend fun updateSettings(payload: JSONObject) {
        payload.put("updated_at", java.time.Instant.now().toString())
        request("exam_settings?id=eq.1", "PATCH", payload)
    }

    suspend fun centres(): List<JSONObject> {
        // Kram website jaisa: pehle bana centre pehle bharega.
        val rows = try {
            getArray("exam_centres?select=id,name,address,capacity,created_at&order=created_at.asc&limit=500")
        } catch (e: Exception) {
            getArray("exam_centres?select=id,name,address,capacity&order=name.asc&limit=500")
        }
        return (0 until rows.length()).map { rows.getJSONObject(it) }
    }

    suspend fun answerKeys(): List<JSONObject> {
        val rows = getArray("answer_key?select=class_group,set_code,answers&limit=50")
        return (0 until rows.length()).map { rows.getJSONObject(it) }
    }

    suspend fun results(): List<JSONObject> {
        val rows = getArray("results?select=roll_number,marks,total_marks,correct_count,wrong_count,needs_review&order=marks.desc&limit=2000")
        return (0 until rows.length()).map { rows.getJSONObject(it) }
    }
}

val CATEGORIES = listOf("Class 3-5", "Class 6-8", "Class 9-10", "Class 11-12")
val SUFFIX = mapOf("Class 3-5" to "3_5", "Class 6-8" to "6_8", "Class 9-10" to "9_10", "Class 11-12" to "11_12")


// Website jaisa master switch: common OFF = sab OFF, chahe purana
// category switch ON pada ho. Category OPEN save ho to common ON,
// baaki khaali category CLOSED (partial release sahi rahe).
fun releaseOpen(settings: JSONObject, cat: String, admit: Boolean): Boolean {
    val common = settings.optBoolean(if (admit) "admit_card_released" else "result_published", false)
    if (!common) return false
    val sfx = SUFFIX[cat] ?: return common
    val key = if (admit) "admit_card_released_class_$sfx" else "result_published_class_$sfx"
    if (!settings.isNull(key) && !settings.optBoolean(key, false)) return false
    val date = settings.str(if (admit) "admit_release_date_class_$sfx" else "result_release_date_class_$sfx")
    if (date.matches(Regex("\\d{4}-\\d{2}-\\d{2}")) &&
        date > java.time.LocalDate.now().toString()) return false
    return if (settings.isNull(key)) common else settings.optBoolean(key, false)
}

fun releaseTogglePayload(settings: JSONObject, cat: String, admit: Boolean, value: Boolean): JSONObject {
    val payload = JSONObject()
    val commonKey = if (admit) "admit_card_released" else "result_published"
    fun keyOf(c: String) = (if (admit) "admit_card_released_class_" else "result_published_class_") + SUFFIX[c]
    payload.put(keyOf(cat), value)
    if (value) {
        payload.put(commonKey, true)
        CATEGORIES.forEach { c -> if (c != cat && settings.isNull(keyOf(c))) payload.put(keyOf(c), false) }
    }
    return payload
}

// Notice body ke aakhir wala image/sponsor marker app mein kabhi
// raw na dikhe; sirf asal likha hua text dikhe.
fun cleanNoticeBody(body: String): String =
    body.replace(Regex("\\[\\[BG_NOTICE_IMAGES_V1:[A-Za-z0-9_-]+\\]\\]\\s*$"), "").trim()

fun noticeIsSponsor(body: String): Boolean {
    val m = Regex("\\[\\[BG_NOTICE_IMAGES_V1:([A-Za-z0-9_-]+)\\]\\]").find(body) ?: return false
    return try {
        val json = String(android.util.Base64.decode(m.groupValues[1],
            android.util.Base64.URL_SAFE or android.util.Base64.NO_WRAP), Charsets.UTF_8)
        JSONObject(json).optString("kind") == "sponsor"
    } catch (e: Exception) { false }
}

fun categoryOf(student: JSONObject): String {
    val saved = student.optString("exam_category").trim()
    if (saved in CATEGORIES) return saved
    val n = Regex("\\d+").find(student.optString("class"))?.value?.toIntOrNull() ?: return "All"
    return when (n) {
        in 3..5 -> "Class 3-5"; in 6..8 -> "Class 6-8"
        in 9..10 -> "Class 9-10"; in 11..12 -> "Class 11-12"; else -> "All"
    }
}

fun JSONObject.str(key: String): String =
    if (isNull(key)) "" else optString(key).trim()
