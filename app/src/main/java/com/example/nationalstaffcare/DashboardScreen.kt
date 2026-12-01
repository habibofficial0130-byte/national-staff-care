package com.example.nationalstaffcare

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.google.firebase.firestore.FirebaseFirestore
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun DashboardScreen(profile: UserProfile, uid: String, onBack: () -> Unit) {
    val db = remember { FirebaseFirestore.getInstance() }
    val dateFmt = remember { SimpleDateFormat("yyyy-MM-dd", Locale.US) }
    val timeFmt = remember { SimpleDateFormat("hh:mm a", Locale.getDefault()) }
    val today = remember { dateFmt.format(Date()) }
    val monthStart = remember { today.substring(0, 8) + "01" }
    val year = remember { today.substring(0, 4) }
    val canPick = profile.role == "admin" || profile.role == "hod"

    var people by remember { mutableStateOf<List<StaffItem>>(emptyList()) }
    var pickMenu by remember { mutableStateOf(false) }
    var viewing by remember { mutableStateOf(profile.name) }
    var tProfile by remember { mutableStateOf<UserProfile?>(null) }

    var todayIn by remember { mutableStateOf<Date?>(null) }
    var todayOut by remember { mutableStateOf<Date?>(null) }
    var todayPlace by remember { mutableStateOf("") }
    var daysPresent by remember { mutableIntStateOf(0) }
    var totalHours by remember { mutableDoubleStateOf(0.0) }
    var leaveByType by remember { mutableStateOf<Map<String, Long>>(emptyMap()) }
    var pendingLeaves by remember { mutableIntStateOf(0) }
    var duties by remember { mutableStateOf<List<RosterEntry>>(emptyList()) }
    var unread by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    var status by remember { mutableStateOf("") }

    fun loadFor(id: String) {
        loading = true
        status = ""
        todayIn = null
        todayOut = null
        todayPlace = ""

        db.collection("users").document(id).get()
            .addOnSuccessListener { d ->
                tProfile = d.toObject(UserProfile::class.java)
                loading = false
            }
            .addOnFailureListener {
                status = "Error: ${it.message}"
                loading = false
            }

        db.collection("attendance").whereEqualTo("userId", id).get()
            .addOnSuccessListener { snap ->
                val rows = snap.documents.filter {
                    val dt = it.getString("date") ?: ""
                    dt in monthStart..today
                }
                daysPresent = rows.size
                totalHours = rows.sumOf { d ->
                    val a = d.getTimestamp("checkIn")?.toDate()
                    val b = d.getTimestamp("checkOut")?.toDate()
                    if (a != null && b != null) (b.time - a.time) / 3600000.0 else 0.0
                }
                val t = snap.documents.firstOrNull { it.getString("date") == today }
                todayIn = t?.getTimestamp("checkIn")?.toDate()
                todayOut = t?.getTimestamp("checkOut")?.toDate()
                todayPlace = t?.getString("location") ?: ""
            }

        db.collection("leaveRequests").whereEqualTo("userId", id).get()
            .addOnSuccessListener { snap ->
                val list = snap.documents.map { parseLeave(it) }
                pendingLeaves = list.count { it.status == "pending" }
                leaveByType = list
                    .filter { it.status == "approved" && it.fromDate.startsWith(year) }
                    .groupBy { it.leaveType }
                    .mapValues { (_, v) -> v.sumOf { r -> r.days } }
            }

        db.collection("roster").whereEqualTo("userId", id).get()
            .addOnSuccessListener { snap ->
                duties = snap.documents.map { parseRoster(it) }
                    .filter { it.date >= today }
                    .sortedBy { it.date }
                    .take(5)
            }

        db.collection("notifications").whereEqualTo("userId", id).get()
            .addOnSuccessListener { snap ->
                unread = snap.documents.count { it.getBoolean("read") != true }
            }
    }

    LaunchedEffect(Unit) {
        loadFor(uid)
        if (canPick) {
            db.collection("users").get().addOnSuccessListener { snap ->
                var list = snap.documents.map {
                    StaffItem(
                        uid = it.id,
                        name = it.getString("name") ?: "",
                        employeeId = it.getString("employeeId") ?: "",
                        department = it.getString("department") ?: ""
                    )
                }
                if (profile.role == "hod") list = list.filter { it.department == profile.department }
                people = list.sortedBy { it.name.lowercase() }
            }
        }
    }

    val p = tProfile
    val hoursText = String.format(Locale.US, "%.1f", totalHours)
    val avgText = if (daysPresent > 0) String.format(Locale.US, "%.1f", totalHours / daysPresent) else "0.0"

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text("My Dashboard", style = MaterialTheme.typography.headlineMedium)
        Spacer(Modifier.height(12.dp))

        if (canPick) {
            Box(Modifier.fillMaxWidth()) {
                OutlinedButton(onClick = { pickMenu = true }, modifier = Modifier.fillMaxWidth()) {
                    Text("Viewing: $viewing")
                }
                DropdownMenu(expanded = pickMenu, onDismissRequest = { pickMenu = false }) {
                    DropdownMenuItem(
                        text = { Text("Myself (${profile.name})") },
                        onClick = { viewing = profile.name; pickMenu = false; loadFor(uid) }
                    )
                    people.forEach { s ->
                        DropdownMenuItem(
                            text = { Text("${s.name} (${s.employeeId}) • ${s.department}") },
                            onClick = { viewing = s.name; pickMenu = false; loadFor(s.uid) }
                        )
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
        }

        if (loading) CircularProgressIndicator()
        if (status.isNotEmpty()) Text(status)

        if (p != null) {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp)) {
                    Text(p.name, style = MaterialTheme.typography.titleLarge)
                    Text("ID: ${p.employeeId}")
                    if (p.designation.isNotBlank()) Text("Designation: ${p.designation}")
                    Text("Department: ${p.department}")
                    Text("Workplace: ${p.location.ifBlank { "Not assigned" }}")
                    Text("Role: ${p.role.uppercase()}")
                }
            }
            Spacer(Modifier.height(12.dp))

            Card(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp)) {
                    Text("Today ($today)", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        when {
                            todayIn == null -> "Not checked in yet"
                            todayOut == null -> "Checked in at ${timeFmt.format(todayIn!!)}" +
                                    (if (todayPlace.isNotBlank()) " ($todayPlace)" else "")
                            else -> "In ${timeFmt.format(todayIn!!)}  •  Out ${timeFmt.format(todayOut!!)}"
                        }
                    )
                }
            }
            Spacer(Modifier.height(12.dp))

            Card(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp)) {
                    Text("This month", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(4.dp))
                    Text("Days present: $daysPresent")
                    Text("Total hours: $hoursText")
                    Text("Average hours per day: $avgText")
                }
            }
            Spacer(Modifier.height(12.dp))

            Card(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp)) {
                    Text("Leave in $year", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(4.dp))
                    if (leaveByType.isEmpty()) Text("No approved leave taken")
                    leaveByType.forEach { (type, days) -> Text("$type: $days day(s)") }
                    Text("Pending requests: $pendingLeaves")
                }
            }
            Spacer(Modifier.height(12.dp))

            Card(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp)) {
                    Text("Upcoming duties", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(4.dp))
                    if (duties.isEmpty()) Text("No upcoming duties")
                    duties.forEach { Text("${it.date}  •  ${it.shift}") }
                }
            }
            Spacer(Modifier.height(12.dp))

            Card(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp)) {
                    Text("Unread notifications: $unread")
                }
            }
        }

        Spacer(Modifier.height(16.dp))
        OutlinedButton(onClick = onBack, modifier = Modifier.fillMaxWidth()) { Text("Back") }
    }
}