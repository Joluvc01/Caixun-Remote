package com.joluvc01.tvremote

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import com.joluvc01.tvremote.ui.AppRoot
import com.joluvc01.tvremote.ui.theme.CaixunTheme
import com.joluvc01.tvremote.util.ShareText

class MainActivity : ComponentActivity() {

    private val notificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    private val viewModel: MainViewModel by viewModels {
        MainViewModel.Factory(application as TvRemoteApp)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }

        setContent {
            CaixunTheme {
                AppRoot(viewModel)
            }
        }

        // Al rotar se recrea la actividad con el mismo intent: no reenviar.
        if (savedInstanceState == null) handleShareIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleShareIntent(intent)
    }

    /** Recibe enlaces de YouTube compartidos o abiertos con la app. */
    private fun handleShareIntent(intent: Intent?) {
        if (intent == null) return
        val links = when (intent.action) {
            Intent.ACTION_SEND -> ShareText.fromSend(
                intent.getCharSequenceExtra(Intent.EXTRA_TEXT),
                intent.getCharSequenceExtra(Intent.EXTRA_SUBJECT),
            )
            Intent.ACTION_SEND_MULTIPLE -> ShareText.fromSendMultiple(multipleTexts(intent))
            Intent.ACTION_VIEW -> ShareText.fromView(intent.dataString)
            else -> emptyList()
        }
        if (links.isNotEmpty()) viewModel.openSharedLinks(links)
    }

    @Suppress("DEPRECATION")
    private fun multipleTexts(intent: Intent): List<CharSequence?> {
        intent.getCharSequenceArrayListExtra(Intent.EXTRA_TEXT)?.let { return it }
        return intent.getStringArrayListExtra(Intent.EXTRA_TEXT).orEmpty()
    }
}
