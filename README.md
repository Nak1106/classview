# ClassView

A mini **Class Tools** system built to learn Android fundamentals end-to-end: a student Android app streams its screen to a TypeScript teacher console through a FastAPI WebSocket relay and obeys remote **Exam Lock** and **Focus Mode** commands.

## Repository Layout

```text
classview/
├── android/               # Student Android app (Kotlin, Jetpack Compose, minSdk 29)
├── server/                # FastAPI WebSocket relay (:8000)
├── console/               # Framework-free TypeScript + Vite teacher console (:5173)
├── e2e/                   # Python end-to-end lock/unlock roundtrip test
└── docs/
    ├── PROJECT_GUIDE.md   # Complete engineering, troubleshooting & testing guide
    ├── DESIGN.md          # Architecture, protocol, and Android trade-offs
    └── TEST_RESULTS.md    # Recorded 4-layer test matrix and API 37 findings
```

## Quick Start

### 1. Relay Server (`server/`)
```powershell
cd server
python -m venv .venv
.\.venv\Scripts\Activate.ps1
pip install -r requirements.txt
uvicorn relay:app --host 0.0.0.0 --port 8000 --reload
```
Health check: `http://localhost:8000/health`

### 2. Teacher Console (`console/`)
```powershell
cd console
npm install
npm run dev
```
Open `http://localhost:5173/` in your browser.

### 3. Student App (`android/`)
1. Open `android/` in Android Studio (or build via CLI) and run on an emulator (e.g., `Medium_Phone_API_37.0` or an account-free `classview-tablet` AVD).
2. Allow **Local Network** access when prompted on Android 17+ (`ACCESS_LOCAL_NETWORK` is required to reach `10.0.2.2:8000`) and notifications.
3. Tap **Share my screen** to grant `MediaProjection` consent and start streaming ~1 fps JPEG frames.

### 4. Enable Device Owner (for Silent Exam Lock & Focus Mode)
The emulator must have **no Google or user accounts** (`adb shell dumpsys account` shows `Accounts: 0`):
```powershell
adb shell dpm set-device-owner com.example.classview/.AdminReceiver
```
- **Before Device Owner:** Clicking **Lock** shows Android's screen-pinning confirmation prompt.
- **After Device Owner:** **Lock** enters Lock Task mode immediately (Home/Recents disabled), and **Focus on** suspends `com.android.chrome` and `com.google.android.youtube` via `DevicePolicyManager.setPackagesSuspended`.

## Running Tests

| Layer | Command | What It Tests |
| :--- | :--- | :--- |
| Relay unit/integration | `cd server; .\.venv\Scripts\python.exe -m unittest test_relay.py -v` | Relay routing, `student` ID enforcement, reconnects, bad JSON, dead teacher cleanup |
| Console typecheck & build | `cd console; npm run build` | `tsc --noEmit` strict union checks + Vite bundle |
| Android JVM + Robolectric | `cd android; .\gradlew.bat testDebugUnitTest` | `ProtocolTest`, `StudentViewModelTest`, `DeviceControlsTest`, `ScreenShareServiceTest` |
| Android Instrumentation | `cd android; .\gradlew.bat connectedDebugAndroidTest` | `StudentContentTest` Compose UI tests on emulator |
| End-to-End | `.\server\.venv\Scripts\python.exe e2e\test_lock_roundtrip.py` | Full teacher → relay → emulator → relay → teacher loop (`< 5s`) |

See [docs/PROJECT_GUIDE.md](docs/PROJECT_GUIDE.md) for the complete consolidated guide (architecture, problems faced, and testing), [docs/TEST_RESULTS.md](docs/TEST_RESULTS.md) for the latest verified run, and [docs/DESIGN.md](docs/DESIGN.md) for the short design doc.
