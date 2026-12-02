# National StaffCare

An Android app for managing medical staff attendance, leave, duty rosters and announcements across hospital premises (CMC, NMC, NNM, NMT, NALAM).

Powered by Habibz.

## Features

**For all staff**
- Login with Employee ID and password
- **Attendance:** check-in works only within a set radius of the staff member's workplace (GPS geofence, mock locations blocked); check-out any time
- **Leave:** apply (Casual, Sick, Earned, Maternity, Compensatory Off) and track status
- **My Duty Roster:** upcoming duties
- **My Dashboard:** profile, today's status, monthly hours, leave taken, upcoming duties
- **Notifications** in the app and as phone notifications:
  - duty reminder (1 hour before the shift) and "duty tomorrow"
  - check-in and check-out reminders
  - leave approved / rejected
  - duty assigned / removed
  - announcements
- **Attendance report** by date range, with CSV share

**For HODs (own department)**
- Approve or reject leave requests, with alerts when a new request arrives
- Create and remove duty rosters (blocked when the person is on approved leave)
- Send announcements to the department
- View staff dashboards

**For Admins**
- Everything above, across all departments
- **Manage Staff:** create accounts, set department, role and workplace
- **Set Premises Locations:** save the GPS point and allowed radius for each campus
- Send announcements to everyone, one workplace or one department

## Shifts
- Day: 8:30 AM - 5:30 PM
- Evening: 5:30 PM - 10:00 PM

## Tech stack
- Kotlin, Jetpack Compose (Material 3)
- Firebase Authentication (Employee ID is mapped to `<id>@nationalstaffcare.app`)
- Cloud Firestore
- WorkManager (background reminders)
- Android LocationManager (geofence check)

## Firestore collections
| Collection | Purpose |
|---|---|
| `users` | Staff profile: name, employeeId, department, role, designation, location |
| `attendance` | One record per person per day (check-in/out, location, distance) |
| `leaveRequests` | Leave applications and decisions |
| `roster` | Duty assignments (document ID is `uid_date`) |
| `notifications` | Per-user alerts and announcements |
| `announcements` | History of sent announcements |
| `locations` | Premises coordinates and radius |

## Project structure
```
app/src/main/java/com/example/nationalstaffcare/
 ├─ MainActivity.kt      App root, login, home, leave, roster, announcements, reminders
 ├─ GeoAttendance.kt     Geofenced attendance and premises setup
 ├─ DashboardScreen.kt   Staff dashboard
 ├─ StaffScreen.kt       Staff management (admin)
 └─ ReportScreen.kt      Attendance report and notification helpers
```

## Setup
1. Clone the repository and open it in Android Studio.
2. Create a Firebase project and register an Android app with package name `com.example.nationalstaffcare`.
3. Download `google-services.json` and place it in the `app/` folder.
4. In Firebase, enable **Email/Password** sign-in and create a **Firestore** database.
5. Create the first admin:
   - In Authentication, add a user with email `admin001@nationalstaffcare.app` and a password.
   - In Firestore, create `users/<that user's UID>` with fields `name`, `employeeId`, `department`, `role` (set to `admin`).
6. Run the app. As admin, open **Set Premises Locations** on site and save each campus, then add staff in **Manage Staff**.

## Notes
- **Reminders** run through WorkManager about every 15 minutes. Android may delay them to save battery. On some phones (for example vivo, Xiaomi, Oppo), enable Autostart and set battery to Unrestricted for the app.
- **Indoor GPS** can be off by 30-80 m, so keep the premises radius at about 100 m or more.
- **Never commit** keystore files (`*.jks`) or share `google-services.json` in a public repository.
- **Firestore rules:** write role-based security rules before using real staff data.

## Roadmap
- Role-based Firestore security rules
- Leave balances and minimum staff per shift
- Late and early-exit flags
- Instant push notifications (Firebase Cloud Messaging)
- Change password and deactivate staff

## Author
Built by Habibz.
