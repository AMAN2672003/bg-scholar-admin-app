package com.bgscholar.school

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.webkit.WebView
import android.webkit.WebViewClient
import android.print.PrintManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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

val RoyalBlue = Color(0xFF0B2A6B)
val BrightBlue = Color(0xFF1565D8)
val Gold = Color(0xFFFFC107)
val LightBg = Color(0xFFF2F5FB)
val Green = Color(0xFF1B8A4B)
val Red = Color(0xFFC62828)
val Muted = Color(0xFF5B6785)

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
    val prefs = remember { ctx.getSharedPreferences("bg_school", Context.MODE_PRIVATE) }
    var schoolId by remember { mutableStateOf(prefs.getString("school_id", "") ?: "") }
    var schoolCode by remember { mutableStateOf(prefs.getString("school_code", "") ?: "") }
    var schoolName by remember { mutableStateOf(prefs.getString("name", "") ?: "") }
    remember { Api.setToken(prefs.getString("auth_token", "") ?: "") }
    val logout = {
        Api.setToken("")
        prefs.edit().clear().apply()
        schoolId = ""; schoolCode = ""; schoolName = ""
    }
    if (schoolId.isEmpty()) {
        LoginScreen { id, code, name ->
            prefs.edit().putString("school_id", id).putString("school_code", code)
                .putString("name", name)
                .putString("auth_token", Api.token()).apply()
            schoolId = id; schoolCode = code; schoolName = name
        }
    } else {
        SchoolShell(schoolId, schoolCode, schoolName, logout)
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
fun LoginScreen(onLogin: (String, String, String) -> Unit) {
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
        Text("BG Scholar School", color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.ExtraBold)
        Text("School Panel App", color = Color(0xFFBBD3FF), fontSize = 15.sp)
        Spacer(Modifier.height(28.dp))
        Card(shape = RoundedCornerShape(20.dp), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(20.dp)) {
                OutlinedTextField(id, { id = it }, label = { Text("School ID") },
                    placeholder = { Text("For example: SCH12345") },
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
                        if (id.isBlank() || password.isBlank()) {
                            error = "Enter School ID and Password."; return@Button
                        }
                        loading = true; error = ""
                        scope.launch {
                            try {
                                val row = Api.login(id, password)
                                when {
                                    row == null -> error = "School ID or password is wrong."
                                    row.str("error").isNotEmpty() -> error = row.str("error")
                                    row.str("school_id").isEmpty() ->
                                        error = "School ID or password is wrong."
                                    else -> onLogin(
                                        row.str("school_id"),
                                        row.str("school_code"),
                                        row.str("name")
                                    )
                                }
                            } catch (e: Exception) {
                                error = "No internet or server problem. Try again."
                            }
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
                Spacer(Modifier.height(12.dp))
                Text(
                    "Wahi School ID aur password jo website school panel ka hai. " +
                        "Login saved rahega, Logout dabane par hi hatega.",
                    color = Muted, fontSize = 13.sp
                )
            }
        }
    }
}

// ---------------- Shell ----------------

enum class Tab(val label: String, val icon: ImageVector) {
    Home("Home", Icons.Filled.Home),
    Fill("Fill Form", Icons.Filled.Add),
    Students("Students", Icons.Filled.Person),
    Commission("Commission", Icons.Filled.Star),
    Result("Result", Icons.Filled.Check)
}

class SchoolState {
    var school by mutableStateOf<JSONObject?>(null)
    var students by mutableStateOf<List<JSONObject>>(emptyList())
    var entries by mutableStateOf<List<JSONObject>>(emptyList())
    var settings by mutableStateOf<JSONObject?>(null)
    var loading by mutableStateOf(true)
    var error by mutableStateOf("")
}

@Composable
fun SchoolShell(schoolId: String, schoolCode: String, schoolName: String, onLogout: () -> Unit) {
    var tab by remember { mutableStateOf(Tab.Home) }
    var showHelp by remember { mutableStateOf(false) }
    val state = remember { SchoolState() }
    val scope = rememberCoroutineScope()
    fun refresh() {
        scope.launch {
            state.loading = true; state.error = ""
            try {
                val school = Api.school(schoolId)
                if (school == null) {
                    state.error = "School details could not be loaded. Log out and log in again."
                } else if (!school.optBoolean("is_active", true)) {
                    state.school = school
                    state.error = "closed"
                } else {
                    state.school = school
                    state.students = Api.myStudents(schoolId)
                    state.entries = try { Api.commissionEntries(schoolId) }
                        catch (e: Exception) { emptyList() }
                    state.settings = try { Api.settings() }
                        catch (e: Exception) { null }
                }
            } catch (e: Exception) {
                state.error = "Data could not be loaded. Check internet and tap Retry."
            }
            state.loading = false
        }
    }
    LaunchedEffect(schoolId) { refresh() }

    Scaffold(
        topBar = {
            Column(Modifier.fillMaxWidth().background(RoyalBlue)) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    LogoBadge(42)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            state.school?.str("name")?.ifEmpty { schoolName } ?: schoolName,
                            color = Color.White, fontWeight = FontWeight.ExtraBold,
                            fontSize = 17.sp, maxLines = 1
                        )
                        Text("School ID: $schoolCode", color = Color(0xFFBBD3FF), fontSize = 13.sp)
                    }
                    TextButton(onClick = { refresh() }) {
                        Text("Refresh", color = Gold, fontWeight = FontWeight.Bold)
                    }
                }
                Box(Modifier.fillMaxWidth().height(3.dp).background(Gold))
            }
        },
        bottomBar = {
            NavigationBar(containerColor = Color.White) {
                Tab.values().forEach { t ->
                    NavigationBarItem(
                        selected = tab == t && !showHelp,
                        onClick = { tab = t; showHelp = false },
                        icon = { Icon(t.icon, null) },
                        label = { Text(t.label, fontSize = 11.sp) }
                    )
                }
            }
        }
    ) { pad ->
        Box(Modifier.fillMaxSize().background(LightBg).padding(pad)) {
            when {
                state.loading && state.school == null -> Column(
                    Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    CircularProgressIndicator(color = RoyalBlue)
                    Spacer(Modifier.height(12.dp))
                    Text("Loading...", color = Muted)
                }
                state.error == "closed" -> Column(
                    Modifier.fillMaxSize().padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Text("School Account Closed", fontWeight = FontWeight.ExtraBold,
                        fontSize = 20.sp, color = Red)
                    Spacer(Modifier.height(8.dp))
                    Text("This school account has been closed by the admin. Please contact the exam office.",
                        color = Muted)
                    Spacer(Modifier.height(20.dp))
                    Button(onClick = onLogout, shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Red)) {
                        Text("Log Out", fontWeight = FontWeight.Bold)
                    }
                }
                state.error.isNotEmpty() && state.school == null -> Column(
                    Modifier.fillMaxSize().padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Text(state.error, color = Red, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(16.dp))
                    Button(onClick = { refresh() }, shape = RoundedCornerShape(14.dp)) {
                        Text("Retry")
                    }
                    Spacer(Modifier.height(10.dp))
                    TextButton(onClick = onLogout) { Text("Log Out", color = Red) }
                }
                showHelp -> HelpScreen(state, onBack = { showHelp = false }, onLogout = onLogout)
                else -> when (tab) {
                    Tab.Home -> HomeScreen(state,
                        go = { tab = it }, openHelp = { showHelp = true },
                        onLogout = onLogout)
                    Tab.Fill -> FillFormScreen(state) { refresh() }
                    Tab.Students -> StudentsScreen(state) { refresh() }
                    Tab.Commission -> CommissionScreen(state)
                    Tab.Result -> ResultScreen(state)
                }
            }
        }
    }
}

// ---------------- Common UI ----------------

@Composable
fun StatCard(value: String, label: String, modifier: Modifier = Modifier) {
    Card(modifier, shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White)) {
        Column(Modifier.padding(14.dp)) {
            Box(Modifier.width(36.dp).height(4.dp).clip(RoundedCornerShape(2.dp)).background(Gold))
            Spacer(Modifier.height(8.dp))
            Text(value, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold, color = RoyalBlue)
            Text(label, fontSize = 13.sp, color = Muted)
        }
    }
}

@Composable
fun SectionCard(title: String, content: @Composable ColumnScope.() -> Unit) {
    Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White)) {
        Column(Modifier.padding(16.dp)) {
            Text(title, fontSize = 17.sp, fontWeight = FontWeight.ExtraBold, color = RoyalBlue)
            Spacer(Modifier.height(10.dp))
            content()
        }
    }
}

fun shareText(ctx: Context, title: String, text: String) {
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, title)
        putExtra(Intent.EXTRA_TEXT, text)
    }
    ctx.startActivity(Intent.createChooser(intent, title))
}

fun copyText(ctx: Context, label: String, text: String) {
    val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cm.setPrimaryClip(ClipData.newPlainText(label, text))
}

// HTML ko phone print / PDF mein bhejo (receipt, statement).
fun printHtml(ctx: Context, jobName: String, html: String) {
    val webView = WebView(ctx)
    webView.webViewClient = object : WebViewClient() {
        override fun onPageFinished(view: WebView, url: String) {
            val pm = ctx.getSystemService(Context.PRINT_SERVICE) as PrintManager
            pm.print(jobName, view.createPrintDocumentAdapter(jobName), null)
        }
    }
    webView.loadDataWithBaseURL(null, html, "text/html", "UTF-8", null)
}

fun esc(s: String): String = s.replace("&", "&amp;").replace("<", "&lt;")
    .replace(">", "&gt;").replace("\"", "&quot;")

// ---------------- Home ----------------

@Composable
fun HomeScreen(
    state: SchoolState, go: (Tab) -> Unit,
    openHelp: () -> Unit, onLogout: () -> Unit
) {
    val ctx = LocalContext.current
    val school = state.school
    val students = state.students
    val commission = commissionSummary(school, students, state.entries, state.settings)
    val pending = students.filter { approvalOf(it) == "pending" }
    val approved = students.filter { approvalOf(it) == "approved" }
    val unpaidPending = pending.filter {
        it.str("fee_status").lowercase() != "paid" && effectiveFee(it, state.settings) > 0
    }
    val pendingFee = unpaidPending.sumOf { effectiveFee(it, state.settings) }
    val panelForms = students.count { it.str("registration_source") == "school_panel" }
    val referralForms = students.count { it.str("registration_source") == "referral" }
    val referralLink = "${Api.SITE_BASE}/register?ref=${school?.str("school_code") ?: ""}"
    var copied by remember { mutableStateOf(false) }
    var confirmLogout by remember { mutableStateOf(false) }

    if (confirmLogout) {
        AlertDialog(
            onDismissRequest = { confirmLogout = false },
            title = { Text("Log out?") },
            text = { Text("You will need to log in again to continue working.") },
            confirmButton = {
                Button(onClick = onLogout,
                    colors = ButtonDefaults.buttonColors(containerColor = Red)) {
                    Text("Log Out")
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmLogout = false }) { Text("Cancel") }
            }
        )
    }

    LazyColumn(
        Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            SectionCard("School Management — What Is Where") {
                val menu = listOf(
                    Triple("Fill Form", "Register a new student") { go(Tab.Fill) },
                    Triple("My Students", "See your student list") { go(Tab.Students) },
                    Triple("Commission", "Commission earned and received") { go(Tab.Commission) },
                    Triple("Result", "How your students performed") { go(Tab.Result) },
                    Triple("Help / Guide", "How to use the panel, in simple words") { openHelp() }
                )
                menu.forEach { (label, sub, action) ->
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                            .background(LightBg).clickable { action() }
                            .padding(horizontal = 14.dp, vertical = 13.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(label, fontWeight = FontWeight.Bold, color = RoyalBlue, fontSize = 16.sp)
                            Text(sub, color = Muted, fontSize = 13.sp)
                        }
                        Text("›", fontSize = 22.sp, color = Muted)
                    }
                    Spacer(Modifier.height(8.dp))
                }
            }
        }
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                StatCard("${students.size}", "Total Forms", Modifier.weight(1f))
                StatCard("$panelForms", "Registrations from Panel", Modifier.weight(1f))
            }
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                StatCard("$referralForms", "From Referral Link", Modifier.weight(1f))
                StatCard(money(commission.pending), "Pending Commission", Modifier.weight(1f))
            }
        }
        if (pending.isNotEmpty()) {
            item {
                SectionCard("Approval Pending — ${pending.size} form(s)" +
                    if (pendingFee > 0) " • School payment ₹$pendingFee" else "") {
                    Text(
                        "Total students: ${students.size} • Pending: ${pending.size} • " +
                            "Approved: ${approved.size} • Total pending fee: ₹$pendingFee. " +
                            bakiLine(unpaidPending, pendingFee, state.settings) +
                            " When payment is received, approve all pending forms in one click.",
                        color = Muted, fontSize = 14.sp
                    )
                    Spacer(Modifier.height(12.dp))
                    Button(
                        onClick = { go(Tab.Students) },
                        modifier = Modifier.fillMaxWidth().height(50.dp),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Gold, contentColor = RoyalBlue)
                    ) { Text("Open Approval List", fontWeight = FontWeight.Bold, fontSize = 16.sp) }
                }
            }
        }
        item {
            SectionCard("Your Referral Link") {
                Text(
                    "Share this link. You will get commission for every form filled " +
                        "through it whose fees are Paid.",
                    color = Muted, fontSize = 14.sp
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(referralLink, {}, readOnly = true,
                    modifier = Modifier.fillMaxWidth(), singleLine = true)
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = { copyText(ctx, "Referral Link", referralLink); copied = true },
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = RoyalBlue)
                    ) { Text(if (copied) "Copied" else "Copy Link", fontWeight = FontWeight.Bold) }
                    OutlinedButton(
                        onClick = {
                            shareText(ctx, "B.G. Scholar Program — Registration Link",
                                "B.G. Scholar Program scholarship exam registration link:\n$referralLink")
                        },
                        shape = RoundedCornerShape(12.dp)
                    ) { Text("Share Link", fontWeight = FontWeight.Bold) }
                }
            }
        }
        item {
            Button(
                onClick = { confirmLogout = true },
                modifier = Modifier.fillMaxWidth().height(50.dp),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Red)
            ) { Text("Log Out", fontWeight = FontWeight.Bold, fontSize = 16.sp) }
            Spacer(Modifier.height(8.dp))
            Text("BG Scholar School App v1.0", color = Muted, fontSize = 12.sp,
                modifier = Modifier.fillMaxWidth(), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        }
    }
}

fun bakiLine(unpaid: List<JSONObject>, pendingFee: Int, settings: JSONObject?): String {
    if (unpaid.isEmpty() || pendingFee <= 0) return "Koi payment baki nahi hai."
    val amounts = unpaid.map { effectiveFee(it, settings) }.distinct()
    return if (amounts.size == 1)
        "Payment baki: ${unpaid.size} form × ₹${amounts[0]} = ₹$pendingFee."
    else "Payment baki: ${unpaid.size} form ka kul ₹$pendingFee."
}

// ---------------- Students ----------------

@Composable
fun StudentsScreen(state: SchoolState, refresh: () -> Unit) {
    val school = state.school
    val students = state.students
    val settings = state.settings
    val scope = rememberCoroutineScope()
    var search by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf("All") }
    var approving by remember { mutableStateOf(false) }
    var msg by remember { mutableStateOf("") }
    var confirmList by remember { mutableStateOf<List<JSONObject>?>(null) }

    val pending = students.filter { approvalOf(it) == "pending" }
    val approved = students.filter { approvalOf(it) == "approved" }
    val unpaidPending = pending.filter {
        it.str("fee_status").lowercase() != "paid" && effectiveFee(it, settings) > 0
    }
    val pendingFee = unpaidPending.sumOf { effectiveFee(it, settings) }
    // All Payment Approve eligible: pending + approved-but-unpaid.
    val eligibleAll = students.filter {
        approvalOf(it) != "rejected" &&
            (approvalOf(it) == "pending" ||
                (it.str("fee_status").lowercase() != "paid" && effectiveFee(it, settings) > 0))
    }
    val eligibleFee = eligibleAll
        .filter { it.str("fee_status").lowercase() != "paid" }
        .sumOf { effectiveFee(it, settings) }

    fun approve(list: List<JSONObject>) {
        if (approving || school == null) return
        approving = true; msg = ""
        scope.launch {
            try {
                val withFee = list.map { s ->
                    JSONObject(s.toString()).put("fee_amount", effectiveFee(s, settings))
                }
                val (count, totalFee, failures) = Api.approveStudents(school, withFee)
                msg = when {
                    count == 0 ->
                        "No form was newly approved — these forms were already approved " +
                            "(double tap is safe, nothing changed twice)."
                    else -> "$count form(s) approved" +
                        (if (totalFee > 0) " — school level payment ₹$totalFee" else "") +
                        ". Admit card and seating will now work in the normal flow." +
                        (if (failures > 0)
                            " Commission entry for some forms could not be saved — please tell the admin."
                        else "")
                }
                refresh()
            } catch (e: Exception) {
                msg = "Approval could not be saved. Check internet and try again."
            }
            approving = false
        }
    }

    confirmList?.let { list ->
        val fee = list.filter { it.str("fee_status").lowercase() != "paid" }
            .sumOf { effectiveFee(it, settings) }
        AlertDialog(
            onDismissRequest = { confirmList = null },
            title = { Text("Payment received?") },
            text = {
                Text("Approve ${list.size} pending student form(s)" +
                    (if (fee > 0) " (school level payment ₹$fee)" else "") +
                    "?\nAlready approved forms will not change.")
            },
            confirmButton = {
                Button(onClick = { confirmList = null; approve(list) },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Gold, contentColor = RoyalBlue)) {
                    Text("Approve", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmList = null }) { Text("Cancel") }
            }
        )
    }

    val filters = listOf("All", "Pending", "Approved", "Correction", "Payment Baki", "Paid")
    val shown = students.filter { s ->
        val okFilter = when (filter) {
            "Pending" -> approvalOf(s) == "pending"
            "Approved" -> approvalOf(s) == "approved"
            "Correction" -> approvalOf(s) == "rejected"
            "Payment Baki" -> approvalOf(s) != "rejected" &&
                s.str("fee_status").lowercase() != "paid" && effectiveFee(s, settings) > 0
            "Paid" -> s.str("fee_status").lowercase() == "paid"
            else -> true
        }
        val q = search.trim().lowercase()
        okFilter && (q.isEmpty() ||
            s.str("name").lowercase().contains(q) ||
            s.str("roll_number").lowercase().contains(q) ||
            s.str("mobile").contains(q))
    }

    LazyColumn(
        Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text("My Students (${students.size})", fontSize = 20.sp,
                fontWeight = FontWeight.ExtraBold, color = RoyalBlue)
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                StatCard("${students.size}", "Total Students", Modifier.weight(1f))
                StatCard("${pending.size}", "Approval Pending", Modifier.weight(1f))
            }
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                StatCard("${approved.size}", "Approved", Modifier.weight(1f))
                StatCard("₹$pendingFee",
                    "Payment Baki — Total Pending Fee\n" +
                        bakiLine(unpaidPending, pendingFee, settings),
                    Modifier.weight(1f))
            }
            Spacer(Modifier.height(10.dp))
            val paidCount = students.count { feeStatusOf(it, settings) == "paid" }
            val pendingCount = students.count { feeStatusOf(it, settings) == "pending" }
            val freeCount = students.count { feeStatusOf(it, settings) == "free" }
            Text(
                "Fees: Paid $paidCount • Pending $pendingCount • Free $freeCount" +
                    if (CATEGORIES.any { feeForGroup(it, settings) > 0 })
                        " (" + CATEGORIES.joinToString(" • ") {
                            "$it ₹${feeForGroup(it, settings)}"
                        } +
                            (settings?.str("upi_id")?.takeIf { it.isNotEmpty() }
                                ?.let { ", UPI $it" } ?: "") + ")"
                    else "",
                color = Muted, fontSize = 14.sp
            )
            if (msg.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                Card(shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(containerColor = Color(0xFFE8F0FE))) {
                    Text(msg, Modifier.padding(14.dp), color = RoyalBlue, fontSize = 14.sp)
                }
            }
        }
        if (eligibleAll.isNotEmpty()) {
            item {
                Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = Color.White),
                    border = androidx.compose.foundation.BorderStroke(2.dp, Color(0xFFD4A017))) {
                    Column(Modifier.padding(16.dp)) {
                        Text(
                            "Pending Approval (${pending.size})" +
                                if (eligibleFee > 0) " — School Level Payment ₹$eligibleFee" else "",
                            fontSize = 17.sp, fontWeight = FontWeight.ExtraBold, color = RoyalBlue
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "No fee is charged form by form. When the school payment " +
                                "is received, approve all forms in one click.",
                            color = Muted, fontSize = 14.sp
                        )
                        Spacer(Modifier.height(12.dp))
                        Button(
                            onClick = { confirmList = eligibleAll },
                            enabled = !approving,
                            modifier = Modifier.fillMaxWidth().height(54.dp),
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Gold, contentColor = RoyalBlue)
                        ) {
                            Text(
                                if (approving) "Approving..."
                                else "All Payment Approve (${eligibleAll.size})" +
                                    if (eligibleFee > 0) " — ₹$eligibleFee" else "",
                                fontWeight = FontWeight.ExtraBold, fontSize = 16.sp
                            )
                        }
                    }
                }
            }
        }
        item {
            OutlinedTextField(search, { search = it },
                label = { Text("Search name / BG ID / mobile") },
                leadingIcon = { Icon(Icons.Filled.Search, null) },
                modifier = Modifier.fillMaxWidth(), singleLine = true)
            Spacer(Modifier.height(10.dp))
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                filters.forEach { f ->
                    FilterChip(
                        selected = filter == f,
                        onClick = { filter = f },
                        label = { Text(f) }
                    )
                }
            }
        }
        if (shown.isEmpty()) {
            item {
                Text(
                    if (students.isEmpty()) "No student is registered yet."
                    else "No student found in this list.",
                    color = Muted
                )
            }
        }
        items(shown, key = { it.str("id").ifEmpty { it.str("roll_number") } }) { s ->
            StudentCard(s, settings, approving) { confirmList = listOf(s) }
        }
    }
}

@Composable
fun StudentCard(
    s: JSONObject, settings: JSONObject?,
    approving: Boolean, onApprove: () -> Unit
) {
    val approval = approvalOf(s)
    val fee = effectiveFee(s, settings)
    val feeStatus = feeStatusOf(s, settings)
    Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White)) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(s.str("name"), fontWeight = FontWeight.Bold,
                        fontSize = 16.sp, color = RoyalBlue)
                    Text(
                        "${s.str("roll_number")} • ${s.str("class").ifEmpty { "-" }} • " +
                            if (s.str("registration_source") == "school_panel") "Panel" else "Referral",
                        color = Muted, fontSize = 13.sp
                    )
                    if (s.str("mobile").isNotEmpty())
                        Text("Mobile: ${s.str("mobile")}", color = Muted, fontSize = 13.sp)
                }
                val (label, color) = when (approval) {
                    "approved" -> "Approved" to Green
                    "rejected" -> "Correction Needed" to Red
                    else -> "Approval Pending" to Color(0xFFB7791F)
                }
                Box(Modifier.clip(RoundedCornerShape(20.dp))
                    .background(color.copy(alpha = 0.12f))
                    .padding(horizontal = 10.dp, vertical = 5.dp)) {
                    Text(label, color = color, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                "Fee: " + if (fee > 0) "₹$fee (${feeStatus.replaceFirstChar { it.uppercase() }})"
                else "Free" +
                    (s.str("created_at").take(10).takeIf { it.isNotEmpty() }
                        ?.let { " • $it" } ?: ""),
                color = Muted, fontSize = 13.sp
            )
            if (approval == "approved" &&
                (s.str("approval_by").isNotEmpty() || s.str("approval_at").isNotEmpty())) {
                Text(
                    (if (s.str("approval_by").isNotEmpty())
                        "by ${s.str("approval_by")}" else "") +
                        (if (s.str("approval_at").isNotEmpty())
                            " • ${s.str("approval_at").take(10)}" else ""),
                    color = Muted, fontSize = 12.sp
                )
            }
            if (approval == "pending") {
                Spacer(Modifier.height(10.dp))
                Button(
                    onClick = onApprove, enabled = !approving,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = RoyalBlue)
                ) {
                    Text(
                        if (fee > 0) "Payment Received ₹$fee — Approve" else "Approve",
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

// ---------------- Commission ----------------

@Composable
fun CommissionScreen(state: SchoolState) {
    val ctx = LocalContext.current
    val school = state.school
    val students = state.students
    val c = commissionSummary(school, students, state.entries, state.settings)
    val panelForms = students.count { it.str("registration_source") == "school_panel" }
    val referralForms = students.count { it.str("registration_source") == "referral" }
    val statement = dedupeEntries(state.entries.filter {
        it.str("school_id") == (school?.str("id") ?: "")
    }).filter { !isFrozenEntry(it) }

    LazyColumn(
        Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text("Commission", fontSize = 20.sp, fontWeight = FontWeight.ExtraBold, color = RoyalBlue)
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                StatCard(money(c.effectiveRate),
                    "Commission per Paid Form" + if (c.feesFree) " (fees are free)" else "",
                    Modifier.weight(1f))
                StatCard(money(c.total), "Total Commission", Modifier.weight(1f))
            }
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                StatCard(money(c.paid), "Paid (received)", Modifier.weight(1f))
                StatCard(money(c.pending), "Pending (remaining)", Modifier.weight(1f))
            }
            if (c.overpaid > 0) {
                Spacer(Modifier.height(10.dp))
                Text("Extra paid ${money(c.overpaid)}", color = Green,
                    fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.height(12.dp))
            Card(shape = RoundedCornerShape(12.dp),
                colors = CardDefaults.cardColors(containerColor = Color(0xFFE8F0FE))) {
                Text(
                    "Commission is earned only on forms whose fees are Paid " +
                        "(${c.paidForms} of ${c.forms} forms). Pending and free forms " +
                        "earn no commission." +
                        if (c.feesFree)
                            " Fees are free right now. Commission already earned on " +
                                "paid forms stays safe."
                        else "",
                    Modifier.padding(14.dp), color = RoyalBlue, fontSize = 14.sp
                )
            }
        }
        item {
            SectionCard("Commission Statement") {
                val rows = listOf(
                    "School Name" to (school?.str("name") ?: ""),
                    "School ID" to (school?.str("school_code") ?: ""),
                    "Total Forms" to "${students.size} (Panel $panelForms + Referral $referralForms)",
                    "Forms with Fees Paid" to "${c.paidForms}",
                    "Commission from Paid Forms" to money(c.formAmt),
                    "Manual / extra commission" to money(c.manual),
                    "Total Commission" to money(c.total),
                    "Paid (received)" to money(c.paid),
                    "Pending (remaining)" to money(c.pending)
                )
                rows.forEach { (k, v) ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
                        Text(k, Modifier.weight(1f), color = Muted, fontSize = 14.sp)
                        Text(v, fontWeight = FontWeight.Bold, color = RoyalBlue, fontSize = 14.sp)
                    }
                    HorizontalDivider(color = LightBg)
                }
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = {
                            val html = buildString {
                                append("<html><head><meta charset='utf-8'><style>")
                                append("body{font-family:sans-serif;padding:24px;color:#12245c}")
                                append("h2{text-align:center;margin:0}h3{text-align:center;color:#555}")
                                append("table{width:100%;border-collapse:collapse;margin-top:16px}")
                                append("td{border:1px solid #d9e1f2;padding:9px 12px}")
                                append("</style></head><body>")
                                append("<h2>B.G. Scholar Program</h2><h3>COMMISSION STATEMENT</h3>")
                                append("<table>")
                                rows.forEach { (k, v) ->
                                    append("<tr><td>${esc(k)}</td><td><b>${esc(v)}</b></td></tr>")
                                }
                                append("</table>")
                                if (statement.isNotEmpty()) {
                                    append("<table><tr><td><b>Entries (Date — Type — Note)</b></td><td><b>Amount</b></td></tr>")
                                    statement.forEach { e ->
                                        val type = if (e.str("entry_type") == "payment")
                                            "Payment received" else "Manual commission"
                                        append("<tr><td>${esc(e.str("created_at").take(10))} — $type" +
                                            (if (e.str("note").isNotEmpty())
                                                " — ${esc(e.str("note"))}" else "") +
                                            "</td><td>${money(e.optDouble("amount", 0.0))}</td></tr>")
                                    }
                                    append("</table>")
                                }
                                append("<p style='margin-top:28px'>This statement was printed from the school app.</p>")
                                append("<p style='text-align:right;margin-top:40px'>Signature<br>(B.G. Scholar Program)</p>")
                                append("</body></html>")
                            }
                            printHtml(ctx,
                                "Commission-Statement-${school?.str("school_code") ?: ""}", html)
                        },
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Gold, contentColor = RoyalBlue)
                    ) { Text("Print / Save PDF", fontWeight = FontWeight.Bold) }
                    OutlinedButton(
                        onClick = {
                            shareText(ctx, "Commission Statement",
                                "B.G. Scholar Program — Commission Statement\n" +
                                    rows.joinToString("\n") { "${it.first}: ${it.second}" })
                        },
                        shape = RoundedCornerShape(12.dp)
                    ) { Text("Share", fontWeight = FontWeight.Bold) }
                }
            }
        }
        if (statement.isNotEmpty()) {
            item {
                Text("Entries", fontSize = 17.sp, fontWeight = FontWeight.ExtraBold, color = RoyalBlue)
            }
            items(statement, key = { it.str("id") }) { e ->
                Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = Color.White)) {
                    Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                if (e.str("entry_type") == "payment")
                                    "Payment received" else "Manual commission",
                                fontWeight = FontWeight.Bold, color = RoyalBlue
                            )
                            Text(
                                e.str("created_at").take(10) +
                                    if (e.str("note").isNotEmpty()) " • ${e.str("note")}" else "",
                                color = Muted, fontSize = 13.sp
                            )
                        }
                        Text(money(e.optDouble("amount", 0.0)),
                            fontWeight = FontWeight.ExtraBold, color = RoyalBlue)
                    }
                }
            }
        }
    }
}

// ---------------- Result ----------------

@Composable
fun ResultScreen(state: SchoolState) {
    val schoolId = state.school?.str("id") ?: ""
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf("") }
    var allStudents by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var results by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var attendance by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    val scope = rememberCoroutineScope()
    fun load() {
        scope.launch {
            loading = true; error = ""
            try {
                allStudents = Api.allStudentsLite()
                results = Api.results()
                attendance = Api.attendance()
            } catch (e: Exception) {
                error = "Performance data could not be loaded. Check internet and try again."
            }
            loading = false
        }
    }
    LaunchedEffect(schoolId) { load() }

    val settings = state.settings
    val perfYear = currentExamYear(settings)
    val myStudents = state.students.filter { rowExamYear(it, settings) == perfYear }
    val yearAll = allStudents.filter { rowExamYear(it, settings) == perfYear }
    val openRolls = yearAll
        .filter { resultOpenForGroup(categoryOf(it), settings) }
        .map { it.str("roll_number") }.toSet()
    val yearResults = results.filter {
        rowExamYear(it, settings) == perfYear && it.str("roll_number") in openRolls
    }
    val presentRolls = attendance
        .filter { rowExamYear(it, settings) == perfYear }
        .map { it.str("roll_number") }.toSet()
    val myRolls = myStudents.map { it.str("roll_number") }.toSet()
    val myResults = yearResults.filter { it.str("roll_number") in myRolls }
    val resultPublished = myStudents.any {
        resultOpenForGroup(categoryOf(it), settings)
    }
    val present = myStudents.count { it.str("roll_number") in presentRolls }
    val presentPct = if (myStudents.isNotEmpty())
        Math.round(present * 100.0 / myStudents.size).toInt() else 0
    val avgMarks = if (myResults.isNotEmpty())
        Math.round(myResults.sumOf { it.optDouble("marks", 0.0) } /
            myResults.size * 10) / 10.0 else null

    // Overall rank (sab class ek saath, percentage se) — website jaisa.
    fun scorePct(r: JSONObject): Double {
        val t = r.optDouble("total_marks", 0.0)
        val m = r.optDouble("marks", 0.0)
        return if (t > 0) m / t * 100 else m
    }
    val allRolls = yearAll.map { it.str("roll_number") }.toSet()
    val validResults = yearResults.filter { it.str("roll_number") in allRolls }
    var topRank: Int? = null
    var meritCount = 0
    for (s in myStudents) {
        val mine = validResults.firstOrNull {
            it.str("roll_number") == s.str("roll_number")
        } ?: continue
        val rank = validResults.count { scorePct(it) > scorePct(mine) } + 1
        if (topRank == null || rank < topRank) topRank = rank
        if (rank <= 15) meritCount++
    }

    LazyColumn(
        Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text("Result", fontSize = 20.sp, fontWeight = FontWeight.ExtraBold, color = RoyalBlue)
            Spacer(Modifier.height(10.dp))
            when {
                loading -> Column(
                    Modifier.fillMaxWidth().padding(vertical = 30.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    CircularProgressIndicator(color = RoyalBlue)
                    Spacer(Modifier.height(12.dp))
                    Text("Loading Result...", fontWeight = FontWeight.Bold, color = RoyalBlue)
                    Text("Your students, attendance and results are being loaded.",
                        color = Muted, fontSize = 13.sp)
                }
                error.isNotEmpty() -> Card(shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(containerColor = Color(0xFFFDECEA))) {
                    Column(Modifier.padding(14.dp)) {
                        Text(error, color = Red, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(10.dp))
                        Button(onClick = { load() }, shape = RoundedCornerShape(12.dp)) {
                            Text("Try Again")
                        }
                    }
                }
                else -> {
                    Row(Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        StatCard("${myStudents.size}",
                            "Total Students (from your school)", Modifier.weight(1f))
                        StatCard("$present", "Present in Exam ($presentPct%)",
                            Modifier.weight(1f))
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        StatCard(
                            if (resultPublished && avgMarks != null) "$avgMarks" else "—",
                            "Average Marks" + if (resultPublished && myResults.isNotEmpty())
                                " (based on ${myResults.size} student results)" else "",
                            Modifier.weight(1f))
                        StatCard(
                            if (resultPublished && topRank != null) "#$topRank" else "—",
                            "Best Rank (overall)", Modifier.weight(1f))
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        StatCard(
                            if (resultPublished) "$meritCount" else "—",
                            "Students in Merit (Overall Top 15)", Modifier.weight(1f))
                        StatCard(
                            if (resultPublished) "${myResults.size}" else "—",
                            "Students with Results", Modifier.weight(1f))
                    }
                    Spacer(Modifier.height(12.dp))
                    if (!resultPublished) {
                        Card(shape = RoundedCornerShape(12.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = Color(0xFFE8F0FE))) {
                            Text(
                                "Average marks, rank and merit will show when the result " +
                                    "is published. Attendance (present students) is " +
                                    "already shown above.",
                                Modifier.padding(14.dp), color = RoyalBlue, fontSize = 14.sp
                            )
                        }
                    } else if (myResults.isEmpty()) {
                        Card(shape = RoundedCornerShape(12.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = Color(0xFFE8F0FE))) {
                            Text(
                                "No result has come for any student of your school yet.",
                                Modifier.padding(14.dp), color = RoyalBlue, fontSize = 14.sp
                            )
                        }
                    }
                }
            }
        }
        if (!loading && error.isEmpty() && resultPublished && myResults.isNotEmpty()) {
            item {
                Text("My Students' Marks", fontSize = 17.sp,
                    fontWeight = FontWeight.ExtraBold, color = RoyalBlue)
            }
            val byRoll = myStudents.associateBy { it.str("roll_number") }
            items(myResults.sortedByDescending { it.optDouble("marks", 0.0) },
                key = { it.str("roll_number") }) { r ->
                val s = byRoll[r.str("roll_number")]
                Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = Color.White)) {
                    Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(s?.str("name") ?: r.str("roll_number"),
                                fontWeight = FontWeight.Bold, color = RoyalBlue)
                            Text(
                                "${r.str("roll_number")} • ${s?.str("class") ?: ""}",
                                color = Muted, fontSize = 13.sp
                            )
                        }
                        Text(
                            "${r.optDouble("marks", 0.0).let {
                                if (it == it.toLong().toDouble()) it.toLong().toString() else "$it"
                            }}" + if (r.optDouble("total_marks", 0.0) > 0)
                                " / ${r.optDouble("total_marks", 0.0).toInt()}" else "",
                            fontWeight = FontWeight.ExtraBold, color = RoyalBlue, fontSize = 16.sp
                        )
                    }
                }
            }
        }
    }
}

// ---------------- Help ----------------

@Composable
fun HelpScreen(state: SchoolState, onBack: () -> Unit, onLogout: () -> Unit) {
    val school = state.school
    var category by remember { mutableStateOf("General") }
    var subject by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    var tickets by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var tableMissing by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var msg by remember { mutableStateOf("") }
    var msgError by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    fun loadTickets() {
        scope.launch {
            try {
                tickets = Api.myTickets(school?.str("id") ?: "")
                tableMissing = false
            } catch (e: Exception) {
                val m = e.message ?: ""
                if (Regex("helpdesk_tickets|relation|does not exist|schema cache|PGRST205|42P01")
                        .containsMatchIn(m)) tableMissing = true
            }
        }
    }
    LaunchedEffect(school?.str("id")) { loadTickets() }

    LazyColumn(
        Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            TextButton(onClick = onBack) {
                Text("‹ Back", fontWeight = FontWeight.Bold, color = RoyalBlue, fontSize = 16.sp)
            }
            Text("Help / Guide", fontSize = 20.sp, fontWeight = FontWeight.ExtraBold, color = RoyalBlue)
            Spacer(Modifier.height(10.dp))
            SectionCard("Panel kaise use karein") {
                val lines = listOf(
                    "Fill Form: apne school ke student ka form bharo. Form bharte hi " +
                        "BG Registration ID aur 6-digit OMR Roll Number milega — note kar lo.",
                    "Photo lazmi hai. Badi photo bhi chalegi, app khud chhoti kar dega.",
                    "Student ka login mobile number + date of birth (DOB) se hoga. " +
                        "DOB hi uska password hai, student ko bata do.",
                    "Form par alag se fees nahi lagti. Saare form bharo, school level " +
                        "payment ke baad My Students se ek click mein All Payment Approve karo.",
                    "Commission sirf Paid form par banta hai. Commission tab mein " +
                        "total, received aur pending hisaab dikhega.",
                    "Referral link share karo — us link se bhare Paid form par bhi " +
                        "commission milega.",
                    "Result tab mein present student, average marks, best rank aur " +
                        "merit (Overall Top 15) dikhega, result publish hone ke baad.",
                    "Koi dikkat ho to neeche helpdesk ticket bhejo — admin ka jawab " +
                        "yahin dikhega."
                )
                lines.forEach { line ->
                    Text("• $line", color = Muted, fontSize = 14.sp,
                        modifier = Modifier.padding(vertical = 4.dp))
                }
            }
        }
        item {
            SectionCard("Helpdesk — Ask the Exam Office") {
                Text(
                    "Any problem — student forms, approval, commission or payout? " +
                        "Write it here. The admin reply will show on this page.",
                    color = Muted, fontSize = 14.sp
                )
                if (msg.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    Card(shape = RoundedCornerShape(12.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = if (msgError) Color(0xFFFDECEA)
                            else Color(0xFFE6F6EC))) {
                        Text(msg, Modifier.padding(14.dp),
                            color = if (msgError) Red else Green, fontSize = 14.sp)
                    }
                }
                if (tableMissing && msg.isEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    Card(shape = RoundedCornerShape(12.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = Color(0xFFE8F0FE))) {
                        Text(
                            "The helpdesk is not switched on yet. For any problem, " +
                                "please contact the exam office directly.",
                            Modifier.padding(14.dp), color = RoyalBlue, fontSize = 14.sp
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                DropdownField(
                    label = "Problem Type", value = category,
                    options = listOf("General", "Student Forms", "Approval / Payment",
                        "Commission / Payout", "Result", "Login")
                ) { category = it }
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(subject, { subject = it },
                    label = { Text("Subject *") },
                    placeholder = { Text("For example: Commission payment pending") },
                    modifier = Modifier.fillMaxWidth(), singleLine = true)
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(message, { message = it },
                    label = { Text("Your Problem *") },
                    placeholder = { Text("Write the full problem here...") },
                    modifier = Modifier.fillMaxWidth(), minLines = 3)
                Spacer(Modifier.height(14.dp))
                Button(
                    onClick = {
                        when {
                            subject.trim().length < 3 -> {
                                msgError = true
                                msg = "Write a short subject (for example: Commission payment pending)."
                            }
                            message.trim().length < 10 -> {
                                msgError = true
                                msg = "Write your problem in detail (at least a line or two), so the admin can help you."
                            }
                            school == null -> {
                                msgError = true; msg = "School details not loaded. Try again."
                            }
                            else -> {
                                saving = true; msg = ""
                                scope.launch {
                                    try {
                                        Api.sendTicket(school, category, subject, message)
                                        subject = ""; message = ""; category = "General"
                                        msgError = false
                                        msg = "Your ticket has been sent. The admin reply " +
                                            "will appear here in your panel."
                                        loadTickets()
                                    } catch (e: Exception) {
                                        val m = e.message ?: ""
                                        msgError = true
                                        if (Regex("helpdesk_tickets|relation|does not exist|schema cache|PGRST205|42P01")
                                                .containsMatchIn(m)) {
                                            tableMissing = true
                                            msg = "The helpdesk is not switched on yet " +
                                                "(database update pending). Your ticket was " +
                                                "NOT saved — please contact the exam office directly."
                                        } else {
                                            msg = "Your ticket could not be saved. " +
                                                "Check the internet and try again."
                                        }
                                    }
                                    saving = false
                                }
                            }
                        }
                    },
                    enabled = !saving,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Gold, contentColor = RoyalBlue)
                ) {
                    Text(if (saving) "Sending..." else "Send Ticket",
                        fontWeight = FontWeight.Bold)
                }
            }
        }
        if (tickets.isNotEmpty()) {
            item {
                Text("My Tickets", fontSize = 17.sp,
                    fontWeight = FontWeight.ExtraBold, color = RoyalBlue)
            }
            items(tickets, key = { it.str("id") }) { t ->
                val statusText = when (t.str("status")) {
                    "open" -> "Open — waiting for reply"
                    "in_progress" -> "In Progress"
                    "resolved" -> "Resolved"
                    "closed" -> "Closed"
                    else -> t.str("status")
                }
                Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = Color.White)) {
                    Column(Modifier.padding(14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(t.str("subject"), fontWeight = FontWeight.Bold,
                                color = RoyalBlue, modifier = Modifier.weight(1f))
                            Text(statusText, fontWeight = FontWeight.Bold, fontSize = 12.sp,
                                color = when (t.str("status")) {
                                    "resolved" -> Green
                                    "closed" -> Muted
                                    else -> Red
                                })
                        }
                        Text("${t.str("category")} • ${t.str("created_at").take(10)}",
                            color = Muted, fontSize = 13.sp)
                        Spacer(Modifier.height(6.dp))
                        Text(t.str("message"), fontSize = 14.sp)
                        if (t.str("admin_reply").isNotEmpty()) {
                            Spacer(Modifier.height(8.dp))
                            Card(shape = RoundedCornerShape(10.dp),
                                colors = CardDefaults.cardColors(
                                    containerColor = Color(0xFFE6F6EC))) {
                                Text("Exam office reply: ${t.str("admin_reply")}",
                                    Modifier.padding(12.dp), fontSize = 14.sp)
                            }
                        }
                    }
                }
            }
        }
        item {
            Button(
                onClick = onLogout,
                modifier = Modifier.fillMaxWidth().height(50.dp),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Red)
            ) { Text("Log Out", fontWeight = FontWeight.Bold, fontSize = 16.sp) }
        }
    }
}

@Composable
fun DropdownField(
    label: String, value: String, options: List<String>,
    enabled: Boolean = true, onSelect: (String) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxWidth()) {
        OutlinedTextField(
            value = value, onValueChange = {}, readOnly = true, enabled = enabled,
            label = { Text(label) },
            trailingIcon = { Text("▾", fontSize = 18.sp, color = Muted) },
            modifier = Modifier.fillMaxWidth()
                .clickable(enabled = enabled) { expanded = true }
        )
        // TextField click kabhi-kabhi nahi pakadta — upar transparent layer.
        Box(Modifier.matchParentSize()
            .clickable(enabled = enabled) { expanded = true })
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            options.forEach { opt ->
                DropdownMenuItem(
                    text = { Text(opt) },
                    onClick = { expanded = false; onSelect(opt) }
                )
            }
        }
    }
}
