package com.example.nationalstaffcare

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.CancellationSignal
import android.os.Handler
import android.os.Looper
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.google.firebase.Timestamp
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

val LOCATIONS = listOf("CMC", "NMC", "NNM", "NMT", "NALAM")

data class Premises(val name: String, val lat: Double, val lng: Double, val radius: Double)

fun hasLocationPermission(context: Context): Boolean =
    ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED

@Suppress("DEPRECATION")
fun isMockLocation(loc: Location): Boolean {
    return if (Build.VERSION.SDK_INT >= 31) loc.isMock else loc.isFromMockProvider
}

fun distanceTo(loc: Location, p: Premises): Double {
    val r = FloatArray(1)
    Location.distanceBetween(loc.latitude, loc.longitude, p.lat, p.lng, r)
    return r[0].toDouble()
}

// Gets one fresh location fix (waits up to 20 seconds)
@SuppressLint("MissingPermission")
fun fetchLocation(context: Context, onResult: (Location?) -> Unit) {
    val lm = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
    val provider = when {
        Build.VERSION.SDK_INT >= 31 && lm.isProviderEnabled(LocationManager.FUSED_PROVIDER) ->
            LocationManager.FUSED_PROVIDER
        lm.isProviderEnabled(LocationManager.GPS_PROVIDER) -> LocationManager.GPS_PROVIDER
        lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER) -> LocationManager.NETWORK_PROVIDER
        else -> {
            onResult(null)
            return
        }
    }
    if (ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) !=
        PackageManager.PERMISSION_GRANTED &&
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) !=
        PackageManager.PERMISSION_GRANTED
    ) {
        onResult(null)
        return
    }
    try {
        if (Build.VERSION.SDK_INT >= 30) {
            val cancel = CancellationSignal()
            var done = false
            val handler = Handler(Looper.getMainLooper())
            val timeout = Runnable {
                if (!done) {
                    done = true
                    cancel.cancel()
                    onResult(null)
                }
            }
            handler.postDelayed(timeout, 20000)
            lm.getCurrentLocation(provider, cancel, context.mainExecutor) { loc ->
                if (!done) {
                    done = true
                    handler.removeCallbacks(timeout)
                    onResult(loc)
                }
            }
        } else {
            onResult(lm.getLastKnownLocation(provider))
        }
    } catch (_: SecurityException) {
        onResult(null)
    }
}

@Composable
fun AttendanceScreen(profile: UserProfile, uid: String, onBack: () -> Unit) {
    val context = LocalContext.current
    val db = remember { FirebaseFirestore.getInstance() }
    val today = remember { SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()) }
    val dateLabel = remember { SimpleDateFormat("EEE, dd MMM yyyy", Locale.getDefault()).format(Date()) }
    val timeFmt = remember { SimpleDateFormat("hh:mm a", Locale.getDefault()) }
    val docRef = remember { db.collection("attendance").document("${uid}_$today") }

    var checkIn by remember { mutableStateOf<Date?>(null) }
    var checkOut by remember { mutableStateOf<Date?>(null) }
    var placeName by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(true) }
    var status by remember { mutableStateOf("") }
    var permTick by remember { mutableIntStateOf(0) }

    LaunchedEffect(Unit) {
        docRef.get()
            .addOnSuccessListener { doc ->
                checkIn = doc.getTimestamp("checkIn")?.toDate()
                checkOut = doc.getTimestamp("checkOut")?.toDate()
                placeName = doc.getString("location") ?: ""
                loading = false
            }
            .addOnFailureListener {
                status = "Error: ${it.message}"
                loading = false
            }
    }

    fun startCheckIn() {
        loading = true
        status = "Checking your location..."
        db.collection("locations").get()
            .addOnSuccessListener { snap ->
                val all = snap.documents.mapNotNull { d ->
                    val lat = d.getDouble("lat")
                    val lng = d.getDouble("lng")
                    if (lat == null || lng == null) null
                    else Premises(d.id, lat, lng, d.getDouble("radius") ?: 150.0)
                }
                val allowed = if (profile.location.isNotBlank())
                    all.filter { it.name == profile.location } else all

                if (allowed.isEmpty()) {
                    status = if (profile.location.isBlank())
                        "No premises location is set up yet. Ask admin."
                    else
                        "${profile.location} premises is not set up yet. Ask admin."
                    loading = false
                    return@addOnSuccessListener
                }

                fetchLocation(context) { loc ->
                    if (loc == null) {
                        status = "Could not get your location. Turn ON Location (GPS), move near a window or outdoors, and try again."
                        loading = false
                        return@fetchLocation
                    }
                    if (isMockLocation(loc)) {
                        status = "Fake/mock location detected. Check-in blocked."
                        loading = false
                        return@fetchLocation
                    }
                    val nearest = allowed.minByOrNull { distanceTo(loc, it) }!!
                    val dist = distanceTo(loc, nearest)
                    if (dist > nearest.radius) {
                        status = "You are ${dist.toInt()} m away from ${nearest.name}. " +
                                "Check-in works only within ${nearest.radius.toInt()} m of your workplace."
                        loading = false
                        return@fetchLocation
                    }

                    val now = Date()
                    val data = hashMapOf<String, Any>(
                        "userId" to uid,
                        "name" to profile.name,
                        "employeeId" to profile.employeeId,
                        "department" to profile.department,
                        "date" to today,
                        "checkIn" to Timestamp(now),
                        "location" to nearest.name,
                        "distanceM" to dist.toInt(),
                        "lat" to loc.latitude,
                        "lng" to loc.longitude
                    )
                    docRef.set(data, SetOptions.merge())
                        .addOnSuccessListener {
                            checkIn = now
                            placeName = nearest.name
                            status = "Checked in at ${nearest.name}."
                            loading = false
                        }
                        .addOnFailureListener {
                            status = "Error: ${it.message}"
                            loading = false
                        }
                }
            }
            .addOnFailureListener {
                status = "Error: ${it.message}"
                loading = false
            }
    }

    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        if (result[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            result[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        ) {
            permTick++
        } else {
            status = "Location permission is needed to check in."
        }
    }

    LaunchedEffect(permTick) {
        if (permTick > 0) startCheckIn()
    }

    fun onCheckInClick() {
        if (hasLocationPermission(context)) {
            startCheckIn()
        } else {
            launcher.launch(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                )
            )
        }
    }

    fun doCheckOut() {
        loading = true
        val now = Date()
        docRef.set(hashMapOf("checkOut" to Timestamp(now)), SetOptions.merge())
            .addOnSuccessListener {
                checkOut = now
                status = "Checked out successfully"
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
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text("Attendance", style = MaterialTheme.typography.headlineMedium)
        Spacer(Modifier.height(4.dp))
        Text(dateLabel)
        Text(
            "Your workplace: " + profile.location.ifBlank { "Any premises" },
            style = MaterialTheme.typography.labelLarge
        )
        Spacer(Modifier.height(24.dp))

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                Text("Check In:  ${checkIn?.let { timeFmt.format(it) } ?: "--"}")
                Spacer(Modifier.height(6.dp))
                Text("Check Out: ${checkOut?.let { timeFmt.format(it) } ?: "--"}")
                if (placeName.isNotBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Text("Location: $placeName")
                }
            }
        }

        Spacer(Modifier.height(24.dp))
        Button(
            onClick = { onCheckInClick() },
            enabled = !loading && checkIn == null,
            modifier = Modifier.fillMaxWidth()
        ) { Text("Check In") }

        Spacer(Modifier.height(12.dp))
        Button(
            onClick = { doCheckOut() },
            enabled = !loading && checkIn != null && checkOut == null,
            modifier = Modifier.fillMaxWidth()
        ) { Text("Check Out") }

        if (loading) {
            Spacer(Modifier.height(16.dp))
            CircularProgressIndicator()
        }
        if (status.isNotEmpty()) {
            Spacer(Modifier.height(16.dp))
            Text(status)
        }

        Spacer(Modifier.height(24.dp))
        OutlinedButton(onClick = onBack, modifier = Modifier.fillMaxWidth()) { Text("Back") }
    }
}

@Composable
fun LocationsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val db = remember { FirebaseFirestore.getInstance() }

    var saved by remember { mutableStateOf<Map<String, Premises>>(emptyMap()) }
    var radiusText by remember { mutableStateOf("150") }
    var pending by remember { mutableStateOf<String?>(null) }
    var permTick by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    var status by remember { mutableStateOf("") }

    fun load() {
        loading = true
        db.collection("locations").get()
            .addOnSuccessListener { snap ->
                saved = snap.documents.mapNotNull { d ->
                    val lat = d.getDouble("lat")
                    val lng = d.getDouble("lng")
                    if (lat == null || lng == null) null
                    else Premises(d.id, lat, lng, d.getDouble("radius") ?: 150.0)
                }.associateBy { it.name }
                loading = false
            }
            .addOnFailureListener {
                status = "Error: ${it.message}"
                loading = false
            }
    }

    fun setHere(name: String) {
        val radius = radiusText.toDoubleOrNull()
        if (radius == null || radius < 30 || radius > 100000) {
            status = "Radius must be a number between 30 and 100000 metres."
            return
        }
        loading = true
        status = "Getting your current location for $name..."
        fetchLocation(context) { loc ->
            if (loc == null) {
                status = "Could not get location. Turn ON Location (GPS) and try again."
                loading = false
                return@fetchLocation
            }
            val data = hashMapOf<String, Any>(
                "name" to name,
                "lat" to loc.latitude,
                "lng" to loc.longitude,
                "radius" to radius
            )
            db.collection("locations").document(name).set(data)
                .addOnSuccessListener {
                    status = "$name saved (accuracy about ${loc.accuracy.toInt()} m)."
                    load()
                }
                .addOnFailureListener {
                    status = "Error: ${it.message}"
                    loading = false
                }
        }
    }

    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        if (result[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            result[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        ) permTick++ else status = "Location permission is needed."
    }

    LaunchedEffect(Unit) { load() }
    LaunchedEffect(permTick) {
        if (permTick > 0) pending?.let { setHere(it) }
    }

    fun onSetClick(name: String) {
        pending = name
        if (hasLocationPermission(context)) {
            setHere(name)
        } else {
            launcher.launch(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                )
            )
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text("Premises Locations", style = MaterialTheme.typography.headlineMedium)
        Spacer(Modifier.height(8.dp))
        Text("Stand inside the hospital (near the main entrance or the middle of the building) and tap \"Set to my current location\" for that premises.")
        Spacer(Modifier.height(12.dp))

        OutlinedTextField(
            value = radiusText,
            onValueChange = { radiusText = it },
            label = { Text("Allowed radius in metres (used when you save)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )

        if (loading) {
            Spacer(Modifier.height(8.dp))
            CircularProgressIndicator()
        }
        if (status.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Text(status)
        }

        Spacer(Modifier.height(12.dp))
        LOCATIONS.forEach { name ->
            val p = saved[name]
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp)) {
                    Text(name, style = MaterialTheme.typography.titleMedium)
                    Text(
                        if (p == null) "Not set"
                        else "Set: ${String.format(Locale.US, "%.5f, %.5f", p.lat, p.lng)}  •  radius ${p.radius.toInt()} m"
                    )
                    Spacer(Modifier.height(6.dp))
                    OutlinedButton(onClick = { onSetClick(name) }, enabled = !loading) {
                        Text("Set to my current location")
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
        }

        Spacer(Modifier.height(16.dp))
        OutlinedButton(onClick = onBack, modifier = Modifier.fillMaxWidth()) { Text("Back") }
    }
}