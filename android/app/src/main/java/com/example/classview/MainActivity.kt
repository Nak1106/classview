package com.example.classview

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.classview.ui.theme.ClassViewTheme

class MainActivity : ComponentActivity() {
    private var localNetworkAllowed by mutableStateOf(false)

    private val requestPermissions = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        updateLocalNetworkAndConnect()
    }

    private val requestScreenCapture = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val data = result.data
        if (result.resultCode == RESULT_OK && data != null) {
            val intent = Intent(this, ScreenShareService::class.java).apply {
                putExtra(ScreenShareService.EXTRA_CODE, result.resultCode)
                putExtra(ScreenShareService.EXTRA_DATA, data)
            }
            ContextCompat.startForegroundService(this, intent)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ensurePermissionsAndConnect()
        enableEdgeToEdge()
        setContent {
            ClassViewTheme {
                val connected by ClassConnection.connected.collectAsStateWithLifecycle()
                val sharing by ScreenShareService.isSharing.collectAsStateWithLifecycle()
                var studentState by remember { mutableStateOf(StudentState()) }

                LaunchedEffect(Unit) {
                    ClassConnection.commands.collect { cmd ->
                        studentState = studentState.after(cmd)
                        ClassConnection.send(statusMessage(studentState))
                    }
                }

                Scaffold(modifier = Modifier.fillMaxSize()) { innerPadding ->
                    StudentStatusScreen(
                        studentId = STUDENT_ID,
                        connected = connected,
                        sharing = sharing,
                        localNetworkAllowed = localNetworkAllowed,
                        state = studentState,
                        onGrantLocalNetwork = { ensurePermissionsAndConnect() },
                        onStartShare = { launchScreenCapturePrompt() },
                        onStopShare = { stopService(Intent(this, ScreenShareService::class.java)) },
                        modifier = Modifier.padding(innerPadding),
                    )
                }
            }
        }
    }

    private fun ensurePermissionsAndConnect() {
        updateLocalNetworkAndConnect()
        val missing = buildList {
            if (Build.VERSION.SDK_INT >= 37 && !isGranted(Manifest.permission.ACCESS_LOCAL_NETWORK)) {
                add(Manifest.permission.ACCESS_LOCAL_NETWORK)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                !isGranted(Manifest.permission.POST_NOTIFICATIONS)
            ) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        if (missing.isNotEmpty()) {
            requestPermissions.launch(missing.toTypedArray())
        }
    }

    private fun updateLocalNetworkAndConnect() {
        val granted = Build.VERSION.SDK_INT < 37 || isGranted(Manifest.permission.ACCESS_LOCAL_NETWORK)
        localNetworkAllowed = granted
        if (granted) {
            ClassConnection.start(STUDENT_ID)
        }
    }

    private fun isGranted(permission: String): Boolean =
        ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED

    private fun launchScreenCapturePrompt() {
        val mpm = getSystemService(MediaProjectionManager::class.java)
        requestScreenCapture.launch(mpm.createScreenCaptureIntent())
    }

    companion object {
        private const val STUDENT_ID = "s1"
    }
}

@Composable
fun StudentStatusScreen(
    studentId: String,
    connected: Boolean,
    sharing: Boolean,
    localNetworkAllowed: Boolean,
    state: StudentState,
    onGrantLocalNetwork: () -> Unit = {},
    onStartShare: () -> Unit = {},
    onStopShare: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = "ClassView Student ($studentId)",
            style = MaterialTheme.typography.headlineSmall,
        )
        Text(
            text = if (connected) "Relay: Connected" else "Relay: Reconnecting...",
            style = MaterialTheme.typography.bodyLarge,
        )
        Text(
            text = if (sharing) "Screen Share: Streaming" else "Screen Share: Off",
            style = MaterialTheme.typography.bodyMedium,
        )
        if (!localNetworkAllowed) {
            Text(
                text = "Local network permission required for 10.0.2.2",
                style = MaterialTheme.typography.bodyMedium,
            )
            Button(onClick = onGrantLocalNetwork) {
                Text("Allow Local Network")
            }
        }
        if (sharing) {
            OutlinedButton(onClick = onStopShare) {
                Text("Stop Sharing")
            }
        } else {
            Button(onClick = onStartShare) {
                Text("Share Screen")
            }
        }
        Text(
            text = "Exam Lock: ${if (state.locked) "ON" else "OFF"} | Focus: ${if (state.focus) "ON" else "OFF"}",
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

@Preview(showBackground = true)
@Composable
fun StudentStatusPreview() {
    ClassViewTheme {
        StudentStatusScreen(
            studentId = "s1",
            connected = true,
            sharing = true,
            localNetworkAllowed = true,
            state = StudentState(locked = false, focus = true),
        )
    }
}