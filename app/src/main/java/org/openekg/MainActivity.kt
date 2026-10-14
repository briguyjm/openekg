package org.openekg

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.WindowManager
import android.graphics.Color
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.getValue
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import org.openekg.ui.OpenEkgApp
import org.openekg.ui.theme.OpenEkgTheme

/**
 * Can be driven from a computer for testing:
 *   adb shell am start -n org.openekg/.MainActivity --ez record true [--ei seconds 30] [--ez now true]
 */
class MainActivity : ComponentActivity() {
    private val vm: EcgViewModel by viewModels()
    private var micGranted by mutableStateOf(false)
    private var locked by mutableStateOf(false)
    private var unlocked = false
    private var authInProgress = false

    private val requestMic = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        micGranted = ok
        vm.onForeground(true, ok)
    }

    private val unlockPrompt = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        authInProgress = false
        if (result.resultCode == RESULT_OK) { unlocked = true; locked = false }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        micGranted = hasMic()
        if (!micGranted) requestMic.launch(Manifest.permission.RECORD_AUDIO)
        handleIntent(intent)
        setContent {
            val theme = vm.settings.collectAsState().value.theme
            val dark = when (theme) { "Light" -> false; "Dark" -> true; else -> isSystemInDarkTheme() }
            LaunchedEffect(dark) {
                // Keep status/navigation bar icons legible when the app theme differs from the system's.
                val bar = if (dark) SystemBarStyle.dark(Color.TRANSPARENT) else SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                enableEdgeToEdge(statusBarStyle = bar, navigationBarStyle = bar)
            }
            OpenEkgTheme(dark) {
                if (locked) {
                    LockScreen(onUnlock = { promptUnlock() })
                } else {
                    BackHandler(enabled = vm.screen != Screen.Live) { vm.back() }
                    OpenEkgApp(vm, micGranted, onRequestMic = { requestMic.launch(Manifest.permission.RECORD_AUDIO) })
                }
            }
        }
    }

    private fun lockRequired(): Boolean {
        val km = getSystemService(android.app.KeyguardManager::class.java)
        return vm.settings.value.appLock && km?.isDeviceSecure == true
    }

    private fun promptUnlock() {
        val km = getSystemService(android.app.KeyguardManager::class.java) ?: return
        @Suppress("DEPRECATION")
        val intent = km.createConfirmDeviceCredentialIntent("OpenEKG", "Unlock to view your ECG data") ?: return
        authInProgress = true
        unlockPrompt.launch(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    override fun onStart() {
        super.onStart()
        micGranted = hasMic()
        if (lockRequired() && !unlocked && !authInProgress) { locked = true; promptUnlock() }
        vm.onForeground(true, micGranted)
    }

    override fun onStop() {
        if (!authInProgress) unlocked = false   // re-lock next time we come to the foreground
        vm.onForeground(false, micGranted)
        super.onStop()
    }

    private fun handleIntent(intent: Intent?) {
        if (intent?.getBooleanExtra("record", false) != true) return
        vm.navigate(Screen.Live)
        val s = vm.settings.value
        vm.record(
            seconds = intent.getIntExtra("seconds", s.durationSec),
            auto = !intent.getBooleanExtra("now", false),
        )
    }

    private fun hasMic() =
        ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
}

@androidx.compose.runtime.Composable
private fun LockScreen(onUnlock: () -> Unit) {
    androidx.compose.foundation.layout.Column(
        androidx.compose.ui.Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
        horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally,
    ) {
        androidx.compose.material3.Text("OpenEKG is locked", style = androidx.compose.material3.MaterialTheme.typography.titleLarge)
        androidx.compose.foundation.layout.Spacer(androidx.compose.ui.Modifier.height(16.dp))
        androidx.compose.material3.Button(onClick = onUnlock) { androidx.compose.material3.Text("Unlock") }
    }
}
