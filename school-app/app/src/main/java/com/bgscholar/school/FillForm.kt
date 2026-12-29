package com.bgscholar.school

import android.app.DatePickerDialog
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.time.LocalDate
import java.time.Period
import java.time.ZoneId

// Fill Form — website StudentForm (school panel) jaisa hi form:
// category pehle, phir usi category ki class, photo lazmi (app khud
// ~90KB chhoti kar dega), DOB hi student password, duplicate jaanch,
// roll BG+saal+category code+6 digit, form Approval Pending rahega
// jab tak school payment ke baad approve na ho.
@Composable
fun FillFormScreen(state: SchoolState, refresh: () -> Unit) {
    val ctx = LocalContext.current
    val school = state.school
    val settings = state.settings
    val scope = rememberCoroutineScope()

    var name by remember { mutableStateOf("") }
    var fatherName by remember { mutableStateOf("") }
    var dob by remember { mutableStateOf("") } // YYYY-MM-DD
    var gender by remember { mutableStateOf("") }
    var category by remember { mutableStateOf("") }
    var studentClass by remember { mutableStateOf("") }
    var schoolName by remember { mutableStateOf(school?.str("name") ?: "") }
    var mobile by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var address by remember { mutableStateOf("") }
    var photoDataUrl by remember { mutableStateOf("") }
    var photoBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var guardianOk by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    var msg by remember { mutableStateOf("") }
    var msgError by remember { mutableStateOf(false) }
    var doneStudent by remember { mutableStateOf<JSONObject?>(null) }
    var duplicateWarn by remember { mutableStateOf<JSONObject?>(null) }

    val photoPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            try {
                val (dataUrl, bmp) = withContext(Dispatchers.IO) {
                    compressPhoto(ctx, uri)
                }
                if (dataUrl.isEmpty()) {
                    msgError = true
                    msg = "The photo could not be made smaller. Please try another photo (JPG/PNG)."
                } else {
                    photoDataUrl = dataUrl
                    photoBitmap = bmp
                    msgError = false
                    msg = "Photo added (${dataUrl.length * 3 / 4 / 1024} KB — " +
                        "the app made it smaller automatically)."
                }
            } catch (e: Exception) {
                msgError = true
                msg = "The photo could not be read. Please try another photo (JPG/PNG)."
            }
        }
    }

    fun resetForm() {
        name = ""; fatherName = ""; dob = ""; gender = ""
        category = ""; studentClass = ""
        schoolName = school?.str("name") ?: ""
        mobile = ""; email = ""; address = ""
        photoDataUrl = ""; photoBitmap = null; guardianOk = false
        doneStudent = null; msg = ""
    }

    suspend fun submit(forceDuplicate: Boolean) {
        if (school == null) {
            msgError = true; msg = "School details not loaded. Go to Home and tap Refresh."
            return
        }
        loading = true; msg = ""
        try {
            // Taaza settings: registration chalu hai ya nahi, fees, saal.
            val fresh = try { Api.settings() } catch (e: Exception) { settings }
            if (fresh == null || !registrationOpen(fresh)) {
                msgError = true
                msg = "Registration is closed right now, or the settings did not load. " +
                    "Please try again after some time."
                loading = false; return
            }
            val examYear = currentExamYear(fresh)
            if (!forceDuplicate) {
                val same = try {
                    Api.sameMobileDob(mobile.trim(), dob)
                } catch (e: Exception) {
                    msgError = true
                    msg = "The form could not be checked just now. Please check the " +
                        "internet and tap Apply Now again."
                    loading = false; return
                }
                val norm = { v: String ->
                    v.trim().lowercase().replace(Regex("\\s+"), " ")
                }
                val duplicate = same.firstOrNull { st ->
                    !st.optBoolean("is_deleted", false) &&
                        rowExamYear(st, fresh) == examYear &&
                        norm(st.str("name")) == norm(name)
                }
                if (duplicate != null) {
                    duplicateWarn = duplicate
                    loading = false; return
                }
            }
            val feeAmount = feeForClass(studentClass, fresh)
            val payload = JSONObject()
                .put("name", name.trim())
                .put("father_name", fatherName.trim().ifEmpty { JSONObject.NULL })
                .put("dob", dob)
                .put("gender", gender.ifEmpty { JSONObject.NULL })
                .put("class", studentClass)
                .put("exam_category", category)
                .put("school_name", schoolName.trim().ifEmpty { JSONObject.NULL })
                .put("mobile", mobile.trim())
                .put("email", email.trim().ifEmpty { JSONObject.NULL })
                .put("address", address.trim().ifEmpty { JSONObject.NULL })
                .put("photo_url", photoDataUrl)
                .put("referred_by_school_id", school.str("id"))
                .put("registration_source", "school_panel")
                .put("password_hash", Api.sha256(dob))
                .put("fee_status", if (feeAmount > 0) "pending" else "free")
                .put("approval_status", "pending")
                .put("fee_amount", feeAmount)
                .put("exam_year", examYear)
            val saved = Api.addStudent(payload, category, examYear)
            saved.put("dob", dob)
            if (saved.str("photo_url").isEmpty()) saved.put("photo_url", photoDataUrl)
            doneStudent = saved
            msgError = false
            msg = "Registration is done! Registration Number: ${saved.str("roll_number")}, " +
                "OMR Roll Number: ${omrRoll(saved.str("roll_number"))} — please note them down."
            refresh()
        } catch (e: Exception) {
            msgError = true
            val m = e.message ?: ""
            msg = when {
                m.contains("duplicate", true) || m.contains("unique", true) ->
                    "This information is already saved, so it was not saved again."
                m.contains("column", true) || m.contains("schema", true) ->
                    "The database update is still pending. Try again after some time or tell the admin."
                else -> "The form could not be saved. Check the internet and tap Apply Now again."
            }
        }
        loading = false
    }

    fun validateAndSubmit() {
        val errors = mutableListOf<String>()
        val cleanName = name.trim()
        if (cleanName.length < 3 || !cleanName.any { it.isLetter() })
            errors.add("Please write the full name of the student correctly (at least 3 letters).")
        if (dob.isEmpty()) {
            errors.add("Date of birth (DOB) is required.")
        } else {
            val age = try {
                Period.between(
                    LocalDate.parse(dob),
                    LocalDate.now(ZoneId.of("Asia/Kolkata"))
                ).years
            } catch (e: Exception) { -1 }
            if (age < 6 || age > 20)
                errors.add("The date of birth looks wrong — age must be between 6 and 20 years. Please check the DOB.")
        }
        if (category.isEmpty())
            errors.add("Please choose the exam category first — Class 3-5, 6-8, 9-10 or 11-12.")
        if (studentClass.isEmpty())
            errors.add("Please choose the class — the paper and answer key depend on it.")
        else if (category.isNotEmpty() &&
            studentClass !in (CATEGORY_CLASSES[category] ?: emptyList()))
            errors.add("This class is not in the chosen category. Please choose a class from your category.")
        if (!Regex("^[6-9][0-9]{9}$").matches(mobile.trim()))
            errors.add("Please enter a correct 10-digit mobile number.")
        if (email.trim().isNotEmpty() &&
            !Regex("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$").matches(email.trim()))
            errors.add("Please write the email correctly, or leave it blank.")
        if (photoDataUrl.isEmpty())
            errors.add("A photo is required — it is needed for identification at the exam centre.")
        if (!guardianOk)
            errors.add("Please tick the parent/guardian permission box to submit the form.")
        if (errors.isNotEmpty()) {
            msgError = true
            msg = "There are ${errors.size} mistake(s) in the form — " +
                errors.joinToString(" ")
            return
        }
        scope.launch { submit(false) }
    }

    duplicateWarn?.let { dup ->
        AlertDialog(
            onDismissRequest = { duplicateWarn = null },
            title = { Text("Warning — form already filled") },
            text = {
                Text(
                    "A form has already been filled for this child:\n\n" +
                        "Name: ${dup.str("name")}\n" +
                        "Registration Number: ${dup.str("roll_number")}\n" +
                        "OMR Roll Number: ${omrRoll(dup.str("roll_number"))}\n" +
                        "Mobile: ${mobile.trim()}\n\n" +
                        "Filling again will create a SECOND form for the same child. " +
                        "To correct a mistake in the old form, cancel and use student login.\n\n" +
                        "Still fill a new form?"
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        duplicateWarn = null
                        scope.launch { submit(true) }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Red)
                ) { Text("Fill New Form", fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(onClick = {
                    duplicateWarn = null
                    msgError = true
                    msg = "A form has already been filled for this child — " +
                        "Registration Number: ${dup.str("roll_number")}, " +
                        "OMR Roll Number: ${omrRoll(dup.str("roll_number"))}. " +
                        "Please do not fill the form again; to correct a mistake, use student login."
                }) { Text("Cancel") }
            }
        )
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Fill Form", fontSize = 20.sp, fontWeight = FontWeight.ExtraBold, color = RoyalBlue)
        Text(
            "Fill forms for all your students one by one. No fee is charged form " +
                "by form — payment is at school level, then approve all in one " +
                "click from My Students.",
            color = Muted, fontSize = 14.sp
        )

        if (msg.isNotEmpty()) {
            Card(shape = RoundedCornerShape(12.dp),
                colors = CardDefaults.cardColors(
                    containerColor = if (msgError) Color(0xFFFDECEA) else Color(0xFFE6F6EC))) {
                Text(msg, Modifier.padding(14.dp),
                    color = if (msgError) Red else Green, fontSize = 14.sp)
            }
        }

        val done = doneStudent
        if (done != null) {
            ReceiptCard(done, school, settings)
            Card(shape = RoundedCornerShape(12.dp),
                colors = CardDefaults.cardColors(containerColor = Color(0xFFE8F0FE))) {
                Text(
                    "Approval Pending. No fee is charged on this form separately. " +
                        "Payment is handled at school level — after the school payment, " +
                        "approve this form from My Students (All Payment Approve).",
                    Modifier.padding(14.dp), color = RoyalBlue, fontSize = 14.sp
                )
            }
            Button(
                onClick = { resetForm() },
                modifier = Modifier.fillMaxWidth().height(52.dp),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = RoyalBlue)
            ) {
                Text("Register One More Student", fontWeight = FontWeight.Bold, fontSize = 16.sp)
            }
            return@Column
        }

        if (settings != null && !registrationOpen(settings)) {
            Card(shape = RoundedCornerShape(12.dp),
                colors = CardDefaults.cardColors(containerColor = Color(0xFFFDECEA))) {
                Column(Modifier.padding(14.dp)) {
                    Text("Registration is closed.", color = Red,
                        fontWeight = FontWeight.ExtraBold, fontSize = 16.sp)
                    val last = settings.str("registration_last_date")
                    if (last.isNotEmpty())
                        Text("The last date to fill the form was $last.",
                            color = Red, fontSize = 14.sp)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "If you have already filled the form, the student can log in " +
                            "to get the admit card. If you have any problem, contact the exam office.",
                        color = Muted, fontSize = 14.sp
                    )
                }
            }
            return@Column
        }

        if (settings != null) {
            val last = settings.str("registration_last_date")
            if (last.isNotEmpty() && registrationOpen(settings)) {
                Card(shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(containerColor = Color(0xFFE8F0FE))) {
                    Text("Last date for registration: $last — please fill the form before this date.",
                        Modifier.padding(14.dp), color = RoyalBlue, fontSize = 14.sp)
                }
            }
            Card(shape = RoundedCornerShape(12.dp),
                colors = CardDefaults.cardColors(containerColor = Color(0xFFE8F0FE))) {
                Text(
                    "Registration Fees: " + CATEGORIES.joinToString(" • ") {
                        "$it: " + if (feeForGroup(it, settings) > 0)
                            "₹${feeForGroup(it, settings)}" else "Free"
                    } + " — no fee is charged form by form. Fill all student forms; " +
                        "payment is handled at school level, then approve all forms " +
                        "in one click from My Students.",
                    Modifier.padding(14.dp), color = RoyalBlue, fontSize = 14.sp
                )
            }
        }

        OutlinedTextField(name, { name = it }, label = { Text("Student Name *") },
            placeholder = { Text("For example: Rahul Kumar") },
            modifier = Modifier.fillMaxWidth(), singleLine = true)
        OutlinedTextField(fatherName, { fatherName = it },
            label = { Text("Father's Name") },
            modifier = Modifier.fillMaxWidth(), singleLine = true)

        // DOB date picker
        Box(Modifier.fillMaxWidth()) {
            OutlinedTextField(
                value = dob, onValueChange = {}, readOnly = true,
                label = { Text("Date of Birth (DOB) *") },
                placeholder = { Text("Tap to choose date") },
                modifier = Modifier.fillMaxWidth()
            )
            Box(Modifier.matchParentSize().background(Color.Transparent)
                .clickable {
                    val initial = try { LocalDate.parse(dob) }
                        catch (e: Exception) { LocalDate.of(2015, 1, 1) }
                    DatePickerDialog(
                        ctx,
                        { _, y, m, d ->
                            dob = "%04d-%02d-%02d".format(y, m + 1, d)
                        },
                        initial.year, initial.monthValue - 1, initial.dayOfMonth
                    ).show()
                })
        }
        Text("This date of birth will be the student's login password. Please remember it.",
            color = RoyalBlue, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)

        DropdownField("Boy / Girl", gender, listOf("Male", "Female", "Other")) {
            gender = it
        }
        DropdownField(
            "Exam Category * — choose first", category, CATEGORIES
        ) { chosen ->
            category = chosen
            if (studentClass !in (CATEGORY_CLASSES[chosen] ?: emptyList()))
                studentClass = ""
        }
        Text("Admit card, exam date, shift and result are managed category-wise.",
            color = Muted, fontSize = 13.sp)
        DropdownField(
            if (category.isEmpty()) "Class * (first choose category)" else "Class *",
            studentClass, CATEGORY_CLASSES[category] ?: emptyList(),
            enabled = category.isNotEmpty()
        ) { studentClass = it }

        OutlinedTextField(schoolName, { schoolName = it },
            label = { Text("School Name") },
            modifier = Modifier.fillMaxWidth(), singleLine = true)
        OutlinedTextField(mobile, { mobile = it.filter { c -> c.isDigit() }.take(10) },
            label = { Text("Mobile Number *") },
            placeholder = { Text("For example: 9876543210") },
            modifier = Modifier.fillMaxWidth(), singleLine = true)
        OutlinedTextField(email, { email = it },
            label = { Text("Email (leave blank if you do not have one)") },
            modifier = Modifier.fillMaxWidth(), singleLine = true)
        OutlinedTextField(address, { address = it },
            label = { Text("Home Address") },
            modifier = Modifier.fillMaxWidth(), minLines = 2)

        // Photo
        Text("Student Photo * — choose from gallery (required for identification at the centre)",
            fontWeight = FontWeight.SemiBold, color = RoyalBlue, fontSize = 14.sp)
        photoBitmap?.let { bmp ->
            Image(bmp.asImageBitmap(), contentDescription = "Student photo",
                modifier = Modifier.width(90.dp).height(105.dp))
        }
        OutlinedButton(
            onClick = { photoPicker.launch("image/*") },
            shape = RoundedCornerShape(12.dp)
        ) {
            Text(if (photoDataUrl.isEmpty()) "Choose Photo" else "Change Photo",
                fontWeight = FontWeight.Bold)
        }
        Text("A large photo is also fine — the app will make it smaller (about 90 KB) automatically.",
            color = Muted, fontSize = 13.sp)

        Row(verticalAlignment = Alignment.Top) {
            Checkbox(guardianOk, { guardianOk = it })
            Text(
                "I am the parent/guardian, or I have parent/guardian permission. " +
                    "I have read the rules and I give permission to use the student " +
                    "photo and information for exam work. *",
                fontSize = 14.sp, modifier = Modifier.padding(top = 12.dp)
            )
        }

        Button(
            onClick = { if (!loading) validateAndSubmit() },
            enabled = !loading,
            modifier = Modifier.fillMaxWidth().height(54.dp),
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = Gold, contentColor = RoyalBlue)
        ) {
            if (loading) {
                CircularProgressIndicator(Modifier.size(22.dp), color = RoyalBlue)
                Spacer(Modifier.width(10.dp))
                Text("Registering...", fontWeight = FontWeight.ExtraBold, fontSize = 16.sp)
            } else {
                Text("Apply Now", fontWeight = FontWeight.ExtraBold, fontSize = 17.sp)
            }
        }
        Spacer(Modifier.height(10.dp))
    }
}

// Photo ko ~90KB ke neeche compress karo (website compressPhoto jaisa):
// size 600px tak, quality ghata-ghata kar.
fun compressPhoto(ctx: android.content.Context, uri: Uri): Pair<String, Bitmap?> {
    val input = ctx.contentResolver.openInputStream(uri)
        ?: throw Exception("photo read failed")
    val original = input.use { BitmapFactory.decodeStream(it) }
        ?: throw Exception("photo read failed")
    var bmp = original
    val maxDim = 600
    if (bmp.width > maxDim || bmp.height > maxDim) {
        val scale = maxDim.toFloat() / maxOf(bmp.width, bmp.height)
        bmp = Bitmap.createScaledBitmap(
            bmp,
            maxOf(1, (bmp.width * scale).toInt()),
            maxOf(1, (bmp.height * scale).toInt()),
            true
        )
    }
    var quality = 85
    var bytes: ByteArray
    while (true) {
        val out = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.JPEG, quality, out)
        bytes = out.toByteArray()
        if (bytes.size <= 90 * 1024 || quality <= 30) break
        quality -= 10
    }
    if (bytes.size > 100 * 1024) return "" to null
    val dataUrl = "data:image/jpeg;base64," +
        Base64.encodeToString(bytes, Base64.NO_WRAP)
    return dataUrl to bmp
}

@Composable
fun ReceiptCard(student: JSONObject, school: JSONObject?, settings: JSONObject?) {
    val ctx = LocalContext.current
    val roll = student.str("roll_number")
    val fee = effectiveFee(student, settings)
    val statusLabel = when {
        approvalOf(student) == "approved" && fee > 0 -> "Paid"
        approvalOf(student) == "approved" -> "Approved — Free"
        fee > 0 -> "Approval Pending"
        else -> "Approval Pending — Free"
    }
    val rows = listOf(
        "Student Name" to student.str("name"),
        "BG Registration ID" to roll,
        "OMR Roll Number (6 digits)" to omrRoll(roll),
        "Date of Birth" to student.str("dob"),
        "Class / Category" to "${student.str("class")} / ${categoryOf(student)}",
        "School" to (school?.str("name") ?: student.str("school_name")),
        "Mobile" to student.str("mobile"),
        "Fee" to if (fee > 0) "₹$fee" else "Free",
        "Status" to statusLabel
    )
    SectionCard("Registration Receipt") {
        Text(
            "Registration successful! BG Registration ID: $roll • " +
                "OMR Roll Number: ${omrRoll(roll)} • Status: $statusLabel",
            fontWeight = FontWeight.Bold, color = Green, fontSize = 15.sp
        )
        Spacer(Modifier.height(8.dp))
        Text(
            "Please note down the BG Registration ID — it is needed for the admit " +
                "card and result. On the OMR sheet, fill only the 6-digit OMR Roll " +
                "Number. For student login, mobile number and date of birth (DOB) " +
                "will be needed — DOB is the password. Please tell this to the student.",
            color = Muted, fontSize = 13.sp
        )
        Spacer(Modifier.height(12.dp))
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
                    val photo = student.str("photo_url")
                    val html = buildString {
                        append("<html><head><meta charset='utf-8'><style>")
                        append("body{font-family:sans-serif;padding:24px;color:#12245c}")
                        append("h2{text-align:center;margin:0}h3{text-align:center;color:#555}")
                        append("table{width:100%;border-collapse:collapse;margin-top:16px}")
                        append("td{border:1px solid #d9e1f2;padding:9px 12px}")
                        append("img{width:90px;height:105px;object-fit:cover;border:1px solid #ccc}")
                        append("</style></head><body>")
                        append("<h2>B.G. Scholar Program</h2><h3>REGISTRATION RECEIPT</h3>")
                        if (photo.startsWith("data:image"))
                            append("<div style='text-align:center'><img src='$photo'></div>")
                        append("<table>")
                        rows.forEach { (k, v) ->
                            append("<tr><td>${esc(k)}</td><td><b>${esc(v)}</b></td></tr>")
                        }
                        append("</table>")
                        append("<p style='margin-top:20px'>Student login: mobile number + " +
                            "date of birth (DOB is the password). On the OMR sheet fill " +
                            "only the 6-digit OMR Roll Number.</p>")
                        append("<p style='text-align:right;margin-top:40px'>Signature<br>" +
                            "(B.G. Scholar Program)</p>")
                        append("</body></html>")
                    }
                    printHtml(ctx, "Registration-Receipt-$roll", html)
                },
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Gold, contentColor = RoyalBlue)
            ) { Text("Print Receipt / PDF", fontWeight = FontWeight.Bold) }
            OutlinedButton(
                onClick = {
                    shareText(ctx, "Registration Receipt",
                        "B.G. Scholar Program — Registration Receipt\n" +
                            rows.joinToString("\n") { "${it.first}: ${it.second}" } +
                            "\nStudent login: mobile + DOB (DOB is the password).")
                },
                shape = RoundedCornerShape(12.dp)
            ) { Text("Share", fontWeight = FontWeight.Bold) }
        }
    }
}
