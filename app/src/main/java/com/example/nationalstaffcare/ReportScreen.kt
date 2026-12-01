package com.example.nationalstaffcare

import android.content.Intent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.google.firebase.firestore.FirebaseFirestore
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

fun sendNotification(db: FirebaseFirestore, userId: String, title: String, message: String) {
    val data = hashMapOf(
        "userId" to userId,
        "title" to title,
        "message" to message,
        "read" to false,
        "createdAt" to System.currentTimeMillis()
    )
    db.collection("notifications").add(data)
}

data class AttRow(
    val userId: String,
    val name: String,
    val employeeId: String,
    val department: String,
    val date: String,
    val checkIn: Date?,
    val checkOut: Date?
) {
    val hours: Double
        get() = if (checkIn != null && checkOut != null)
            (checkOut.time - checkIn.time) / 3600000.0 else 0.0
}

@Composable
fun ReportScreen(profile: UserProfile, uid: String, onBack: () -> Unit) {
    val context = LocalContext.current
    val db = remember { FirebaseFirestore.getInstance() }
    val fmt = remember { SimpleDateFormat("yyyy-MM-dd", Locale.US) }
    val timeFmt = remember { SimpleDateFormat("hh:mm a", Locale.getDefault()) }

    val firstOfMonth = remember {
        val c = Calendar.getInstance(); c.set(Calendar.DAY_OF_MONTH, 1); fmt.format(c.time)
    }
    var fromDate by remember { mutableStateOf(firstOfMonth) }
    var toDate by remember { mutableStateOf(fmt.format(Date())) }
    var rows by remember { mutableStateOf<List<AttRow>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }

    fun load() {
        if (fromDate > toDate) { status = "From date is after To date."; return }
        loading = true
        status = ""
        db.collection("attendance")
            .whereGreaterThanOrEqualTo("date", fromDate)
            .whereLessThanOrEqualTo("date", toDate)
            .get()
            .addOnSuccessListener { snap ->
                var list = snap.documents.map {
                    AttRow(
                        userId = it.getString("userId") ?: "",
                        name = it.getString("name") ?: "",
                        employeeId = it.getString("employeeId") ?: "",
                        department = it.getString("department") ?: "",
                        date = it.getString("date") ?: "",
                        checkIn = it.getTimestamp("checkIn")?.toDate(),
                        checkOut = it.getTimestamp("checkOut")?.toDate()
                    )
                }
                list = when (profile.role) {
                    "admin" -> list
                    "hod" -> list.filter { it.department == profile.department }
                    else -> list.filter { it.userId == uid }
                }
                rows = list.sortedWith(compareByDescending<AttRow> { it.date }.thenBy { it.name })
                loading = false
                if (rows.isEmpty()) status = "No attendance records in this range."
            }
            .addOnFailureListener {
                status = "Error: ${it.message}"
                loading = false
            }
    }

    LaunchedEffect(Unit) { load() }

    fun shareCsv() {
        val sb = StringBuilder("Date,Employee ID,Name,Department,Check In,Check Out,Hours\n")
        rows.forEach {
            sb.append(
                "${it.date},${it.employeeId},${it.name},${it.department}," +
                        "${it.checkIn?.let { t -> timeFmt.format(t) } ?: ""}," +
                        "${it.checkOut?.let { t -> timeFmt.format(t) } ?: ""}," +
                        "${String.format(Locale.US, "%.1f", it.hours)}\n"
            )
        }
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "Attendance report $fromDate to $toDate")
            putExtra(Intent.EXTRA_TEXT, sb.toString())
        }
        context.startActivity(Intent.createChooser(intent, "Share report"))
    }

    val summary = rows.groupBy { it.userId }.map { (_, list) ->
        Triple(list.first().name + " (" + list.first().employeeId + ")", list.size, list.sumOf { it.hours })
    }.sortedBy { it.first }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text("Attendance Report", style = MaterialTheme.typography.headlineMedium)
        Spacer(Modifier.height(4.dp))
        Text(
            when (profile.role) {
                "admin" -> "All departments"
                "hod" -> "Department: ${profile.department}"
                else -> "My attendance"
            }
        )
        Spacer(Modifier.height(16.dp))

        DateButton("From", fromDate, { fromDate = it }, Modifier.fillMaxWidth())
        Spacer(Modifier.height(8.dp))
        DateButton("To", toDate, { toDate = it }, Modifier.fillMaxWidth())
        Spacer(Modifier.height(8.dp))
        Button(onClick = { load() }, enabled = !loading, modifier = Modifier.fillMaxWidth()) {
            Text("Show Report")
        }

        if (loading) { Spacer(Modifier.height(8.dp)); CircularProgressIndicator() }
        if (status.isNotEmpty()) { Spacer(Modifier.height(8.dp)); Text(status) }

        if (rows.isNotEmpty()) {
            Spacer(Modifier.height(16.dp))
            Text("Summary", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(8.dp))
            summary.forEach { (label, days, hrs) ->
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp)) {
                        Text(label, style = MaterialTheme.typography.titleSmall)
                        Text("Days present: $days  •  Total hours: ${String.format(Locale.US, "%.1f", hrs)}")
                    }
                }
                Spacer(Modifier.height(6.dp))
            }

            Spacer(Modifier.height(16.dp))
            Text("Daily records (${rows.size})", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(8.dp))
            rows.forEach {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp)) {
                        Text("${it.date} • ${it.name} (${it.employeeId})", style = MaterialTheme.typography.titleSmall)
                        Text(it.department)
                        Text(
                            "In: ${it.checkIn?.let { t -> timeFmt.format(t) } ?: "--"}   " +
                                    "Out: ${it.checkOut?.let { t -> timeFmt.format(t) } ?: "--"}   " +
                                    "Hours: ${String.format(Locale.US, "%.1f", it.hours)}"
                        )
                        if (it.checkIn != null && it.checkOut == null) Text("No check-out recorded")
                    }
                }
                Spacer(Modifier.height(6.dp))
            }

            Spacer(Modifier.height(12.dp))
            OutlinedButton(onClick = { shareCsv() }, modifier = Modifier.fillMaxWidth()) {
                Text("Share Report (CSV)")
            }
        }

        Spacer(Modifier.height(16.dp))
        OutlinedButton(onClick = onBack, modifier = Modifier.fillMaxWidth()) { Text("Back") }
    }
}

@Composable
fun NotificationsScreen(uid: String, onBack: () -> Unit) {
    val db = remember { FirebaseFirestore.getInstance() }
    val fmt = remember { SimpleDateFormat("dd MMM, hh:mm a", Locale.getDefault()) }

    data class Note(val id: String, val title: String, val message: String, val time: Long, val read: Boolean)

    var notes by remember { mutableStateOf<List<Note>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var status by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        db.collection("notifications").whereEqualTo("userId", uid).get()
            .addOnSuccessListener { snap ->
                notes = snap.documents.map {
                    Note(
                        it.id,
                        it.getString("title") ?: "",
                        it.getString("message") ?: "",
                        it.getLong("createdAt") ?: 0L,
                        it.getBoolean("read") ?: false
                    )
                }.sortedByDescending { it.time }
                loading = false
                // mark all as read
                snap.documents.filter { it.getBoolean("read") != true }.forEach {
                    db.collection("notifications").document(it.id).update("read", true)
                }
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
        Text("Notifications", style = MaterialTheme.typography.headlineMedium)
        Spacer(Modifier.height(16.dp))
        if (loading) CircularProgressIndicator()
        if (status.isNotEmpty()) Text(status)
        if (notes.isEmpty() && !loading) Text("No notifications yet.")

        notes.forEach { n ->
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp)) {
                    Text(
                        (if (!n.read) "● " else "") + n.title,
                        style = MaterialTheme.typography.titleSmall
                    )
                    Text(n.message)
                    Text(fmt.format(Date(n.time)), style = MaterialTheme.typography.labelSmall)
                }
            }
            Spacer(Modifier.height(8.dp))
        }

        Spacer(Modifier.height(16.dp))
        OutlinedButton(onClick = onBack, modifier = Modifier.fillMaxWidth()) { Text("Back") }
    }
}