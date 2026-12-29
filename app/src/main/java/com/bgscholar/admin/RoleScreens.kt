package com.bgscholar.admin

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.content.Context
import android.content.Intent
import android.widget.Toast
import android.graphics.BitmapFactory
import com.google.zxing.BinaryBitmap
import com.google.zxing.MultiFormatReader
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import android.net.Uri
import android.util.Base64
import android.webkit.PermissionRequest
import androidx.compose.ui.platform.LocalContext
import android.view.ViewGroup
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.launch
import org.json.JSONObject

val ROLE_LABELS = mapOf(
    "super_admin" to "Super Admin (All Work)",
    "attendance_admin" to "Attendance Admin",
    "omr_admin" to "OMR Check Admin",
    "onboarding_admin" to "School Management Admin"
)

// Scan phone ke Chrome/browser mein khulta hai — Chrome ka camera scan karega.
// App ka login session URL fragment mein jata hai, dobara login nahi mangta,
// aur sirf scan-only page khulta hai, poora website panel nahi.
// App mein camera permission/native camera bilkul nahi hai.
@Composable
fun ScanWebButton(label: String, url: String, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    Button(
        onClick = {
            val prefs = ctx.getSharedPreferences("bg_admin", Context.MODE_PRIVATE)
            val session = JSONObject()
                .put("type", "admin")
                .put("login_id", prefs.getString("login_id", "") ?: "")
                .put("name", prefs.getString("name", "") ?: "")
                .put("role", prefs.getString("role", "") ?: "")
                // Proxy token: scan page isse server cookie banayegi,
                // warna lock ke baad scan page ka data band ho jayega.
                .put("token", prefs.getString("auth_token", "") ?: "")
            val frag = Base64.encodeToString(
                session.toString().toByteArray(Charsets.UTF_8),
                Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING
            )
            val scanUrl = "$url#s=$frag"
            // Pehle Chrome, na ho to phone ka default browser.
            val chrome = Intent(Intent.ACTION_VIEW, Uri.parse(scanUrl))
                .setPackage("com.android.chrome")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val browser = Intent(Intent.ACTION_VIEW, Uri.parse(scanUrl))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            try {
                ctx.startActivity(chrome)
            } catch (e: Exception) {
                try {
                    ctx.startActivity(browser)
                } catch (e2: Exception) {
                    Toast.makeText(ctx, "Chrome/browser nahi mila. Chrome install karo.",
                        Toast.LENGTH_LONG).show()
                }
            }
        },
        modifier = modifier.fillMaxWidth().height(56.dp),
        shape = RoundedCornerShape(14.dp),
        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFEF6C00))
    ) { Text(label, fontWeight = FontWeight.ExtraBold, fontSize = 17.sp) }
}

@Composable
fun ScanWebScreen(title: String, url: String, onClose: () -> Unit) {
    var loading by remember { mutableStateOf(true) }
    var webView by remember { mutableStateOf<WebView?>(null) }
    var fileCallback by remember { mutableStateOf<ValueCallback<Array<Uri>>?>(null) }
    val fileLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.GetMultipleContents()
    ) { uris ->
        fileCallback?.onReceiveValue(if (uris.isEmpty()) null else uris.toTypedArray())
        fileCallback = null
    }
    // Back = seedha app mein wapas. WebView history mein kabhi nahi —
    // warna back karne par doosra scanner/page khul jata tha.
    BackHandler { onClose() }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = Color.White) {
            Column(Modifier.fillMaxSize()) {
                Row(
                    Modifier.fillMaxWidth().background(RoyalBlue).padding(horizontal = 8.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onClose) {
                        Icon(Icons.Filled.Close, "Close", tint = Color.White)
                    }
                    Text(title, color = Color.White, fontWeight = FontWeight.Bold,
                        fontSize = 18.sp, modifier = Modifier.weight(1f))
                    IconButton(onClick = { webView?.reload() }) {
                        Icon(Icons.Filled.Refresh, "Reload", tint = Color.White)
                    }
                }
                if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ctx ->
                        WebView(ctx).apply {
                            layoutParams = ViewGroup.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT
                            )
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            settings.databaseEnabled = true
                            settings.loadWithOverviewMode = true
                            settings.useWideViewPort = true
                            settings.mediaPlaybackRequiresUserGesture = false
                            // Scan page cache se turant khule, session fragment har baar jata hai
                            settings.cacheMode = android.webkit.WebSettings.LOAD_CACHE_ELSE_NETWORK
                            webViewClient = object : WebViewClient() {
                                override fun shouldOverrideUrlLoading(
                                    view: WebView, request: WebResourceRequest
                                ): Boolean {
                                    val host = request.url.host ?: return false
                                    // Website ke page app ke andar, bahar ke link roko.
                                    return !(host.endsWith("bg-scholar-program.vercel.app"))
                                }
                                override fun onPageFinished(view: WebView, url: String) {
                                    loading = false
                                }
                            }
                            webChromeClient = object : WebChromeClient() {
                                override fun onPermissionRequest(request: PermissionRequest) {
                                    val host = request.origin?.host ?: ""
                                    if (host.endsWith("bg-scholar-program.vercel.app")) {
                                        request.grant(request.resources)
                                    } else request.deny()
                                }
                                override fun onProgressChanged(view: WebView, progress: Int) {
                                    loading = progress < 100
                                }
                                override fun onShowFileChooser(
                                    view: WebView,
                                    callback: ValueCallback<Array<Uri>>,
                                    params: FileChooserParams
                                ): Boolean {
                                    fileCallback?.onReceiveValue(null)
                                    fileCallback = callback
                                    return try {
                                        fileLauncher.launch("image/*")
                                        true
                                    } catch (e: Exception) {
                                        fileCallback = null
                                        false
                                    }
                                }
                            }
                            webView = this
                            loadUrl(url)
                        }
                    }
                )
            }
        }
    }
}

data class RoleTab(val label: String, val icon: ImageVector)

@Composable
fun RoleShell(
    adminName: String, role: String, tabs: List<RoleTab>,
    onLogout: () -> Unit, refreshTick: Int, onRefresh: () -> Unit,
    content: @Composable (String) -> Unit
) {
    var tab by remember(role) { mutableStateOf(tabs.first().label) }
    Scaffold(
        topBar = {
            Column(Modifier.fillMaxWidth().background(RoyalBlue).padding(horizontal = 16.dp, vertical = 12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    LogoBadge(42)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text("BG Scholar Admin", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                        Text("$adminName  •  ${ROLE_LABELS[role] ?: role}", color = Color(0xFFBBD3FF), fontSize = 13.sp)
                    }
                    IconButton(onClick = onRefresh) { Icon(Icons.Filled.Refresh, "Refresh", tint = Color.White) }
                }
            }
        },
        bottomBar = {
            NavigationBar(containerColor = Color.White) {
                tabs.forEach { t ->
                    NavigationBarItem(
                        selected = tab == t.label, onClick = { tab = t.label },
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
            key(refreshTick, tab) {
                if (tab == "More") RoleMoreScreen(role, onLogout) else content(tab)
            }
        }
    }
}

@Composable
fun RoleMoreScreen(role: String, onLogout: () -> Unit) {
    var showHelp by remember { mutableStateOf(false) }
    if (showHelp) {
        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier.fillMaxWidth().background(Color.White).padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = { showHelp = false }) {
                    Icon(Icons.Filled.ArrowBack, "Back", tint = RoyalBlue)
                }
                Text("Help / Guide", fontWeight = FontWeight.ExtraBold, color = RoyalBlue, fontSize = 18.sp)
            }
            HelpGuideSection()
        }
        return
    }
    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Card(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                LogoBadge(64)
                Spacer(Modifier.height(10.dp))
                Text("BG Scholar Admin", fontWeight = FontWeight.Bold, fontSize = 18.sp)
                Text("${ROLE_LABELS[role] ?: role}  •  Version 2.2", color = Color.Gray, fontSize = 14.sp)
            }
        }
        Button(
            onClick = { showHelp = true },
            modifier = Modifier.fillMaxWidth().height(52.dp),
            shape = RoundedCornerShape(14.dp)
        ) { Text("Help / Guide", fontWeight = FontWeight.Bold, fontSize = 16.sp) }
        Button(
            onClick = onLogout, modifier = Modifier.fillMaxWidth().height(52.dp),
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Red)
        ) { Text("Logout", fontWeight = FontWeight.Bold, fontSize = 16.sp) }
    }
}

@Composable
fun LoadingOrError(loading: Boolean, error: String, retry: () -> Unit): Boolean {
    if (loading) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = RoyalBlue)
        }
        return true
    }
    if (error.isNotEmpty()) {
        Column(
            Modifier.fillMaxSize().padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center
        ) {
            Text(error, color = Red)
            Spacer(Modifier.height(12.dp))
            Button(onClick = retry) { Text("Try Again") }
        }
        return true
    }
    return false
}

@Composable
fun SearchField(value: String, onChange: (String) -> Unit, hint: String) {
    OutlinedTextField(
        value, onChange, placeholder = { Text(hint) },
        leadingIcon = { Icon(Icons.Filled.Search, null) }, singleLine = true,
        modifier = Modifier.fillMaxWidth().padding(12.dp),
        shape = RoundedCornerShape(14.dp),
        colors = OutlinedTextFieldDefaults.colors(
            unfocusedContainerColor = Color.White, focusedContainerColor = Color.White
        )
    )
}

// ---------------- Attendance Admin: sirf apna centre ----------------

@Composable
fun BigCount(label: String, value: Int, color: Color, modifier: Modifier = Modifier) {
    Card(modifier, shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = Color(0xFFF2F5FB))) {
        Column(Modifier.padding(vertical = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("$value", fontSize = 30.sp, fontWeight = FontWeight.ExtraBold, color = color)
            Text(label, fontSize = 12.sp, color = Color.Gray, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
fun AttendanceShell(adminName: String, loginId: String, adminUuid: String, savedCentreId: String, onLogout: () -> Unit) {
    var tick by remember { mutableStateOf(0) }
    RoleShell(
        adminName, "attendance_admin",
        listOf(
            RoleTab("Attendance", Icons.Filled.CheckCircle),
            RoleTab("Count", Icons.Filled.List),
            RoleTab("More", Icons.Filled.Menu)
        ),
        onLogout, tick, { tick++ }
    ) { tab -> AttendanceScreen(loginId, adminUuid, savedCentreId, summaryOnly = tab == "Count") }
}

@Composable
fun AttendanceScreen(loginId: String, adminUuid: String, savedCentreId: String, summaryOnly: Boolean) {
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf("") }
    var centreId by remember { mutableStateOf("") }
    var centreName by remember { mutableStateOf("") }
    var students by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var present by remember { mutableStateOf<Set<String>>(emptySet()) }
    var settings by remember { mutableStateOf<JSONObject?>(null) }
    var search by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    var busyRoll by remember { mutableStateOf("") }
    var manualRoll by remember { mutableStateOf("") }
    var catFilter by remember { mutableStateOf("All") }
    var shiftFilter by remember { mutableStateOf(0) }
    var galleryDone by remember { mutableStateOf(false) }
    // Offline queue (v2.0): bina internet mark hue, sync ke intezaar mein.
    var queuedRolls by remember { mutableStateOf<Set<String>>(emptySet()) }
    var syncing by remember { mutableStateOf(false) }
    var offlineMode by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val ctx = LocalContext.current

    fun refreshQueue() { queuedRolls = OfflineAttendance.queuedRolls(ctx) }

    fun saveCache() {
        OfflineAttendance.saveSnapshot(
            ctx, loginId, centreId, centreName, students,
            present - queuedRolls, settings
        )
    }

    // Queue server par bhejo (auto: screen khulne par online ho to;
    // manual: "Sync Now" button). Counts turant update hote hain.
    fun syncQueue(auto: Boolean) {
        if (syncing) return
        refreshQueue()
        if (queuedRolls.isEmpty()) {
            if (!auto) message = "Offline queue khaali hai — sab sync hai."
            return
        }
        if (!OfflineAttendance.isOnline(ctx)) {
            if (!auto) message =
                "Internet nahi hai — ${queuedRolls.size} attendance queue mein safe hai."
            return
        }
        syncing = true
        scope.launch {
            val (synced, pending) = OfflineAttendance.sync(ctx)
            refreshQueue()
            // Server ki taaza Present list lo; bache hue queued bhi Present gine jayenge.
            try {
                if (centreId.isNotEmpty()) {
                    present = Api.attendanceRows(centreId)
                        .map { it.str("roll_number") }.toSet() + queuedRolls
                    offlineMode = false
                    saveCache()
                }
            } catch (e: Exception) { /* list purani hi rahegi, queue count sahi hai */ }
            message = when {
                pending == 0 -> "Sync ho gaya — $synced attendance server par chali gayi. Pending: 0"
                synced > 0 -> "Sync: $synced ho gayi, $pending abhi pending hai. Internet check karke phir Sync karo."
                else -> "Sync nahi hua — $pending attendance queue mein safe hai. Internet aane par Sync karo."
            }
            syncing = false
        }
    }

    fun load() {
        refreshQueue()
        scope.launch {
            loading = true; error = ""
            try {
                centreId = Api.assignedCentreId(adminUuid, savedCentreId)
                if (centreId.isNotEmpty()) {
                    centreName = Api.centres().firstOrNull { it.str("id") == centreId }?.str("name") ?: ""
                    students = Api.studentsByCentre(centreId)
                    // Queued (offline) marks bhi Present count mein gine jate hain.
                    present = Api.attendanceRows(centreId).map { it.str("roll_number") }.toSet() + queuedRolls
                    settings = try { Api.settings() } catch (e: Exception) { null }
                    offlineMode = false
                    saveCache()
                }
            } catch (e: Exception) {
                // Internet nahi: pichli baar ki cached list se kaam chalao,
                // marks offline queue mein jayenge.
                val snap = OfflineAttendance.loadSnapshot(ctx, loginId)
                if (snap != null) {
                    centreId = snap.centreId
                    centreName = snap.centreName
                    students = snap.students
                    present = snap.presentRolls + queuedRolls
                    settings = snap.settings
                    offlineMode = true
                    message = "Offline mode — cached list dikh rahi hai. " +
                        "Mark Present queue mein save hoga, internet aane par sync ho jayega."
                } else {
                    error = "Data could not load. Check internet." +
                        if (queuedRolls.isNotEmpty())
                            " (${queuedRolls.size} attendance offline queue mein pending hai — internet aane par app kholo, sync ho jayegi.)"
                        else ""
                }
            }
            loading = false
            // Screen khulte hi online ho to pending queue apne aap sync.
            if (error.isEmpty() && queuedRolls.isNotEmpty()) syncQueue(auto = true)
        }
    }
    LaunchedEffect(Unit) { load() }
    if (LoadingOrError(loading, error) { load() }) return

    if (centreId.isEmpty()) {
        Column(
            Modifier.fillMaxSize().padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center
        ) {
            Icon(Icons.Filled.Place, null, tint = Red, modifier = Modifier.size(48.dp))
            Spacer(Modifier.height(12.dp))
            Text("No centre assigned to you yet.", fontWeight = FontWeight.Bold, fontSize = 17.sp)
            Text("Ask Super Admin: Attendance Centre Allow.", color = Color.Gray)
        }
        return
    }

    fun toggle(s: JSONObject) {
        val roll = s.str("roll_number")
        if (roll.isEmpty() || busyRoll.isNotEmpty()) return
        // Offline queued mark par dobara tap = queue se wapas lo (Absent),
        // iske liye internet nahi chahiye.
        if (roll in queuedRolls) {
            OfflineAttendance.removeFromQueue(ctx, roll)
            refreshQueue()
            present = present - roll
            message = "${s.str("name")} — Absent (offline queue se hataya). Pending sync: ${queuedRolls.size}"
            return
        }
        busyRoll = roll; message = ""
        scope.launch {
            try {
                if (roll in present) {
                    Api.removeAttendance(roll)
                    present = present - roll
                    message = "${s.str("name")} — Absent"
                    saveCache()
                } else if (!OfflineAttendance.isOnline(ctx)) {
                    // Internet nahi: queue mein save, Present count mein turant jud gaya.
                    OfflineAttendance.enqueue(ctx, QueuedAttendance(
                        roll, s.str("name"), loginId, centreId,
                        s.optInt("exam_year", 0), System.currentTimeMillis()
                    ))
                    refreshQueue()
                    present = present + roll
                    message = "PRESENT (Offline saved) — ${s.str("name")} ($roll). " +
                        "Pending sync: ${queuedRolls.size}"
                } else {
                    Api.markPresent(roll, s.str("name"), loginId, centreId, s.optInt("exam_year", 0))
                    present = present + roll
                    message = "PRESENT — ${s.str("name")} ($roll)"
                    saveCache()
                }
            } catch (e: Exception) {
                when {
                    roll in present ->
                        message = "Could not change. Check internet."
                    OfflineAttendance.isAlreadyMarked(e) -> {
                        present = present + roll
                        message = "PRESENT pehle se hai — ${s.str("name")} ($roll)"
                        saveCache()
                    }
                    OfflineAttendance.shouldQueue(e) -> {
                        // Beech mein internet gaya / server down: mark khoye nahi,
                        // queue mein chala gaya.
                        OfflineAttendance.enqueue(ctx, QueuedAttendance(
                            roll, s.str("name"), loginId, centreId,
                            s.optInt("exam_year", 0), System.currentTimeMillis()
                        ))
                        refreshQueue()
                        present = present + roll
                        message = "PRESENT (Offline saved) — ${s.str("name")} ($roll). " +
                            "Pending sync: ${queuedRolls.size}"
                    }
                    else -> message = "Mark nahi hua. Refresh karke check karo."
                }
            }
            busyRoll = ""
        }
    }

    fun markByRoll(raw: String) {
        val roll = raw.trim()
        val s = students.firstOrNull { it.str("roll_number") == roll }
        when {
            roll.isEmpty() -> message = "Roll number likho ya photo chuno."
            s == null -> message = "Ye roll is centre par nahi hai: $roll"
            roll in queuedRolls -> message =
                "PRESENT pehle se hai (offline queue mein, sync pending) — ${s.str("name")} ($roll)"
            roll in present -> message = "PRESENT pehle se hai — ${s.str("name")} ($roll)"
            else -> toggle(s)
        }
    }
    val galleryLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            galleryDone = true
            scope.launch {
                message = "Photo padh raha hai..."
                val text = try {
                    ctx.contentResolver.openInputStream(uri)?.use { input ->
                        val bmp = BitmapFactory.decodeStream(input)
                        if (bmp == null) null else {
                            val w = bmp.width; val h = bmp.height
                            val px = IntArray(w * h); bmp.getPixels(px, 0, w, 0, 0, w, h)
                            val src = RGBLuminanceSource(w, h, px)
                            MultiFormatReader().decode(BinaryBitmap(HybridBinarizer(src))).text
                        }
                    }
                } catch (e: Exception) { null }
                if (text.isNullOrBlank()) message = "Photo mein QR nahi mila. Saaf photo chuno ya roll likho."
                else markByRoll(text)
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        Card(
            shape = RoundedCornerShape(0.dp), modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = Color.White)
        ) {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                Text(centreName.ifEmpty { "My Centre" }, fontWeight = FontWeight.ExtraBold, color = RoyalBlue, fontSize = 18.sp)
                Spacer(Modifier.height(10.dp))
                ScanWebButton("Chrome se Scan Attendance",
                    "https://bg-scholar-program.vercel.app/admin/scan-attendance")
                Spacer(Modifier.height(8.dp))
                Button(onClick = { galleryLauncher.launch("image/*") }, modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = RoyalBlue)) {
                    Text(if (galleryDone) "Next Scan — Gallery se QR Photo" else "Gallery se QR Photo — Attendance",
                        fontWeight = FontWeight.Bold, fontSize = 16.sp, modifier = Modifier.padding(vertical = 6.dp))
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(manualRoll, { manualRoll = it }, placeholder = { Text("Roll number") },
                        singleLine = true, modifier = Modifier.weight(1f), shape = RoundedCornerShape(12.dp))
                    Button(onClick = { markByRoll(manualRoll); manualRoll = "" },
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Green)) {
                        Text("Present", fontWeight = FontWeight.Bold)
                    }
                }
                Spacer(Modifier.height(10.dp))
                val presentCount = students.count { it.str("roll_number") in present }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    BigCount("Total", students.size, RoyalBlue, Modifier.weight(1f))
                    BigCount("Present", presentCount, Green, Modifier.weight(1f))
                    BigCount("Absent", students.size - presentCount, Red, Modifier.weight(1f))
                    BigCount("Remaining", students.size - presentCount, Color(0xFFB7791F), Modifier.weight(1f))
                }
                Spacer(Modifier.height(10.dp))
                // Offline queue count + Sync button (hamesha dikhta hai).
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        when {
                            syncing -> "Sync ho raha hai..."
                            queuedRolls.isNotEmpty() ->
                                "Offline pending sync: ${queuedRolls.size}" +
                                    if (offlineMode) "  •  Offline mode" else ""
                            offlineMode -> "Offline mode — queue khaali hai"
                            else -> "Offline queue: 0 — sab sync hai"
                        },
                        fontSize = 13.sp, fontWeight = FontWeight.Bold,
                        color = if (queuedRolls.isNotEmpty()) Red else Green,
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        onClick = { syncQueue(auto = false) },
                        enabled = !syncing && queuedRolls.isNotEmpty(),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = RoyalBlue)
                    ) {
                        Text(
                            if (syncing) "Syncing..." else "Sync Now (${queuedRolls.size})",
                            fontWeight = FontWeight.Bold, fontSize = 13.sp
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                // Class-wise chhota hisaab: Present / Total
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CATEGORIES.forEach { cat ->
                        val mine = students.filter { categoryOf(it) == cat }
                        if (mine.isNotEmpty()) {
                            val p = mine.count { it.str("roll_number") in present }
                            Text(
                                "${cat.removePrefix("Class ")}: $p/${mine.size}",
                                fontSize = 13.sp, fontWeight = FontWeight.Bold, color = RoyalBlue,
                                modifier = Modifier.background(Color(0xFFDCE9FF), RoundedCornerShape(8.dp))
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
                // Shift-wise hisaab (category shift, warna student shift)
                val shiftOf = { s: JSONObject ->
                    val catShift = settings?.optInt("exam_shift_class_${SUFFIX[categoryOf(s)]}", 0) ?: 0
                    if (catShift in 1..3) catShift
                    else s.optInt("exam_shift", 0).takeIf { it in 1..3 } ?: 1
                }
                val shifts = students.groupBy(shiftOf).toSortedMap()
                if (shifts.size > 1) {
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        shifts.forEach { (shift, mine) ->
                            val p = mine.count { it.str("roll_number") in present }
                            Text(
                                "Shift $shift: $p/${mine.size} present",
                                fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Green,
                                modifier = Modifier.background(Color(0xFFE6F4EA), RoundedCornerShape(8.dp))
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
                if (message.isNotEmpty())
                    Text(message, color = if (message.startsWith("PRESENT")) Green else RoyalBlue,
                        fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
            }
        }
        if (summaryOnly) {
            LazyColumn(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item {
                    val shiftOf = { s: JSONObject ->
                        val catShift = settings?.optInt("exam_shift_class_${SUFFIX[categoryOf(s)]}", 0) ?: 0
                        if (catShift in 1..3) catShift
                        else s.optInt("exam_shift", 0).takeIf { it in 1..3 } ?: 1
                    }
                    Card(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp)) {
                            Text("Shift-wise", fontWeight = FontWeight.Bold, color = RoyalBlue, fontSize = 16.sp)
                            students.groupBy(shiftOf).toSortedMap().forEach { (shift, mine) ->
                                val p = mine.count { it.str("roll_number") in present }
                                DetailRow("Shift $shift", "$p present / ${mine.size} total / ${mine.size - p} remaining")
                            }
                        }
                    }
                }
                items(CATEGORIES) { cat ->
                    val list = students.filter { categoryOf(it) == cat }
                    Card(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp)) {
                            Text(cat, fontWeight = FontWeight.Bold, color = RoyalBlue, fontSize = 16.sp)
                            DetailRow("Total", "${list.size}")
                            DetailRow("Present", "${list.count { it.str("roll_number") in present }}")
                            DetailRow("Absent", "${list.count { it.str("roll_number") !in present }}")
                        }
                    }
                }
            }
            return
        }
        Row(Modifier.padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            (listOf("All") + CATEGORIES).forEach { cat ->
                FilterChip(selected = catFilter == cat, onClick = { catFilter = cat },
                    label = { Text(cat.removePrefix("Class "), fontSize = 12.sp) })
            }
        }
        Row(Modifier.padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(selected = shiftFilter == 0, onClick = { shiftFilter = 0 }, label = { Text("All Shift", fontSize = 12.sp) })
            (1..3).forEach { sh ->
                FilterChip(selected = shiftFilter == sh, onClick = { shiftFilter = sh }, label = { Text("Shift $sh", fontSize = 12.sp) })
            }
        }
        SearchField(search, { search = it }, "Search name / roll number — tap Present")
        val shiftOfStudent = { s: JSONObject ->
            val cs = settings?.optInt("exam_shift_class_${SUFFIX[categoryOf(s)]}", 0) ?: 0
            if (cs in 1..3) cs else s.optInt("exam_shift", 0).takeIf { it in 1..3 } ?: 1
        }
        val list = students.filter {
            (catFilter == "All" || categoryOf(it) == catFilter) &&
            (shiftFilter == 0 || shiftOfStudent(it) == shiftFilter) &&
            (search.isBlank() || it.str("name").contains(search, true) ||
                it.str("roll_number").contains(search, true))
        }
        if (list.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("No students at this centre.", color = Color.Gray, fontSize = 16.sp)
            }
        } else {
            LazyColumn(Modifier.fillMaxSize().padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(list) { s ->
                    val isPresent = s.str("roll_number") in present
                    Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp)) {
                        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(s.str("name").ifEmpty { "Student" }, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                                Text(
                                    "${categoryOf(s)}  •  ${s.str("roll_number")}" +
                                        (if (s.isNull("seat_number")) "" else "  •  Seat ${s.optInt("seat_number")}"),
                                    color = Color.Gray, fontSize = 13.sp
                                )
                            }
                            Button(
                                onClick = { toggle(s) }, enabled = busyRoll.isEmpty(),
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (isPresent) Green else Color(0xFFE3EAF6),
                                    contentColor = if (isPresent) Color.White else RoyalBlue
                                )
                            ) {
                                Text(
                                    when {
                                        busyRoll == s.str("roll_number") -> "..."
                                        s.str("roll_number") in queuedRolls -> "Present ✓ Offline"
                                        isPresent -> "Present ✓"
                                        else -> "Mark Present"
                                    }, fontWeight = FontWeight.Bold, fontSize = 13.sp
                                )
                            }
                        }
                    }
                }
                item { Spacer(Modifier.height(8.dp)) }
            }
        }
    }
}

// ---------------- OMR Admin: keys, results, recheck ----------------

@Composable
fun OmrShell(adminName: String, loginId: String, onLogout: () -> Unit) {
    var tick by remember { mutableStateOf(0) }
    RoleShell(
        adminName, "omr_admin",
        listOf(
            RoleTab("Answer Keys", Icons.Filled.CheckCircle),
            RoleTab("Results", Icons.Filled.Star),
            RoleTab("Recheck", Icons.Filled.Refresh),
            RoleTab("Objections", Icons.Filled.Warning),
            RoleTab("More", Icons.Filled.Menu)
        ),
        onLogout, tick, { tick++ }
    ) { tab -> if (tab == "Objections") ObjectionsSection() else OmrScreen(loginId, tab) }
}

@Composable
fun OmrScreen(loginId: String, tab: String) {
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf("") }
    var keys by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var settings by remember { mutableStateOf<JSONObject?>(null) }
    var results by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var students by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var search by remember { mutableStateOf("") }
    var editRoll by remember { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()

    fun load() {
        scope.launch {
            loading = true; error = ""
            try {
                keys = Api.answerKeys(); settings = Api.settings()
                results = Api.results(); students = Api.students()
            } catch (e: Exception) { error = "Data could not load. Check internet." }
            loading = false
        }
    }
    LaunchedEffect(Unit) { load() }
    if (LoadingOrError(loading, error) { load() }) return

    val nameOf = { roll: String ->
        students.firstOrNull { it.str("roll_number") == roll }?.str("name")?.ifEmpty { roll } ?: roll
    }

    Column(Modifier.fillMaxSize()) {
        Card(
            shape = RoundedCornerShape(0.dp), modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = Color(0xFFFFF3E0))
        ) {
            Column(Modifier.padding(12.dp)) {
                ScanWebButton("Chrome se Scan OMR Sheet", "https://bg-scholar-program.vercel.app/admin/scan-omr")
            }
        }
        if (message.isNotEmpty())
            Text(message, Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                color = Green, fontWeight = FontWeight.SemiBold)
        when (tab) {
            "Answer Keys" -> LazyColumn(
                Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        StatCard("Keys Filled", "${keysFilled(keys, settings)}/12", Color(0xFFEF6C00), Modifier.weight(1f))
                        StatCard("Results", "${results.size}", Color(0xFF6A1B9A), Modifier.weight(1f))
                    }
                }
                items(CATEGORIES) { cat ->
                    Card(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp)) {
                            Text(cat, fontWeight = FontWeight.Bold, color = RoyalBlue, fontSize = 16.sp)
                            listOf("A", "B", "C").forEach { set ->
                                val row = keys.firstOrNull {
                                    it.str("class_group") == cat && it.str("set_code").uppercase() == set
                                }
                                val n = row?.optJSONObject("answers")?.length() ?: 0
                                DetailRow("Set $set", if (n > 0) "$n answers" else "Not filled")
                            }
                        }
                    }
                }
            }
            else -> {
                val base = if (tab == "Recheck") results.filter { it.optBoolean("needs_review", false) } else results
                SearchField(search, { search = it }, "Search name / roll number")
                if (tab == "Results") {
                    Button(
                        onClick = { editRoll = "" },
                        Modifier.fillMaxWidth().padding(horizontal = 12.dp).height(48.dp),
                        shape = RoundedCornerShape(14.dp)
                    ) { Text("Enter Marks by Roll Number", fontWeight = FontWeight.Bold) }
                    Spacer(Modifier.height(10.dp))
                }
                val list = base.filter {
                    search.isBlank() || it.str("roll_number").contains(search, true) ||
                        nameOf(it.str("roll_number")).contains(search, true)
                }
                if (list.isEmpty()) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(if (tab == "Recheck") "No sheets for recheck." else "No results yet.",
                            color = Color.Gray, fontSize = 16.sp)
                    }
                } else {
                    LazyColumn(
                        Modifier.fillMaxSize().padding(horizontal = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(list) { r ->
                            Card(
                                Modifier.fillMaxWidth().clickable { editRoll = r.str("roll_number") },
                                shape = RoundedCornerShape(14.dp)
                            ) {
                                Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text(nameOf(r.str("roll_number")), fontWeight = FontWeight.SemiBold)
                                        Text(
                                            r.str("roll_number") +
                                                (if (r.optBoolean("needs_review", false)) "  •  Recheck" else ""),
                                            color = if (r.optBoolean("needs_review", false)) Red else Color.Gray,
                                            fontSize = 13.sp
                                        )
                                    }
                                    Text(
                                        "${fmtNum(r.optDouble("marks", 0.0))} / ${r.optInt("total_marks", 0)}",
                                        fontWeight = FontWeight.ExtraBold, color = RoyalBlue
                                    )
                                }
                            }
                        }
                        item { Spacer(Modifier.height(8.dp)) }
                    }
                }
            }
        }
    }

    editRoll?.let { startRoll ->
        var roll by remember(startRoll) { mutableStateOf(startRoll) }
        val existing = results.firstOrNull { it.str("roll_number") == roll.trim().uppercase() }
        var marks by remember(startRoll) {
            mutableStateOf(existing?.let { fmtNum(it.optDouble("marks", 0.0)) } ?: "")
        }
        var total by remember(startRoll) {
            mutableStateOf(existing?.optInt("total_marks", 0)?.takeIf { it > 0 }?.toString() ?: "50")
        }
        var busy by remember { mutableStateOf(false) }
        var err by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { if (!busy) editRoll = null },
            title = { Text("Manual Marks") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(roll, { roll = it }, label = { Text("Roll Number") }, singleLine = true)
                    if (roll.isNotBlank()) Text(nameOf(roll.trim().uppercase()), color = RoyalBlue, fontWeight = FontWeight.SemiBold)
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(marks, { marks = it }, label = { Text("Marks") },
                            singleLine = true, modifier = Modifier.weight(1f))
                        OutlinedTextField(total, { total = it }, label = { Text("Total") },
                            singleLine = true, modifier = Modifier.weight(1f))
                    }
                    if (err.isNotEmpty()) Text(err, color = Red, fontSize = 14.sp)
                }
            },
            confirmButton = {
                Button(enabled = !busy, onClick = {
                    val r = roll.trim().uppercase()
                    val m = marks.trim().toDoubleOrNull()
                    val t = total.trim().toIntOrNull()
                    when {
                        r.isEmpty() -> err = "Enter roll number."
                        students.none { it.str("roll_number") == r } -> err = "Student not found with this roll."
                        m == null || t == null || t <= 0 || m < 0 || m > t -> err = "Marks sahi bharein (0 se total tak)."
                        else -> {
                            busy = true; err = ""
                            scope.launch {
                                try {
                                    Api.saveMarks(r, m, t, loginId)
                                    message = "Marks saved — $r: ${fmtNum(m)}/$t"
                                    editRoll = null; load()
                                } catch (e: Exception) { err = "Could not save. Check internet." }
                                busy = false
                            }
                        }
                    }
                }) { Text(if (busy) "Saving..." else "Save Marks") }
            },
            dismissButton = { TextButton(enabled = !busy, onClick = { editRoll = null }) { Text("Cancel") } }
        )
    }
}

fun fmtNum(v: Double): String = if (v % 1.0 == 0.0) v.toInt().toString() else v.toString()

// ---------------- School Admin: schools, students, commission ----------------

// Direct / School state saaf: registration_source website jaisa hai —
// direct = seedha form (direct approved), school_panel = school ne panel
// se bhara, referral = school link se bhara. Purane record mein source
// na ho to school link (referred_by_school_id) se pehchano.
fun approvalOf(s: JSONObject): String =
    s.str("approval_status").lowercase().takeIf { it == "approved" || it == "rejected" }
        ?: "pending"

fun isSchoolForm(s: JSONObject): Boolean =
    s.str("registration_source").lowercase() in listOf("school_panel", "referral") ||
        s.str("referred_by_school_id").isNotEmpty()

fun sourceLabel(s: JSONObject): String = when (s.str("registration_source").lowercase()) {
    "school_panel" -> "School Panel"
    "referral" -> "School Referral"
    "direct" -> "Direct"
    else -> if (s.str("referred_by_school_id").isNotEmpty()) "School" else "Direct"
}

fun approvalLabel(s: JSONObject): String = when (approvalOf(s)) {
    "approved" -> "Approved"
    "rejected" -> "Rejected"
    else -> "Approval Pending"
}

fun approvalColor(s: JSONObject): Color = when (approvalOf(s)) {
    "approved" -> Green
    "rejected" -> Red
    else -> Color(0xFFEF6C00)
}

fun feeLabel(s: JSONObject, settings: JSONObject? = null): String =
    when (s.str("fee_status").lowercase()) {
        "paid" -> "Fee Paid ₹${feeAmountOf(s, settings)}"
        "free" -> "Fee Free"
        else -> if (feeAmountOf(s, settings) > 0)
            "Fee Pending ₹${feeAmountOf(s, settings)}" else "Fee Free"
    }

// Pending fee amount website jaisa: approval pending formon ki fee ka yog
// (jinki fee pehle se paid hai woh nahi judti).
fun pendingFeeOf(list: List<JSONObject>, settings: JSONObject? = null): Int =
    list.filter {
        approvalOf(it) == "pending" && it.str("fee_status").lowercase() != "paid"
    }.sumOf { feeAmountOf(it, settings) }

@Composable
fun SchoolShell(adminName: String, loginId: String, onLogout: () -> Unit) {
    var tick by remember { mutableStateOf(0) }
    RoleShell(
        adminName, "onboarding_admin",
        listOf(
            RoleTab("Schools", Icons.Filled.Home),
            RoleTab("Students", Icons.Filled.Person),
            RoleTab("Commission", Icons.Filled.Star),
            RoleTab("More", Icons.Filled.Menu)
        ),
        onLogout, tick, { tick++ }
    ) { tab -> SchoolScreen(tab, loginId, adminName) }
}

// ---------------- School hisaab (website Schools.js / lib jaisa) ----------------

// Asal fee amount: form par save amount pehle (₹0 save hai to free),
// save na ho to class ki fee, woh bhi na ho to common fee.
fun feeAmountOf(s: JSONObject, settings: JSONObject?): Int {
    if (!s.isNull("fee_amount")) return maxOf(0, s.optInt("fee_amount", 0))
    val sfx = SUFFIX[categoryOf(s)]
    if (settings != null && sfx != null && !settings.isNull("fee_class_$sfx") &&
        settings.str("fee_class_$sfx").isNotEmpty()
    ) return maxOf(0, settings.optInt("fee_class_$sfx", 0))
    return maxOf(0, settings?.optInt("fee_amount", 0) ?: 0)
}

fun feesFreeOf(settings: JSONObject?): Boolean =
    settings != null && listOf("3_5", "6_8", "9_10", "11_12").all { sfx ->
        val v = settings.opt("fee_class_$sfx")
        val fee = if (v == null || v == JSONObject.NULL || v.toString().isEmpty())
            settings.optDouble("fee_amount", 0.0) else v.toString().toDoubleOrNull() ?: 0.0
        fee <= 0
    }

fun isFrozenEntry(e: JSONObject): Boolean =
    e.str("entry_type") == "form" ||
        (e.str("entry_type") == "manual" && e.str("note").startsWith("form-commission:"))

fun frozenStudentId(e: JSONObject): String =
    e.str("student_id").ifEmpty { e.str("note").split(":").getOrNull(1) ?: "" }

private fun entryTimeMillis(e: JSONObject): Long {
    val raw = e.str("created_at")
    if (raw.isEmpty()) return 0L
    return try {
        java.time.Instant.parse(raw).toEpochMilli()
    } catch (ex: Exception) {
        try {
            java.time.OffsetDateTime.parse(raw).toInstant().toEpochMilli()
        } catch (ex2: Exception) { 0L }
    }
}

// Website lib/commission.js dedupeCommissionEntries jaisa hi rule:
// double-tap / slow network par ek hi manual/payment entry kai baar ban
// jaye (ek hi school, type, amount, note, entry-by, 15 second ke andar)
// to hisaab mein woh ek hi gini jayegi. Frozen form entry par nahi lagta.
fun dedupeCommissionEntries(entries: List<JSONObject>): List<JSONObject> {
    val sorted = entries.sortedBy { entryTimeMillis(it) }
    val kept = mutableListOf<JSONObject>()
    val seen = mutableListOf<JSONObject>()
    for (e in sorted) {
        if (isFrozenEntry(e)) { kept.add(e); continue }
        val dup = seen.any { k ->
            !isFrozenEntry(k) &&
                k.str("school_id") == e.str("school_id") &&
                k.str("entry_type") == e.str("entry_type") &&
                k.optDouble("amount", 0.0) == e.optDouble("amount", 0.0) &&
                k.str("note") == e.str("note") &&
                k.str("created_by") == e.str("created_by") &&
                kotlin.math.abs(entryTimeMillis(e) - entryTimeMillis(k)) <= 15000L
        }
        seen.add(e)
        if (!dup) kept.add(e)
    }
    return kept
}

data class CommissionAccount(
    val total: Double = 0.0, val paid: Double = 0.0,
    val pending: Double = 0.0, val overpaid: Double = 0.0,
    val forms: Int = 0, val paidForms: Int = 0
)

// Website commissionSummary jaisa: frozen pehle, free fees par unfrozen
// ₹0, manual judo, payment ghatao. Pending kabhi minus nahi — zyada
// payment par pending ₹0 aur extra amount alag (overpaid).
fun commissionAccount(
    school: JSONObject, students: List<JSONObject>,
    entries: List<JSONObject>, settings: JSONObject?
): CommissionAccount {
    val sid = school.str("id")
    if (sid.isEmpty()) return CommissionAccount()
    val rate = maxOf(0.0, school.optDouble("commission_rate", 0.0))
    val feesFree = feesFreeOf(settings)
    val mine = students.filter { it.str("referred_by_school_id") == sid }
    val myEntries = dedupeCommissionEntries(entries.filter { it.str("school_id") == sid })
    val frozenByStudent = mutableMapOf<String, JSONObject>()
    myEntries.filter { isFrozenEntry(it) }.forEach { e ->
        val studentId = frozenStudentId(e)
        if (studentId.isNotEmpty() && studentId !in frozenByStudent) frozenByStudent[studentId] = e
    }
    var formAmt = 0.0
    var paidForms = 0
    mine.forEach { s ->
        if (s.str("fee_status").lowercase() != "paid") return@forEach
        val frozen = frozenByStudent[s.str("id")]
        if (frozen != null) {
            formAmt += maxOf(0.0, frozen.optDouble("amount", 0.0))
        } else if (!feesFree && feeAmountOf(s, settings) > 0) {
            formAmt += rate
        }
        if (feeAmountOf(s, settings) > 0) paidForms++
    }
    val manual = myEntries.filter { it.str("entry_type") == "manual" && !isFrozenEntry(it) }
        .sumOf { it.optDouble("amount", 0.0) }
    val paid = myEntries.filter { it.str("entry_type") == "payment" }
        .sumOf { it.optDouble("amount", 0.0) }
    val total = formAmt + manual
    return CommissionAccount(
        total = total, paid = paid,
        pending = maxOf(0.0, total - paid),
        overpaid = maxOf(0.0, paid - total),
        forms = mine.size, paidForms = paidForms
    )
}

// Purana helper (total, paid, pending) — hisaab upar wale se hi aata hai.
fun commissionOf(
    school: JSONObject, students: List<JSONObject>,
    entries: List<JSONObject>, settings: JSONObject?
): Triple<Double, Double, Double> {
    val c = commissionAccount(school, students, entries, settings)
    return Triple(c.total, c.paid, c.pending)
}

data class SchoolAccount(
    val forms: Int = 0, val pending: Int = 0, val approved: Int = 0,
    val rejected: Int = 0, val paidForms: Int = 0,
    val received: Int = 0, val totalFee: Int = 0,
    val pendingFee: Int = 0,
    val paymentPending: Int = 0, val paymentPendingFee: Int = 0,
    val unpaidForms: Int = 0, val unpaidAmount: Int = 0,
    val bakiLine: String = "Koi payment baki nahi",
    val commission: CommissionAccount = CommissionAccount()
)

// Ek school ka pura hisaab ek jagah: list card, school page aur
// commission tab teeno yahi number dikhayenge (website statsOf jaisa).
fun schoolAccount(
    school: JSONObject, mine: List<JSONObject>,
    entries: List<JSONObject>, settings: JSONObject?
): SchoolAccount {
    val pendingList = mine.filter { approvalOf(it) == "pending" }
    val paidList = mine.filter { it.str("fee_status").lowercase() == "paid" }
    // Payment Baki (approve ke liye): pending form jinki fee paid nahi.
    val pendingFee = pendingList
        .filter { it.str("fee_status").lowercase() != "paid" }
        .sumOf { feeAmountOf(it, settings) }
    // All Payment Approve: pending + approved-but-unpaid, rejected kabhi nahi.
    val paymentPendingList = mine.filter {
        approvalOf(it) != "rejected" &&
            it.str("fee_status").lowercase() != "paid" && feeAmountOf(it, settings) > 0
    }
    val unpaidPending = pendingList.filter { it.str("fee_status").lowercase() != "paid" }
    val baki = if (unpaidPending.isEmpty() || pendingFee <= 0) {
        "Koi payment baki nahi"
    } else {
        val amounts = unpaidPending.map { feeAmountOf(it, settings) }.distinct()
        if (amounts.size == 1)
            "${unpaidPending.size} form × ₹${amounts[0]} = ₹$pendingFee baki"
        else "${unpaidPending.size} form ka kul ₹$pendingFee baki"
    }
    return SchoolAccount(
        forms = mine.size,
        pending = pendingList.size,
        approved = mine.count { approvalOf(it) == "approved" },
        rejected = mine.count { approvalOf(it) == "rejected" },
        paidForms = paidList.count { feeAmountOf(it, settings) > 0 },
        received = paidList.sumOf { feeAmountOf(it, settings) },
        totalFee = mine.sumOf { feeAmountOf(it, settings) },
        pendingFee = pendingFee,
        paymentPending = paymentPendingList.size,
        paymentPendingFee = paymentPendingList.sumOf { feeAmountOf(it, settings) },
        unpaidForms = mine.count {
            it.str("fee_status").lowercase() != "paid" && feeAmountOf(it, settings) > 0
        },
        unpaidAmount = mine.filter { it.str("fee_status").lowercase() != "paid" }
            .sumOf { feeAmountOf(it, settings) },
        bakiLine = baki,
        commission = commissionAccount(school, mine, entries, settings)
    )
}

fun dateShortIN(iso: String): String {
    val d = iso.take(10)
    val p = d.split("-")
    return if (p.size == 3 && p[0].length == 4) "${p[2]}-${p[1]}-${p[0]}" else d
}

@Composable
fun SchoolStatCard(title: String, value: String, sub: String, color: Color, modifier: Modifier = Modifier) {
    Card(modifier, shape = RoundedCornerShape(14.dp)) {
        Column(Modifier.padding(14.dp)) {
            Text(value, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold, color = color)
            Text(title, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = RoyalBlue)
            Text(sub, fontSize = 12.sp, color = Color.Gray)
        }
    }
}

@Composable
fun SchoolScreen(tab: String, loginId: String = "", adminName: String = "") {
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf("") }
    var schools by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var students by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var entries by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var settings by remember { mutableStateOf<JSONObject?>(null) }
    var approvalLog by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var search by remember { mutableStateOf("") }
    var studentFilter by remember { mutableStateOf("All") }
    var schoolFilter by remember { mutableStateOf("All") }
    var schoolSort by remember {
        mutableStateOf(if (tab == "Commission") "Pending Commission" else "Pending First")
    }
    var selectedId by remember { mutableStateOf<String?>(null) }
    var detailFilter by remember { mutableStateOf("All Students") }
    var detailSearch by remember { mutableStateOf("") }
    var confirmApproveId by remember { mutableStateOf<String?>(null) }
    var undoStudent by remember { mutableStateOf<JSONObject?>(null) }
    var approving by remember { mutableStateOf(false) }
    var payingId by remember { mutableStateOf("") }
    var showAdd by remember { mutableStateOf(false) }
    var created by remember { mutableStateOf<Pair<JSONObject, String>?>(null) }
    var message by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()

    suspend fun reload(): Boolean {
        return try {
            schools = Api.schools(); students = Api.students()
            entries = Api.commissionEntries(); settings = Api.settings()
            approvalLog = Api.schoolApprovalLog()
            true
        } catch (e: Exception) { false }
    }
    fun load() {
        scope.launch {
            loading = true; error = ""
            if (!reload()) error = "Data could not load. Check internet."
            loading = false
        }
    }
    LaunchedEffect(Unit) { load() }
    if (LoadingOrError(loading, error) { load() }) return

    // 100 school bhi aasani se: hisaab ek baar gin kar rakho.
    val studentsBySchool = remember(students) {
        students.groupBy { it.str("referred_by_school_id") }
    }
    val entriesBySchool = remember(entries) {
        entries.groupBy { it.str("school_id") }
    }
    val accounts = remember(schools, studentsBySchool, entriesBySchool, settings) {
        schools.associate { school ->
            school.str("id") to schoolAccount(
                school,
                studentsBySchool[school.str("id")] ?: emptyList(),
                entriesBySchool[school.str("id")] ?: emptyList(),
                settings
            )
        }
    }
    fun mineOf(school: JSONObject): List<JSONObject> =
        studentsBySchool[school.str("id")] ?: emptyList()
    fun accountOf(school: JSONObject): SchoolAccount =
        accounts[school.str("id")] ?: SchoolAccount()
    // Sirf naam milne wale form count/approve mein nahi aate.
    fun nameOnlyCount(school: JSONObject): Int = students.count {
        it.str("referred_by_school_id").isEmpty() &&
            it.str("school_name").equals(school.str("name"), ignoreCase = true)
    }
    val schoolNameOf = { s: JSONObject ->
        schools.firstOrNull { it.str("id") == s.str("referred_by_school_id") }?.str("name")
            ?: s.str("school_name")
    }
    // Kisne approve kiya: activity_log record pehle, warna approval_at.
    fun lastApprovalText(school: JSONObject, mine: List<JSONObject>): String {
        val log = approvalLog.firstOrNull {
            it.str("details").contains("[school-approve:${school.str("id")}]")
        }
        return when {
            log != null -> {
                val who = log.str("details").substringAfter("Approved by ", "")
                    .trim().trimEnd('.')
                    .ifEmpty { log.str("admin_login") }
                val what = log.str("details").substringAfter("] ", "")
                    .substringBefore(". Approved by")
                "$who • ${dateShortIN(log.str("created_at"))}" +
                    (if (what.isEmpty()) "" else "\n$what")
            }
            mine.any { it.str("approval_at").isNotEmpty() } ->
                "Approved on " + dateShortIN(
                    mine.map { it.str("approval_at") }.filter { it.isNotEmpty() }
                        .maxOrNull() ?: ""
                ) + " (who approved was not recorded for old approvals)"
            else -> ""
        }
    }

    fun openSchool(school: JSONObject) {
        selectedId = school.str("id")
        detailFilter = "All Students"; detailSearch = ""; message = ""
    }

    fun approveAll(school: JSONObject) {
        if (approving || payingId.isNotEmpty()) return
        val eligible = mineOf(school).filter {
            approvalOf(it) != "rejected" &&
                (approvalOf(it) == "pending" ||
                    (it.str("fee_status").lowercase() != "paid" &&
                        feeAmountOf(it, settings) > 0))
        }.map { s ->
            JSONObject(s.toString()).put("fee_amount", feeAmountOf(s, settings))
        }
        approving = true
        scope.launch {
            try {
                val (count, totalFee) = Api.approveSchoolStudents(
                    school, eligible, loginId, adminName.ifEmpty { loginId }
                )
                message = if (count > 0)
                    "$count form(s) approved for ${school.str("name")}" +
                        (if (totalFee > 0) " — payment ₹$totalFee received." else ".") +
                        " Approved by ${adminName.ifEmpty { loginId }}."
                else
                    "No payment baki for ${school.str("name")} — already approved. Nothing changed."
                confirmApproveId = null
                reload()
            } catch (e: Exception) {
                message = "Could not save approval. Check internet and try again."
                confirmApproveId = null
            }
            approving = false
        }
    }

    fun markPayment(school: JSONObject, s: JSONObject, paid: Boolean) {
        if (payingId.isNotEmpty() || approving) return
        payingId = s.str("id")
        scope.launch {
            try {
                val frozenOk = Api.setStudentPayment(
                    s, school, feeAmountOf(s, settings), paid,
                    loginId.ifEmpty { adminName }
                )
                message = if (paid)
                    "Payment received — ${s.str("name")} ₹${feeAmountOf(s, settings)}." +
                        (if (approvalOf(s) == "rejected")
                            " Correction Needed form payment se approve nahi hota."
                        else " Form approved.") +
                        (if (!frozenOk) " Commission entry check karo." else "")
                else
                    "Payment wapas Pending — ${s.str("name")}. Commission hat gaya."
                undoStudent = null
                reload()
            } catch (e: Exception) {
                message = "Could not save payment. Check internet and try again."
                undoStudent = null
            }
            payingId = ""
        }
    }

    val selected = schools.firstOrNull { it.str("id") == selectedId }
    BackHandler(enabled = selectedId != null) { selectedId = null }

    Column(Modifier.fillMaxSize()) {
        when {
            selectedId != null && selected == null -> {
                Row(
                    Modifier.fillMaxWidth().background(Color.White)
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = { selectedId = null }) {
                        Icon(Icons.Filled.ArrowBack, "Back", tint = RoyalBlue)
                    }
                    Text("School", fontWeight = FontWeight.ExtraBold,
                        color = RoyalBlue, fontSize = 18.sp)
                }
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("Ye school nahi mila. Back karke list dekho.", color = Color.Gray)
                }
            }
            selected != null -> {
                // ---------- Ek school ka alag full page ----------
                val school = selected
                val mine = mineOf(school)
                val acc = accountOf(school)
                val c = acc.commission
                val lastApproval = lastApprovalText(school, mine)
                val isUnpaid = { s: JSONObject ->
                    s.str("fee_status").lowercase() != "paid" && feeAmountOf(s, settings) > 0
                }
                val unpaidStudents = mine.filter { isUnpaid(it) }
                val paidStudents = mine.filter {
                    it.str("fee_status").lowercase() == "paid"
                }
                val visibleStudents = mine.filter { s ->
                    when (detailFilter) {
                        "Payment Baki" -> isUnpaid(s)
                        "Paid" -> s.str("fee_status").lowercase() == "paid"
                        else -> true
                    }
                }.filter { s ->
                    detailSearch.isBlank() ||
                        s.str("name").contains(detailSearch, true) ||
                        s.str("roll_number").contains(detailSearch, true) ||
                        s.str("mobile").contains(detailSearch, true) ||
                        s.str("class").contains(detailSearch, true)
                }.sortedWith(
                    compareBy<JSONObject> {
                        when {
                            isUnpaid(it) && approvalOf(it) == "pending" -> 0
                            isUnpaid(it) -> 1
                            approvalOf(it) == "rejected" -> 2
                            else -> 3
                        }
                    }.thenBy { it.str("name").lowercase() }
                )
                val history = dedupeCommissionEntries(
                    entriesBySchool[school.str("id")] ?: emptyList()
                ).sortedByDescending { entryTimeMillis(it) }

                Row(
                    Modifier.fillMaxWidth().background(Color.White)
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = { selectedId = null }) {
                        Icon(Icons.Filled.ArrowBack, "Back", tint = RoyalBlue)
                    }
                    Column(Modifier.weight(1f)) {
                        Text(school.str("name"), fontWeight = FontWeight.ExtraBold,
                            color = RoyalBlue, fontSize = 18.sp)
                        Text(
                            school.str("school_code") +
                                (if (school.optBoolean("is_active", true)) "" else "  •  Disabled"),
                            color = Color.Gray, fontSize = 13.sp
                        )
                    }
                }
                LazyColumn(
                    Modifier.weight(1f).padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (message.isNotEmpty()) item {
                        Text(message,
                            color = if (message.startsWith("Could")) Red else Green,
                            fontWeight = FontWeight.SemiBold)
                    }
                    item {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            SchoolStatCard(
                                "Forms Filled", "${acc.forms}",
                                "${acc.pending} pending • ${acc.approved} approved" +
                                    (if (acc.rejected > 0)
                                        " • ${acc.rejected} correction" else ""),
                                RoyalBlue, Modifier.weight(1f)
                            )
                            SchoolStatCard(
                                "Fee Payment Received", "₹${acc.received}",
                                "of ₹${acc.totalFee} total fee",
                                Green, Modifier.weight(1f)
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            SchoolStatCard(
                                "Payment Baki", "₹${acc.pendingFee}",
                                acc.bakiLine,
                                if (acc.pendingFee > 0) Red else Green,
                                Modifier.weight(1f)
                            )
                            SchoolStatCard(
                                "Commission Pending", "₹${fmtNum(c.pending)}",
                                "Total ₹${fmtNum(c.total)} • Received ₹${fmtNum(c.paid)}" +
                                    (if (c.overpaid > 0)
                                        "\nExtra paid ₹${fmtNum(c.overpaid)}" else ""),
                                RoyalBlue, Modifier.weight(1f)
                            )
                        }
                    }
                    item {
                        Button(
                            onClick = { confirmApproveId = school.str("id") },
                            enabled = !approving && payingId.isEmpty() &&
                                acc.paymentPending > 0,
                            modifier = Modifier.fillMaxWidth().height(56.dp),
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = Green)
                        ) {
                            Text(
                                when {
                                    approving -> "Approving..."
                                    acc.paymentPending > 0 ->
                                        "All Payment Approve (${acc.paymentPending} student — ₹${acc.paymentPendingFee})"
                                    else -> "All Payment Approve — koi payment baki nahi ✓"
                                },
                                fontWeight = FontWeight.ExtraBold, fontSize = 15.sp
                            )
                        }
                        Text(
                            "Rejected/correction-needed form approve nahi honge. " +
                                "Pehle se paid form nahi badlenge.",
                            color = Color.Gray, fontSize = 12.sp,
                            modifier = Modifier.padding(top = 6.dp)
                        )
                    }
                    item {
                        Card(shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(16.dp)) {
                                Text("School Details", fontWeight = FontWeight.Bold,
                                    color = RoyalBlue, fontSize = 16.sp)
                                DetailRow("School ID", school.str("school_code"))
                                DetailRow("Owner / Principal", school.str("owner_name"))
                                DetailRow("Mobile", school.str("mobile"))
                                DetailRow("Email", school.str("email"))
                                DetailRow("Address", school.str("address"))
                                DetailRow("Status",
                                    if (school.optBoolean("is_active", true))
                                        "Active" else "Disabled")
                                if (school.str("created_at").isNotEmpty())
                                    DetailRow("Added On",
                                        dateShortIN(school.str("created_at")))
                                if (lastApproval.isNotEmpty()) {
                                    Spacer(Modifier.height(6.dp))
                                    Text("Last approved by", color = Color.Gray,
                                        fontSize = 13.sp)
                                    Text(lastApproval, fontWeight = FontWeight.SemiBold,
                                        fontSize = 14.sp)
                                }
                                val nameOnly = nameOnlyCount(school)
                                if (nameOnly > 0) {
                                    Spacer(Modifier.height(6.dp))
                                    Text(
                                        "$nameOnly form(s) mein sirf school ka naam " +
                                            "milta hai, school se jude nahi hain — " +
                                            "ve yahan count/approve nahi honge.",
                                        color = Color(0xFFEF6C00), fontSize = 13.sp
                                    )
                                }
                            }
                        }
                    }
                    item {
                        Card(shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(16.dp)) {
                                Text("Forms", fontWeight = FontWeight.Bold,
                                    color = RoyalBlue, fontSize = 16.sp)
                                DetailRow("Total Forms Filled", "${acc.forms}")
                                DetailRow("Pending Approval", "${acc.pending}")
                                DetailRow("Approved", "${acc.approved}")
                                DetailRow("Correction Needed", "${acc.rejected}")
                                DetailRow("Paid Forms", "${acc.paidForms}")
                            }
                        }
                    }
                    item {
                        Card(shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(16.dp)) {
                                Text("Fee Payment", fontWeight = FontWeight.Bold,
                                    color = RoyalBlue, fontSize = 16.sp)
                                DetailRow("Total Forms",
                                    "${acc.forms} (${acc.paidForms} paid)")
                                DetailRow("Total Fee", "₹${acc.totalFee}")
                                DetailRow("Payment Received", "₹${acc.received}")
                                DetailRow("Payment Baki (Approve ke liye)",
                                    "₹${acc.pendingFee}")
                                Text(
                                    acc.bakiLine + "." +
                                        (if (acc.unpaidAmount != acc.pendingFee)
                                            " Kul fee mein se ₹${acc.unpaidAmount} " +
                                                "abhi paid nahi hai (${acc.unpaidForms} form)."
                                        else ""),
                                    color = Color.Gray, fontSize = 13.sp,
                                    modifier = Modifier.padding(top = 6.dp)
                                )
                            }
                        }
                    }
                    item {
                        Card(shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(16.dp)) {
                                Text("Commission", fontWeight = FontWeight.Bold,
                                    color = RoyalBlue, fontSize = 16.sp)
                                DetailRow("Rate per Paid Form",
                                    "₹${fmtNum(school.optDouble("commission_rate", 0.0))}" +
                                        (if (feesFreeOf(settings))
                                            " (now ₹0 — fees free)" else ""))
                                DetailRow("Total Commission", "₹${fmtNum(c.total)}")
                                DetailRow("Commission Received", "₹${fmtNum(c.paid)}")
                                DetailRow("Pending Commission", "₹${fmtNum(c.pending)}")
                                if (c.overpaid > 0)
                                    DetailRow("Extra Paid", "₹${fmtNum(c.overpaid)}")
                            }
                        }
                    }
                    item {
                        Text("Students — ${school.str("name")} (${mine.size})",
                            fontWeight = FontWeight.ExtraBold, color = RoyalBlue,
                            fontSize = 17.sp)
                        Text(
                            "Pending ${acc.pending} • Approved ${acc.approved}" +
                                (if (acc.rejected > 0)
                                    " • Correction Needed ${acc.rejected}" else "") +
                                " • Paid ${paidStudents.size} • Payment baki " +
                                "${unpaidStudents.size} student — " +
                                "₹${unpaidStudents.sumOf { feeAmountOf(it, settings) }}",
                            color = Color.Gray, fontSize = 13.sp
                        )
                        Text(
                            "Jis student ka paisa mil gaya, uske saamne Payment " +
                                "Received dabao — form approve ho jayega aur " +
                                "commission jud jayega.",
                            color = Color.Gray, fontSize = 13.sp
                        )
                        Spacer(Modifier.height(8.dp))
                        Row(
                            Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            listOf(
                                "All Students" to mine.size,
                                "Payment Baki" to unpaidStudents.size,
                                "Paid" to paidStudents.size
                            ).forEach { (label, n) ->
                                FilterChip(
                                    selected = detailFilter == label,
                                    onClick = { detailFilter = label },
                                    label = { Text("$label ($n)", fontSize = 13.sp) }
                                )
                            }
                        }
                    }
                    item {
                        SearchField(detailSearch, { detailSearch = it },
                            "Student naam / BG ID / mobile khojo")
                    }
                    if (visibleStudents.isEmpty()) item {
                        Box(Modifier.fillMaxWidth().padding(24.dp),
                            contentAlignment = Alignment.Center) {
                            Text(
                                when {
                                    mine.isEmpty() ->
                                        "Is school se abhi koi form nahi bhara."
                                    detailFilter == "Payment Baki" ->
                                        "Kisi student ka payment baki nahi hai. ✓"
                                    else -> "Is search/filter mein koi student nahi mila."
                                },
                                color = Color.Gray, fontSize = 15.sp
                            )
                        }
                    }
                    items(visibleStudents, key = { it.str("id") }) { s ->
                        val amount = feeAmountOf(s, settings)
                        val isPaid = s.str("fee_status").lowercase() == "paid"
                        val saving = payingId == s.str("id")
                        Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp)) {
                            Column(Modifier.padding(14.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text(s.str("name").ifEmpty { "Student" },
                                            fontWeight = FontWeight.SemiBold,
                                            fontSize = 16.sp)
                                        Text(
                                            "${categoryOf(s)}  •  ${s.str("class")}  •  " +
                                                s.str("roll_number"),
                                            color = Color.Gray, fontSize = 13.sp
                                        )
                                        Text(sourceLabel(s), color = RoyalBlue,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold)
                                    }
                                    Column(horizontalAlignment = Alignment.End) {
                                        Text(
                                            when {
                                                approvalOf(s) == "rejected" ->
                                                    "Correction Needed"
                                                approvalOf(s) == "approved" -> "Approved"
                                                else -> "Pending Approval"
                                            },
                                            color = approvalColor(s),
                                            fontWeight = FontWeight.Bold, fontSize = 13.sp
                                        )
                                        Text(
                                            when {
                                                isPaid -> "Paid ✓"
                                                amount > 0 -> "Payment Pending"
                                                else -> "Free"
                                            },
                                            color = when {
                                                isPaid -> Green
                                                amount > 0 -> Red
                                                else -> Color.Gray
                                            },
                                            fontWeight = FontWeight.Bold, fontSize = 13.sp
                                        )
                                        Text(if (amount > 0) "₹$amount" else "Free",
                                            color = Color.Gray, fontSize = 12.sp)
                                    }
                                }
                                Spacer(Modifier.height(8.dp))
                                when {
                                    isPaid -> Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Text(
                                            "Paid" + (if (s.str("fee_paid_at").isNotEmpty())
                                                " • " + dateShortIN(s.str("fee_paid_at"))
                                            else ""),
                                            color = Green, fontWeight = FontWeight.Bold,
                                            fontSize = 14.sp, modifier = Modifier.weight(1f)
                                        )
                                        OutlinedButton(
                                            onClick = { undoStudent = s },
                                            enabled = payingId.isEmpty() && !approving,
                                            shape = RoundedCornerShape(12.dp)
                                        ) {
                                            Text(if (saving) "Saving..." else "Undo",
                                                fontWeight = FontWeight.Bold)
                                        }
                                    }
                                    amount > 0 -> Button(
                                        onClick = { markPayment(school, s, true) },
                                        enabled = payingId.isEmpty() && !approving,
                                        modifier = Modifier.fillMaxWidth().height(48.dp),
                                        shape = RoundedCornerShape(12.dp),
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = Green)
                                    ) {
                                        Text(
                                            if (saving) "Saving..."
                                            else "Payment Received ₹$amount",
                                            fontWeight = FontWeight.ExtraBold,
                                            fontSize = 15.sp
                                        )
                                    }
                                    else -> Text("Free — payment nahi",
                                        color = Color.Gray, fontSize = 13.sp)
                                }
                                if (!isPaid && amount > 0 &&
                                    approvalOf(s) == "rejected"
                                ) Text(
                                    "Correction Needed form payment se approve nahi hoga.",
                                    color = Red, fontSize = 12.sp,
                                    modifier = Modifier.padding(top = 6.dp)
                                )
                            }
                        }
                    }
                    item {
                        Card(shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(16.dp)) {
                                Text("Commission Payment History",
                                    fontWeight = FontWeight.Bold, color = RoyalBlue,
                                    fontSize = 16.sp)
                                Text(
                                    "Total ₹${fmtNum(c.total)} • Received " +
                                        "₹${fmtNum(c.paid)} • Pending ₹${fmtNum(c.pending)}" +
                                        (if (c.overpaid > 0)
                                            " • Extra Paid ₹${fmtNum(c.overpaid)}" else ""),
                                    color = Color.Gray, fontSize = 13.sp
                                )
                                if (history.isEmpty())
                                    Text("No entry yet.", color = Color.Gray,
                                        fontSize = 14.sp,
                                        modifier = Modifier.padding(top = 8.dp))
                            }
                        }
                    }
                    items(history, key = { it.str("id") }) { e ->
                        Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp)) {
                            Column(Modifier.padding(14.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            when {
                                                e.str("entry_type") == "payment" ->
                                                    "Payment made"
                                                isFrozenEntry(e) ->
                                                    "Form commission (paid form)"
                                                else -> "Manual commission"
                                            },
                                            fontWeight = FontWeight.SemiBold,
                                            fontSize = 15.sp
                                        )
                                        Text(dateShortIN(e.str("created_at")) +
                                            (if (e.str("created_by").isNotEmpty())
                                                "  •  " + e.str("created_by") else ""),
                                            color = Color.Gray, fontSize = 12.sp)
                                    }
                                    Text("₹${fmtNum(e.optDouble("amount", 0.0))}",
                                        fontWeight = FontWeight.ExtraBold,
                                        color = RoyalBlue, fontSize = 16.sp)
                                }
                                val note = if (isFrozenEntry(e) &&
                                    e.str("note").startsWith("form-commission:")
                                ) {
                                    val roll = e.str("note").split(":").getOrNull(2) ?: ""
                                    if (roll.isNotEmpty()) "Paid form $roll" else "Paid form"
                                } else e.str("note")
                                if (note.isNotEmpty())
                                    Text(note, color = Color.Gray, fontSize = 13.sp)
                            }
                        }
                    }
                    item { Spacer(Modifier.height(8.dp)) }
                }
            }
            tab == "Students" -> {
                val direct = students.filter { !isSchoolForm(it) }
                val schoolForms = students.filter { isSchoolForm(it) }
                val pendingAll = students.filter { approvalOf(it) == "pending" }
                SearchField(search, { search = it }, "Search student / school / roll")
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                        .padding(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(
                        "All" to students.size,
                        "Direct" to direct.size,
                        "School" to schoolForms.size,
                        "Approval Pending" to pendingAll.size
                    ).forEach { (label, n) ->
                        FilterChip(
                            selected = studentFilter == label,
                            onClick = { studentFilter = label },
                            label = { Text("$label ($n)", fontSize = 13.sp) }
                        )
                    }
                }
                Text(
                    "Direct form direct Approved hota hai. School form school payment " +
                        "ke baad Approve hota hai. Approval Pending fee: " +
                        "₹${pendingFeeOf(pendingAll, settings)}",
                    Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    color = Color.Gray, fontSize = 13.sp
                )
                val list = students.filter {
                    when (studentFilter) {
                        "Direct" -> !isSchoolForm(it)
                        "School" -> isSchoolForm(it)
                        "Approval Pending" -> approvalOf(it) == "pending"
                        else -> true
                    }
                }.filter {
                    search.isBlank() || it.str("name").contains(search, true) ||
                        schoolNameOf(it).contains(search, true) ||
                        it.str("roll_number").contains(search, true)
                }
                if (list.isEmpty()) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("No students.", color = Color.Gray, fontSize = 16.sp)
                    }
                } else {
                    LazyColumn(
                        Modifier.fillMaxSize().padding(horizontal = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(list, key = { it.str("id") }) { s ->
                            Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp)) {
                                Row(Modifier.padding(14.dp),
                                    verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text(s.str("name").ifEmpty { "Student" },
                                            fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                                        Text("${categoryOf(s)}  •  ${s.str("roll_number")}",
                                            color = Color.Gray, fontSize = 13.sp)
                                        Text(
                                            if (isSchoolForm(s))
                                                "${sourceLabel(s)}  •  " +
                                                    schoolNameOf(s).ifEmpty { "School" }
                                            else "Direct",
                                            color = RoyalBlue, fontSize = 13.sp,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                    Column(horizontalAlignment = Alignment.End) {
                                        Text(approvalLabel(s), color = approvalColor(s),
                                            fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                        Text(feeLabel(s, settings), color = Color.Gray,
                                            fontSize = 12.sp)
                                    }
                                }
                            }
                        }
                        item { Spacer(Modifier.height(8.dp)) }
                    }
                }
            }
            else -> {
                // ---------- Schools / Commission list (100 school) ----------
                if (tab == "Schools") {
                    Button(
                        onClick = { showAdd = true },
                        Modifier.fillMaxWidth().padding(12.dp).height(52.dp),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Text("+ Add New School", fontWeight = FontWeight.ExtraBold,
                            fontSize = 16.sp)
                    }
                }
                if (message.isNotEmpty())
                    Text(message, Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                        color = if (message.startsWith("Could")) Red else Green,
                        fontWeight = FontWeight.SemiBold)

                val query = search.trim().lowercase()
                val searched = schools.filter { school ->
                    query.isEmpty() || listOf(
                        school.str("name"), school.str("school_code"),
                        school.str("owner_name"), school.str("mobile"),
                        school.str("email"), school.str("address")
                    ).any { it.lowercase().contains(query) }
                }
                val filterCounts = mapOf(
                    "All" to searched.size,
                    "Pending Approval" to searched.count { accountOf(it).pending > 0 },
                    "Pending Fee" to searched.count { accountOf(it).pendingFee > 0 },
                    "Pending Commission" to searched.count {
                        accountOf(it).commission.pending > 0
                    },
                    "No Forms Yet" to searched.count { accountOf(it).forms == 0 },
                    "Disabled" to searched.count {
                        !it.optBoolean("is_active", true)
                    }
                )
                val filtered = searched.filter { school ->
                    val acc = accountOf(school)
                    when (schoolFilter) {
                        "Pending Approval" -> acc.pending > 0
                        "Pending Fee" -> acc.pendingFee > 0
                        "Pending Commission" -> acc.commission.pending > 0
                        "No Forms Yet" -> acc.forms == 0
                        "Disabled" -> !school.optBoolean("is_active", true)
                        else -> true
                    }
                }.sortedWith(
                    when (schoolSort) {
                        "Pending Fee" ->
                            compareByDescending<JSONObject> { accountOf(it).pendingFee }
                                .thenByDescending { accountOf(it).commission.pending }
                                .thenBy { it.str("name").lowercase() }
                        "Pending Commission" ->
                            compareByDescending<JSONObject> {
                                accountOf(it).commission.pending
                            }.thenByDescending { accountOf(it).pendingFee }
                                .thenBy { it.str("name").lowercase() }
                        "Most Forms" ->
                            compareByDescending<JSONObject> { accountOf(it).forms }
                                .thenBy { it.str("name").lowercase() }
                        "Name A-Z" ->
                            compareBy<JSONObject> { it.str("name").lowercase() }
                        else -> // Pending First: baki wale upar
                            compareByDescending<JSONObject> { accountOf(it).pendingFee }
                                .thenByDescending { accountOf(it).commission.pending }
                                .thenByDescending { accountOf(it).pending }
                                .thenBy { it.str("name").lowercase() }
                    }
                )
                val totals = filtered.fold(SchoolAccount()) { sum, school ->
                    val acc = accountOf(school)
                    SchoolAccount(
                        forms = sum.forms + acc.forms,
                        paidForms = sum.paidForms + acc.paidForms,
                        received = sum.received + acc.received,
                        pendingFee = sum.pendingFee + acc.pendingFee,
                        commission = CommissionAccount(
                            total = sum.commission.total + acc.commission.total,
                            paid = sum.commission.paid + acc.commission.paid,
                            pending = sum.commission.pending + acc.commission.pending,
                            overpaid = sum.commission.overpaid + acc.commission.overpaid
                        )
                    )
                }

                LazyColumn(
                    Modifier.fillMaxSize().padding(horizontal = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    item {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            SchoolStatCard(
                                "Forms Filled", "${totals.forms}",
                                "${filtered.size} school • ${totals.paidForms} paid",
                                RoyalBlue, Modifier.weight(1f)
                            )
                            SchoolStatCard(
                                "Fee Payment Received", "₹${totals.received}",
                                "schools se mila paisa",
                                Green, Modifier.weight(1f)
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            SchoolStatCard(
                                "Payment Baki", "₹${totals.pendingFee}",
                                "pending fee lena hai",
                                if (totals.pendingFee > 0) Red else Green,
                                Modifier.weight(1f)
                            )
                            SchoolStatCard(
                                "Commission Pending",
                                "₹${fmtNum(totals.commission.pending)}",
                                "Total ₹${fmtNum(totals.commission.total)} • " +
                                    "Paid ₹${fmtNum(totals.commission.paid)}" +
                                    (if (totals.commission.overpaid > 0)
                                        "\nExtra paid ₹${fmtNum(totals.commission.overpaid)}"
                                    else ""),
                                RoyalBlue, Modifier.weight(1f)
                            )
                        }
                    }
                    item {
                        SearchField(search, { search = it },
                            "Search school name / ID / mobile / owner")
                    }
                    item {
                        Row(
                            Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            listOf("All", "Pending Approval", "Pending Fee",
                                "Pending Commission", "No Forms Yet", "Disabled"
                            ).forEach { label ->
                                FilterChip(
                                    selected = schoolFilter == label,
                                    onClick = { schoolFilter = label },
                                    label = {
                                        Text("$label (${filterCounts[label] ?: 0})",
                                            fontSize = 13.sp)
                                    }
                                )
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        Row(
                            Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Sort:", fontWeight = FontWeight.Bold,
                                color = RoyalBlue, fontSize = 13.sp)
                            listOf("Pending First", "Pending Fee",
                                "Pending Commission", "Most Forms", "Name A-Z"
                            ).forEach { label ->
                                FilterChip(
                                    selected = schoolSort == label,
                                    onClick = { schoolSort = label },
                                    label = { Text(label, fontSize = 13.sp) }
                                )
                            }
                        }
                        if (query.isNotEmpty() || schoolFilter != "All") {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    "Showing ${filtered.size} of ${schools.size} schools.",
                                    color = Color.Gray, fontSize = 13.sp,
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(onClick = {
                                    search = ""; schoolFilter = "All"
                                }) { Text("Show All Schools") }
                            }
                        }
                    }
                    if (filtered.isEmpty()) item {
                        Box(Modifier.fillMaxWidth().padding(24.dp),
                            contentAlignment = Alignment.Center) {
                            Text(
                                if (schools.isEmpty()) "No schools yet."
                                else "No school found for this search/filter.",
                                color = Color.Gray, fontSize = 16.sp
                            )
                        }
                    }
                    items(filtered, key = { it.str("id") }) { school ->
                        val acc = accountOf(school)
                        val c = acc.commission
                        Card(
                            Modifier.fillMaxWidth().clickable { openSchool(school) },
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Column(Modifier.padding(14.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Box(
                                        Modifier.size(46.dp).clip(CircleShape)
                                            .background(Color(0xFFDCE9FF)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(Icons.Filled.Home, null, tint = RoyalBlue)
                                    }
                                    Spacer(Modifier.width(12.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(school.str("name"),
                                            fontWeight = FontWeight.SemiBold,
                                            fontSize = 16.sp)
                                        val contact = listOf(
                                            school.str("owner_name"),
                                            school.str("mobile")
                                        ).filter { it.isNotEmpty() }
                                            .joinToString("  •  ")
                                        Text(
                                            school.str("school_code") +
                                                (if (school.optBoolean("is_active", true))
                                                    "" else "  •  Disabled") +
                                                (if (contact.isEmpty()) ""
                                                else "  •  $contact"),
                                            color = Color.Gray, fontSize = 13.sp
                                        )
                                    }
                                }
                                Spacer(Modifier.height(10.dp))
                                if (tab == "Commission") {
                                    // Easy commission list: naam, forms,
                                    // pending commission — baaki school page par.
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Column(Modifier.weight(1f)) {
                                            Text("${acc.forms} forms • ${acc.paidForms} paid",
                                                color = Color.Gray, fontSize = 13.sp)
                                            Text(
                                                "Total ₹${fmtNum(c.total)} • " +
                                                    "Received ₹${fmtNum(c.paid)}",
                                                color = Color.Gray, fontSize = 13.sp
                                            )
                                            if (c.overpaid > 0)
                                                Text("Extra paid ₹${fmtNum(c.overpaid)}",
                                                    color = Red,
                                                    fontWeight = FontWeight.Bold,
                                                    fontSize = 13.sp)
                                        }
                                        Column(horizontalAlignment = Alignment.End) {
                                            Text("₹${fmtNum(c.pending)}",
                                                fontWeight = FontWeight.ExtraBold,
                                                color = if (c.pending > 0) Red else Green,
                                                fontSize = 20.sp)
                                            Text("Pending Commission",
                                                color = Color.Gray, fontSize = 11.sp)
                                        }
                                    }
                                } else {
                                    Row {
                                        listOf(
                                            "Forms Filled" to "${acc.forms}",
                                            "Pending" to "${acc.pending}",
                                            "Approved" to "${acc.approved}",
                                            "Paid Forms" to "${acc.paidForms}"
                                        ).forEach { (label, value) ->
                                            Column(Modifier.weight(1f)) {
                                                Text(value,
                                                    fontWeight = FontWeight.ExtraBold,
                                                    color = RoyalBlue, fontSize = 16.sp)
                                                Text(label, color = Color.Gray,
                                                    fontSize = 11.sp)
                                            }
                                        }
                                    }
                                    Spacer(Modifier.height(8.dp))
                                    DetailRow("Fee Payment Received",
                                        "₹${acc.received} of ₹${acc.totalFee}")
                                    DetailRow("Payment Baki",
                                        "₹${acc.pendingFee} — ${acc.bakiLine}")
                                    DetailRow("Commission Pending",
                                        "₹${fmtNum(c.pending)} (Total " +
                                            "₹${fmtNum(c.total)} • Received " +
                                            "₹${fmtNum(c.paid)})")
                                    if (c.overpaid > 0)
                                        DetailRow("Extra Paid",
                                            "₹${fmtNum(c.overpaid)}")
                                    if (acc.rejected > 0)
                                        Text("Correction Needed: ${acc.rejected}",
                                            color = Red, fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold)
                                    if (acc.paymentPending > 0) {
                                        Spacer(Modifier.height(8.dp))
                                        Button(
                                            onClick = {
                                                confirmApproveId = school.str("id")
                                            },
                                            enabled = !approving && payingId.isEmpty(),
                                            modifier = Modifier.fillMaxWidth()
                                                .height(48.dp),
                                            shape = RoundedCornerShape(12.dp),
                                            colors = ButtonDefaults.buttonColors(
                                                containerColor = Green)
                                        ) {
                                            Text(
                                                "All Payment Approve " +
                                                    "(${acc.paymentPending} — " +
                                                    "₹${acc.paymentPendingFee})",
                                                fontWeight = FontWeight.ExtraBold,
                                                fontSize = 14.sp
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                    item { Spacer(Modifier.height(8.dp)) }
                }
            }
        }
    }

    if (showAdd) {
        var name by remember { mutableStateOf("") }
        var owner by remember { mutableStateOf("") }
        var mobile by remember { mutableStateOf("") }
        var email by remember { mutableStateOf("") }
        var address by remember { mutableStateOf("") }
        var rate by remember {
            mutableStateOf(
                if (feesFreeOf(settings)) "0"
                else fmtNum(settings?.optDouble("default_commission_rate", 50.0) ?: 50.0)
            )
        }
        var busy by remember { mutableStateOf(false) }
        var err by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { if (!busy) showAdd = false },
            title = { Text("Add New School") },
            text = {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    item { OutlinedTextField(name, { name = it }, label = { Text("School Name *") }, singleLine = true) }
                    item { OutlinedTextField(owner, { owner = it }, label = { Text("Owner / Principal Name") }, singleLine = true) }
                    item { OutlinedTextField(mobile, { mobile = it.filter { c -> c.isDigit() }.take(10) }, label = { Text("Mobile") }, singleLine = true) }
                    item { OutlinedTextField(email, { email = it }, label = { Text("Email") }, singleLine = true) }
                    item { OutlinedTextField(rate, { rate = it }, label = { Text("Commission per Paid Form (Rs)") }, singleLine = true) }
                    item { OutlinedTextField(address, { address = it }, label = { Text("Address") }) }
                    if (err.isNotEmpty()) item { Text(err, color = Red, fontSize = 14.sp) }
                }
            },
            confirmButton = {
                Button(enabled = !busy, onClick = {
                    val r = rate.trim().toDoubleOrNull()
                    when {
                        name.trim().length < 3 -> err = "Write the school name correctly (at least 3 letters)."
                        mobile.isNotEmpty() && !Regex("^[6-9][0-9]{9}$").matches(mobile) ->
                            err = "Write a correct 10-digit mobile number, or leave it blank."
                        r == null || r < 0 -> err = "Write the commission rate as 0 or more."
                        else -> {
                            busy = true; err = ""
                            scope.launch {
                                try {
                                    created = Api.addSchool(name.trim(), owner.trim(), mobile.trim(),
                                        email.trim(), address.trim(), r)
                                    showAdd = false
                                    message = "School created: ${created!!.first.str("name")}"
                                    reload()
                                } catch (e: Exception) { err = "Could not create school. Check internet / details." }
                                busy = false
                            }
                        }
                    }
                }) { Text(if (busy) "Creating..." else "Create School") }
            },
            dismissButton = { TextButton(enabled = !busy, onClick = { showAdd = false }) { Text("Cancel") } }
        )
    }

    created?.let { (school, password) ->
        AlertDialog(
            onDismissRequest = { created = null },
            title = { Text("School Created") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(school.str("name"), fontWeight = FontWeight.Bold, fontSize = 17.sp)
                    DetailRow("School ID", school.str("school_code"))
                    DetailRow("Password", password)
                    Text("Give this ID and password to the school. Password will not be shown again.",
                        color = Red, fontSize = 14.sp)
                }
            },
            confirmButton = { Button(onClick = { created = null }) { Text("Done") } }
        )
    }

    undoStudent?.let { s ->
        val school = schools.firstOrNull {
            it.str("id") == s.str("referred_by_school_id")
        } ?: selected
        AlertDialog(
            onDismissRequest = { if (payingId.isEmpty()) undoStudent = null },
            title = { Text("Undo Payment?") },
            text = {
                Text(
                    "${s.str("name")} (${s.str("roll_number")}) ka payment wapas " +
                        "Pending kar dein?\nCommission bhi hat jayega aur form " +
                        "phir Payment Pending ho sakta hai."
                )
            },
            confirmButton = {
                Button(
                    enabled = payingId.isEmpty() && school != null,
                    onClick = { if (school != null) markPayment(school, s, false) },
                    colors = ButtonDefaults.buttonColors(containerColor = Red)
                ) { Text(if (payingId.isNotEmpty()) "Saving..." else "Yes, Undo Payment") }
            },
            dismissButton = {
                TextButton(enabled = payingId.isEmpty(),
                    onClick = { undoStudent = null }) { Text("Cancel") }
            }
        )
    }

    confirmApproveId?.let { schoolId ->
        val school = schools.firstOrNull { it.str("id") == schoolId }
        if (school != null) {
            val acc = accountOf(school)
            val freePending = mineOf(school).count {
                approvalOf(it) == "pending" && feeAmountOf(it, settings) <= 0
            }
            AlertDialog(
                onDismissRequest = { if (!approving) confirmApproveId = null },
                title = { Text("All Payment Approve") },
                text = {
                    Text(
                        "All Payment Approve — ${school.str("name")}?\n" +
                            "${acc.paymentPending} student ka payment " +
                            "₹${acc.paymentPendingFee} received mark hoga aur " +
                            "form approve honge." +
                            (if (freePending > 0)
                                "\n$freePending free pending form bhi approve honge."
                            else "") +
                            "\nRejected/correction-needed form approve nahi honge. " +
                            "Pehle se paid form nahi badlenge.\n" +
                            "Approve karne wale ka naam record mein save hoga."
                    )
                },
                confirmButton = {
                    Button(
                        enabled = !approving,
                        onClick = { approveAll(school) },
                        colors = ButtonDefaults.buttonColors(containerColor = Green)
                    ) { Text(if (approving) "Approving..." else "Yes, All Payment Approve") }
                },
                dismissButton = {
                    TextButton(enabled = !approving,
                        onClick = { confirmApproveId = null }) { Text("Cancel") }
                }
            )
        }
    }
}
