package com.example.nationalstaffcare

import android.app.DatePickerDialog
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.example.nationalstaffcare.ui.theme.NationalStaffCareTheme
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestore
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.roundToLong

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            NationalStaffCareTheme {
                AppRoot()
            }
        }
    }
}

data class UserProfile(
    val name: String = "",
    val role: String = "",
    val department: String = "",
    val employeeId: String = "",
    val designation: String = "",
    val location: String = ""
)

data class StaffItem(
    val uid: String,
    val name: String,
    val employeeId: String,
    val department: String
)

data class LeaveRequest(
    val id: String = "",
    val userId: String = "",
    val name: String = "",
    val employeeId: String = "",
    val department: String = "",
    val leaveType: String = "",
    val fromDate: String = "",
    val toDate: String = "",
    val days: Long = 0,
    val reason: String = "",
    val status: String = "pending",
    val decidedBy: String = "",
    val appliedAt: Long = 0
)

data class RosterEntry(
    val id: String = "",
    val userId: String = "",
    val name: String = "",
    val employeeId: String = "",
    val department: String = "",
    val date: String = "",
    val shift: String = ""
)

val SHIFTS = listOf(
    "Day (8:30 AM - 5:30 PM)",
    "Evening (5:30 PM - 10:00 PM)"
)

fun parseLeave(doc: DocumentSnapshot) = LeaveRequest(
    id = doc.id,
    userId = doc.getString("userId") ?: "",
    name = doc.getString("name") ?: "",
    employeeId = doc.getString("employeeId") ?: "",
    department = doc.getString("department") ?: "",
    leaveType = doc.getString("leaveType") ?: "",
    fromDate = doc.getString("fromDate") ?: "",
    toDate = doc.getString("toDate") ?: "",
    days = doc.getLong("days") ?: 0L,
    reason = doc.getString("reason") ?: "",
    status = doc.getString("status") ?: "pending",
    decidedBy = doc.getString("decidedBy") ?: "",
    appliedAt = doc.getLong("appliedAt") ?: 0L
)

fun parseRoster(doc: DocumentSnapshot) = RosterEntry(
    id = doc.id,
    userId = doc.getString("userId") ?: "",
    name = doc.getString("name") ?: "",
    employeeId = doc.getString("employeeId") ?: "",
    department = doc.getString("department") ?: "",
    date = doc.getString("date") ?: "",
    shift = doc.getString("shift") ?: ""
)

@Composable
fun AppRoot() {
    val auth = remember { FirebaseAuth.getInstance() }
    val db = remember { FirebaseFirestore.getInstance() }
    var profile by remember { mutableStateOf<UserProfile?>(null) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var screen by remember { mutableStateOf("home") }

    fun loadProfile(uid: String) {
        db.collection("users").document(uid).get()
            .addOnSuccessListener { doc ->
                loading = false
                val p = doc.toObject(UserProfile::class.java)
                if (p == null) {
                    error = "No profile found for this account. Ask admin."
                    auth.signOut()
                } else {
                    profile = p
                }
            }
            .addOnFailureListener {
                loading = false
                error = "Could not load profile: ${it.message}"
            }
    }

    LaunchedEffect(Unit) {
        auth.currentUser?.let {
            loading = true
            loadProfile(it.uid)
        }
    }

    AppUpdateChecker()

    if (profile == null) {
        LoginScreen(
            loading = loading,
            error = error,
            onLogin = { empId, password ->
                error = null
                loading = true
                val email = empId.trim().lowercase() + "@nationalstaffcare.app"
                auth.signInWithEmailAndPassword(email, password)
                    .addOnSuccessListener { loadProfile(it.user!!.uid) }
                    .addOnFailureListener {
                        loading = false
                        error = "Login failed: ${it.message}"
                    }
            }
        )
    } else {
        val uid = auth.currentUser?.uid ?: ""
        when (screen) {
            "attendance" -> AttendanceScreen(profile!!, uid) { screen = "home" }
            "leave" -> LeaveScreen(profile!!, uid) { screen = "home" }
            "approvals" -> ApprovalsScreen(profile!!) { screen = "home" }
            "duty" -> MyDutyScreen(uid) { screen = "home" }
            "roster" -> RosterScreen(profile!!) { screen = "home" }
            "staff" -> StaffScreen(profile!!) { screen = "home" }
            "report" -> ReportScreen(profile!!, uid) { screen = "home" }
            "notifications" -> NotificationsScreen(uid) { screen = "home" }
            "dashboard" -> DashboardScreen(profile!!, uid) { screen = "home" }
            "locations" -> LocationsScreen { screen = "home" }
            "appUpdate" -> AppUpdateAdminScreen { screen = "home" }
            else -> HomeScreen(
                profile = profile!!,
                onOpen = { screen = it },
                onLogout = {
                    auth.signOut()
                    profile = null
                    screen = "home"
                }
            )
        }
    }
}

@Composable
fun LoginScreen(
    loading: Boolean,
    error: String?,
    onLogin: (String, String) -> Unit
) {
    var empId by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }

    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text("National StaffCare", style = MaterialTheme.typography.headlineMedium)
        Spacer(Modifier.height(4.dp))
        Text("Staff Login")
        Spacer(Modifier.height(32.dp))

        OutlinedTextField(
            value = empId,
            onValueChange = { empId = it },
            label = { Text("Employee ID") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            value = password,
            onValueChange = { password = it },
            label = { Text("Password") },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            modifier = Modifier.fillMaxWidth()
        )

        if (error != null) {
            Spacer(Modifier.height(12.dp))
            Text(error, color = MaterialTheme.colorScheme.error)
        }

        Spacer(Modifier.height(24.dp))
        Button(
            onClick = { onLogin(empId, password) },
            enabled = !loading && empId.isNotBlank() && password.isNotBlank(),
            modifier = Modifier.fillMaxWidth()
        ) {
            if (loading) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            else Text("Login")
        }

        Spacer(Modifier.height(32.dp))
        Text(
            "Powered by Habibz",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary
        )
    }
}

@Composable
fun HomeScreen(
    profile: UserProfile,
    onOpen: (String) -> Unit,
    onLogout: () -> Unit
) {
    var unread by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        val myUid = FirebaseAuth.getInstance().currentUser?.uid ?: return@LaunchedEffect
        FirebaseFirestore.getInstance().collection("notifications")
            .whereEqualTo("userId", myUid).get()
            .addOnSuccessListener { snap ->
                unread = snap.documents.count { it.getBoolean("read") != true }
            }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text("Welcome, ${profile.name}", style = MaterialTheme.typography.headlineSmall)
        Text("${profile.role.uppercase()} • ${profile.department}")
        Spacer(Modifier.height(24.dp))

        Button(onClick = { onOpen("dashboard") }, modifier = Modifier.fillMaxWidth()) { Text("My Dashboard") }
        Spacer(Modifier.height(12.dp))
        Button(onClick = { onOpen("attendance") }, modifier = Modifier.fillMaxWidth()) { Text("Attendance (Check In / Out)") }
        Spacer(Modifier.height(12.dp))
        Button(onClick = { onOpen("leave") }, modifier = Modifier.fillMaxWidth()) { Text("Leave Application") }
        Spacer(Modifier.height(12.dp))
        Button(onClick = { onOpen("duty") }, modifier = Modifier.fillMaxWidth()) { Text("My Duty Roster") }
        Spacer(Modifier.height(12.dp))
        Button(onClick = { onOpen("notifications") }, modifier = Modifier.fillMaxWidth()) {
            Text(if (unread > 0) "Notifications ($unread new)" else "Notifications")
        }
        Spacer(Modifier.height(12.dp))
        Button(onClick = { onOpen("report") }, modifier = Modifier.fillMaxWidth()) { Text("Attendance Report") }

        if (profile.role == "hod" || profile.role == "admin") {
            Spacer(Modifier.height(12.dp))
            Button(onClick = { onOpen("approvals") }, modifier = Modifier.fillMaxWidth()) { Text("Leave Approvals") }
            Spacer(Modifier.height(12.dp))
            Button(onClick = { onOpen("roster") }, modifier = Modifier.fillMaxWidth()) { Text("Create Roster") }
        }

        if (profile.role == "admin") {
            Spacer(Modifier.height(12.dp))
            Button(onClick = { onOpen("staff") }, modifier = Modifier.fillMaxWidth()) { Text("Manage Staff") }
            Spacer(Modifier.height(12.dp))
            Button(onClick = { onOpen("locations") }, modifier = Modifier.fillMaxWidth()) { Text("Set Premises Locations") }
            Spacer(Modifier.height(12.dp))
            Button(onClick = { onOpen("appUpdate") }, modifier = Modifier.fillMaxWidth()) { Text("App Update Settings") }
        }

        Spacer(Modifier.height(24.dp))
        OutlinedButton(onClick = onLogout, modifier = Modifier.fillMaxWidth()) { Text("Logout") }

        Spacer(Modifier.height(16.dp))
        Text("Powered by Habibz", style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
fun DateButton(label: String, value: String, onPick: (String) -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val fmt = remember { SimpleDateFormat("yyyy-MM-dd", Locale.US) }
    OutlinedButton(
        onClick = {
            val cal = Calendar.getInstance()
            if (value.isNotEmpty()) fmt.parse(value)?.let { cal.time = it }
            DatePickerDialog(
                context,
                { _, y, m, d -> onPick(String.format(Locale.US, "%04d-%02d-%02d", y, m + 1, d)) },
                cal.get(Calendar.YEAR),
                cal.get(Calendar.MONTH),
                cal.get(Calendar.DAY_OF_MONTH)
            ).show()
        },
        modifier = modifier
    ) { Text(if (value.isEmpty()) label else "$label: $value") }
}

@Composable
fun LeaveCard(r: LeaveRequest, showApplicant: Boolean = false, actions: @Composable (() -> Unit)? = null) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            if (showApplicant) {
                Text("${r.name} (${r.employeeId}) • ${r.department}", style = MaterialTheme.typography.titleSmall)
            }
            Text("${r.leaveType} • ${r.days} day(s)", style = MaterialTheme.typography.titleSmall)
            Text("${r.fromDate}  to  ${r.toDate}")
            if (r.reason.isNotBlank()) Text("Reason: ${r.reason}")
            Spacer(Modifier.height(4.dp))
            val statusText = when (r.status) {
                "approved" -> "APPROVED by ${r.decidedBy}"
                "rejected" -> "REJECTED by ${r.decidedBy}"
                else -> "PENDING"
            }
            Text(statusText, style = MaterialTheme.typography.labelLarge)
            if (actions != null) {
                Spacer(Modifier.height(8.dp))
                actions()
            }
        }
    }
}

@Composable
fun LeaveScreen(profile: UserProfile, uid: String, onBack: () -> Unit) {
    val db = remember { FirebaseFirestore.getInstance() }
    val fmt = remember { SimpleDateFormat("yyyy-MM-dd", Locale.US) }
    val types = listOf("Casual Leave", "Sick Leave", "Earned Leave", "Maternity Leave", "Compensatory Off")

    var leaveType by remember { mutableStateOf(types[0]) }
    var menuOpen by remember { mutableStateOf(false) }
    var fromDate by remember { mutableStateOf("") }
    var toDate by remember { mutableStateOf("") }
    var reason by remember { mutableStateOf("") }
    var requests by remember { mutableStateOf<List<LeaveRequest>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var status by remember { mutableStateOf("") }

    fun loadRequests() {
        loading = true
        db.collection("leaveRequests").whereEqualTo("userId", uid).get()
            .addOnSuccessListener { snap ->
                requests = snap.documents.map { parseLeave(it) }.sortedByDescending { it.appliedAt }
                loading = false
            }
            .addOnFailureListener {
                status = "Error: ${it.message}"
                loading = false
            }
    }

    LaunchedEffect(Unit) { loadRequests() }

    fun submit() {
        val from = if (fromDate.isNotEmpty()) fmt.parse(fromDate) else null
        val to = if (toDate.isNotEmpty()) fmt.parse(toDate) else null
        if (from == null || to == null) { status = "Please choose both dates."; return }
        if (to.before(from)) { status = "End date cannot be before start date."; return }
        if (reason.isBlank()) { status = "Please enter a reason."; return }

        val days = ((to.time - from.time) / 86400000.0).roundToLong() + 1
        loading = true
        val data = hashMapOf(
            "userId" to uid,
            "name" to profile.name,
            "employeeId" to profile.employeeId,
            "department" to profile.department,
            "leaveType" to leaveType,
            "fromDate" to fromDate,
            "toDate" to toDate,
            "days" to days,
            "reason" to reason.trim(),
            "status" to "pending",
            "decidedBy" to "",
            "appliedAt" to System.currentTimeMillis()
        )
        db.collection("leaveRequests").add(data)
            .addOnSuccessListener {
                status = "Leave request submitted."
                fromDate = ""
                toDate = ""
                reason = ""
                loadRequests()
            }
            .addOnFailureListener {
                status = "Error: ${it.message}"
                loading = false
            }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text("Leave Application", style = MaterialTheme.typography.headlineMedium)
        Spacer(Modifier.height(16.dp))

        Box(Modifier.fillMaxWidth()) {
            OutlinedButton(onClick = { menuOpen = true }, modifier = Modifier.fillMaxWidth()) {
                Text("Type: $leaveType")
            }
            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                types.forEach { t ->
                    DropdownMenuItem(
                        text = { Text(t) },
                        onClick = { leaveType = t; menuOpen = false }
                    )
                }
            }
        }

        Spacer(Modifier.height(8.dp))
        DateButton("From date", fromDate, { fromDate = it }, Modifier.fillMaxWidth())
        Spacer(Modifier.height(8.dp))
        DateButton("To date", toDate, { toDate = it }, Modifier.fillMaxWidth())
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = reason,
            onValueChange = { reason = it },
            label = { Text("Reason") },
            modifier = Modifier.fillMaxWidth(),
            minLines = 2
        )

        Spacer(Modifier.height(12.dp))
        Button(
            onClick = { submit() },
            enabled = !loading,
            modifier = Modifier.fillMaxWidth()
        ) { Text("Submit Leave Request") }

        if (status.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Text(status)
        }
        if (loading) {
            Spacer(Modifier.height(8.dp))
            CircularProgressIndicator()
        }

        Spacer(Modifier.height(24.dp))
        Text("My Requests", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(8.dp))
        if (requests.isEmpty() && !loading) Text("No leave requests yet.")
        requests.forEach {
            LeaveCard(it)
            Spacer(Modifier.height(8.dp))
        }

        Spacer(Modifier.height(16.dp))
        OutlinedButton(onClick = onBack, modifier = Modifier.fillMaxWidth()) { Text("Back") }
    }
}

@Composable
fun ApprovalsScreen(profile: UserProfile, onBack: () -> Unit) {
    val db = remember { FirebaseFirestore.getInstance() }
    var pending by remember { mutableStateOf<List<LeaveRequest>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var status by remember { mutableStateOf("") }

    fun load() {
        loading = true
        db.collection("leaveRequests").whereEqualTo("status", "pending").get()
            .addOnSuccessListener { snap ->
                var list = snap.documents.map { parseLeave(it) }
                if (profile.role == "hod") {
                    list = list.filter { it.department == profile.department }
                }
                pending = list.sortedBy { it.appliedAt }
                loading = false
            }
            .addOnFailureListener {
                status = "Error: ${it.message}"
                loading = false
            }
    }

    LaunchedEffect(Unit) { load() }

    fun decide(r: LeaveRequest, newStatus: String) {
        loading = true
        val update = hashMapOf<String, Any>(
            "status" to newStatus,
            "decidedBy" to profile.name,
            "decidedAt" to System.currentTimeMillis()
        )
        db.collection("leaveRequests").document(r.id).update(update)
            .addOnSuccessListener {
                sendNotification(
                    db, r.userId, "Leave $newStatus",
                    "Your ${r.leaveType} (${r.fromDate} to ${r.toDate}) was $newStatus by ${profile.name}."
                )
                status = "Request $newStatus."
                load()
            }
            .addOnFailureListener {
                status = "Error: ${it.message}"
                loading = false
            }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text("Leave Approvals", style = MaterialTheme.typography.headlineMedium)
        Spacer(Modifier.height(4.dp))
        Text(if (profile.role == "hod") "Department: ${profile.department}" else "All departments")
        Spacer(Modifier.height(16.dp))

        if (loading) CircularProgressIndicator()
        if (status.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Text(status)
        }
        if (pending.isEmpty() && !loading) Text("No pending requests.")

        pending.forEach { r ->
            Spacer(Modifier.height(8.dp))
            LeaveCard(r, showApplicant = true) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { decide(r, "approved") }, enabled = !loading) { Text("Approve") }
                    OutlinedButton(onClick = { decide(r, "rejected") }, enabled = !loading) { Text("Reject") }
                }
            }
        }

        Spacer(Modifier.height(16.dp))
        OutlinedButton(onClick = { load() }, modifier = Modifier.fillMaxWidth()) { Text("Refresh") }
        Spacer(Modifier.height(8.dp))
        OutlinedButton(onClick = onBack, modifier = Modifier.fillMaxWidth()) { Text("Back") }
    }
}

@Composable
fun MyDutyScreen(uid: String, onBack: () -> Unit) {
    val db = remember { FirebaseFirestore.getInstance() }
    val today = remember { SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()) }
    var duties by remember { mutableStateOf<List<RosterEntry>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var status by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        db.collection("roster").whereEqualTo("userId", uid).get()
            .addOnSuccessListener { snap ->
                duties = snap.documents.map { parseRoster(it) }
                    .filter { it.date >= today }
                    .sortedBy { it.date }
                loading = false
            }
            .addOnFailureListener {
                status = "Error: ${it.message}"
                loading = false
            }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text("My Duty Roster", style = MaterialTheme.typography.headlineMedium)
        Spacer(Modifier.height(4.dp))
        Text("Upcoming duties")
        Spacer(Modifier.height(16.dp))

        if (loading) CircularProgressIndicator()
        if (status.isNotEmpty()) Text(status)
        if (duties.isEmpty() && !loading) Text("No upcoming duties assigned.")

        duties.forEach { d ->
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp)) {
                    Text(d.date, style = MaterialTheme.typography.titleSmall)
                    Text(d.shift)
                }
            }
            Spacer(Modifier.height(8.dp))
        }

        Spacer(Modifier.height(16.dp))
        OutlinedButton(onClick = onBack, modifier = Modifier.fillMaxWidth()) { Text("Back") }
    }
}

@Composable
fun RosterScreen(profile: UserProfile, onBack: () -> Unit) {
    val db = remember { FirebaseFirestore.getInstance() }
    val fmt = remember { SimpleDateFormat("yyyy-MM-dd", Locale.US) }
    val today = remember { fmt.format(Date()) }

    var staff by remember { mutableStateOf<List<StaffItem>>(emptyList()) }
    var selected by remember { mutableStateOf<StaffItem?>(null) }
    var staffMenu by remember { mutableStateOf(false) }
    var shift by remember { mutableStateOf(SHIFTS[0]) }
    var shiftMenu by remember { mutableStateOf(false) }
    var date by remember { mutableStateOf("") }
    var entries by remember { mutableStateOf<List<RosterEntry>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var status by remember { mutableStateOf("") }

    fun loadRoster() {
        db.collection("roster").whereGreaterThanOrEqualTo("date", today).get()
            .addOnSuccessListener { snap ->
                var list = snap.documents.map { parseRoster(it) }
                if (profile.role == "hod") list = list.filter { it.department == profile.department }
                entries = list.sortedWith(compareBy({ it.date }, { it.name }))
                loading = false
            }
            .addOnFailureListener {
                status = "Error: ${it.message}"
                loading = false
            }
    }

    fun loadAll() {
        loading = true
        db.collection("users").get()
            .addOnSuccessListener { snap ->
                var list = snap.documents.map {
                    StaffItem(
                        uid = it.id,
                        name = it.getString("name") ?: "",
                        employeeId = it.getString("employeeId") ?: "",
                        department = it.getString("department") ?: ""
                    )
                }
                if (profile.role == "hod") list = list.filter { it.department == profile.department }
                staff = list.sortedBy { it.name }
                if (selected == null) selected = staff.firstOrNull()
                loadRoster()
            }
            .addOnFailureListener {
                status = "Error: ${it.message}"
                loading = false
            }
    }

    LaunchedEffect(Unit) { loadAll() }

    fun saveDuty(s: StaffItem) {
        val data = hashMapOf(
            "userId" to s.uid,
            "name" to s.name,
            "employeeId" to s.employeeId,
            "department" to s.department,
            "date" to date,
            "shift" to shift,
            "assignedBy" to profile.name
        )
        db.collection("roster").document("${s.uid}_$date").set(data)
            .addOnSuccessListener {
                sendNotification(db, s.uid, "New duty assigned", "$date: $shift")
                status = "Duty assigned to ${s.name}."
                loadRoster()
            }
            .addOnFailureListener {
                status = "Error: ${it.message}"
                loading = false
            }
    }

    fun assign() {
        val s = selected
        if (s == null) { status = "Choose a staff member."; return }
        if (date.isEmpty()) { status = "Choose a date."; return }
        if (date < today) { status = "Date cannot be in the past."; return }

        loading = true
        status = ""
        // Check: approved leave on that date
        db.collection("leaveRequests").whereEqualTo("userId", s.uid).get()
            .addOnSuccessListener { snap ->
                val onLeave = snap.documents.map { parseLeave(it) }.any {
                    it.status == "approved" && date >= it.fromDate && date <= it.toDate
                }
                if (onLeave) {
                    status = "${s.name} is on approved leave on $date."
                    loading = false
                } else {
                    saveDuty(s)
                }
            }
            .addOnFailureListener {
                status = "Error: ${it.message}"
                loading = false
            }
    }

    fun remove(e: RosterEntry) {
        loading = true
        db.collection("roster").document(e.id).delete()
            .addOnSuccessListener {
                sendNotification(
                    db, e.userId, "Duty removed",
                    "Your duty on ${e.date} (${e.shift}) was removed."
                )
                status = "Duty removed."
                loadRoster()
            }
            .addOnFailureListener {
                status = "Error: ${it.message}"
                loading = false
            }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text("Create Roster", style = MaterialTheme.typography.headlineMedium)
        Spacer(Modifier.height(4.dp))
        Text(if (profile.role == "hod") "Department: ${profile.department}" else "All departments")
        Spacer(Modifier.height(16.dp))

        Box(Modifier.fillMaxWidth()) {
            OutlinedButton(onClick = { staffMenu = true }, modifier = Modifier.fillMaxWidth()) {
                Text(selected?.let { "Staff: ${it.name} (${it.employeeId})" } ?: "Choose staff")
            }
            DropdownMenu(expanded = staffMenu, onDismissRequest = { staffMenu = false }) {
                staff.forEach { s ->
                    DropdownMenuItem(
                        text = { Text("${s.name} (${s.employeeId}) • ${s.department}") },
                        onClick = { selected = s; staffMenu = false }
                    )
                }
            }
        }

        Spacer(Modifier.height(8.dp))
        DateButton("Duty date", date, { date = it }, Modifier.fillMaxWidth())

        Spacer(Modifier.height(8.dp))
        Box(Modifier.fillMaxWidth()) {
            OutlinedButton(onClick = { shiftMenu = true }, modifier = Modifier.fillMaxWidth()) {
                Text("Shift: $shift")
            }
            DropdownMenu(expanded = shiftMenu, onDismissRequest = { shiftMenu = false }) {
                SHIFTS.forEach { sh ->
                    DropdownMenuItem(
                        text = { Text(sh) },
                        onClick = { shift = sh; shiftMenu = false }
                    )
                }
            }
        }

        Spacer(Modifier.height(12.dp))
        Button(onClick = { assign() }, enabled = !loading, modifier = Modifier.fillMaxWidth()) {
            Text("Assign Duty")
        }

        if (status.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Text(status)
        }
        if (loading) {
            Spacer(Modifier.height(8.dp))
            CircularProgressIndicator()
        }

        Spacer(Modifier.height(24.dp))
        Text("Upcoming Duties", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(8.dp))
        if (entries.isEmpty() && !loading) Text("No duties assigned yet.")

        entries.forEach { e ->
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp)) {
                    Text("${e.date} • ${e.shift}", style = MaterialTheme.typography.titleSmall)
                    Text("${e.name} (${e.employeeId}) • ${e.department}")
                    Spacer(Modifier.height(4.dp))
                    OutlinedButton(onClick = { remove(e) }, enabled = !loading) { Text("Remove") }
                }
            }
            Spacer(Modifier.height(8.dp))
        }

        Spacer(Modifier.height(16.dp))
        OutlinedButton(onClick = onBack, modifier = Modifier.fillMaxWidth()) { Text("Back") }
    }
}