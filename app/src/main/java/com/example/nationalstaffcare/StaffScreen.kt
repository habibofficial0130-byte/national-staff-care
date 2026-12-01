package com.example.nationalstaffcare

import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore

val DEPARTMENTS = listOf(
    "Administration", "Emergency", "ICU", "OT", "Ward",
    "OPD", "Pharmacy", "Laboratory", "Radiology", "Housekeeping"
)
val ROLES = listOf("staff", "hod", "admin")
val DESIGNATIONS = listOf("Doctor", "Nurse", "Technician", "Support Staff", "Admin Staff")

data class StaffRecord(
    val uid: String,
    val name: String,
    val employeeId: String,
    val department: String,
    val role: String,
    val designation: String,
    val location: String
)

// A second Firebase connection, so creating a user does not sign the admin out
fun secondaryAuth(context: Context): FirebaseAuth {
    val app = try {
        FirebaseApp.getInstance("secondary")
    } catch (e: IllegalStateException) {
        FirebaseApp.initializeApp(context, FirebaseApp.getInstance().options, "secondary")
    }
    return FirebaseAuth.getInstance(app)
}

@Composable
fun StaffScreen(profile: UserProfile, onBack: () -> Unit) {
    val context = LocalContext.current
    val db = remember { FirebaseFirestore.getInstance() }

    var empId by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var department by remember { mutableStateOf(DEPARTMENTS[0]) }
    var role by remember { mutableStateOf(ROLES[0]) }
    var designation by remember { mutableStateOf(DESIGNATIONS[0]) }
    var location by remember { mutableStateOf(LOCATIONS[0]) }
    var deptMenu by remember { mutableStateOf(false) }
    var roleMenu by remember { mutableStateOf(false) }
    var desMenu by remember { mutableStateOf(false) }
    var locMenu by remember { mutableStateOf(false) }
    var cardMenuFor by remember { mutableStateOf<String?>(null) }

    var staff by remember { mutableStateOf<List<StaffRecord>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var status by remember { mutableStateOf("") }

    fun loadStaff() {
        loading = true
        db.collection("users").get()
            .addOnSuccessListener { snap ->
                staff = snap.documents.map {
                    StaffRecord(
                        uid = it.id,
                        name = it.getString("name") ?: "",
                        employeeId = it.getString("employeeId") ?: "",
                        department = it.getString("department") ?: "",
                        role = it.getString("role") ?: "",
                        designation = it.getString("designation") ?: "",
                        location = it.getString("location") ?: ""
                    )
                }.sortedBy { it.name.lowercase() }
                loading = false
            }
            .addOnFailureListener {
                status = "Error: ${it.message}"
                loading = false
            }
    }

    LaunchedEffect(Unit) { loadStaff() }

    fun create() {
        val id = empId.trim().lowercase()
        if (id.isEmpty() || name.isBlank() || password.isEmpty()) {
            status = "Fill Employee ID, name and password."; return
        }
        if (!Regex("^[a-z0-9._-]+$").matches(id)) {
            status = "Employee ID can only have letters, numbers, dot, dash or underscore (no spaces)."; return
        }
        if (password.length < 6) {
            status = "Password must be at least 6 characters."; return
        }

        loading = true
        status = ""
        val secAuth = secondaryAuth(context)
        secAuth.createUserWithEmailAndPassword("$id@nationalstaffcare.app", password)
            .addOnSuccessListener { result ->
                val newUid = result.user!!.uid
                secAuth.signOut()
                val data = hashMapOf(
                    "name" to name.trim(),
                    "employeeId" to id,
                    "department" to department,
                    "role" to role,
                    "designation" to designation,
                    "location" to location,
                    "createdBy" to profile.name
                )
                db.collection("users").document(newUid).set(data)
                    .addOnSuccessListener {
                        status = "Created $id. Give the staff member this ID and password."
                        empId = ""; name = ""; password = ""
                        loadStaff()
                    }
                    .addOnFailureListener {
                        status = "Login created but profile failed: ${it.message}"
                        loading = false
                    }
            }
            .addOnFailureListener {
                status = "Error: ${it.message}"
                loading = false
            }
    }

    fun changeLocation(uid: String, newLoc: String) {
        loading = true
        db.collection("users").document(uid).update("location", newLoc)
            .addOnSuccessListener {
                cardMenuFor = null
                status = "Workplace updated to $newLoc."
                loadStaff()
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
        Text("Manage Staff", style = MaterialTheme.typography.headlineMedium)
        Spacer(Modifier.height(16.dp))

        OutlinedTextField(
            value = empId, onValueChange = { empId = it },
            label = { Text("Employee ID (e.g. nurse101)") },
            singleLine = true, modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = name, onValueChange = { name = it },
            label = { Text("Full name") },
            singleLine = true, modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = password, onValueChange = { password = it },
            label = { Text("Starting password (min 6)") },
            singleLine = true, modifier = Modifier.fillMaxWidth()
        )

        Spacer(Modifier.height(8.dp))
        Box(Modifier.fillMaxWidth()) {
            OutlinedButton(onClick = { desMenu = true }, modifier = Modifier.fillMaxWidth()) {
                Text("Designation: $designation")
            }
            DropdownMenu(expanded = desMenu, onDismissRequest = { desMenu = false }) {
                DESIGNATIONS.forEach { d ->
                    DropdownMenuItem(text = { Text(d) }, onClick = { designation = d; desMenu = false })
                }
            }
        }

        Spacer(Modifier.height(8.dp))
        Box(Modifier.fillMaxWidth()) {
            OutlinedButton(onClick = { deptMenu = true }, modifier = Modifier.fillMaxWidth()) {
                Text("Department: $department")
            }
            DropdownMenu(expanded = deptMenu, onDismissRequest = { deptMenu = false }) {
                DEPARTMENTS.forEach { d ->
                    DropdownMenuItem(text = { Text(d) }, onClick = { department = d; deptMenu = false })
                }
            }
        }

        Spacer(Modifier.height(8.dp))
        Box(Modifier.fillMaxWidth()) {
            OutlinedButton(onClick = { locMenu = true }, modifier = Modifier.fillMaxWidth()) {
                Text("Workplace: $location")
            }
            DropdownMenu(expanded = locMenu, onDismissRequest = { locMenu = false }) {
                LOCATIONS.forEach { l ->
                    DropdownMenuItem(text = { Text(l) }, onClick = { location = l; locMenu = false })
                }
            }
        }

        Spacer(Modifier.height(8.dp))
        Box(Modifier.fillMaxWidth()) {
            OutlinedButton(onClick = { roleMenu = true }, modifier = Modifier.fillMaxWidth()) {
                Text("Role: $role")
            }
            DropdownMenu(expanded = roleMenu, onDismissRequest = { roleMenu = false }) {
                ROLES.forEach { r ->
                    DropdownMenuItem(text = { Text(r) }, onClick = { role = r; roleMenu = false })
                }
            }
        }

        Spacer(Modifier.height(12.dp))
        Button(onClick = { create() }, enabled = !loading, modifier = Modifier.fillMaxWidth()) {
            Text("Create Staff Account")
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
        Text("All Staff (${staff.size})", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(8.dp))

        staff.forEach { s ->
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp)) {
                    Text("${s.name} (${s.employeeId})", style = MaterialTheme.typography.titleSmall)
                    Text(
                        listOf(s.designation, s.department, s.role.uppercase())
                            .filter { it.isNotBlank() }
                            .joinToString(" • ")
                    )
                    Spacer(Modifier.height(4.dp))
                    Box {
                        OutlinedButton(onClick = { cardMenuFor = s.uid }, enabled = !loading) {
                            Text("Workplace: ${s.location.ifBlank { "not set" }}")
                        }
                        DropdownMenu(
                            expanded = cardMenuFor == s.uid,
                            onDismissRequest = { cardMenuFor = null }
                        ) {
                            LOCATIONS.forEach { l ->
                                DropdownMenuItem(
                                    text = { Text(l) },
                                    onClick = { changeLocation(s.uid, l) }
                                )
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
        }

        Spacer(Modifier.height(16.dp))
        OutlinedButton(onClick = onBack, modifier = Modifier.fillMaxWidth()) { Text("Back") }
    }
}