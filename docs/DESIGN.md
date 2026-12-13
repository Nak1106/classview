# ClassView — Short Design Doc

## 1. Architecture

```text
+---------------------------+        ws://10.0.2.2:8000/ws/student/s1        +----------------------+
|   Android Student App     | ---------------------------------------------> |                      |
|                           |   frame (JPEG/base64, ~1 fps), status          |   FastAPI Relay      |
|  - MainActivity + VM      | <--------------------------------------------- |   server/relay.py    |
|  - ScreenShareService     |   cmd (lock, unlock, focus_on, focus_off)      |                      |
|  - DeviceControls (DPM)   |                                                |  students: dict      |
+---------------------------+                                                |  teachers: set       |
                                                                             +----------+-----------+
                                                                                        ^
                                     ws://localhost:8000/ws/teacher                     |
                                  +-----------------------------------------------------+
                                  v
+-----------------------------------------------------------+
|         TypeScript Teacher Console (console/)             |
|  - Discriminated union ServerMsg + safe runtime parser    |
|  - Framework-free DOM (createElement / textContent)       |
|  - Responsive CSS grid + exponential backoff WebSocket    |
+-----------------------------------------------------------+
```

The emulator reaches the laptop's `0.0.0.0:8000` relay via `10.0.2.2:8000`, scoped by `res/xml/network_security_config.xml` so cleartext `ws://` is permitted only for `10.0.2.2`.

---

## 2. Protocol

Every WebSocket frame is a JSON object carrying a `type` field:

| Direction | `type` | Fields | Notes |
| :--- | :--- | :--- | :--- |
| Student → Teachers | `frame` | `jpeg` (base64), `student` | ~1 fps quarter-resolution screen JPEG (`quality = 50`) |
| Student → Teachers | `status` | `locked`, `focus`, `student` | Sent by `MainActivity` after every command |
| Relay → Teachers | `presence` | `online`, `student` | Emitted on student connect/disconnect and replayed on teacher connect |
| Teacher → Student | `cmd` | `student`, `cmd` (`lock` \| `unlock` \| `focus_on` \| `focus_off`) | Routed to `students[student]` if online |

### Relay Safety Invariants (`server/relay.py`)
- **Server-owned identity:** `handle_student_message` overwrites `msg["student"] = sid` from the WebSocket path so a client cannot spoof another student's tile.
- **Stale-socket replacement:** When `sid` reconnects before the prior TCP socket notices it dropped, `register_student` stores the new socket first and closes the old one; `unregister_student` checks `students.get(sid) is websocket` before popping `sid` or sending `online: false`.
- **Resilient parsing & dead teachers:** `parse()` ignores malformed or non-object JSON without dropping connections, and `broadcast_to_teachers` iterates over `list(teachers)` and discards any failing socket.

---

## 3. Android Design Decisions & Gotchas

- **Pure Kotlin protocol & backoff (`Protocol.kt`, `ClassSocket.kt`):**
  Parsing and serialization sit in `Protocol.kt` using `org.json` (`testImplementation("org.json:json:...")` avoids Android's unmocked stub errors on the JVM). `ClassSocket` uses synchronized socket-identity checks (`webSocket === ws`) and exponential backoff (`1s → 2s → 4s …`, capped at `30s`) with `15s` OkHttp pings.
- **Foreground service + `MediaProjection` (`ScreenShareService.kt`):**
  `MainActivity` requests `MediaProjectionManager.createScreenCaptureIntent()` first and starts `ScreenShareService` (`foregroundServiceType="mediaProjection"`) only inside the `RESULT_OK` callback—required on Android 14+. `MediaProjection.Callback` is registered before `createVirtualDisplay()`, and `ImageReader` buffers are throttled to 1 fps, copied with row-stride padding handled, compressed to JPEG, and recycled immediately.
- **Lifecycle-aware policy enforcement (`MainActivity.kt`, `DeviceControls.kt`):**
  `MainActivity` collects `ClassConnection.commands` inside `lifecycleScope.launch { repeatOnLifecycle(Lifecycle.State.STARTED) }` because `startLockTask()` requires a started foreground `Activity`. `DeviceControls` checks `isDeviceOwnerApp()` before calling `setLockTaskPackages` or `setPackagesSuspended`, failing safely without crashing when Device Owner is absent.
- **Android 17 (`targetSdk = 37`) findings:**
  1. `ACCESS_LOCAL_NETWORK` is required at manifest + runtime on API 37+ or the OS silently drops traffic to `10.0.2.2` (`SocketTimeoutException`).
  2. `espresso-core:3.5.1` crashes on API 37 (`NoSuchMethodException: InputManager.getInstance`); `espresso-core:3.7.0` resolves it.

---

## 4. Four-Layer Testing Strategy

1. **JVM Unit (`ProtocolTest`, `StudentViewModelTest`):** Fast millisecond feedback on JSON parsing, malformed inputs, state transitions, and backoff math.
2. **Robolectric (`DeviceControlsTest`, `ScreenShareServiceTest`):** Verifies manifest permissions/metadata and `DevicePolicyManager` behavior with/without Device Owner via `ShadowDevicePolicyManager`.
3. **Instrumentation (`StudentContentTest`):** Verifies real Compose rendering, state banners, and button callbacks on the emulator.
4. **End-to-End (`e2e/test_lock_roundtrip.py`):** Exercises real WebSocket framing, Android 17 networking, relay routing, and `status` replies within 5 seconds.

---

## 5. Weekend-Build Scope & Limitations
- Hardcoded single student ID (`"s1"`) and local relay (`10.0.2.2:8000` / `localhost:8000`) with no TLS or authentication tokens.
- In-memory relay state (`students` / `teachers`); restarting the server relies on client auto-reconnect.
- Focus mode targets a fixed package list (`com.android.chrome`, `com.google.android.youtube`).
