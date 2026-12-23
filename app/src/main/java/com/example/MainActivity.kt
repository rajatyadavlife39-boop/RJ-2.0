package com.example

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Checklist
import androidx.compose.material.icons.outlined.Psychology
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.credentials.CredentialManager
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.core.PreferencesStore
import com.example.core.attemptAutoSignIn
import com.example.core.configureAppCheck
import com.example.core.getInstalledApkSha1
import com.example.core.signOutFromGoogle
import com.example.data.RJRepository
import com.example.ui.RJViewModel
import com.example.ui.components.AuthScreen
import com.example.ui.screens.RjChatScreen
import com.example.ui.screens.TasksScreen
import com.example.ui.screens.YaaddashtScreen
import com.example.ui.theme.AppThemeMode
import com.example.ui.theme.RJAssistantTheme
import com.example.voice.WakeWordService
import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

enum class RJTab(
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
) {
    RJ("RJ", Icons.Rounded.AutoAwesome, Icons.Outlined.AutoAwesome, "nav_tab_rj"),
    TASKS("Tasks", Icons.Rounded.Checklist, Icons.Outlined.Checklist, "nav_tab_tasks"),
    YAADDASHT("Yaaddasht", Icons.Rounded.Psychology, Icons.Outlined.Psychology, "nav_tab_memory")
}

class MainActivity : ComponentActivity() {

    private val incomingWakeCommand = MutableStateFlow<Pair<Long, String>?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // STEP 1: Configure Firebase App Check with launch intent before UI or ViewModels
        configureAppCheck(this, intent)

        enableEdgeToEdge()
        captureWakeIntent(intent)

        setContent {
            val context = LocalContext.current
            val prefsStore = remember(context) { PreferencesStore(context.applicationContext) }
            val localTheme by prefsStore.themeModeFlow.collectAsStateWithLifecycle(initialValue = AppThemeMode.DARK)
            val scope = rememberCoroutineScope()

            val firebaseReady = remember(context) {
                try {
                    if (FirebaseApp.getApps(context).isEmpty()) {
                        FirebaseApp.initializeApp(context) != null
                    } else {
                        true
                    }
                } catch (_: Exception) {
                    false
                }
            }

            RJAssistantTheme(themeMode = localTheme) {
                if (!firebaseReady) {
                    FirebaseConfigMissingScreen()
                } else {
                    val credentialManager = remember(context) { CredentialManager.create(context) }
                    var currentUser by remember {
                        mutableStateOf(
                            try {
                                Firebase.auth.currentUser
                            } catch (_: Exception) {
                                null
                            }
                        )
                    }
                    var autoSignInChecked by remember { mutableStateOf(false) }

                    DisposableEffect(Unit) {
                        val listener = FirebaseAuth.AuthStateListener { auth ->
                            currentUser = auth.currentUser
                        }
                        Firebase.auth.addAuthStateListener(listener)
                        onDispose { Firebase.auth.removeAuthStateListener(listener) }
                    }

                    LaunchedEffect(Unit) {
                        if (!autoSignInChecked && currentUser == null) {
                            autoSignInChecked = true
                            attemptAutoSignIn(
                                context = context,
                                credentialManager = credentialManager,
                                onAuthSuccess = { currentUser = Firebase.auth.currentUser },
                                onUnauthenticated = {},
                                scope = scope
                            )
                        }
                    }

                    val user = currentUser
                    if (user == null) {
                        AuthScreen(
                            themeMode = localTheme,
                            onToggleTheme = {
                                val next = if (localTheme == AppThemeMode.LIGHT) AppThemeMode.DARK else AppThemeMode.LIGHT
                                scope.launch { prefsStore.setThemeMode(next) }
                            },
                            onAuthSuccess = {
                                currentUser = Firebase.auth.currentUser
                            }
                        )
                    } else {
                        val uid = user.uid
                        key(uid) {
                            val db = remember(context) {
                                FirebaseFirestore.getInstance(
                                    context.applicationContext.getString(R.string.firestore_database_id)
                                )
                            }
                        val repository = remember(db) { RJRepository(db) }
                        val rjViewModel: RJViewModel = viewModel(
                            key = uid,
                            factory = viewModelFactory {
                                initializer {
                                    RJViewModel(
                                        appContext = context.applicationContext,
                                        repository = repository,
                                        preferencesStore = prefsStore,
                                        userDisplayName = user.displayName ?: "RJ User"
                                    )
                                }
                            }
                        )

                        val wakeCmd by incomingWakeCommand.collectAsStateWithLifecycle()
                        LaunchedEffect(wakeCmd) {
                            wakeCmd?.let { (_, cmd) ->
                                incomingWakeCommand.value = null
                                rjViewModel.handleIncomingWakeCommand(cmd)
                            }
                        }

                        RJAppShell(
                            viewModel = rjViewModel,
                            userName = user.displayName ?: "RJ User",
                            userEmail = user.email.orEmpty(),
                            userPhotoUrl = user.photoUrl?.toString(),
                            onSignOut = {
                                WakeWordService.stop(context.applicationContext)
                                signOutFromGoogle(credentialManager, scope) {
                                    currentUser = null
                                }
                            }
                        )
                        }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        captureWakeIntent(intent)
    }

    private fun captureWakeIntent(intent: Intent?) {
        if (intent?.getBooleanExtra(WakeWordService.EXTRA_FROM_WAKE, false) == true) {
            val cmd = intent.getStringExtra(WakeWordService.EXTRA_WAKE_COMMAND).orEmpty()
            incomingWakeCommand.value = System.currentTimeMillis() to cmd
        }
    }
}

@Composable
private fun RJAppShell(
    viewModel: RJViewModel,
    userName: String,
    userEmail: String,
    userPhotoUrl: String?,
    onSignOut: () -> Unit
) {
    val context = LocalContext.current
    var activeTab by remember { mutableStateOf(RJTab.RJ) }
    val snackbarHostState = remember { SnackbarHostState() }
    val snackbarMessage by viewModel.snackbarMessage.collectAsStateWithLifecycle()
    val contactPermRequest by viewModel.contactPermissionRequestName.collectAsStateWithLifecycle()

    var hasMicPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        )
    }
    var hasNotifPermission by remember {
        mutableStateOf(
            Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        )
    }

    val micPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasMicPermission = granted
        if (granted) {
            viewModel.startVoiceListening()
        } else {
            viewModel.showToast(context.getString(R.string.mic_permission_needed))
        }
    }

    val wakePermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        hasMicPermission = results[Manifest.permission.RECORD_AUDIO] == true || hasMicPermission
        hasNotifPermission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            results[Manifest.permission.POST_NOTIFICATIONS] == true || hasNotifPermission
        } else true
        if (hasMicPermission) {
            viewModel.setWakeServiceEnabled(true)
        } else {
            viewModel.showToast(context.getString(R.string.mic_permission_needed))
        }
    }

    val contactsPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            viewModel.onContactsPermissionGranted()
        } else {
            viewModel.dismissContactsPermissionPrompt()
            viewModel.showToast(context.getString(R.string.contacts_permission_needed))
        }
    }

    LaunchedEffect(contactPermRequest) {
        if (contactPermRequest != null) {
            contactsPermLauncher.launch(Manifest.permission.READ_CONTACTS)
        }
    }

    LaunchedEffect(snackbarMessage) {
        snackbarMessage?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            viewModel.clearSnackbar()
        }
    }

    fun requestWakePermissions() {
        val perms = buildList {
            add(Manifest.permission.RECORD_AUDIO)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        wakePermLauncher.launch(perms.toTypedArray())
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp

        Scaffold(
            snackbarHost = { SnackbarHost(snackbarHostState) },
            contentWindowInsets = WindowInsets.safeDrawing,
            containerColor = MaterialTheme.colorScheme.background,
            bottomBar = {
                if (!useRail) {
                    NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                        RJTab.entries.forEach { tab ->
                            val selected = activeTab == tab
                            NavigationBarItem(
                                selected = selected,
                                onClick = { activeTab = tab },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = tab.label
                                    )
                                },
                                label = { Text(tab.label) },
                                modifier = Modifier.testTag(tab.testTag)
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .imePadding()
            ) {
                if (useRail) {
                    NavigationRail(containerColor = MaterialTheme.colorScheme.surface) {
                        RJTab.entries.forEach { tab ->
                            val selected = activeTab == tab
                            NavigationRailItem(
                                selected = selected,
                                onClick = { activeTab = tab },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = tab.label
                                    )
                                },
                                label = { Text(tab.label) },
                                modifier = Modifier.testTag(tab.testTag)
                            )
                        }
                    }
                }

                Box(modifier = Modifier.weight(1f).fillMaxSize()) {
                    when (activeTab) {
                        RJTab.RJ -> RjChatScreen(
                            viewModel = viewModel,
                            hasMicPermission = hasMicPermission,
                            onRequestMicPermission = { micPermLauncher.launch(Manifest.permission.RECORD_AUDIO) },
                            onOpenWakeSettings = { activeTab = RJTab.YAADDASHT },
                            onOpenUrl = { url -> viewModel.phoneExecutor.openUrl(url) }
                        )
                        RJTab.TASKS -> TasksScreen(viewModel = viewModel)
                        RJTab.YAADDASHT -> YaaddashtScreen(
                            viewModel = viewModel,
                            userName = userName,
                            userEmail = userEmail,
                            userPhotoUrl = userPhotoUrl,
                            hasMicPermission = hasMicPermission,
                            hasNotifPermission = hasNotifPermission,
                            onRequestWakePermissions = { requestWakePermissions() },
                            onSignOut = onSignOut
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun FirebaseConfigMissingScreen() {
    val context = LocalContext.current
    val apkSha1 = remember(context) { getInstalledApkSha1(context) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            color = MaterialTheme.colorScheme.errorContainer,
            shape = RoundedCornerShape(24.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Firebase Config Missing",
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    textAlign = TextAlign.Center
                )
                Text(
                    text = "Is APK mein Firebase config (app/google-services.json + google-services plugin) properly include nahi hui hai. GitHub se rebuild karne se pehle latest build.gradle.kts, strings.xml aur app/google-services.json push karein.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "APK SHA-1:\n$apkSha1",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}
