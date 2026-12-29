package com.bgscholar.admin

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException

// Offline attendance queue (v2.0).
//
// Exam centre par internet chala jaye to bhi "Mark Present" kaam karta hai:
// mark phone ke SharedPreferences queue mein save ho jata hai, screen par
// Present count mein turant jud jata hai, aur internet aane par
// (app/screen dobara khulne par auto, ya "Sync Now" button se) server par
// bhej diya jata hai. Queue alag prefs file mein hai taaki Logout
// (jo sirf "bg_admin" clear karta hai) pending attendance na mita de.
//
// Saath mein centre ke students ki halki si copy (sirf attendance ke liye
// zaroori fields — mobile/father name nahi) bhi cache hoti hai, taaki app
// band karke bina internet dobara kholne par bhi list dikhe aur mark ho sake.
data class QueuedAttendance(
    val roll: String,
    val name: String,
    val markedBy: String,
    val centreId: String,
    val examYear: Int,
    val queuedAt: Long
)

data class AttendanceSnapshot(
    val centreId: String,
    val centreName: String,
    val students: List<JSONObject>,
    val presentRolls: Set<String>,
    val settings: JSONObject?
)

object OfflineAttendance {
    private const val PREFS = "bg_offline_attendance"
    private const val KEY_QUEUE = "queue_json"
    private const val KEY_SNAPSHOT = "snapshot_json"

    private fun prefs(ctx: Context) =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    // ---------------- Queue ----------------

    fun queue(ctx: Context): List<QueuedAttendance> {
        val raw = prefs(ctx).getString(KEY_QUEUE, "") ?: ""
        if (raw.isBlank()) return emptyList()
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                val roll = o.optString("roll_number")
                if (roll.isBlank()) null else QueuedAttendance(
                    roll = roll,
                    name = o.optString("student_name"),
                    markedBy = o.optString("marked_by"),
                    centreId = o.optString("centre_id"),
                    examYear = o.optInt("exam_year", 0),
                    queuedAt = o.optLong("queued_at", 0L)
                )
            }
        } catch (e: Exception) {
            emptyList()
        }
    }

    private fun saveQueue(ctx: Context, items: List<QueuedAttendance>) {
        val arr = JSONArray()
        items.forEach { q ->
            arr.put(
                JSONObject()
                    .put("roll_number", q.roll)
                    .put("student_name", q.name)
                    .put("marked_by", q.markedBy)
                    .put("centre_id", q.centreId)
                    .put("exam_year", q.examYear)
                    .put("queued_at", q.queuedAt)
            )
        }
        // commit() (apply nahi): app turant band ho jaye to bhi queue safe rahe.
        prefs(ctx).edit().putString(KEY_QUEUE, arr.toString()).commit()
    }

    /** Queue mein daalo (ek roll ek hi baar). Return: kul pending count. */
    fun enqueue(ctx: Context, item: QueuedAttendance): Int {
        val items = queue(ctx).filter { it.roll != item.roll } + item
        saveQueue(ctx, items)
        return items.size
    }

    /** Offline mark wapas lena ho to queue se hatao. Return: bacha pending count. */
    fun removeFromQueue(ctx: Context, roll: String): Int {
        val items = queue(ctx).filter { it.roll != roll }
        saveQueue(ctx, items)
        return items.size
    }

    fun queuedRolls(ctx: Context): Set<String> = queue(ctx).map { it.roll }.toSet()

    fun pendingCount(ctx: Context): Int = queue(ctx).size

    // ---------------- Internet check ----------------

    fun isOnline(ctx: Context): Boolean {
        return try {
            val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return false
            val network = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(network) ?: return false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        } catch (e: Exception) {
            // Check na ho paye to koshish karne do — sync fail hoga to queue bachi rahegi.
            true
        }
    }

    /**
     * Mark server par bhejte waqt fail hua — kya use offline queue mein daalna hai?
     * Network gaya (IOException) ya server 5xx = haan, baad mein sync ho jayega.
     * 4xx (galat data) = nahi, queue mein hamesha atka rahega.
     */
    fun shouldQueue(e: Exception): Boolean {
        if (e is IOException) return true
        val msg = e.message ?: return true
        val code = Regex("Server error (\\d+)").find(msg)?.groupValues?.get(1)?.toIntOrNull()
        return code == null || code >= 500
    }

    fun isAlreadyMarked(e: Exception): Boolean =
        (e.message ?: "").contains("Server error 409")

    /**
     * Queue server par bhejo. Har safal mark turant queue se hat jata hai,
     * pehli nakami par ruk jata hai (internet gaya hoga — baaki queue mein
     * safe hain). Server par pehle se Present (409) bhi safal mana jata hai.
     * Return: (sync hue, bache pending).
     */
    suspend fun sync(ctx: Context): Pair<Int, Int> {
        var synced = 0
        for (item in queue(ctx)) {
            try {
                Api.markPresent(item.roll, item.name, item.markedBy, item.centreId, item.examYear)
            } catch (e: Exception) {
                if (!isAlreadyMarked(e)) break
            }
            removeFromQueue(ctx, item.roll)
            synced++
        }
        return synced to pendingCount(ctx)
    }

    // ---------------- Students snapshot (offline list ke liye) ----------------

    fun saveSnapshot(
        ctx: Context,
        ownerLoginId: String,
        centreId: String,
        centreName: String,
        students: List<JSONObject>,
        presentRolls: Set<String>,
        settings: JSONObject?
    ) {
        if (centreId.isBlank() || students.isEmpty()) return
        try {
            val arr = JSONArray()
            students.forEach { s ->
                // Sirf attendance list ke liye zaroori fields; mobile, father
                // name jaisi personal jaankari cache mein nahi rakhi jati.
                val o = JSONObject()
                listOf(
                    "roll_number", "name", "class", "exam_category",
                    "seat_number", "paper_set", "exam_shift", "exam_year", "centre_id"
                ).forEach { k -> if (s.has(k) && !s.isNull(k)) o.put(k, s.opt(k)) }
                arr.put(o)
            }
            val root = JSONObject()
                .put("owner", ownerLoginId)
                .put("centre_id", centreId)
                .put("centre_name", centreName)
                .put("students", arr)
                .put("present", JSONArray(presentRolls.toList()))
                .put("settings", settings ?: JSONObject())
            prefs(ctx).edit().putString(KEY_SNAPSHOT, root.toString()).apply()
        } catch (e: Exception) {
            // Cache fail ho to koi nuksan nahi — online list waise hi chalegi.
        }
    }

    /** Cache sirf usi admin ko dikhe jisne use banaya tha. */
    fun loadSnapshot(ctx: Context, ownerLoginId: String): AttendanceSnapshot? {
        val raw = prefs(ctx).getString(KEY_SNAPSHOT, "") ?: ""
        if (raw.isBlank()) return null
        return try {
            val root = JSONObject(raw)
            if (root.optString("owner") != ownerLoginId) return null
            val arr = root.optJSONArray("students") ?: return null
            val students = (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
            if (students.isEmpty()) return null
            val presentArr = root.optJSONArray("present") ?: JSONArray()
            val present = (0 until presentArr.length())
                .map { presentArr.optString(it) }.filter { it.isNotBlank() }.toSet()
            val settings = root.optJSONObject("settings")
            AttendanceSnapshot(
                centreId = root.optString("centre_id"),
                centreName = root.optString("centre_name"),
                students = students,
                presentRolls = present,
                settings = if (settings == null || settings.length() == 0) null else settings
            )
        } catch (e: Exception) {
            null
        }
    }
}
