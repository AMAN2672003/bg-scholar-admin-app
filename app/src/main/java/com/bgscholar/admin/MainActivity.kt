package com.bgscholar.admin

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

val RoyalBlue = Color(0xFF0B2A6B)
val BrightBlue = Color(0xFF1565D8)
val Gold = Color(0xFFFFC107)
val LightBg = Color(0xFFF2F5FB)
val Green = Color(0xFF1B8A4B)
val Red = Color(0xFFC62828)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(
                colorScheme = lightColorScheme(
                    primary = RoyalBlue, secondary = Gold, background = LightBg,
                    surface = Color.White, onPrimary = Color.White
                )
            ) { App() }
        }
    }
}

@Composable
fun App() {
    val ctx = LocalContext.current
    val prefs = remember { ctx.getSharedPreferences("bg_admin", Context.MODE_PRIVATE) }
    var adminName by remember { mutableStateOf(prefs.getString("name", "") ?: "") }
    var adminId by remember { mutableStateOf(prefs.getString("login_id", "") ?: "") }
    var adminRole by remember { mutableStateOf(prefs.getString("role", "") ?: "") }
    var adminUuid by remember { mutableStateOf(prefs.getString("admin_uuid", "") ?: "") }
    var adminCentre by remember { mutableStateOf(prefs.getString("centre_id", "") ?: "") }
    // v2.0 proxy token: app dobara khule to bhi db-proxy chalega.
    // Token na ho (purana login) to ek baar logout-login karna hoga
    // taaki server token bane — lock SQL se pehle ye kar lena.
    remember { Api.setToken(prefs.getString("auth_token", "") ?: "") }
    // Purana saved login bina role ka hai to dobara login karna hoga,
    // warna galat (Super wala) panel khul sakta hai.
    if (adminId.isNotEmpty() && adminRole.isEmpty()) {
        prefs.edit().clear().apply(); adminId = ""; adminName = ""
    }
    val logout = {
        Api.setToken("")
        prefs.edit().clear().apply()
        adminId = ""; adminName = ""; adminRole = ""; adminUuid = ""; adminCentre = ""
    }
    if (adminId.isEmpty()) {
        LoginScreen { id, name, role, uuid, centreId ->
            prefs.edit().putString("login_id", id).putString("name", name)
                .putString("role", role).putString("admin_uuid", uuid)
                .putString("centre_id", centreId)
                .putString("auth_token", Api.token()).apply()
            adminId = id; adminName = name; adminRole = role
            adminUuid = uuid; adminCentre = centreId
        }
    } else {
        val displayName = adminName.ifEmpty { adminId }
        when (adminRole) {
            "super_admin" -> MainShell(displayName, adminId, logout)
            "attendance_admin" -> AttendanceShell(displayName, adminId, adminUuid, adminCentre, logout)
            "omr_admin" -> OmrShell(displayName, adminId, logout)
            "onboarding_admin" -> SchoolShell(displayName, adminId, logout)
            else -> Column(
                Modifier.fillMaxSize().background(LightBg).padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Text("This login role is not known.", fontWeight = FontWeight.Bold, fontSize = 18.sp, color = Red)
                Spacer(Modifier.height(8.dp))
                Text("Ask Super Admin to check your admin account.", color = Color.Gray)
                Spacer(Modifier.height(20.dp))
                Button(onClick = logout, shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Red)) {
                    Text("Logout", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
fun LogoBadge(size: Int = 84) {
    Box(
        Modifier.size(size.dp).clip(CircleShape)
            .background(Brush.linearGradient(listOf(BrightBlue, RoyalBlue))),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(Icons.Filled.Star, null, tint = Gold, modifier = Modifier.size((size / 3).dp))
            Text("BG", color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = (size / 4).sp)
        }
    }
}

@Composable
fun LoginScreen(onLogin: (String, String, String, String, String) -> Unit) {
    var id by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    Column(
        Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(RoyalBlue, BrightBlue)))
            .padding(24.dp).verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center
    ) {
        LogoBadge()
        Spacer(Modifier.height(16.dp))
        Text("BG Scholar Admin", color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.ExtraBold)
        Text("Exam Team App", color = Color(0xFFBBD3FF), fontSize = 15.sp)
        Spacer(Modifier.height(28.dp))
        Card(shape = RoundedCornerShape(20.dp), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(20.dp)) {
                OutlinedTextField(id, { id = it }, label = { Text("Login ID") },
                    leadingIcon = { Icon(Icons.Filled.Person, null) },
                    modifier = Modifier.fillMaxWidth(), singleLine = true)
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(password, { password = it }, label = { Text("Password") },
                    leadingIcon = { Icon(Icons.Filled.Lock, null) },
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth(), singleLine = true)
                if (error.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    Text(error, color = Red, fontSize = 14.sp)
                }
                Spacer(Modifier.height(18.dp))
                Button(
                    onClick = {
                        if (id.isBlank() || password.isBlank()) { error = "Enter Login ID and Password."; return@Button }
                        loading = true; error = ""
                        scope.launch {
                            try {
                                val row = Api.login(id, password)
                                when {
                                    row == null -> error = "Login ID or password is wrong."
                                    row.str("error").isNotEmpty() -> error = row.str("error")
                                    !row.optBoolean("is_active", true) -> error = "This admin account is closed."
                                    else -> onLogin(
                                        row.str("login_id"), row.str("name"), row.str("role"),
                                        row.str("id"),
                                        if (row.isNull("centre_id")) "" else row.str("centre_id")
                                    )
                                }
                            } catch (e: Exception) { error = "No internet or server problem. Try again." }
                            loading = false
                        }
                    },
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = RoyalBlue)
                ) {
                    if (loading) CircularProgressIndicator(Modifier.size(22.dp), color = RoyalBlue)
                    else Text("Log In", fontSize = 17.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

// ---------------- Main shell ----------------

enum class Tab(val label: String, val icon: ImageVector) {
    Dashboard("Dashboard", Icons.Filled.Home),
    Students("Students", Icons.Filled.Person),
    ExamPlan("Exam Plan", Icons.Filled.DateRange),
    More("More", Icons.Filled.Menu)
}

class AppState {
    var students by mutableStateOf<List<JSONObject>>(emptyList())
    var settings by mutableStateOf<JSONObject?>(null)
    var centres by mutableStateOf<List<JSONObject>>(emptyList())
    var keys by mutableStateOf<List<JSONObject>>(emptyList())
    var results by mutableStateOf<List<JSONObject>>(emptyList())
    var loading by mutableStateOf(true)
    var error by mutableStateOf("")
}

@Composable
fun MainShell(adminName: String, loginId: String = "", onLogout: () -> Unit) {
    var tab by remember { mutableStateOf(Tab.Dashboard) }
    val state = remember { AppState() }
    val scope = rememberCoroutineScope()
    fun refresh() {
        scope.launch {
            state.loading = true; state.error = ""
            try {
                state.students = Api.students()
                state.settings = Api.settings()
                state.centres = Api.centres()
                state.keys = Api.answerKeys()
                state.results = Api.results()
            } catch (e: Exception) { state.error = "Data could not load. Check internet." }
            state.loading = false
        }
    }
    LaunchedEffect(Unit) { refresh() }
    Scaffold(
        topBar = {
            Column(Modifier.fillMaxWidth().background(RoyalBlue).padding(horizontal = 16.dp, vertical = 12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    LogoBadge(42)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text("BG Scholar Admin", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                        Text("$adminName  •  Super Admin (All Work)", color = Color(0xFFBBD3FF), fontSize = 13.sp)
                    }
                    IconButton(onClick = { refresh() }) { Icon(Icons.Filled.Refresh, "Refresh", tint = Color.White) }
                }
            }
        },
        bottomBar = {
            NavigationBar(containerColor = Color.White) {
                Tab.values().forEach { t ->
                    NavigationBarItem(
                        selected = tab == t, onClick = { tab = t },
                        icon = { Icon(t.icon, t.label) }, label = { Text(t.label) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = RoyalBlue, selectedTextColor = RoyalBlue,
                            indicatorColor = Color(0xFFDCE9FF)
                        )
                    )
                }
            }
        }
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize().background(LightBg)) {
            when {
                state.loading && state.settings == null ->
                    CircularProgressIndicator(Modifier.align(Alignment.Center), color = RoyalBlue)
                state.error.isNotEmpty() && state.settings == null ->
                    Column(Modifier.align(Alignment.Center).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(state.error, color = Red)
                        Spacer(Modifier.height(12.dp))
                        Button(onClick = { refresh() }) { Text("Try Again") }
                    }
                else -> when (tab) {
                    Tab.Dashboard -> DashboardScreen(state) { tab = it }
                    Tab.Students -> StudentsScreen(state) { refresh() }
                    Tab.ExamPlan -> ExamPlanScreen(state) { refresh() }
                    Tab.More -> SuperMoreScreen(state, loginId, onLogout) { refresh() }
                }
            }
        }
    }
}

@Composable
fun StatCard(title: String, value: String, color: Color, modifier: Modifier = Modifier) {
    Card(modifier, shape = RoundedCornerShape(16.dp)) {
        Column(Modifier.padding(14.dp)) {
            Box(Modifier.size(10.dp).clip(CircleShape).background(color))
            Spacer(Modifier.height(8.dp))
            Text(value, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold, color = RoyalBlue)
            Text(title, fontSize = 13.sp, color = Color.Gray)
        }
    }
}

fun keysFilled(keys: List<JSONObject>, settings: JSONObject?): Int {
    var filled = 0
    for (cat in CATEGORIES) for (set in listOf("A", "B", "C")) {
        val row = keys.firstOrNull { it.str("class_group") == cat && it.str("set_code").uppercase() == set }
        val answers = row?.optJSONObject("answers")
        val total = settings?.optInt("total_questions_class_${SUFFIX[cat]}", 0)?.takeIf { it > 0 }
            ?: settings?.optInt("total_questions", 50) ?: 50
        var count = 0
        if (answers != null) {
            val names = answers.names()
            if (names != null) for (i in 0 until names.length()) {
                val q = names.optString(i).toIntOrNull() ?: continue
                if (q in 1..total && answers.optString(names.optString(i)).uppercase() in listOf("A", "B", "C", "D")) count++
            }
        }
        if (count >= total && total > 0) filled++
    }
    return filled
}

@Composable
fun DashboardScreen(state: AppState, go: (Tab) -> Unit) {
    LazyColumn(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                StatCard("Students", "${state.students.size}", BrightBlue, Modifier.weight(1f))
                StatCard("Centres", "${state.centres.size}", Green, Modifier.weight(1f))
            }
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                StatCard("Answer Keys", "${keysFilled(state.keys, state.settings)}/12", Color(0xFFEF6C00), Modifier.weight(1f))
                StatCard("Results", "${state.results.size}", Color(0xFF6A1B9A), Modifier.weight(1f))
            }
        }
        item { Text("Students by Class", fontWeight = FontWeight.Bold, fontSize = 17.sp, color = RoyalBlue) }
        item {
            Card(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp)) {
                    CATEGORIES.forEach { cat ->
                        val n = state.students.count { categoryOf(it) == cat }
                        Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(cat, Modifier.weight(1f), fontSize = 15.sp)
                            Text("$n", fontWeight = FontWeight.Bold, color = RoyalBlue, fontSize = 16.sp)
                        }
                    }
                }
            }
        }
        item { Text("Quick Work", fontWeight = FontWeight.Bold, fontSize = 17.sp, color = RoyalBlue) }
        item {
            val tiles = listOf(
                Triple("Students", Icons.Filled.Person, Tab.Students),
                Triple("Exam Day & Shift", Icons.Filled.DateRange, Tab.ExamPlan),
                Triple("Centres", Icons.Filled.Place, Tab.More),
                Triple("Fees", Icons.Filled.Star, Tab.More),
                Triple("Answer Keys", Icons.Filled.CheckCircle, Tab.More),
                Triple("Results", Icons.Filled.List, Tab.More)
            )
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                tiles.chunked(2).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        row.forEach { (label, icon, target) ->
                            Card(
                                Modifier.weight(1f).clickable { go(target) },
                                shape = RoundedCornerShape(16.dp)
                            ) {
                                Column(Modifier.padding(18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                    Icon(icon, label, tint = BrightBlue, modifier = Modifier.size(34.dp))
                                    Spacer(Modifier.height(8.dp))
                                    Text(label, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

// ---------------- Students ----------------

@Composable
fun StudentsScreen(state: AppState, refresh: () -> Unit = {}) {
    var cat by remember { mutableStateOf(CATEGORIES[0]) }
    var search by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf<JSONObject?>(null) }
    var showAdd by remember { mutableStateOf(false) }
    val centreName = { s: JSONObject ->
        state.centres.firstOrNull { it.optInt("id") == s.optInt("centre_id", -1) }?.str("name") ?: "Not allotted"
    }
    Column(Modifier.fillMaxSize()) {
        ScrollableTabRow(selectedTabIndex = CATEGORIES.indexOf(cat), containerColor = Color.White) {
            CATEGORIES.forEach { c ->
                val n = state.students.count { categoryOf(it) == c }
                Tab(selected = cat == c, onClick = { cat = c },
                    text = { Text("$c ($n)", fontWeight = if (cat == c) FontWeight.Bold else FontWeight.Normal) })
            }
        }
        OutlinedTextField(
            search, { search = it }, placeholder = { Text("Search name / roll / mobile") },
            leadingIcon = { Icon(Icons.Filled.Search, null) }, singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            shape = RoundedCornerShape(14.dp),
            colors = OutlinedTextFieldDefaults.colors(unfocusedContainerColor = Color.White, focusedContainerColor = Color.White)
        )
        Button(onClick = { showAdd = true },
            Modifier.fillMaxWidth().padding(horizontal = 12.dp).height(48.dp),
            shape = RoundedCornerShape(14.dp)) {
            Icon(Icons.Filled.Add, null); Spacer(Modifier.width(8.dp))
            Text("Add Student", fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(10.dp))
        val list = state.students.filter { categoryOf(it) == cat }.filter {
            search.isBlank() || it.str("name").contains(search, true) ||
                it.str("roll_number").contains(search, true) || it.str("mobile").contains(search)
        }
        if (list.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("No students here.", color = Color.Gray, fontSize = 16.sp)
            }
        } else {
            LazyColumn(Modifier.fillMaxSize().padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(list) { s ->
                    Card(Modifier.fillMaxWidth().clickable { selected = s }, shape = RoundedCornerShape(14.dp)) {
                        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(46.dp).clip(CircleShape).background(Color(0xFFDCE9FF)),
                                contentAlignment = Alignment.Center) {
                                Text(s.str("name").take(1).uppercase(), fontWeight = FontWeight.Bold, color = RoyalBlue, fontSize = 19.sp)
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(s.str("name").ifEmpty { "Student" }, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                                Text("${s.str("class")}  •  ${s.str("roll_number")}", color = Color.Gray, fontSize = 13.sp)
                                Text(centreName(s), color = Color.Gray, fontSize = 13.sp)
                            }
                            val paid = s.str("fee_status").lowercase() in listOf("paid", "free")
                            Text(if (paid) "Paid" else "Pending", color = if (paid) Green else Red,
                                fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        }
                    }
                }
                item { Spacer(Modifier.height(8.dp)) }
            }
        }
    }
    if (showAdd) AddStudentDialog(state, { showAdd = false }) { showAdd = false; refresh() }
    selected?.let { s ->
        AlertDialog(
            onDismissRequest = { selected = null },
            title = { Text(s.str("name").ifEmpty { "Student" }) },
            text = {
                Column {
                    DetailRow("Roll / Reg. No.", s.str("roll_number"))
                    DetailRow("Class", s.str("class"))
                    DetailRow("Category", categoryOf(s))
                    DetailRow("Father", s.str("father_name"))
                    DetailRow("Mobile", s.str("mobile"))
                    DetailRow("School", s.str("school_name"))
                    DetailRow("Form Type", sourceLabel(s))
                    DetailRow("Approval", approvalLabel(s))
                    DetailRow("Centre", centreName(s))
                    DetailRow("Seat", if (s.isNull("seat_number")) "-" else s.optInt("seat_number").toString())
                    DetailRow("Paper Set", s.str("paper_set").ifEmpty { "-" })
                    DetailRow("Fees", "${s.str("fee_status")}  Rs ${s.optInt("fee_amount", 0)}")
                }
            },
            confirmButton = { Button(onClick = { selected = null }) { Text("Close") } }
        )
    }
}

@Composable
fun DetailRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
        Text(label, Modifier.weight(1f), color = Color.Gray, fontSize = 14.sp)
        Text(value.ifEmpty { "-" }, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
    }
}

// ---------------- Exam Plan ----------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DateField(label: String, value: String, onChange: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    OutlinedButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp)) {
        Icon(Icons.Filled.DateRange, null, Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text("$label: ${value.ifEmpty { "Not set" }}")
    }
    if (open) {
        val initial = runCatching { LocalDate.parse(value) }.getOrNull() ?: LocalDate.now()
        val pickerState = rememberDatePickerState(
            initialSelectedDateMillis = initial.atStartOfDay(ZoneId.of("UTC")).toInstant().toEpochMilli()
        )
        DatePickerDialog(
            onDismissRequest = { open = false },
            confirmButton = {
                Button(onClick = {
                    pickerState.selectedDateMillis?.let { ms ->
                        val d = Instant.ofEpochMilli(ms).atZone(ZoneId.of("UTC")).toLocalDate()
                        onChange(d.format(DateTimeFormatter.ISO_LOCAL_DATE))
                    }
                    open = false
                }) { Text("Set") }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { onChange(""); open = false }) { Text("Clear") }
                    TextButton(onClick = { open = false }) { Text("Cancel") }
                }
            }
        ) { DatePicker(state = pickerState) }
    }
}

@Composable
fun ExamPlanScreen(state: AppState, refresh: () -> Unit) {
    val settings = state.settings ?: JSONObject()
    var message by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    fun save(payload: JSONObject, label: String) {
        busy = true; message = ""
        scope.launch {
            try {
                Api.updateSettings(payload)
                message = "$label saved."
                refresh()
            } catch (e: Exception) { message = "Could not save. Check internet." }
            busy = false
        }
    }

    LazyColumn(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = {
                        val p = JSONObject()
                        CATEGORIES.forEach { p.put("admit_card_released_class_${SUFFIX[it]}", true) }
                        p.put("admit_card_released", true)
                        save(p, "All Admit Cards released")
                    },
                    modifier = Modifier.weight(1f).height(50.dp), shape = RoundedCornerShape(14.dp), enabled = !busy
                ) { Text("Release All\nAdmit Cards", fontWeight = FontWeight.Bold) }
                Button(
                    onClick = {
                        val p = JSONObject()
                        CATEGORIES.forEach { p.put("result_published_class_${SUFFIX[it]}", true) }
                        p.put("result_published", true)
                        save(p, "All Results released")
                    },
                    modifier = Modifier.weight(1f).height(50.dp), shape = RoundedCornerShape(14.dp), enabled = !busy,
                    colors = ButtonDefaults.buttonColors(containerColor = Green)
                ) { Text("Release All\nResults", fontWeight = FontWeight.Bold) }
            }
            if (message.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                Text(message, color = if (message.startsWith("Could")) Red else Green, fontWeight = FontWeight.SemiBold)
            }
        }
        items(CATEGORIES) { cat ->
            CategoryPlanCard(cat, settings, busy) { payload -> save(payload, cat) }
        }
        item { Spacer(Modifier.height(8.dp)) }
    }
}

@Composable
fun CategoryPlanCard(cat: String, settings: JSONObject, busy: Boolean, onSave: (JSONObject) -> Unit) {
    val sfx = SUFFIX[cat]
    var date by remember(settings) { mutableStateOf(settings.str("exam_date_class_$sfx")) }
    var shift by remember(settings) { mutableStateOf(settings.optInt("exam_shift_class_$sfx", 0)) }
    var time by remember(settings) { mutableStateOf(settings.str("exam_time_class_$sfx")) }
    var admitOn by remember(settings) { mutableStateOf(releaseOpen(settings, cat, true)) }
    var resultOn by remember(settings) { mutableStateOf(releaseOpen(settings, cat, false)) }
    var admitDate by remember(settings) { mutableStateOf(settings.str("admit_release_date_class_$sfx")) }
    var resultDate by remember(settings) { mutableStateOf(settings.str("result_release_date_class_$sfx")) }

    Card(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(cat, fontSize = 19.sp, fontWeight = FontWeight.ExtraBold, color = RoyalBlue, modifier = Modifier.weight(1f))
                Text(if (admitOn) "Admit OPEN" else "Admit Closed", color = if (admitOn) Green else Red,
                    fontWeight = FontWeight.Bold, fontSize = 13.sp)
            }
            DateField("Exam Day", date) { date = it }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Shift", fontWeight = FontWeight.SemiBold)
                listOf(1, 2, 3).forEach { n ->
                    FilterChip(selected = shift == n, onClick = { shift = if (shift == n) 0 else n },
                        label = { Text("$n") })
                }
            }
            OutlinedTextField(time, { time = it }, label = { Text("Exam Time (e.g. 10:00 AM)") },
                modifier = Modifier.fillMaxWidth(), singleLine = true, shape = RoundedCornerShape(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Admit Card", Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                Switch(admitOn, { admitOn = it })
            }
            DateField("Admit Release Date", admitDate) { admitDate = it }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Result", Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                Switch(resultOn, { resultOn = it })
            }
            DateField("Result Release Date", resultDate) { resultDate = it }
            Button(
                onClick = {
                    val p = JSONObject()
                    p.put("exam_date_class_$sfx", if (date.isEmpty()) JSONObject.NULL else date)
                    p.put("exam_shift_class_$sfx", if (shift == 0) JSONObject.NULL else shift)
                    p.put("exam_time_class_$sfx", if (time.isBlank()) JSONObject.NULL else time.trim())
                    val admitPayload = releaseTogglePayload(settings, cat, true, admitOn)
                    admitPayload.keys().forEach { k -> p.put(k, admitPayload.get(k)) }
                    val resultPayload = releaseTogglePayload(settings, cat, false, resultOn)
                    resultPayload.keys().forEach { k -> p.put(k, resultPayload.get(k)) }
                    p.put("admit_release_date_class_$sfx", if (admitDate.isEmpty()) JSONObject.NULL else admitDate)
                    p.put("result_release_date_class_$sfx", if (resultDate.isEmpty()) JSONObject.NULL else resultDate)
                    onSave(p)
                },
                modifier = Modifier.fillMaxWidth().height(48.dp), shape = RoundedCornerShape(14.dp), enabled = !busy
            ) { Text("Save $cat", fontWeight = FontWeight.Bold, fontSize = 16.sp) }
        }
    }
}

// ---------------- More ----------------

@Composable
fun MoreScreen(state: AppState, onLogout: () -> Unit) {
    var section by remember { mutableStateOf("") }
    LazyColumn(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            val menu = listOf(
                "Answer Keys" to Icons.Filled.CheckCircle,
                "Centres" to Icons.Filled.Place,
                "Fees" to Icons.Filled.Star,
                "Results" to Icons.Filled.List,
                "About" to Icons.Filled.Info
            )
            Card(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                Column {
                    menu.forEachIndexed { i, (label, icon) ->
                        Row(
                            Modifier.fillMaxWidth().clickable { section = if (section == label) "" else label }
                                .padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(icon, label, tint = BrightBlue)
                            Spacer(Modifier.width(14.dp))
                            Text(label, Modifier.weight(1f), fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                            if (label == "Answer Keys")
                                Text("${keysFilled(state.keys, state.settings)}/12", color = RoyalBlue, fontWeight = FontWeight.Bold)
                        }
                        if (i < menu.size - 1) Divider(Modifier.padding(horizontal = 16.dp), color = Color(0xFFE3EAF6))
                    }
                }
            }
        }
        when (section) {
            "Answer Keys" -> item {
                Card(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp)) {
                        CATEGORIES.forEach { cat ->
                            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(cat, Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                                listOf("A", "B", "C").forEach { set ->
                                    val row = state.keys.firstOrNull {
                                        it.str("class_group") == cat && it.str("set_code").uppercase() == set
                                    }
                                    val n = row?.optJSONObject("answers")?.length() ?: 0
                                    Text(" $set:$n ", color = if (n > 0) Green else Red, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                }
                            }
                        }
                        Text("Keys are filled from the website panel.", color = Color.Gray, fontSize = 13.sp)
                    }
                }
            }
            "Centres" -> {
                if (state.centres.isEmpty()) item { Text("No centres yet.", color = Color.Gray) }
                items(state.centres) { c ->
                    val allotted = state.students.count { it.optInt("centre_id", -1) == c.optInt("id") }
                    Card(shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(14.dp)) {
                            Text(c.str("name"), fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                            Text(c.str("address"), color = Color.Gray, fontSize = 13.sp)
                            Text("Seats: $allotted / ${c.optInt("capacity", 0)}", color = RoyalBlue, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                        }
                    }
                }
            }
            "Fees" -> item {
                val paid = state.students.filter { it.str("fee_status").lowercase() == "paid" }
                val pending = state.students.filter { it.str("fee_status").lowercase() !in listOf("paid", "free") }
                Card(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp)) {
                        DetailRow("Paid students", "${paid.size}")
                        DetailRow("Collected", "Rs ${paid.sumOf { it.optInt("fee_amount", 0) }}")
                        DetailRow("Pending students", "${pending.size}")
                        CATEGORIES.forEach { cat ->
                            val fee = state.settings?.optInt("fee_class_${SUFFIX[cat]}", 0) ?: 0
                            DetailRow("$cat fee", if (fee > 0) "Rs $fee" else "Free / common")
                        }
                    }
                }
            }
            "Results" -> {
                if (state.results.isEmpty()) item { Text("No results yet.", color = Color.Gray) }
                items(state.results.take(100)) { r ->
                    val student = state.students.firstOrNull { it.str("roll_number") == r.str("roll_number") }
                    Card(shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(student?.str("name")?.ifEmpty { r.str("roll_number") } ?: r.str("roll_number"),
                                    fontWeight = FontWeight.SemiBold)
                                Text("${student?.let { categoryOf(it) } ?: ""}  •  ${r.str("roll_number")}",
                                    color = Color.Gray, fontSize = 13.sp)
                            }
                            Text("${r.optDouble("marks", 0.0).let { if (it % 1.0 == 0.0) it.toInt().toString() else it.toString() }} / ${r.optInt("total_marks", 0)}",
                                fontWeight = FontWeight.ExtraBold, color = RoyalBlue)
                        }
                    }
                }
            }
            "About" -> item {
                Card(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        LogoBadge(64)
                        Spacer(Modifier.height(10.dp))
                        Text("BG Scholar Admin", fontWeight = FontWeight.Bold, fontSize = 18.sp)
                        Text("Version 2.2  •  B.G. Scholar Program", color = Color.Gray, fontSize = 14.sp)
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
