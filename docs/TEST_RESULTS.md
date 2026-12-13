# ClassView Test Matrix & Observed Results

Recorded on **2026-12-12** across the relay server, TypeScript console, Android emulator (`Medium_Phone_API_37.0`, API 37), and end-to-end harness.

## Summary

| Layer | Suite | Target / Environment | Result | Duration |
| :--- | :--- | :--- | :--- | :--- |
| Relay Server | `server/test_relay.py` | Python `unittest` + Uvicorn/WebSockets | **4 / 4 passed** | `0.348s` |
| Teacher Console | `console/` (`npm run build`) | `tsc --noEmit && vite build` | **0 errors** (`6` modules) | `127ms` |
| Layer 1: Unit (JVM) | `ExampleUnitTest`, `ProtocolTest`, `StudentViewModelTest` | Laptop JVM (`org.json:json`) | **8 / 8 passed** | `0.038s` |
| Layer 2: Robolectric | `DeviceControlsTest`, `ScreenShareServiceTest` | Laptop JVM + Robolectric 4.18 (SDK 36) | **6 / 6 passed** | `6.260s` |
| Layer 3: Instrumentation | `ExampleInstrumentedTest`, `StudentContentTest` | `emulator-5554` (API 37, Compose UI + Espresso 3.7.0) | **6 / 6 passed** | `14.321s` |
| Layer 4: End-to-End | `e2e/test_lock_roundtrip.py` | Relay `:8000` + `emulator-5554` | **2 / 2 roundtrips passed** | `< 5.0s` each |

---

## Detailed Results

### 1. Relay Server (`server/test_relay.py`)
Command:
```powershell
cd C:\Users\desai\.gemini\antigravity\scratch\classview\server
.\.venv\Scripts\python.exe -m unittest test_relay.py -v
```
Cases (`4` passed, `0` failed):
- `test_dead_teacher_socket_is_dropped_on_broadcast` — `ok`
- `test_full_protocol_and_server_sets_student_id` — `ok`
- `test_malformed_messages_are_ignored_without_disconnecting` — `ok`
- `test_reconnect_replaces_stale_socket_without_false_offline` — `ok`

### 2. Teacher Console (`console/`)
Command:
```powershell
cd C:\Users\desai\.gemini\antigravity\scratch\classview\console
npm run build
```
Output: `tsc --noEmit && vite build` transformed `6` modules (`dist/index.html`, CSS, JS) in `127ms` with `0` errors.

### 3. Android Layers 1–3 (`android/`)
Command:
```powershell
$env:JAVA_HOME = "C:\Program Files\Android\Android Studio\jbr"
cd C:\Users\desai\.gemini\antigravity\scratch\classview\android
.\gradlew.bat testDebugUnitTest --rerun-tasks connectedDebugAndroidTest
```

- **Layer 1 — Unit (JVM):**
  - `ExampleUnitTest` (`1/1`, `0.001s`): `addition_isCorrect`
  - `ProtocolTest` (`6/6`, `0.024s`): `parseCommand_parsesAllValidCommands`, `parseCommand_ignoresBadInputAndUnknownCommands`, `studentState_afterTransitionsLockedAndFocusIndependently`, `statusMessage_serializesExpectedJson`, `frameMessage_encodesJpegAsBase64`, `classSocket_backoffDoublesAndCapsAtThirtySeconds`
  - `StudentViewModelTest` (`1/1`, `0.013s`): `onCommand_updatesLockedAndFocusState`
- **Layer 2 — Deviceless (Robolectric):**
  - `DeviceControlsTest` (`3/3`, `5.711s`): `manifestRegistersAdminReceiverWithBindDeviceAdminPermission`, `nonDeviceOwnerFailsSafelyWithoutCrashing`, `deviceOwnerAllowsLockTaskAndSuspendsDistractingPackages`
  - `ScreenShareServiceTest` (`3/3`, `0.549s`): `serviceManifestDeclaresMediaProjectionForegroundType`, `startWithoutConsentDataStopsServiceSafely`, `bitmapToJpegProducesValidJpegBytes`
- **Layer 3 — Instrumentation (`Medium_Phone_API_37.0` / `emulator-5554`):**
  - `ExampleInstrumentedTest` (`1/1`, `0.002s`): `useAppContext`
  - `StudentContentTest` (`5/5`, `14.319s`): `offlineShowsReconnecting_andOnlineShowsConnected`, `lockAndFocusBannersAppearWhenActive_andHideWhenInactive`, `unlockedAndUnfocusedHidesStateBanners`, `shareAndStopButtonsTriggerCallbacks`, `sharingStateShowsStopSharingButton`

### 4. End-to-End (`e2e/test_lock_roundtrip.py`)
Command (with relay running on `:8000` and `MainActivity` active on `emulator-5554`):
```powershell
C:\Users\desai\.gemini\antigravity\scratch\classview\server\.venv\Scripts\python.exe `
  C:\Users\desai\.gemini\antigravity\scratch\classview\e2e\test_lock_roundtrip.py
```
Output:
```text
PASS lock   -> {'type': 'status', 'locked': True, 'focus': False, 'student': 's1'}
PASS unlock -> {'type': 'status', 'locked': False, 'focus': False, 'student': 's1'}
```

---

## Real Android 17 (API 37) Gotchas Caught by Testing
1. **`ACCESS_LOCAL_NETWORK` (`targetSdk = 37`):** Android 17 blocks private/local IP connections (including `10.0.2.2`) unless `android.permission.ACCESS_LOCAL_NETWORK` is declared in `AndroidManifest.xml` and granted at runtime. Caught via `adb shell appops get com.example.classview` during live testing.
2. **Espresso `3.5.1` crash on API 37:** Template `espresso-core:3.5.1` threw `NoSuchMethodException: android.hardware.input.InputManager.getInstance []` during `StudentContentTest`. Upgrading `espressoCore` to `3.7.0` and `junitVersion` to `1.3.0` resolved it cleanly.
3. **Post-test uninstall notice when Device Owner is active:** `connectedDebugAndroidTest` logs `DELETE_FAILED_DEVICE_POLICY_MANAGER` during cleanup because `com.example.classview` is provisioned as Device Owner on the emulator (expected behavior; tests themselves pass).
