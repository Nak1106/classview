# ClassView — Complete Engineering, Troubleshooting & Testing Guide

**ClassView** is a weekend mini–Class Tools platform built to gain hands-on mastery of Android fundamentals, real-time WebSockets, Device Owner policy enforcement, TypeScript DOM architecture, and multi-layer automated testing.

---

## 1. System Overview & Architecture

ClassView connects a **Student Android App** (`android/`), a **FastAPI WebSocket Relay** (`server/`), and a **TypeScript Teacher Console** (`console/`), verified by a **4-layer test suite** (`unit`, `Robolectric`, `instrumentation`, and `e2e/`).

```text
+----------------------------------+    ws://10.0.2.2:8000/ws/student/s1    +-------------------------+
|  Android Student App (android/)  | -------------------------------------> |                         |
|                                  |  frame (base64 JPEG, ~1 fps), status   |   FastAPI Relay Server  |
|  - MainActivity + StudentVM      | <------------------------------------- |   server/relay.py       |
|  - ClassSocket / ClassConnection |  cmd (lock, unlock, focus_on, _off)    |   (:8000)               |
|  - ScreenShareService (FGS)      |                                        |   students: dict        |
|  - DeviceControls + AdminReceiver|                                        |   teachers: set         |
+----------------------------------+                                        +------------+------------+
                                                                                         ^
                                        ws://localhost:8000/ws/teacher                   |
                                     +---------------------------------------------------+
                                     v
+-------------------------------------------------------------------+
|             TypeScript Teacher Console (console/, :5173)          |
|  - Discriminated union ServerMsg + runtime parser (protocol.ts)   |
|  - Exponential-backoff WebSocket client (socket.ts)               |
|  - Framework-free DOM via createElement + textContent (main.ts)   |
|  - Responsive CSS Grid + offline tile fading (style.css)          |
+-------------------------------------------------------------------+
```

### Wire Protocol
Every message over WebSocket is a JSON object with a `type` field:

| Direction | `type` | Fields | Behavior |
| :--- | :--- | :--- | :--- |
| Student → Teachers | `frame` | `jpeg` (base64), `student` | Quarter-resolution JPEG (`quality = 50`), sent ~once per second |
| Student → Teachers | `status` | `locked`, `focus`, `student` | Sent by the student after processing each command |
| Relay → Teachers | `presence` | `online`, `student` | Broadcast on student connect/drop and replayed to new teachers |
| Teacher → Student | `cmd` | `student`, `cmd` (`lock` \| `unlock` \| `focus_on` \| `focus_off`) | Routed to `students[student]` when connected |

---

## 2. Detailed Component Design

### A. Relay Server (`server/relay.py`)
- **Endpoints:** `/ws/student/{sid}`, `/ws/teacher`, and `GET /health` (`{"status":"ok","students":[...],"teachers":N}`).
- **Server-enforced identity (`handle_student_message`):** Overwrites `msg["student"] = sid` from the WebSocket path so a student client cannot spoof another student's tile.
- **Stale-socket replacement (`register_student` / `unregister_student`):** If `s1` reconnects before the old TCP socket notices a drop, `register_student` stores the new socket in `students[sid]` first and closes the stale socket. In `finally`, `unregister_student` checks `if students.get(sid) is websocket:` before deleting `sid` or sending `online: False`, preventing a closing stale socket from falsely marking the reconnected student offline.
- **Dead-teacher cleanup (`broadcast_to_teachers`):** Iterates over `list(teachers)` (preventing `Set changed size during iteration` across `await`) and discards/closes any teacher socket whose `send_text` raises.
- **Malformed JSON resilience (`parse`):** Returns `None` on `json.JSONDecodeError` or non-object JSON so bad input is ignored without disconnecting the client.
- **Late-joining teacher replay (`teacher_ws`):** Immediately emits `{"type": "presence", "student": sid, "online": True}` for all currently connected students when a teacher connects.

### B. Android Student App (`android/`)
Built with Kotlin, Jetpack Compose, `minSdk = 29`, `compileSdk = 37`, `targetSdk = 37`, and Gradle Version Catalog ([libs.versions.toml](file:///C:/Users/desai/.gemini/antigravity/scratch/classview/android/gradle/libs.versions.toml)).

1. **Pure Kotlin Protocol (`Protocol.kt`):**
   - `Command` (`LOCK`, `UNLOCK`, `FOCUS_ON`, `FOCUS_OFF`), `StudentState(locked, focus)`, `parseCommand`, `StudentState.after`, `statusMessage`, and `frameMessage`.
   - Uses `org.json` + `java.util.Base64` (`minSdk = 29` ≥ API 26), enabling fast JVM unit tests via `testImplementation("org.json:json:...")`.
2. **Resilient WebSocket Layer (`ClassSocket.kt`, `ClassConnection.kt`):**
   - Wraps OkHttp `WebSocket` with `15s` keepalive pings and exponential backoff (`1s → 2s → 4s …`, capped at `30s`).
   - Uses synchronized socket-identity guards (`webSocket === ws`) so stale disconnect callbacks cannot launch duplicate retry timers or flip `connected` to `false` after a newer connection opens.
   - `ClassConnection` shares one `SharedFlow<Command>` and `StateFlow<Boolean>` across both `MainActivity` and `ScreenShareService`.
3. **Foreground Screen Capture (`ScreenShareService.kt`, `network_security_config.xml`):**
   - `MainActivity` launches `MediaProjectionManager.createScreenCaptureIntent()` and calls `ContextCompat.startForegroundService(...)` only after `RESULT_OK` consent arrives (required on Android 14+).
   - `ScreenShareService` enters `startForeground(..., ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)`, registers `MediaProjection.Callback` **before** calling `createVirtualDisplay(...)`, captures quarter-resolution frames via `ImageReader`, throttles to 1 frame/sec, handles `Image` row-stride padding (`toBitmap()`), compresses to JPEG (`quality = 50`), and recycles bitmaps immediately to avoid GC/OOM pressure.
   - `res/xml/network_security_config.xml` permits cleartext `ws://` **only** to `10.0.2.2` (`includeSubdomains="false"`).
4. **Device Owner, Lock Task & Focus Mode (`AdminReceiver.kt`, `DeviceControls.kt`, `StudentViewModel.kt`, `MainActivity.kt`):**
   - `AdminReceiver` (`DeviceAdminReceiver`) declared in `AndroidManifest.xml` with `BIND_DEVICE_ADMIN` and `@xml/device_admin`.
   - `DeviceControls` checks `dpm.isDeviceOwnerApp(packageName)` before calling `setLockTaskPackages(...)` or `setPackagesSuspended(...)` (`com.android.chrome`, `com.google.android.youtube`), failing safely without crashing when not Device Owner.
   - `MainActivity` collects `ClassConnection.commands` inside `lifecycleScope.launch { repeatOnLifecycle(Lifecycle.State.STARTED) }` because `startLockTask()` requires a started foreground `Activity`.
   - **Screen Pinning vs. Lock Task Mode:** Without Device Owner, `startLockTask()` triggers a user-dismissible pinning prompt. With Device Owner + `setLockTaskPackages`, `startLockTask()` locks silently with Home and Recents disabled until `stopLockTask()` runs on `unlock`.

### C. Teacher Console (`console/`)
- **Type design (`src/protocol.ts`):** `ServerMsg` is a discriminated union (`FrameMsg | StatusMsg | PresenceMsg`) narrowed exhaustively via `switch (msg.type)` + `assertNever`. `parseServerMsg` validates untrusted JSON at runtime before returning a union member.
- **Safe incremental DOM (`src/main.ts`):** Builds elements exclusively with `document.createElement` and `textContent` (zero `innerHTML`, preventing XSS) and caches `TileRefs` in a `Map` so 1-fps frames update `img.src`, `badge.textContent`, `.offline`, and button `disabled` states without recreating DOM nodes.
- **Reconnect & layout (`src/socket.ts`, `src/style.css`):** Exponential backoff (`1s → 30s`), responsive CSS Grid (`repeat(auto-fill, minmax(290px, 1fr))`), and `.student-tile.offline { opacity: 0.45; }`.

---

## 3. Problems Faced & How We Solved Them

| # | Problem Observed | Root Cause | Solution & Verification |
| :--- | :--- | :--- | :--- |
| 1 | `uvicorn` not found / `WinError 1225` connection refused in `python -m websockets` | Activated wrong `.venv` (`C:\Users\desai\.venv`), hit `/` (`404` since only `/health` and `/ws/*` exist), and stopped `uvicorn` before running client commands in the same terminal | Ran `uvicorn relay:app --host 0.0.0.0 --port 8000 --reload` from `server\.venv` in Terminal 1 and WebSocket clients in separate terminals |
| 2 | Gradle & Node CLI lookups failed in terminal | Android Studio saved outside `classview/android/` initially; `JAVA_HOME` and `C:\Program Files\nodejs` were absent from default `PATH` | Placed the project in `classview/android/`, set `JAVA_HOME` to `C:\Program Files\Android\Android Studio\jbr`, and installed Node.js LTS (`C:\Program Files\nodejs`) |
| 3 | App stuck on `Reconnecting...` (`SocketTimeoutException` to `10.0.2.2:8000`) — looked like Windows Firewall | **Android 17 (`targetSdk = 37`) Local Network Protection:** `adb shell toybox nc` reached `10.0.2.2:8000` (`200 OK`), while `adb shell appops get com.example.classview` showed `ACCESS_LOCAL_NETWORK: ignore` (`rejectTime`) | Declared `<uses-permission android:name="android.permission.ACCESS_LOCAL_NETWORK" />` in `AndroidManifest.xml` and requested it at runtime in `MainActivity.kt` before `ClassConnection.start()` |
| 4 | Broad cleartext networking in initial prototype | `android:usesCleartextTraffic="true"` allows cleartext to any host | Replaced with `@xml/network_security_config` permitting cleartext `ws://` only for `10.0.2.2` |
| 5 | All 5 Compose instrumentation tests crashed with `NoSuchMethodException: android.hardware.input.InputManager.getInstance []` | Starter template's `espresso-core:3.5.1` (and `3.6.1`) reflects on `InputManager.getInstance()`, removed in Android 17 (API 37) | Upgraded `espressoCore` to `3.7.0` and `junitVersion` to `1.3.0` in `gradle/libs.versions.toml` and added `androidTestImplementation(libs.androidx.test.core)` |
| 6 | Gradle logged `Failure [DELETE_FAILED_DEVICE_POLICY_MANAGER]` after `connectedDebugAndroidTest` | Android prevents uninstalling an active Device Owner package (`com.example.classview`) during test cleanup | Expected behavior once Device Owner is active; tests themselves executed and passed `6/6` |
| 7 | E2E lock roundtrip could fail on streaming frames; bad JSON could drop sockets | 1-fps `frame` and `presence` messages interleave with `status` replies on `/ws/teacher`; raw `json.loads` throws on malformed text | Filtered messages by `type == "status" and student == "s1"` within a 5s deadline in `e2e/test_lock_roundtrip.py`, and guarded both relay loops with `parse()` |
| 8 | Git push auth error & email typo (`@sjsu,edu`) | Stale Windows Credential Manager token and comma typo in email | Fixed email to `nakshatrasachindesai@sjsu.edu`, added root `.gitignore`, authenticated GCM, and pushed to `Nak1106/classview` |

---

## 4. Testing Strategy & Verified Results

### Why Four Layers?
- **Unit (JUnit / JVM):** Catches protocol parsing, malformed JSON, state machine, and backoff math bugs in milliseconds—cannot catch Android manifest or UI issues.
- **Deviceless (Robolectric):** Catches manifest declarations (`BIND_DEVICE_ADMIN`, `mediaProjection`) and `DevicePolicyManager` misuse via `ShadowDevicePolicyManager` without booting an emulator—cannot catch real OS runtime incompatibilities (like Espresso on API 37 or `ACCESS_LOCAL_NETWORK`).
- **Instrumentation (Emulator):** Catches real Compose layout, state visibility, click handlers, and API 37 runtime bugs—uses isolated state, so it does not verify real WebSocket networking.
- **End-to-End (Relay + Emulator + Python):** Proves the full teacher → relay → emulator → relay → teacher loop works over real WebSockets within 5 seconds.

### Observed Results (2026-12-12)

| Layer | Suite | Command | Result | Duration |
| :--- | :--- | :--- | :--- | :--- |
| **Relay Server** | `server/test_relay.py` | `.\.venv\Scripts\python.exe -m unittest test_relay.py -v` | **4 / 4 passed** | `0.348s` |
| **Teacher Console** | `console/` | `npm run build` (`tsc --noEmit && vite build`) | **0 errors** (`6` modules) | `127ms` |
| **Layer 1: Unit (JVM)** | `ExampleUnitTest`, `ProtocolTest`, `StudentViewModelTest` | `.\gradlew.bat testDebugUnitTest --rerun-tasks` | **8 / 8 passed** | `0.038s` |
| **Layer 2: Robolectric** | `DeviceControlsTest`, `ScreenShareServiceTest` | `.\gradlew.bat testDebugUnitTest --rerun-tasks` | **6 / 6 passed** | `6.260s` |
| **Layer 3: Instrumentation** | `ExampleInstrumentedTest`, `StudentContentTest` | `.\gradlew.bat connectedDebugAndroidTest` | **6 / 6 passed** | `14.321s` |
| **Layer 4: End-to-End** | `e2e/test_lock_roundtrip.py` | `.\server\.venv\Scripts\python.exe e2e\test_lock_roundtrip.py` | **2 / 2 passed** (`< 5.0s`) | `~2.2s` |

### Test Case Inventory
- **Relay (`server/test_relay.py`):** `test_dead_teacher_socket_is_dropped_on_broadcast`, `test_full_protocol_and_server_sets_student_id`, `test_malformed_messages_are_ignored_without_disconnecting`, `test_reconnect_replaces_stale_socket_without_false_offline`.
- **Unit (`android/app/src/test`):** `addition_isCorrect`, `parseCommand_parsesAllValidCommands`, `parseCommand_ignoresBadInputAndUnknownCommands`, `studentState_afterTransitionsLockedAndFocusIndependently`, `statusMessage_serializesExpectedJson`, `frameMessage_encodesJpegAsBase64`, `classSocket_backoffDoublesAndCapsAtThirtySeconds`, `onCommand_updatesLockedAndFocusState`.
- **Robolectric (`android/app/src/test`):** `manifestRegistersAdminReceiverWithBindDeviceAdminPermission`, `nonDeviceOwnerFailsSafelyWithoutCrashing`, `deviceOwnerAllowsLockTaskAndSuspendsDistractingPackages`, `serviceManifestDeclaresMediaProjectionForegroundType`, `startWithoutConsentDataStopsServiceSafely`, `bitmapToJpegProducesValidJpegBytes`.
- **Instrumentation (`android/app/src/androidTest`):** `useAppContext`, `offlineShowsReconnecting_andOnlineShowsConnected`, `lockAndFocusBannersAppearWhenActive_andHideWhenInactive`, `unlockedAndUnfocusedHidesStateBanners`, `shareAndStopButtonsTriggerCallbacks`, `sharingStateShowsStopSharingButton`.
- **End-to-End (`e2e/test_lock_roundtrip.py`):** Sends `lock` and `unlock` for `s1` via `ws://localhost:8000/ws/teacher` and asserts `status` replies (`locked: True` and `locked: False`) arrive within 5 seconds.

---

## 5. Useful Operations Cheatsheet

```powershell
# Start Relay Server (Terminal 1)
cd C:\Users\desai\.gemini\antigravity\scratch\classview\server
.\.venv\Scripts\Activate.ps1
uvicorn relay:app --host 0.0.0.0 --port 8000 --reload

# Start Teacher Console (Terminal 2)
cd C:\Users\desai\.gemini\antigravity\scratch\classview\console
npm run dev

# Provision Device Owner on account-free emulator
adb shell dpm set-device-owner com.example.classview/.AdminReceiver
```
