package com.deeman.boxes

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.lifecycle.lifecycleScope
import com.deeman.boxes.auth.TokenResult
import com.deeman.boxes.ui.BoxesApp
import com.deeman.boxes.ui.theme.BoxesColors
import com.deeman.boxes.ui.theme.BoxesTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        val container = (application as BoxesApplication).container
        setContent {
            BoxesTheme {
                Surface(modifier = Modifier.fillMaxSize(), color = BoxesColors.Black) {
                    BoxesApp(container)
                }
            }
        }
    }

    /**
     * Access tokens live ~1 hour. While the app is in the foreground we silently renew the token,
     * so background syncs usually have a valid one. If Google requires the consent screen we stay
     * quiet here and let the user press the button in Settings.
     */
    override fun onStart() {
        super.onStart()
        val container = (application as BoxesApplication).container
        lifecycleScope.launch {
            val account = container.preferences.currentAccount() ?: return@launch
            if (account.isBlank()) return@launch
            if (container.auth.cachedAccessToken() != null) return@launch
            when (container.auth.acquireAccessToken(this@MainActivity)) {
                is TokenResult.Token -> container.syncCoordinator.requestBackgroundSync(1)
                else -> Unit
            }
        }
    }
}
