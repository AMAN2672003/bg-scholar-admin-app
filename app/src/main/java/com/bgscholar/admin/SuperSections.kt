package com.bgscholar.admin

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import org.json.JSONObject

// Super Admin "All Work": website menu jaisi grouping, kaam ke tile saamne.
@Composable
fun SuperMoreScreen(state: AppState, loginId: String, onLogout: () -> Unit, refresh: () -> Unit) {
    var section by remember { mutableStateOf("") }
    if (section.isNotEmpty()) {
        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier.fillMaxWidth().background(Color.White).padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = { section = "" }) { Icon(Icons.Filled.ArrowBack, "Back", tint = RoyalBlue) }
                Text(section, fontWeight = FontWeight.ExtraBold, color = RoyalBlue, fontSize = 18.sp)
            }
            SuperSectionBody(section, state, loginId, refresh)
        }
        return
    }
    // Grouping aur kram website menu (menu.js) jaisa hi.
    val groups: List<Pair<String, List<Pair<String, ImageVector>>>> = listOf(
        "1. Preparation" to listOf(
            "Exam Settings" to Icons.Filled.Settings,
            "Exam Day & Shift by Class" to Icons.Filled.DateRange,
            "Centres" to Icons.Filled.Place,
            "Rooms & Seats" to Icons.Filled.List,
            "Students" to Icons.Filled.Person,
            "Admit Card" to Icons.Filled.CheckCircle,
            "Syllabus" to Icons.Filled.List,
            "Sample Papers" to Icons.Filled.Edit,
            "Rewards" to Icons.Filled.Star
        ),
        "2. Exam Day" to listOf(
            "Attendance Centre Allow" to Icons.Filled.Lock,
            "Mark Attendance" to Icons.Filled.CheckCircle,
            "Attendance List" to Icons.Filled.List,
            "OMR Sheet" to Icons.Filled.Edit,
            "OMR Check" to Icons.Filled.Refresh,
            "Scan OMR Sheet" to Icons.Filled.CheckCircle,
            "Answer Key" to Icons.Filled.Edit,
            "Question Paper Packets" to Icons.Filled.List,
            "Room Duty / Staff List" to Icons.Filled.Person,
            "Exam Day Status" to Icons.Filled.Info,
            "OMR Bundle Account" to Icons.Filled.List
        ),
        "3. Result" to listOf(
            "Results" to Icons.Filled.Star,
            "Objections" to Icons.Filled.Warning,
            "Merit / Toppers" to Icons.Filled.Star,
            "Prize Payments" to Icons.Filled.Star,
            "Certificates" to Icons.Filled.CheckCircle
        ),
        "4. Money & Schools" to listOf(
            "Fees" to Icons.Filled.Star,
            "Add New School" to Icons.Filled.Add,
            "Schools & Commission" to Icons.Filled.Home
        ),
        "5. More" to listOf(
            "Notices" to Icons.Filled.Info,
            "Admin Users" to Icons.Filled.Lock,
            "Reports / Backup" to Icons.Filled.List,
            "Work Record" to Icons.Filled.List,
            "Help / Guide" to Icons.Filled.Info,
            "About" to Icons.Filled.Info
        )
    )
    LazyColumn(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        groups.forEach { (group, tiles) ->
            item { Text(group, fontWeight = FontWeight.Bold, color = RoyalBlue, fontSize = 16.sp) }
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    tiles.chunked(2).forEach { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            row.forEach { (label, icon) ->
                                Card(
                                    Modifier.weight(1f).clickable { section = label },
                                    shape = RoundedCornerShape(16.dp)
                                ) {
                                    Column(Modifier.padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                        Icon(icon, label, tint = BrightBlue, modifier = Modifier.size(30.dp))
                                        Spacer(Modifier.height(6.dp))
                                        Text(label, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                                        val badge = when (label) {
                                            "Centres" -> "${state.centres.size}"
                                            "Students" -> "${state.students.size}"
                                            "OMR Check" -> "${state.results.size} checked"
                                            "Answer Key" -> "${keysFilled(state.keys, state.settings)}/12"
                                            "Results" -> "${state.results.size}"
                                            "Fees" -> "${state.students.count { it.str("fee_status").lowercase() == "pending" }} pending"
                                            else -> ""
                                        }
                                        if (badge.isNotEmpty())
                                            Text(badge, color = RoyalBlue, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                    }
                                }
                            }
                            if (row.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
        }
        item {
            Button(
                onClick = onLogout, modifier = Modifier.fillMaxWidth().height(52.dp),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Red)
            ) { Text("Logout", fontWeight = FontWeight.Bold, fontSize = 16.sp) }
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
fun SuperSectionBody(section: String, state: AppState, loginId: String, refresh: () -> Unit) {
    var message by remember(section) { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    fun act(label: String, block: suspend () -> Unit) {
        scope.launch {
            try { block(); message = "$label done."; refresh() }
            catch (e: Exception) { message = "Could not save. Check internet / details." }
        }
    }
    Column(Modifier.fillMaxSize()) {
        if (message.isNotEmpty())
            Text(message, Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                color = if (message.startsWith("Could")) Red else Green, fontWeight = FontWeight.SemiBold)
        when (section) {
            // 1. Preparation
            "Exam Settings" -> SettingsSection(state)
            "Exam Day & Shift by Class" -> ExamPlanScreen(state) { refresh() }
            "Centres" -> CentresSection(state, ::act)
            "Rooms & Seats", "Rooms & Seating" -> RoomsSection(state, ::act)
            "Students" -> StudentsScreen(state) { refresh() }
            "Admit Card" -> ReleaseSection(state, admit = true, ::act)
            "Syllabus" -> SyllabusSection()
            "Sample Papers" -> SamplePapersSection()
            "Rewards" -> RewardsSection()
            // 2. Exam Day (scan button sirf scan ke liye)
            "Attendance Centre Allow" -> AttendanceCentreAllowSection(state, loginId)
            "Mark Attendance", "Scan Attendance" -> Column(Modifier.padding(16.dp)) {
                ScanWebButton("Chrome se Scan Attendance", "https://bg-scholar-program.vercel.app/admin/scan-attendance")
            }
            "Attendance List", "Attendance" -> AttendanceListSection(state)
            "OMR Sheet" -> OmrSheetSection(state)
            "OMR Check", "OMR & Recheck" -> OmrScreen(loginId, "Recheck")
            "Scan OMR Sheet" -> Column(Modifier.padding(16.dp)) {
                ScanWebButton("Chrome se Scan OMR Sheet", "https://bg-scholar-program.vercel.app/admin/scan-omr")
            }
            "Answer Key", "Answer Keys" -> AnswerKeyFill(state, ::act)
            "Question Paper Packets" -> PaperPacketsSection(state)
            "Room Duty / Staff List" -> RoomDutySection(state, loginId)
            "Exam Day Status" -> ExamDayStatusSection(state)
            "OMR Bundle Account" -> OmrBundleSection(state, loginId)
            // 3. Result
            "Results" -> ResultsSection(state, ::act)
            "Objections" -> ObjectionsSection()
            "Merit / Toppers" -> MeritToppersSection(state)
            "Prize Payments" -> PrizePaymentsSection(state, loginId)
            "Certificates" -> CertificatesSection(state)
            // 4. Money & Schools
            "Fees" -> FeesSection(state, loginId, ::act)
            "Add New School" -> SchoolScreen("Schools", loginId, loginId)
            "Schools & Commission" -> SchoolScreen("Commission", loginId, loginId)
            // 5. More
            "Notices" -> NoticesSection(::act)
            "Admin Users", "Admins" -> AdminsSection(state)
            "Reports / Backup" -> ReportsBackupSection(state)
            "Work Record" -> WorkRecordSection()
            "Help / Guide" -> HelpGuideSection()
            "About" -> RoleMoreScreen("super_admin") {}
            else -> Text(section, Modifier.padding(16.dp))
        }
    }
}

typealias Act = (String, suspend () -> Unit) -> Unit

// ---------- Centres & Seats (website Step 1-2, 4 jaisa) ----------
// Kram: Centre banao -> usi centre ke andar Rooms and Seats -> room ki Seat List.

private fun currentExamYear(state: AppState): Int =
    state.settings?.optInt("current_exam_year", 0)?.takeIf { it > 0 }
        ?: java.time.LocalDate.now().year

// Asal shift: category shift set ho to wahi, warna allot hui exam_shift.
private fun shiftOf(state: AppState, s: JSONObject): Int {
    val catShift = state.settings?.optInt("exam_shift_class_${SUFFIX[categoryOf(s)]}", 0) ?: 0
    return if (catShift in 1..3) catShift
    else s.optInt("exam_shift", 0).takeIf { it in 1..3 } ?: 1
}

// Current saal ke students (exam_year null = current saal), website kram:
// shift -> room -> seat -> roll.
private fun centreStudentsOf(state: AppState, centreId: String): List<JSONObject> {
    val year = currentExamYear(state)
    return state.students
        .filter {
            it.str("centre_id") == centreId &&
                (it.optInt("exam_year", 0) == 0 || it.optInt("exam_year", 0) == year)
        }
        .sortedWith(compareBy<JSONObject> { shiftOf(state, it) }
            .thenComparator { a, b -> compareRoomNames(a.str("room_number"), b.str("room_number")) }
            .thenBy { it.optInt("seat_number", 0).takeIf { n -> n > 0 } ?: 9999 }
            .thenBy { it.str("roll_number") })
}

private fun perShiftMax(state: AppState, list: List<JSONObject>): Int =
    list.groupBy { shiftOf(state, it) }.values.maxOfOrNull { it.size } ?: 0

// Paper set: save ho to wahi, warna roll number se (website assignedSet).
private fun assignedSetOf(s: JSONObject): String {
    val saved = s.str("paper_set").uppercase()
    if (saved in listOf("A", "B", "C")) return saved
    val sum = s.str("roll_number").filter { it.isDigit() }.sumOf { it.digitToInt() }
    return listOf("A", "B", "C")[sum % 3]
}

// Room 1, Room 2, ... Room 10 sahi kram mein (website compareRoomNames).
private fun compareRoomNames(a: String, b: String): Int {
    fun chunks(t: String) = Regex("\\d+|\\D+").findAll(t.lowercase()).map { it.value }.toList()
    val ca = chunks(a); val cb = chunks(b)
    for (i in 0 until minOf(ca.size, cb.size)) {
        val x = ca[i]; val y = cb[i]
        val c = if (x[0].isDigit() && y[0].isDigit())
            x.trimStart('0').length.compareTo(y.trimStart('0').length)
                .takeIf { it != 0 } ?: x.compareTo(y)
        else x.compareTo(y)
        if (c != 0) return c
    }
    return ca.size.compareTo(cb.size)
}


// Sequential fill (website planSequentialAllotment jaisa): Room 1 full,
// phir Room 2, centre full to agla centre. Return updates list:
// [studentId, centreId, roomName, seat, paperSet, shift]
private fun sequentialAllotPlan(
    state: AppState, rooms: List<JSONObject>
): List<List<String>> {
    val year = currentExamYear(state)
    val current = state.students.filter {
        it.optInt("exam_year", 0) == 0 || it.optInt("exam_year", 0) == year
    }
    val centreIds = state.centres.map { it.str("id") }.toSet()
    fun roomNames(cid: String) = rooms.filter { it.str("centre_id") == cid }
        .map { it.str("name") }.toSet()
    fun isSeated(st: JSONObject): Boolean {
        val cid = st.str("centre_id")
        if (cid.isEmpty() || cid !in centreIds) return false
        if (st.optInt("seat_number", 0) <= 0) return false
        val names = roomNames(cid)
        return names.isEmpty() || st.str("room_number") in names
    }
    val queue = current.filter { !isSeated(it) }
        .sortedWith(compareBy<JSONObject> { it.str("created_at") }
            .thenBy { it.str("roll_number") })
        .toMutableList()
    val seated = current.filter { isSeated(it) }.toMutableList()
    val counts = mutableMapOf<String, Int>()
    seated.forEach { counts[assignedSetOf(it)] = (counts[assignedSetOf(it)] ?: 0) + 1 }
    val enabled = (1..3).filter {
        state.settings?.str("shift${it}_time")?.isNotEmpty() == true
    }.ifEmpty { listOf(1) }
    fun eligibleShift(st: JSONObject): Int? {
        val cs = state.settings?.optInt("exam_shift_class_${SUFFIX[categoryOf(st)]}", 0) ?: 0
        return if (cs in 1..3) cs else null
    }
    val updates = mutableListOf<List<String>>()
    for (shift in enabled) {
        for (centre in state.centres) {
            val cid = centre.str("id")
            val roomDefs = rooms.filter { it.str("centre_id") == cid }
                .sortedWith { a, b -> compareRoomNames(a.str("name"), b.str("name")) }
                .ifEmpty { listOf(JSONObject().put("name", "")
                    .put("capacity", centre.optInt("capacity", 0))) }
            for (roomDef in roomDefs) {
                val cap = roomDef.optInt("capacity", 0)
                val roomName = roomDef.str("name")
                val taken = mutableMapOf<Int, String>()
                // Category-wise alag room (website niyam): ek room +
                // shift mein sirf ek hi class category.
                val roomCategories = seated.filter {
                    it.str("centre_id") == cid && shiftOf(state, it) == shift &&
                        it.str("room_number") == roomName
                }.map { categoryOf(it) }.toMutableSet()
                var filled = 0
                seated.filter {
                    it.str("centre_id") == cid && shiftOf(state, it) == shift &&
                        it.str("room_number") == roomName
                }.forEach {
                    filled++
                    val seat = it.optInt("seat_number", 0)
                    if (seat > 0) taken[seat] = assignedSetOf(it)
                }
                for (seat in 1..cap) {
                    if (filled >= cap) break
                    if (taken.containsKey(seat)) continue
                    if (roomCategories.size > 1) break
                    val idx = queue.indexOfFirst {
                        val e = eligibleShift(it)
                        (e == null || e == shift) &&
                            (roomCategories.isEmpty() || categoryOf(it) in roomCategories)
                    }
                    if (idx < 0) break
                    val st = queue.removeAt(idx)
                    val avoid = listOfNotNull(taken[seat - 1], taken[seat + 1])
                    val paperSet = listOf("A", "B", "C")
                        .filter { it !in avoid }
                        .ifEmpty { listOf("A", "B", "C") }
                        .minByOrNull { counts[it] ?: 0 } ?: "A"
                    counts[paperSet] = (counts[paperSet] ?: 0) + 1
                    taken[seat] = paperSet; filled++
                    roomCategories.add(categoryOf(st))
                    updates.add(listOf(st.str("id"), cid, roomName,
                        seat.toString(), paperSet, shift.toString()))
                    seated.add(JSONObject()
                        .put("centre_id", cid).put("room_number", roomName)
                        .put("seat_number", seat).put("paper_set", paperSet)
                        .put("exam_shift", shift))
                }
            }
        }
    }
    return updates
}

@Composable
fun CentresSection(state: AppState, act: Act) {
    var showAdd by remember { mutableStateOf(false) }
    var edit by remember { mutableStateOf<JSONObject?>(null) }
    var remove by remember { mutableStateOf<JSONObject?>(null) }
    var expandedId by remember { mutableStateOf("") }
    var rooms by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var roomsLoading by remember { mutableStateOf(true) }
    var tick by remember { mutableStateOf(0) }
    LaunchedEffect(state.centres, tick) {
        rooms = try { Api.rooms() } catch (e: Exception) { emptyList() }
        roomsLoading = false
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
        Button(onClick = { showAdd = true }, Modifier.fillMaxWidth().height(50.dp),
            shape = RoundedCornerShape(14.dp)) {
            Icon(Icons.Filled.Add, null); Spacer(Modifier.width(8.dp))
            Text("Add Centre", fontWeight = FontWeight.Bold, fontSize = 16.sp)
        }
        Spacer(Modifier.height(10.dp))
        val waitingCount = run {
            val year = currentExamYear(state)
            val centreIds = state.centres.map { it.str("id") }.toSet()
            state.students.count {
                (it.optInt("exam_year", 0) == 0 || it.optInt("exam_year", 0) == year) &&
                    (it.str("centre_id").isEmpty() || it.str("centre_id") !in centreIds ||
                        it.optInt("seat_number", 0) <= 0)
            }
        }
        Button(
            onClick = {
                act("Seat allotment") {
                    val plan = sequentialAllotPlan(state, rooms)
                    if (plan.isEmpty())
                        throw Exception("Koi seat khaali nahi / koi student waiting nahi.")
                    plan.forEach { u ->
                        Api.saveAllotment(u[0], u[1], u[2].ifEmpty { null }, u[3], u[4], u[5].toInt())
                    }
                    tick++
                }
            },
            Modifier.fillMaxWidth().height(54.dp), shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Green)
        ) {
            Text(
                "Allot Seats in One Click ($waitingCount waiting) — Room 1 Full, Then Room 2",
                fontWeight = FontWeight.Bold, fontSize = 15.sp
            )
        }
        Text(
            "Har category ka alag room (Class 3-5, 6-8, 9-10, 11-12). Room 1 full, phir Room 2 — centre full to agla centre. " +
                "Centre delete ho to students yahi se naye centre par re-allot honge, " +
                "phir Admit Card regenerate karo.",
            color = Color.Gray, fontSize = 13.sp,
            modifier = Modifier.padding(vertical = 8.dp)
        )
        if (state.centres.isEmpty())
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("No centre yet. Tap Add Centre.", color = Color.Gray, fontSize = 16.sp)
            }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(state.centres, key = { it.str("id") }) { c ->
                val mine = centreStudentsOf(state, c.str("id"))
                val centreRooms = rooms.filter { it.str("centre_id") == c.str("id") }
                // Room bane hon to kul seat room ka yog, warna centre capacity.
                val seats = if (centreRooms.isNotEmpty())
                    centreRooms.sumOf { it.optInt("capacity", 0) } else c.optInt("capacity", 0)
                Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp)) {
                    Column(Modifier.padding(14.dp)) {
                        Text(c.str("name"), fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                        if (c.str("address").isNotEmpty())
                            Text(c.str("address"), color = Color.Gray, fontSize = 13.sp)
                        Text(
                            "${centreRooms.size} rooms  •  $seats seats  •  ${mine.size} filled  •  " +
                                if (mine.size >= seats && seats > 0) "Seats Full"
                                else "${maxOf(0, seats - mine.size)} seats empty",
                            color = RoyalBlue, fontWeight = FontWeight.Bold, fontSize = 14.sp
                        )
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = {
                                    expandedId = if (expandedId == c.str("id")) "" else c.str("id")
                                },
                                Modifier.weight(1f), shape = RoundedCornerShape(12.dp)
                            ) { Text("Rooms", fontWeight = FontWeight.Bold, fontSize = 14.sp) }
                            OutlinedButton(
                                onClick = { edit = c },
                                Modifier.weight(1f), shape = RoundedCornerShape(12.dp)
                            ) { Text("Edit", fontWeight = FontWeight.Bold, fontSize = 14.sp) }
                            OutlinedButton(
                                onClick = { remove = c },
                                Modifier.weight(1f), shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = Red)
                            ) { Text("Delete", fontWeight = FontWeight.Bold, fontSize = 14.sp) }
                        }
                        if (expandedId == c.str("id")) {
                            Spacer(Modifier.height(12.dp))
                            HorizontalDivider()
                            Spacer(Modifier.height(12.dp))
                            if (roomsLoading) CircularProgressIndicator(color = RoyalBlue)
                            else CentreRoomsPanel(c, state, rooms, act) { tick++ }
                        }
                    }
                }
            }
            item { Spacer(Modifier.height(8.dp)) }
        }
    }
    if (showAdd) CentreDialog(null, onClose = { showAdd = false }) { name, address, cap ->
        // Naya centre bante hi uske Rooms khul jayein — room-wise sheet wahin se.
        act("Centre added") {
            val row = Api.addCentre(name, address, cap)
            if (row.str("id").isNotEmpty()) expandedId = row.str("id")
        }
        showAdd = false
    }
    edit?.let { c ->
        val centreRooms = rooms.filter { it.str("centre_id") == c.str("id") }
        CentreDialog(
            c,
            roomsCapacity = if (centreRooms.isNotEmpty())
                centreRooms.sumOf { it.optInt("capacity", 0) } else null,
            minCapacity = perShiftMax(state, centreStudentsOf(state, c.str("id"))),
            onClose = { edit = null }
        ) { name, address, cap ->
            act("Centre saved") { Api.updateCentre(c.str("id"), name, address, cap) }
            edit = null
        }
    }
    remove?.let { c ->
        val count = centreStudentsOf(state, c.str("id")).size
        AlertDialog(
            onDismissRequest = { remove = null },
            title = { Text("Delete Centre") },
            text = {
                Text(
                    if (count > 0)
                        "Delete centre \"${c.str("name")}\"?\n\n$count students are allotted here. " +
                            "They will go to the Waiting List. Create the new centre, then tap " +
                            "\"Allot Seats in One Click\" — Room 1 full, then Room 2, then the next centre. " +
                            "After that regenerate admit cards so they show the new centre. " +
                            "The students and their forms will not be deleted.\n\nThis cannot be undone."
                    else
                        "Delete centre \"${c.str("name")}\"?\n\nNo student is allotted here, " +
                            "so no student will be affected.\n\nThis cannot be undone."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        act("Centre deleted") {
                            Api.deleteCentre(c.str("id"), currentExamYear(state), count)
                        }
                        if (expandedId == c.str("id")) expandedId = ""
                        remove = null; tick++
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Red)
                ) { Text("Delete Centre", fontWeight = FontWeight.Bold) }
            },
            dismissButton = { TextButton(onClick = { remove = null }) { Text("Cancel") } }
        )
    }
}

@Composable
fun CentreDialog(
    existing: JSONObject?,
    roomsCapacity: Int? = null,
    minCapacity: Int = 1,
    onClose: () -> Unit,
    onSave: (String, String, Int) -> Unit
) {
    var name by remember { mutableStateOf(existing?.str("name") ?: "") }
    var address by remember { mutableStateOf(existing?.str("address") ?: "") }
    var capacity by remember {
        mutableStateOf(
            (roomsCapacity ?: existing?.optInt("capacity", 0))?.takeIf { it > 0 }?.toString() ?: ""
        )
    }
    var err by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(if (existing == null) "Add Centre" else "Edit Centre") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("Centre Name *") }, singleLine = true)
                OutlinedTextField(address, { address = it }, label = { Text("Address") }, singleLine = true)
                OutlinedTextField(
                    capacity, { capacity = it },
                    label = { Text("Total Seats *") }, singleLine = true,
                    enabled = roomsCapacity == null
                )
                if (roomsCapacity != null)
                    Text(
                        "Total seats are $roomsCapacity, as per the rooms. " +
                            "To change seats, change the rooms.",
                        color = Color.Gray, fontSize = 13.sp
                    )
                if (existing == null)
                    Text(
                        "After saving, tap Rooms on the centre to add rooms and see the room-wise seat list.",
                        color = Color.Gray, fontSize = 13.sp
                    )
                if (err.isNotEmpty()) Text(err, color = Red, fontSize = 14.sp)
            }
        },
        confirmButton = {
            Button(onClick = {
                val cap = roomsCapacity ?: capacity.trim().toIntOrNull()
                when {
                    name.isBlank() -> err = "Write the centre name."
                    cap == null || cap < 1 -> err = "Keep total seats as a whole number of 1 or more."
                    cap < minCapacity -> err =
                        "Capacity cannot be $cap. $minCapacity students are already allotted " +
                            "in one shift. Keep at least $minCapacity seats."
                    else -> onSave(name.trim(), address.trim(), cap)
                }
            }) { Text("Save Centre") }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("Cancel") } }
    )
}

// Ek centre ke andar: Rooms and Seats + har room ki Seat List.
@Composable
fun CentreRoomsPanel(
    centre: JSONObject, state: AppState, rooms: List<JSONObject>,
    act: Act, onRoomsChanged: () -> Unit
) {
    val centreId = centre.str("id")
    val centreRooms = rooms.filter { it.str("centre_id") == centreId }
        .sortedWith { a, b -> compareRoomNames(a.str("name"), b.str("name")) }
    val mine = centreStudentsOf(state, centreId)
    val roomSeats = centreRooms.sumOf { it.optInt("capacity", 0) }
    val centrePerShiftMax = perShiftMax(state, mine)
    var showAdd by remember(centreId) { mutableStateOf(false) }
    var showBulk by remember(centreId) { mutableStateOf(false) }
    var editRoom by remember(centreId) { mutableStateOf<JSONObject?>(null) }
    var deleteRoom by remember(centreId) { mutableStateOf<JSONObject?>(null) }
    var openSheet by remember(centreId) { mutableStateOf("") }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "Rooms and Seats", fontWeight = FontWeight.Bold, color = RoyalBlue,
                fontSize = 16.sp, modifier = Modifier.weight(1f)
            )
            Button(onClick = { showAdd = true }, shape = RoundedCornerShape(12.dp)) {
                Icon(Icons.Filled.Add, null, Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("Add Room", fontWeight = FontWeight.Bold, fontSize = 14.sp)
            }
        }
        Text(
            "${centreRooms.size} rooms  •  $roomSeats seats  •  ${mine.size} students allotted",
            color = Color.Gray, fontSize = 13.sp, fontWeight = FontWeight.SemiBold
        )
        if (centreRooms.isEmpty())
            Text(
                "No room yet. Tap Add Room — the room-wise seat list will show here.",
                color = Color.Gray, fontSize = 14.sp
            )
        centreRooms.forEach { r ->
            val inRoom = mine.filter { it.str("room_number") == r.str("name") }
            val cap = r.optInt("capacity", 0)
            Card(
                Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp),
                colors = CardDefaults.cardColors(containerColor = Color(0xFFF2F6FF))
            ) {
                Column(Modifier.padding(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            r.str("name"), fontWeight = FontWeight.Bold, fontSize = 15.sp,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            "${inRoom.size} / $cap seats filled",
                            color = when {
                                inRoom.size > cap -> Red
                                cap > 0 && inRoom.size >= cap -> Red
                                else -> Green
                            },
                            fontWeight = FontWeight.Bold, fontSize = 13.sp
                        )
                    }
                    val byShift = inRoom.groupBy { shiftOf(state, it) }.toSortedMap()
                    if (byShift.size > 1)
                        Text(
                            byShift.entries.joinToString("  •  ") { (n, l) -> "Shift $n: ${l.size}/$cap" },
                            color = Color.Gray, fontSize = 13.sp
                        )
                    else if (cap > 0)
                        Text(
                            if (inRoom.size >= cap) "Room Full"
                            else "${cap - inRoom.size} seats empty",
                            color = Color.Gray, fontSize = 13.sp
                        )
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                openSheet = if (openSheet == r.str("id")) "" else r.str("id")
                            },
                            Modifier.weight(1f), shape = RoundedCornerShape(12.dp)
                        ) {
                            Text(
                                if (openSheet == r.str("id")) "Hide List" else "Seat List",
                                fontWeight = FontWeight.Bold, fontSize = 14.sp
                            )
                        }
                        OutlinedButton(
                            onClick = { editRoom = r },
                            Modifier.weight(1f), shape = RoundedCornerShape(12.dp)
                        ) { Text("Edit", fontWeight = FontWeight.Bold, fontSize = 14.sp) }
                        OutlinedButton(
                            onClick = { deleteRoom = r },
                            Modifier.weight(1f), shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = Red)
                        ) { Text("Delete", fontWeight = FontWeight.Bold, fontSize = 14.sp) }
                    }
                    if (openSheet == r.str("id")) {
                        Spacer(Modifier.height(10.dp))
                        HorizontalDivider()
                        Spacer(Modifier.height(8.dp))
                        RoomSeatList(state, inRoom)
                    }
                }
            }
        }
        // Centre mein hain par kisi room mein nahi — list mein saaf dikhein.
        val roomNames = centreRooms.map { it.str("name") }.toSet()
        val noRoom = mine.filter { it.str("room_number") !in roomNames }
        if (noRoom.isNotEmpty()) {
            Card(
                Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp),
                colors = CardDefaults.cardColors(containerColor = Color(0xFFFFF4E5))
            ) {
                Column(Modifier.padding(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "No Room", fontWeight = FontWeight.Bold, fontSize = 15.sp,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            "${noRoom.size} students", color = Red,
                            fontWeight = FontWeight.Bold, fontSize = 13.sp
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Button(
                        onClick = { openSheet = if (openSheet == "no-room") "" else "no-room" },
                        Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(
                            if (openSheet == "no-room") "Hide List" else "Seat List",
                            fontWeight = FontWeight.Bold, fontSize = 14.sp
                        )
                    }
                    if (openSheet == "no-room") {
                        Spacer(Modifier.height(10.dp))
                        HorizontalDivider()
                        Spacer(Modifier.height(8.dp))
                        RoomSeatList(state, noRoom)
                    }
                }
            }
        }
        OutlinedButton(
            onClick = { showBulk = true },
            Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp)
        ) { Text("Create Many Rooms Together", fontWeight = FontWeight.Bold, fontSize = 14.sp) }
    }

    if (showAdd) RoomDialog(
        null, centre.str("name"),
        otherNames = centreRooms.map { it.str("name").lowercase() }.toSet(),
        minCapacity = 1, onClose = { showAdd = false }
    ) { name, cap ->
        act("Room added") {
            Api.addRoom(centreId, name, cap, syncTotal = roomSeats + cap,
                perShiftMax = centrePerShiftMax)
        }
        showAdd = false; onRoomsChanged()
    }
    editRoom?.let { r ->
        val inRoom = mine.filter { it.str("room_number") == r.str("name") }
        RoomDialog(
            r, centre.str("name"),
            otherNames = centreRooms.filter { it.str("id") != r.str("id") }
                .map { it.str("name").lowercase() }.toSet(),
            minCapacity = perShiftMax(state, inRoom),
            onClose = { editRoom = null }
        ) { name, cap ->
            act("Room saved") {
                Api.updateRoom(
                    r.str("id"), centreId, r.str("name"), name, cap,
                    currentExamYear(state), inRoom.size,
                    syncTotal = roomSeats - r.optInt("capacity", 0) + cap,
                    perShiftMax = centrePerShiftMax
                )
            }
            editRoom = null; onRoomsChanged()
        }
    }
    deleteRoom?.let { r ->
        val count = mine.count { it.str("room_number") == r.str("name") }
        AlertDialog(
            onDismissRequest = { deleteRoom = null },
            title = { Text("Delete Room") },
            text = {
                Text(
                    "Delete room \"${r.str("name")}\"?" +
                        if (count > 0)
                            " The room will be removed for $count students in this room " +
                                "(centre allotment will remain)."
                        else ""
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        act("Room deleted") {
                            Api.deleteRoom(
                                r.str("id"), centreId, r.str("name"),
                                currentExamYear(state), count,
                                syncTotal = roomSeats - r.optInt("capacity", 0),
                                perShiftMax = centrePerShiftMax
                            )
                        }
                        deleteRoom = null; onRoomsChanged()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Red)
                ) { Text("Delete Room", fontWeight = FontWeight.Bold) }
            },
            dismissButton = { TextButton(onClick = { deleteRoom = null }) { Text("Cancel") } }
        )
    }
    if (showBulk) BulkRoomDialog(centre.str("name"), onClose = { showBulk = false }) { from, to, cap ->
        val existing = centreRooms.map { it.str("name").lowercase() }.toSet()
        act("Rooms added") {
            var total = roomSeats
            for (n in from..to) {
                val name = "Room $n"
                if (name.lowercase() !in existing) {
                    Api.addRoom(centreId, name, cap)
                    total += cap
                }
            }
            Api.syncCentreCapacity(centreId, total, centrePerShiftMax)
        }
        showBulk = false; onRoomsChanged()
    }
}

// Room ki seat list (notice board jaisi): seat, naam, roll, category, set, shift.
@Composable
fun RoomSeatList(state: AppState, list: List<JSONObject>) {
    if (list.isEmpty()) {
        Text("No student allotted in this room yet.", color = Color.Gray, fontSize = 14.sp)
        return
    }
    val byShift = list.groupBy { shiftOf(state, it) }.toSortedMap()
    Text(
        "${list.size} students" +
            if (byShift.size > 1)
                "  •  " + byShift.entries.joinToString("  •  ") { (n, l) -> "Shift $n: ${l.size}" }
            else "",
        fontWeight = FontWeight.Bold, color = RoyalBlue, fontSize = 14.sp
    )
    Spacer(Modifier.height(6.dp))
    list.forEach { s ->
        Row(
            Modifier.fillMaxWidth().padding(vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                if (s.optInt("seat_number", 0) > 0) "Seat ${s.optInt("seat_number", 0)}" else "Seat -",
                fontWeight = FontWeight.ExtraBold, color = BrightBlue, fontSize = 13.sp,
                modifier = Modifier.width(64.dp)
            )
            Column(Modifier.weight(1f)) {
                Text(s.str("name"), fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                Text(
                    "${s.str("roll_number")}  •  ${categoryOf(s)}  •  " +
                        "Set ${assignedSetOf(s)}  •  Shift ${shiftOf(state, s)}",
                    color = Color.Gray, fontSize = 12.sp
                )
            }
        }
        HorizontalDivider(color = Color(0xFFE3EAF6))
    }
}

@Composable
fun RoomDialog(
    existing: JSONObject?, centreName: String, otherNames: Set<String>,
    minCapacity: Int, onClose: () -> Unit, onSave: (String, Int) -> Unit
) {
    var name by remember(existing?.str("id")) { mutableStateOf(existing?.str("name") ?: "") }
    var capacity by remember(existing?.str("id")) {
        mutableStateOf(existing?.optInt("capacity", 0)?.takeIf { it > 0 }?.toString() ?: "30")
    }
    var err by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(if (existing == null) "Add Room" else "Edit Room") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(centreName, color = Color.Gray, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                OutlinedTextField(
                    name, { name = it },
                    label = { Text("Room Name / Number *") }, singleLine = true
                )
                OutlinedTextField(
                    capacity, { capacity = it },
                    label = { Text("Seats in Room *") }, singleLine = true
                )
                if (err.isNotEmpty()) Text(err, color = Red, fontSize = 14.sp)
            }
        },
        confirmButton = {
            Button(onClick = {
                val cap = capacity.trim().toIntOrNull()
                when {
                    name.isBlank() -> err = "Write the room name or number, for example Room 1."
                    name.trim().lowercase() in otherNames ->
                        err = "A room named \"${name.trim()}\" already exists at this centre."
                    cap == null || cap < 1 ->
                        err = "Keep the seats in the room as a whole number of at least 1."
                    cap < minCapacity -> err =
                        "$minCapacity students are already allotted in this room in one shift, " +
                            "so seats cannot be $cap. Keep at least $minCapacity seats."
                    else -> onSave(name.trim(), cap)
                }
            }) { Text("Save Room") }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("Cancel") } }
    )
}

@Composable
fun BulkRoomDialog(centreName: String, onClose: () -> Unit, onSave: (Int, Int, Int) -> Unit) {
    var from by remember { mutableStateOf("1") }
    var to by remember { mutableStateOf("5") }
    var capacity by remember { mutableStateOf("30") }
    var err by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Create Many Rooms Together") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(centreName, color = Color.Gray, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                OutlinedTextField(from, { from = it }, label = { Text("Room Number From") }, singleLine = true)
                OutlinedTextField(to, { to = it }, label = { Text("Room Number To") }, singleLine = true)
                OutlinedTextField(
                    capacity, { capacity = it },
                    label = { Text("Seats in Each Room") }, singleLine = true
                )
                if (err.isNotEmpty()) Text(err, color = Red, fontSize = 14.sp)
            }
        },
        confirmButton = {
            Button(onClick = {
                val f = from.trim().toIntOrNull()
                val t = to.trim().toIntOrNull()
                val cap = capacity.trim().toIntOrNull()
                when {
                    f == null || t == null || f < 1 || t < f || t - f > 99 ->
                        err = "Keep room numbers correct, for example Room 1 to Room 10 " +
                            "(maximum 100 rooms at a time)."
                    cap == null || cap < 1 -> err = "Keep the seats in each room at 1 or more."
                    else -> onSave(f, t, cap)
                }
            }) { Text("Create Rooms") }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("Cancel") } }
    )
}

@Composable
fun RoomsSection(state: AppState, act: Act) {
    var rooms by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var tick by remember { mutableStateOf(0) }
    LaunchedEffect(state.centres, tick) {
        rooms = try { Api.rooms() } catch (e: Exception) { emptyList() }
        loading = false
    }
    if (loading) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = RoyalBlue)
        }
        return
    }
    LazyColumn(
        Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text(
                "Seat allotment (one click) is on the website panel.",
                color = Color.Gray, fontSize = 13.sp
            )
        }
        if (state.centres.isEmpty())
            item { Text("No centre yet. Add a centre first.", color = Color.Gray, fontSize = 15.sp) }
        items(state.centres, key = { it.str("id") }) { c ->
            Card(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp)) {
                    Text(
                        c.str("name"), fontWeight = FontWeight.Bold,
                        color = RoyalBlue, fontSize = 16.sp
                    )
                    Spacer(Modifier.height(10.dp))
                    CentreRoomsPanel(c, state, rooms, act) { tick++ }
                }
            }
        }
        item {
            val year = currentExamYear(state)
            val unallotted = state.students.count {
                it.str("centre_id").isEmpty() &&
                    (it.optInt("exam_year", 0) == 0 || it.optInt("exam_year", 0) == year)
            }
            Text(
                "Centre not allotted: $unallotted students",
                fontWeight = FontWeight.Bold,
                color = if (unallotted > 0) Red else Green
            )
        }
    }
}

@Composable
fun ReleaseSection(state: AppState, admit: Boolean, act: Act) {
    val settings = state.settings ?: JSONObject()
    LazyColumn(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Text("Admit card print/download student login aur website panel se hoga.",
                color = Color.Gray, fontSize = 13.sp)
        }
        items(CATEGORIES) { cat ->
            val sfx = SUFFIX[cat]
            val open = releaseOpen(settings, cat, true)
            val mine = state.students.filter { categoryOf(it) == cat }
            Card(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(cat, fontWeight = FontWeight.Bold, color = RoyalBlue,
                            fontSize = 16.sp, modifier = Modifier.weight(1f))
                        Text(if (open) "OPEN" else "Closed", color = if (open) Green else Red,
                            fontWeight = FontWeight.ExtraBold)
                        Switch(open, { v ->
                            act("$cat Admit ${if (v) "released" else "closed"}") {
                                Api.updateSettings(releaseTogglePayload(settings, cat, true, v))
                            }
                        })
                    }
                    DetailRow("Exam Day", settings.str("exam_date_class_$sfx").ifEmpty { "Not set (Exam Plan tab)" })
                    DetailRow("Shift", settings.optInt("exam_shift_class_$sfx", 0).takeIf { it > 0 }?.toString() ?: "Not set")
                    DetailRow("Students", "${mine.size}")
                    DetailRow("Centre allotted", "${mine.count { it.str("centre_id").isNotEmpty() }}")
                }
            }
        }
    }
}

@Composable
fun ResultsSection(state: AppState, act: Act) {
    val settings = state.settings ?: JSONObject()
    var search by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item { Spacer(Modifier.height(4.dp)) }
            items(CATEGORIES) { cat ->
                val sfx = SUFFIX[cat]
                val open = releaseOpen(settings, cat, false)
                Card(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("$cat Result", fontWeight = FontWeight.Bold, color = RoyalBlue, modifier = Modifier.weight(1f))
                        Text(if (open) "OPEN" else "Closed", color = if (open) Green else Red, fontWeight = FontWeight.ExtraBold)
                        Switch(open, { v ->
                            act("$cat Result ${if (v) "published" else "closed"}") {
                                Api.updateSettings(releaseTogglePayload(settings, cat, false, v))
                            }
                        })
                    }
                }
            }
            item { Text("Merit List (marks ke hisaab se)", fontWeight = FontWeight.Bold, color = RoyalBlue, fontSize = 16.sp) }
            val list = state.results.filter {
                search.isBlank() || it.str("roll_number").contains(search, true)
            }
            if (list.isEmpty()) item { Text("No results yet.", color = Color.Gray) }
            items(list.withIndex().toList()) { (i, r) ->
                val student = state.students.firstOrNull { it.str("roll_number") == r.str("roll_number") }
                Card(shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("${i + 1}", fontWeight = FontWeight.ExtraBold, color = BrightBlue,
                            modifier = Modifier.width(36.dp))
                        Column(Modifier.weight(1f)) {
                            Text(student?.str("name")?.ifEmpty { r.str("roll_number") } ?: r.str("roll_number"),
                                fontWeight = FontWeight.SemiBold)
                            Text("${student?.let { categoryOf(it) } ?: ""}  •  ${r.str("roll_number")}" +
                                (if (r.optBoolean("needs_review", false)) "  •  Recheck" else ""),
                                color = Color.Gray, fontSize = 13.sp)
                        }
                        Text("${fmtNum(r.optDouble("marks", 0.0))} / ${r.optInt("total_marks", 0)}",
                            fontWeight = FontWeight.ExtraBold, color = RoyalBlue)
                    }
                }
            }
            item { Spacer(Modifier.height(8.dp)) }
        }
    }
}

@Composable
fun AttendanceOverview(state: AppState) {
    var rows by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) {
        rows = try { Api.attendanceAll() } catch (e: Exception) { emptyList() }
        loading = false
    }
    if (loading) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = RoyalBlue) }
        return
    }
    val presentRolls = rows.map { it.str("roll_number") }.toSet()
    LazyColumn(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { ScanWebButton("Chrome se Scan Attendance", "https://bg-scholar-program.vercel.app/admin/scan-attendance") }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                StatCard("Present", "${state.students.count { it.str("roll_number") in presentRolls }}", Green, Modifier.weight(1f))
                StatCard("Absent", "${state.students.count { it.str("roll_number") !in presentRolls }}", Red, Modifier.weight(1f))
            }
        }
        items(state.centres) { c ->
            val mine = state.students.filter { it.str("centre_id") == c.str("id") }
            Card(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp)) {
                    Text(c.str("name"), fontWeight = FontWeight.Bold, color = RoyalBlue, fontSize = 16.sp)
                    DetailRow("Total", "${mine.size}")
                    DetailRow("Present", "${mine.count { it.str("roll_number") in presentRolls }}")
                    DetailRow("Absent", "${mine.count { it.str("roll_number") !in presentRolls }}")
                }
            }
        }

    }
}

@Composable
fun AnswerKeyFill(state: AppState, act: Act) {
    var cat by remember { mutableStateOf(CATEGORIES[0]) }
    var set by remember { mutableStateOf("A") }
    val total = state.settings?.optInt("total_questions_class_${SUFFIX[cat]}", 0)?.takeIf { it > 0 }
        ?: state.settings?.optInt("total_questions", 50)?.takeIf { it > 0 } ?: 50
    val existing = state.keys.firstOrNull {
        it.str("class_group") == cat && it.str("set_code").uppercase() == set
    }?.optJSONObject("answers")
    var answers by remember(cat, set, state.keys) {
        mutableStateOf((1..50).associateWith { q -> existing?.optString(q.toString())?.uppercase() ?: "" })
    }
    Column(Modifier.fillMaxSize()) {
        ScrollableTabRow(selectedTabIndex = CATEGORIES.indexOf(cat), containerColor = Color.White) {
            CATEGORIES.forEach { c ->
                Tab(selected = cat == c, onClick = { cat = c }, text = { Text(c) })
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text("Set", fontWeight = FontWeight.Bold)
            listOf("A", "B", "C").forEach { s ->
                FilterChip(selected = set == s, onClick = { set = s }, label = { Text(s) })
            }
            Spacer(Modifier.weight(1f))
            Text("${answers.values.count { it.isNotEmpty() }}/$total", fontWeight = FontWeight.Bold, color = RoyalBlue)
        }
        LazyColumn(
            Modifier.weight(1f).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items((1..total).toList()) { q ->
                Card(shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                    Row(
                        Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text("Q$q", fontWeight = FontWeight.Bold, modifier = Modifier.width(44.dp))
                        listOf("A", "B", "C", "D").forEach { opt ->
                            FilterChip(
                                selected = answers[q] == opt,
                                onClick = { answers = answers + (q to if (answers[q] == opt) "" else opt) },
                                label = { Text(opt) }
                            )
                        }
                    }
                }
            }
        }
        Button(
            onClick = {
                val obj = JSONObject()
                answers.forEach { (q, a) -> if (a.isNotEmpty() && q <= total) obj.put(q.toString(), a) }
                act("$cat Set $set key saved") { Api.saveAnswerKey(cat, set, obj) }
            },
            Modifier.fillMaxWidth().padding(16.dp).height(52.dp), shape = RoundedCornerShape(14.dp)
        ) { Text("Save Answer Key — $cat Set $set", fontWeight = FontWeight.Bold) }
    }
}

@Composable
fun FeesSection(state: AppState, loginId: String, act: Act) {
    var search by remember { mutableStateOf("") }
    // Admission fee category-wise set karo (website Fees jaisa):
    // fee_class_3_5 / 6_8 / 9_10 / 11_12 + common fee + UPI id.
    var feeDraft by remember(state.settings) {
        mutableStateOf(CATEGORIES.associateWith {
            (state.settings?.optInt("fee_class_${SUFFIX[it]}", 0) ?: 0).toString()
        })
    }
    var commonFee by remember(state.settings) {
        mutableStateOf((state.settings?.optInt("fee_amount", 0) ?: 0).toString())
    }
    var upiId by remember(state.settings) {
        mutableStateOf(state.settings?.str("upi_id") ?: "")
    }
    var feeErr by remember { mutableStateOf("") }
    val paid = state.students.filter { it.str("fee_status").lowercase() == "paid" }
    val pending = state.students.filter { it.str("fee_status").lowercase() == "pending" }
    Column(Modifier.fillMaxSize()) {
        Card(shape = RoundedCornerShape(0.dp), modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = Color.White)) {
            Column(Modifier.padding(16.dp)) {
                DetailRow("Paid", "${paid.size}  •  Rs ${paid.sumOf { it.optInt("fee_amount", 0) }}")
                DetailRow("Pending", "${pending.size}")
                Spacer(Modifier.height(10.dp))
                Text("Set Admission Fee (Category-wise)", fontWeight = FontWeight.Bold,
                    color = RoyalBlue, fontSize = 16.sp)
                Text("0 = Free. Category fee na ho to common fee lagegi.",
                    color = Color.Gray, fontSize = 13.sp)
                CATEGORIES.forEach { cat ->
                    OutlinedTextField(
                        value = feeDraft[cat] ?: "0",
                        onValueChange = { v ->
                            feeDraft = feeDraft + (cat to v.filter { it.isDigit() })
                        },
                        label = { Text("$cat Fee (Rs)") }, singleLine = true,
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
                    )
                }
                OutlinedTextField(
                    value = commonFee,
                    onValueChange = { commonFee = it.filter { c -> c.isDigit() } },
                    label = { Text("Common Fee for All (Rs)") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
                )
                OutlinedTextField(
                    value = upiId, onValueChange = { upiId = it },
                    label = { Text("UPI ID (fee payment ke liye)") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
                )
                if (feeErr.isNotEmpty())
                    Text(feeErr, color = Red, fontSize = 14.sp,
                        modifier = Modifier.padding(top = 6.dp))
                Button(
                    onClick = {
                        val payload = JSONObject()
                        var bad = false
                        CATEGORIES.forEach { cat ->
                            val v = (feeDraft[cat] ?: "0").toIntOrNull()
                            if (v == null || v < 0) bad = true
                            else payload.put("fee_class_${SUFFIX[cat]}", v)
                        }
                        val common = commonFee.toIntOrNull()
                        if (common == null || common < 0) bad = true
                        else payload.put("fee_amount", common)
                        if (bad) feeErr = "Fee sirf number mein likho (0 = Free)."
                        else {
                            feeErr = ""
                            payload.put("upi_id",
                                if (upiId.trim().isEmpty()) JSONObject.NULL else upiId.trim())
                            act("Admission fee saved") { Api.updateSettings(payload) }
                        }
                    },
                    Modifier.fillMaxWidth().height(52.dp).padding(top = 12.dp),
                    shape = RoundedCornerShape(14.dp)
                ) { Text("Save Admission Fee", fontWeight = FontWeight.Bold, fontSize = 16.sp) }
            }
        }
        SearchField(search, { search = it }, "Search pending student / roll")
        val list = pending.filter {
            search.isBlank() || it.str("name").contains(search, true) ||
                it.str("roll_number").contains(search, true)
        }
        if (list.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("No pending fees.", color = Color.Gray, fontSize = 16.sp)
            }
        } else {
            LazyColumn(Modifier.fillMaxSize().padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(list) { s ->
                    val fee = s.optInt("fee_amount", 0).takeIf { it > 0 }
                        ?: state.settings?.optInt("fee_class_${SUFFIX[categoryOf(s)]}", 0) ?: 0
                    Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp)) {
                        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(s.str("name"), fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                                Text("${categoryOf(s)}  •  ${s.str("roll_number")}  •  Rs $fee",
                                    color = Color.Gray, fontSize = 13.sp)
                                Text(
                                    if (isSchoolForm(s))
                                        "${sourceLabel(s)}  •  ${approvalLabel(s)}" +
                                            (if (approvalOf(s) == "pending")
                                                " — school payment ke baad Schools se approve karo"
                                            else "")
                                    else "Direct  •  ${approvalLabel(s)}",
                                    color = if (approvalOf(s) == "pending")
                                        Color(0xFFEF6C00) else RoyalBlue,
                                    fontSize = 12.sp, fontWeight = FontWeight.SemiBold
                                )
                            }
                            Button(
                                onClick = { act("${s.str("name")} fees Paid") { Api.markFeesPaid(s, fee, loginId) } },
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = Green)
                            ) { Text("Mark Paid", fontWeight = FontWeight.Bold, fontSize = 13.sp) }
                        }
                    }
                }
                item { Spacer(Modifier.height(8.dp)) }
            }
        }
    }
}

@Composable
fun NoticesSection(act: Act) {
    var notices by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var showAdd by remember { mutableStateOf(false) }
    var tick by remember { mutableStateOf(0) }
    LaunchedEffect(tick) {
        notices = try { Api.notices() } catch (e: Exception) { emptyList() }
        loading = false
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
        Button(onClick = { showAdd = true }, Modifier.fillMaxWidth().height(50.dp),
            shape = RoundedCornerShape(14.dp)) {
            Icon(Icons.Filled.Add, null); Spacer(Modifier.width(8.dp))
            Text("Add Notice", fontWeight = FontWeight.Bold, fontSize = 16.sp)
        }
        Spacer(Modifier.height(12.dp))
        if (loading) CircularProgressIndicator(color = RoyalBlue)
        else if (notices.isEmpty()) Text("No notices yet.", color = Color.Gray)
        LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(notices) { n ->
                Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp)) {
                    Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(n.str("title"), fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                            val cleanBody = cleanNoticeBody(n.str("body"))
                            if (cleanBody.isNotEmpty())
                                Text(cleanBody, color = Color.Gray, fontSize = 13.sp)
                            Text(if (noticeIsSponsor(n.str("body"))) "Sponsor Banner" else "Notification",
                                color = RoyalBlue, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                            Text(if (n.optBoolean("is_active", true)) "Showing on website" else "Hidden",
                                color = if (n.optBoolean("is_active", true)) Green else Red,
                                fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        }
                        Switch(n.optBoolean("is_active", true), { v ->
                            act("Notice updated") { Api.toggleNotice(n.str("id"), v) }
                            tick++
                        })
                    }
                }
            }
            item { Spacer(Modifier.height(8.dp)) }
        }
    }
    if (showAdd) {
        var title by remember { mutableStateOf("") }
        var body by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showAdd = false },
            title = { Text("Add Notice") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(title, { title = it }, label = { Text("Title *") }, singleLine = true)
                    OutlinedTextField(body, { body = it }, label = { Text("Details") })
                }
            },
            confirmButton = {
                Button(enabled = title.isNotBlank(), onClick = {
                    act("Notice added") { Api.addNotice(title.trim(), body.trim()) }
                    showAdd = false; tick++
                }) { Text("Save Notice") }
            },
            dismissButton = { TextButton(onClick = { showAdd = false }) { Text("Cancel") } }
        )
    }
}

@Composable
fun AdminsSection(state: AppState) {
    var admins by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) {
        admins = try { Api.adminsList() } catch (e: Exception) { emptyList() }
        loading = false
    }
    if (loading) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = RoyalBlue) }
        return
    }
    LazyColumn(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { Text("Naya admin / password website panel se hoga.", color = Color.Gray, fontSize = 13.sp) }
        items(admins) { a ->
            val centre = state.centres.firstOrNull { it.str("id") == a.str("centre_id") }?.str("name")
            Card(shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp)) {
                    Text(a.str("name").ifEmpty { a.str("login_id") }, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                    Text("${a.str("login_id")}  •  ${ROLE_LABELS[a.str("role")] ?: a.str("role")}",
                        color = Color.Gray, fontSize = 13.sp)
                    if (!centre.isNullOrEmpty()) Text("Centre: $centre", color = RoyalBlue, fontSize = 13.sp)
                    Text(if (a.optBoolean("is_active", true)) "Active" else "Closed",
                        color = if (a.optBoolean("is_active", true)) Green else Red,
                        fontWeight = FontWeight.Bold, fontSize = 13.sp)
                }
            }
        }
    }
}

@Composable
fun SettingsSection(state: AppState) {
    val s = state.settings ?: JSONObject()
    // Form correction last date (website Exam Settings jaisa):
    // settings.correction_last_date, khaali = correction band.
    var correctionDate by remember(s) {
        mutableStateOf(s.str("correction_last_date").take(10))
    }
    var correctionBusy by remember { mutableStateOf(false) }
    var correctionMessage by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    LazyColumn(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Card(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Form Correction", fontWeight = FontWeight.Bold,
                        color = RoyalBlue, fontSize = 16.sp)
                    DateField("Last Date for Form Correction", correctionDate) {
                        correctionDate = it
                    }
                    Text(
                        "Students can edit their form only up to this date. " +
                            "After this date, editing closes for everyone. " +
                            "Empty = correction closed.",
                        color = Color.Gray, fontSize = 13.sp
                    )
                    Button(
                        onClick = {
                            correctionBusy = true; correctionMessage = ""
                            scope.launch {
                                try {
                                    Api.updateSettings(JSONObject().put(
                                        "correction_last_date",
                                        if (correctionDate.isEmpty()) JSONObject.NULL
                                        else correctionDate
                                    ))
                                    // Summary row bhi turant naya date dikhaye.
                                    s.put("correction_last_date",
                                        if (correctionDate.isEmpty()) JSONObject.NULL
                                        else correctionDate)
                                    correctionMessage = if (correctionDate.isEmpty())
                                        "Correction closed (date khaali save ho gayi)."
                                    else "Correction last date saved: $correctionDate"
                                } catch (e: Exception) {
                                    correctionMessage = "Could not save. Check internet " +
                                        "(database mein correction_last_date column " +
                                        "na ho to website SQL baaki hai)."
                                }
                                correctionBusy = false
                            }
                        },
                        enabled = !correctionBusy,
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Text(if (correctionBusy) "Saving..." else "Save Correction Date",
                            fontWeight = FontWeight.Bold)
                    }
                    if (correctionMessage.isNotEmpty())
                        Text(correctionMessage,
                            color = if (correctionMessage.startsWith("Could")) Red else Green,
                            fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                }
            }
        }
        item {
            Card(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp)) {
                    DetailRow("Exam", s.str("exam_name").ifEmpty { "B.G. Scholar Program" })
                    DetailRow("Last Date for Form Correction",
                        s.str("correction_last_date").take(10)
                            .ifEmpty { "Not set (correction closed)" })
                    DetailRow("Exam Year", s.optInt("exam_year", 0).takeIf { it > 0 }?.toString() ?: "-")
                    DetailRow("Questions", "${s.optInt("total_questions", 50)}")
                    DetailRow("Total Marks", fmtNum(s.optDouble("total_marks", 50.0)))
                    DetailRow("Negative Marking", fmtNum(s.optDouble("negative_marking", 0.0)))
                    CATEGORIES.forEach { cat ->
                        val sfx = SUFFIX[cat]
                        DetailRow(cat, listOf(
                            s.str("exam_date_class_$sfx").ifEmpty { "date not set" },
                            s.optInt("exam_shift_class_$sfx", 0).takeIf { it > 0 }?.let { "Shift $it" } ?: "",
                            s.str("exam_time_class_$sfx")
                        ).filter { it.isNotEmpty() }.joinToString("  •  "))
                    }
                }
            }
        }
        item {
            Text("Date / shift / time badalna hai to neeche Exam Plan tab. Baaki settings website panel se.",
                color = Color.Gray, fontSize = 13.sp)
        }
    }
}

@Composable
fun AddStudentDialog(state: AppState, onClose: () -> Unit, onDone: () -> Unit) {
    var name by remember { mutableStateOf("") }
    var father by remember { mutableStateOf("") }
    var cls by remember { mutableStateOf("Class 8") }
    var mobile by remember { mutableStateOf("") }
    var school by remember { mutableStateOf("") }
    var dob by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    AlertDialog(
        onDismissRequest = { if (!busy) onClose() },
        title = { Text("Add Student") },
        text = {
            Column(
                Modifier.verticalScrollSafe(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(name, { name = it }, label = { Text("Student Name *") }, singleLine = true)
                OutlinedTextField(father, { father = it }, label = { Text("Father Name") }, singleLine = true)
                OutlinedTextField(cls, { cls = it }, label = { Text("Class (3 to 12) *") }, singleLine = true)
                OutlinedTextField(mobile, { mobile = it }, label = { Text("Mobile *") }, singleLine = true)
                OutlinedTextField(dob, { dob = it }, label = { Text("Date of Birth (YYYY-MM-DD)") }, singleLine = true)
                OutlinedTextField(school, { school = it }, label = { Text("School Name") }, singleLine = true)
                Text("Photo aur poora form website se hoga.", color = Color.Gray, fontSize = 13.sp)
                if (err.isNotEmpty()) Text(err, color = Red, fontSize = 14.sp)
            }
        },
        confirmButton = {
            Button(enabled = !busy, onClick = {
                val classNum = Regex("\\d+").find(cls)?.value?.toIntOrNull()
                when {
                    name.isBlank() -> err = "Student name likho."
                    mobile.trim().length < 10 -> err = "Mobile number sahi likho."
                    classNum == null || classNum !in 3..12 -> err = "Class 3 se 12 tak likho."
                    dob.isNotBlank() && !Regex("\\d{4}-\\d{2}-\\d{2}").matches(dob.trim()) ->
                        err = "DOB is format mein: 2014-05-01"
                    else -> {
                        busy = true; err = ""
                        scope.launch {
                            try {
                                val year = state.settings?.optInt("exam_year", 0)?.takeIf { it > 0 }
                                    ?: java.time.LocalDate.now().year
                                val roll = "BG$year${(100000..999999).random()}"
                                val cat = when (classNum) {
                                    in 3..5 -> "Class 3-5"; in 6..8 -> "Class 6-8"
                                    in 9..10 -> "Class 9-10"; else -> "Class 11-12"
                                }
                                val fee = state.settings?.optInt("fee_class_${SUFFIX[cat]}", 0) ?: 0
                                val payload = JSONObject()
                                    .put("roll_number", roll).put("name", name.trim())
                                    .put("father_name", father.trim().ifEmpty { JSONObject.NULL })
                                    .put("class", "Class $classNum").put("mobile", mobile.trim())
                                    .put("school_name", school.trim().ifEmpty { JSONObject.NULL })
                                    .put("exam_category", cat).put("exam_year", year)
                                    .put("fee_amount", fee)
                                    .put("fee_status", if (fee > 0) "pending" else "free")
                                if (dob.isNotBlank()) payload.put("dob", dob.trim())
                                Api.addStudent(payload)
                                onDone()
                            } catch (e: Exception) {
                                err = "Could not add. Mobile pehle se ho sakta hai, ya internet check karo."
                            }
                            busy = false
                        }
                    }
                }
            }) { Text(if (busy) "Adding..." else "Add Student") }
        },
        dismissButton = { TextButton(enabled = !busy, onClick = onClose) { Text("Cancel") } }
    )
}

@Composable
fun Modifier.verticalScrollSafe(): Modifier =
    this.then(Modifier.heightIn(max = 460.dp))
