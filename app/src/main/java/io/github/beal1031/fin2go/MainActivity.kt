package io.github.beal1031.fin2go

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.beal1031.fin2go.ui.AppNavigation
import io.github.beal1031.fin2go.ui.login.LoginScreen
import io.github.beal1031.fin2go.ui.theme.Fin2goTheme
import kotlinx.coroutines.flow.MutableStateFlow

class MainActivity : ComponentActivity() {
    /** The page a tapped notification asks for, until the navigation has opened it. */
    private val openRequest = MutableStateFlow<OpenRequest?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Only at a real start: after the app was recreated, the page is already open.
        if (savedInstanceState == null) openRequest.value = OpenRequest.from(intent)
        // Light icons in the status and navigation bar, because the app is always dark.
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        // When the screen turns (into and out of the player), it fades over instead of the big turning animation.
        window.attributes = window.attributes.apply {
            rotationAnimation = WindowManager.LayoutParams.ROTATION_ANIMATION_CROSSFADE
        }
        setContent {
            Fin2goTheme {
                val appViewModel: AppViewModel = viewModel()
                val state by appViewModel.state.collectAsState()
                // Only checked while the app is visible.
                val serverReachable by appViewModel.serverReachable.collectAsStateWithLifecycle()
                val request by openRequest.collectAsState()

                Scaffold(modifier = Modifier.fillMaxSize()) { innerPadding ->
                    // consumeWindowInsets: the bars handled here are not added again by imePadding.
                    val contentModifier = Modifier.padding(innerPadding).consumeWindowInsets(innerPadding)
                    when (val current = state) {
                        // Shown only for a moment while the saved account is read.
                        AppState.Loading -> Unit
                        AppState.SignedOut -> LoginScreen(modifier = contentModifier)
                        // After a new login the navigation starts again from home, with fresh
                        // ViewModels, so nothing of the previous account remains.
                        // The space of the bars is left to AppNavigation, so pictures can run behind the status bar
                        // and the player can fill the whole screen.
                        is AppState.SignedIn -> AppNavigation(
                            userName = current.account.userName,
                            profileImageUrl = current.profileImageUrl,
                            onSignOut = appViewModel::signOut,
                            systemBarsPadding = innerPadding,
                            statusBarHeight = innerPadding.calculateTopPadding(),
                            offline = !serverReachable,
                            openRequest = request,
                            onOpenRequestHandled = { openRequest.value = null },
                        )
                    }
                }
            }
        }
    }

    /** A notification was tapped while the app was already running. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        OpenRequest.from(intent)?.let { openRequest.value = it }
    }
}
