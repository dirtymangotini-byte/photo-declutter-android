package com.mangotini.declutter

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.mangotini.declutter.reminders.ReminderNotifier
import com.mangotini.declutter.ui.AppViewModel
import com.mangotini.declutter.ui.DeckScreen
import com.mangotini.declutter.ui.HomeScreen
import com.mangotini.declutter.ui.ReviewScreen
import com.mangotini.declutter.ui.SectionKind
import com.mangotini.declutter.ui.SectionScreen
import com.mangotini.declutter.ui.SettingsScreen
import com.mangotini.declutter.ui.UpdateDialog
import com.mangotini.declutter.ui.WhatsNewScreen
import com.mangotini.declutter.ui.theme.PhotoDeclutterTheme
import kotlinx.coroutines.flow.MutableStateFlow

class MainActivity : ComponentActivity() {
    private val requestedReviewMonth = MutableStateFlow<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        readReminderIntent(intent)
        setContent {
            val viewModel: AppViewModel = viewModel()
            PhotoDeclutterTheme {
                DeclutterRoot(viewModel = viewModel, requestedReviewMonth = requestedReviewMonth)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        readReminderIntent(intent)
    }

    private fun readReminderIntent(intent: Intent?) {
        if (intent?.action == ACTION_OPEN_REVIEW_MONTH) {
            val month = intent.getStringExtra(ReminderNotifier.EXTRA_REVIEW_MONTH)
            if (!month.isNullOrBlank()) requestedReviewMonth.value = month
        }
    }

    companion object {
        const val ACTION_OPEN_REVIEW_MONTH = "com.mangotini.declutter.action.OPEN_REVIEW_MONTH"
    }
}

private fun requiredPhotoPermissions(): Array<String> = when {
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE -> arrayOf(
        Manifest.permission.READ_MEDIA_IMAGES,
        Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED,
    )
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> arrayOf(Manifest.permission.READ_MEDIA_IMAGES)
    else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
}

@Composable
private fun DeclutterRoot(
    viewModel: AppViewModel,
    requestedReviewMonth: MutableStateFlow<String?>,
) {
    val navController = rememberNavController()
    val ui by viewModel.ui.collectAsStateWithLifecycle()
    val pendingNavigation by viewModel.pendingNavigation.collectAsStateWithLifecycle()
    val update by viewModel.availableUpdate.collectAsStateWithLifecycle()
    val requestedMonth by requestedReviewMonth.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val context = LocalContext.current

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        viewModel.onPermissionResult()
    }
    val requestPhotoAccess = {
        permissionLauncher.launch(requiredPhotoPermissions())
    }

    LaunchedEffect(Unit) {
        viewModel.messages.collect { message ->
            snackbarHostState.showSnackbar(message)
        }
    }
    LaunchedEffect(pendingNavigation) {
        if (pendingNavigation == "deck") {
            navController.navigate("deck") { launchSingleTop = true }
            viewModel.consumeNavigation()
        }
    }
    LaunchedEffect(requestedMonth) {
        val month = requestedMonth
        if (month != null) {
            viewModel.openReminderMonth(month)
            requestedReviewMonth.value = null
        }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        viewModel.onResume()
    }

    Box(modifier = Modifier.fillMaxSize()) {
        NavHost(navController = navController, startDestination = "home") {
            composable("home") {
                HomeScreen(
                    viewModel = viewModel,
                    onOpenSection = { section -> navController.navigate("section/${section.name}") },
                    onOpenReview = { navController.navigate("review") },
                    onOpenSettings = { navController.navigate("settings") },
                    onAllowAccess = requestPhotoAccess,
                    onSelectMore = requestPhotoAccess,
                )
            }
            composable(
                route = "section/{section}",
                arguments = listOf(navArgument("section") { type = NavType.StringType }),
            ) { entry ->
                SectionScreen(
                    section = SectionKind.fromRoute(entry.arguments?.getString("section")),
                    viewModel = viewModel,
                    onBack = { navController.popBackStack() },
                    onOpenDeck = { navController.navigate("deck") },
                )
            }
            composable("deck") {
                DeckScreen(
                    viewModel = viewModel,
                    onBack = {
                        if (!navController.popBackStack()) navController.navigate("home")
                    },
                )
            }
            composable("review") {
                ReviewScreen(
                    viewModel = viewModel,
                    onBack = { navController.popBackStack() },
                    onGoHome = {
                        navController.navigate("home") {
                            popUpTo("home") { inclusive = true }
                            launchSingleTop = true
                        }
                    },
                )
            }
            composable("settings") {
                SettingsScreen(
                    viewModel = viewModel,
                    onBack = { navController.popBackStack() },
                    onOpenWhatsNew = { navController.navigate("whatsnew") },
                )
            }
            composable("whatsnew") {
                WhatsNewScreen(onBack = { navController.popBackStack() })
            }
        }
        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(16.dp),
        )
    }

    val available = update
    if (available != null) {
        UpdateDialog(update = available, onDismiss = viewModel::dismissUpdate)
    }
}
