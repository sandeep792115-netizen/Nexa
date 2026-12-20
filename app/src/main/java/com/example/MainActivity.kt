package com.example

import android.annotation.SuppressLint
import android.annotation.SuppressLint
import android.app.KeyguardManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import com.example.nexa.core.common.AppContainer
import com.example.nexa.core.common.Validators
import com.example.nexa.core.notifications.NexaNotificationHelper
import com.example.nexa.core.security.configureAppCheck
import com.example.nexa.navigation.NexaApp
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private var pendingConversationId by mutableStateOf<String?>(null)
    private var isLocked by mutableStateOf(false)
    private var appLockEnabledCache = false
    private lateinit var appContainer: AppContainer

    @SuppressLint("InvalidFragmentVersionForActivityResult")
    @SuppressLint("InvalidFragmentVersionForActivityResult")
    private val unlockLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == RESULT_OK) {
            isLocked = false
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Configure Firebase App Check FIRST with the launch intent before any UI or Firebase calls.
        configureAppCheck(this, intent)

        enableEdgeToEdge()
        NexaNotificationHelper.createChannels(this)
        handleIntentExtras(intent)

        appContainer = AppContainer.getInstance(applicationContext)
        lifecycleScope.launch {
            appContainer.preferencesRepository.preferencesFlow.collect { prefs ->
                appLockEnabledCache = prefs.appLockEnabled
            }
        }
        lifecycleScope.launch {
            val prefs = appContainer.preferencesRepository.preferencesFlow.first()
            appLockEnabledCache = prefs.appLockEnabled
            if (prefs.appLockEnabled && hasSecureKeyguard()) {
                isLocked = true
                promptDeviceUnlock()
            }
        }

        setContent {
            if (isLocked) {
                MaterialTheme {
                    Surface(modifier = Modifier.fillMaxSize()) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(32.dp),
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Lock,
                                contentDescription = "NEXA locked",
                                modifier = Modifier.size(56.dp),
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Spacer(Modifier.height(16.dp))
                            Text(
                                text = "NEXA is locked",
                                style = MaterialTheme.typography.headlineSmall
                            )
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = "Unlock with your device screen lock to continue.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                            Spacer(Modifier.height(24.dp))
                            Button(
                                onClick = { promptDeviceUnlock() },
                                modifier = Modifier.testTag("unlock_app_button")
                            ) {
                                Text("Unlock NEXA")
                            }
                        }
                    }
                }
            } else {
                NexaApp(
                    container = appContainer,
                    initialConversationId = pendingConversationId,
                    onConsumeInitialConversation = { pendingConversationId = null }
                )
            }
        }
    }

    override fun onStart() {
        super.onStart()
        if (::appContainer.isInitialized) {
            appContainer.presenceCoordinator.onAppForeground()
        }
    }

    override fun onStop() {
        super.onStop()
        if (::appContainer.isInitialized) {
            appContainer.presenceCoordinator.onAppBackground()
            if (appLockEnabledCache && hasSecureKeyguard() && !isChangingConfigurations) {
                isLocked = true
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntentExtras(intent)
    }

    private fun hasSecureKeyguard(): Boolean {
        val km = getSystemService(KeyguardManager::class.java) ?: return false
        return km.isDeviceSecure
    }

    @Suppress("DEPRECATION")
    private fun promptDeviceUnlock() {
        val km = getSystemService(KeyguardManager::class.java) ?: run {
            isLocked = false
            return
        }
        if (!km.isDeviceSecure) {
            isLocked = false
            return
        }
        val confirmIntent = km.createConfirmDeviceCredentialIntent(
            "Unlock NEXA",
            "Verify your identity to open your messages."
        )
        if (confirmIntent != null) {
            unlockLauncher.launch(confirmIntent)
        } else {
            isLocked = false
        }
    }

    private fun handleIntentExtras(intent: Intent?) {
        if (intent == null) return
        val convId = intent.getStringExtra(NexaNotificationHelper.EXTRA_CONVERSATION_ID)
        if (convId != null && Validators.isValidId(convId)) {
            pendingConversationId = convId
        }
    }
}
