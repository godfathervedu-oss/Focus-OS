package dev.focusos

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import dev.focusos.service.EnforcementService
import dev.focusos.ui.FocusRoot
import dev.focusos.ui.FocusViewModel

class MainActivity : ComponentActivity() {
    private val vm: FocusViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        // Permissions are requested from the setup checklist, after explaining why — never on launch.
        EnforcementService.start(this)
        setContent { FocusRoot(vm) }
    }

    /** Leaving the app ends the short "PIN already entered" window. */
    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) vm.lockAdmin()
    }
}
