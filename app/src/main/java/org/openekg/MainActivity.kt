package org.openekg

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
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

    private val requestMic = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        micGranted = ok
        vm.onForeground(true, ok)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        micGranted = hasMic()
        if (!micGranted) requestMic.launch(Manifest.permission.RECORD_AUDIO)
        handleIntent(intent)
        setContent {
            OpenEkgTheme {
                BackHandler(enabled = vm.screen != Screen.Live) { vm.back() }
                OpenEkgApp(vm, micGranted, onRequestMic = { requestMic.launch(Manifest.permission.RECORD_AUDIO) })
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    override fun onStart() {
        super.onStart()
        micGranted = hasMic()
        vm.onForeground(true, micGranted)
    }

    override fun onStop() {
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
