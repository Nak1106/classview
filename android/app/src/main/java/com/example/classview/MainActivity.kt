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
import androidx.activity.viewModels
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.example.classview.ui.theme.ClassViewTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val vm: StudentViewModel by viewModels()
    private lateinit var deviceControls: DeviceControls
    private var localNetworkAllowed by mutableStateOf(false)
    private var deviceOwnerActive by mutableStateOf(false)

    private val requestPermissions = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        updateLocalNetworkAndConnect()
    }

    private val consent = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val data = result.data
        if (result.resultCode == RESULT_OK && data != null) {
            ContextCompat.startForegroundService(
                this,
                Intent(this, ScreenShareService::class.java)
                    .putExtra(ScreenShareService.EXTRA_CODE, result.resultCode)
                    .putExtra(ScreenShareService.EXTRA_DATA, data),
            )
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        deviceControls = DeviceControls(applicationContext)
        deviceOwnerActive = deviceControls.isDeviceOwner()
        ensurePermissionsAndConnect()
        enableEdgeToEdge()

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                ClassConnection.commands.collect { cmd ->
                    deviceControls.apply(this@MainActivity, cmd)
                    vm.onCommand(cmd)
                    ClassConnection.send(statusMessage(vm.state.value))
                }
            }
        }

        setContent {
            ClassViewTheme {
                val state by vm.state.collectAsStateWithLifecycle()
                val online by ClassConnection.connected.collectAsStateWithLifecycle()
                val sharing by ScreenShareService.isSharing.collectAsStateWithLifecycle()

                Scaffold(modifier = Modifier.fillMaxSize()) { innerPadding ->
                    StudentContent(
                        state = state,
                        online = online,
                        sharing = sharing,
                        deviceOwner = deviceOwnerActive,
                        localNetworkAllowed = localNetworkAllowed,
                        onShare = ::requestShare,
                        onStopShare = { stopService(Intent(this, ScreenShareService::class.java)) },
                        onGrantLocalNetwork = ::ensurePermissionsAndConnect,
                        modifier = Modifier.padding(innerPadding),
                    )
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        deviceOwnerActive = deviceControls.isDeviceOwner()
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
            ClassConnection.start(studentId = STUDENT_ID)
        }
    }

    private fun isGranted(permission: String): Boolean =
        ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED

    private fun requestShare() {
        val mpm = getSystemService(MediaProjectionManager::class.java)
        consent.launch(mpm.createScreenCaptureIntent())
    }

    companion object {
        private const val STUDENT_ID = "s1"
    }
}

@Composable
fun StudentContent(
    state: StudentState,
    online: Boolean,
    sharing: Boolean = false,
    deviceOwner: Boolean = false,
    localNetworkAllowed: Boolean = true,
    onShare: () -> Unit,
    onStopShare: () -> Unit = {},
    onGrantLocalNetwork: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(32.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text("ClassView: student s1", style = MaterialTheme.typography.headlineSmall)
        Text(if (online) "Connected to class" else "Reconnecting...")
        Text(if (deviceOwner) "Device Owner: Active" else "Device Owner: Off (pinning prompt)")
        if (state.locked) Text("Locked by your teacher for the exam")
        if (state.focus) Text("Focus mode is on")
        if (!localNetworkAllowed) {
            Text("Local network permission required for 10.0.2.2")
            Button(onClick = onGrantLocalNetwork) { Text("Allow Local Network") }
        }
        if (sharing) {
            OutlinedButton(onClick = onStopShare) { Text("Stop sharing") }
        } else {
            Button(onClick = onShare) { Text("Share my screen") }
        }
    }
}

@Preview(showBackground = true)
@Composable
fun StudentContentPreview() {
    ClassViewTheme {
        StudentContent(
            state = StudentState(locked = false, focus = true),
            online = true,
            onShare = {},
        )
    }
}