package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.MovieCreation
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.MovieCreation
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.ai.InstagramAiService
import com.example.audio.rememberVoiceRehearsalPlayer
import com.example.auth.authStateFlow
import com.example.auth.signOut
import com.example.data.CreatorProfile
import com.example.data.ReelPack
import com.example.data.ReelRepository
import com.example.firebase.configureAppCheck
import com.example.ui.screens.AuthScreen
import com.example.ui.screens.CalendarLibraryScreen
import com.example.ui.screens.ProfileAnalyzerScreen
import com.example.ui.screens.ReelDetailScreen
import com.example.ui.screens.TodayStudioScreen
import com.example.ui.theme.ReelForgeTheme
import com.example.viewmodel.AiWorkState
import com.example.viewmodel.ReelForgeViewModel
import com.example.viewmodel.StreamUiState
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore

private enum class StudioTab(
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
) {
    TODAY(R.string.nav_today, Icons.Rounded.MovieCreation, Icons.Outlined.MovieCreation, "nav_today"),
    CALENDAR(R.string.nav_calendar, Icons.Rounded.CalendarMonth, Icons.Outlined.CalendarMonth, "nav_calendar"),
    ANALYZE(R.string.nav_analyze, Icons.Rounded.AutoAwesome, Icons.Outlined.AutoAwesome, "nav_analyze")
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // STEP 1: Configure Firebase App Check with launch intent before any UI or ViewModels
        configureAppCheck(this, intent)

        // STEP 2: Enable Edge-to-Edge and render Compose UI
        enableEdgeToEdge()
        setContent {
            ReelForgeTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    AppContent()
                }
            }
        }
    }
}

@Composable
fun AppContent() {
    val auth = remember { Firebase.auth }
    val currentUser by auth.authStateFlow().collectAsStateWithLifecycle(
        initialValue = auth.currentUser
    )
    val user = currentUser

    if (user == null) {
        AuthScreen(onAuthSuccess = { })
    } else {
        key(user.uid) {
            AuthenticatedStudio(currentUserId = user.uid)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AuthenticatedStudio(
    currentUserId: String
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }
    val voicePlayer = rememberVoiceRehearsalPlayer()
    val snackbarHostState = remember { SnackbarHostState() }

    val viewModel: ReelForgeViewModel = viewModel(
        key = currentUserId,
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY]) {
                    "APPLICATION_KEY missing from CreationExtras"
                }
                val databaseId = app.getString(R.string.firestore_database_id)
                val db = FirebaseFirestore.getInstance(databaseId)
                ReelForgeViewModel(
                    repository = ReelRepository(db),
                    aiService = InstagramAiService(),
                    currentUserId = currentUserId
                )
            }
        }
    )

    val profilesState by viewModel.profilesState.collectAsStateWithLifecycle()
    val reelsState by viewModel.reelsState.collectAsStateWithLifecycle()
    val aiWorkState by viewModel.aiWorkState.collectAsStateWithLifecycle()

    var currentTab by rememberSaveable { mutableStateOf(StudioTab.TODAY) }
    var selectedReelId by rememberSaveable { mutableStateOf<String?>(null) }

    val profiles: List<CreatorProfile> = (profilesState as? StreamUiState.Success)?.data.orEmpty()
    val reels: List<ReelPack> = (reelsState as? StreamUiState.Success)?.data.orEmpty()
    val activeProfile = profiles.firstOrNull()
    val selectedReel = remember(reels, selectedReelId) {
        selectedReelId?.let { id -> reels.firstOrNull { it.id == id } }
    }

    LaunchedEffect(aiWorkState) {
        when (val state = aiWorkState) {
            is AiWorkState.Success -> {
                snackbarHostState.showSnackbar(state.message)
                viewModel.clearWorkMessage()
            }
            is AiWorkState.Error -> {
                snackbarHostState.showSnackbar(state.message)
                viewModel.clearWorkMessage()
            }
            else -> Unit
        }
    }

    // Handle system back cleanly across detail screen and secondary tabs
    if (selectedReel != null) {
        BackHandler {
            voicePlayer.stop()
            selectedReelId = null
        }
    } else if (currentTab != StudioTab.TODAY) {
        BackHandler {
            currentTab = StudioTab.TODAY
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isWideScreen = maxWidth >= 600.dp

        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            topBar = {
                if (selectedReel == null) {
                    TopAppBar(
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = MaterialTheme.colorScheme.background
                        ),
                        title = {
                            Column {
                                Text(
                                    text = stringResource(R.string.app_name),
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = activeProfile?.instagramHandle ?: "Daily Reel Studio",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        },
                        actions = {
                            IconButton(
                                onClick = {
                                    voicePlayer.stop()
                                    signOut(credentialManager, scope)
                                },
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("sign_out_button")
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.Logout,
                                    contentDescription = "Sign out"
                                )
                            }
                        }
                    )
                }
            },
            bottomBar = {
                if (!isWideScreen && selectedReel == null) {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surface
                    ) {
                        StudioTab.entries.forEach { tab ->
                            val selected = currentTab == tab
                            NavigationBarItem(
                                selected = selected,
                                onClick = { currentTab = tab },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = stringResource(tab.labelRes)
                                    )
                                },
                                label = { Text(stringResource(tab.labelRes)) },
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
            ) {
                if (isWideScreen && selectedReel == null) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.fillMaxHeight()
                    ) {
                        Spacer(modifier = Modifier.weight(0.2f))
                        StudioTab.entries.forEach { tab ->
                            val selected = currentTab == tab
                            NavigationRailItem(
                                selected = selected,
                                onClick = { currentTab = tab },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = stringResource(tab.labelRes)
                                    )
                                },
                                label = { Text(stringResource(tab.labelRes)) },
                                modifier = Modifier.testTag(tab.testTag)
                            )
                        }
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }

                Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
                    // Live AI Progress Indicator
                    AnimatedVisibility(visible = aiWorkState is AiWorkState.Working) {
                        val label = (aiWorkState as? AiWorkState.Working)?.statusLabel.orEmpty()
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column {
                                LinearProgressIndicator(
                                    modifier = Modifier.fillMaxWidth(),
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                                )
                            }
                        }
                    }

                    // Stream Error Banner if Firestore reports an error
                    val streamError = (profilesState as? StreamUiState.Error)?.message
                        ?: (reelsState as? StreamUiState.Error)?.message
                    if (streamError != null) {
                        Card(
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.error.copy(alpha = 0.14f)
                            ),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 8.dp)
                        ) {
                            Text(
                                text = streamError,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier.padding(12.dp)
                            )
                        }
                    }

                    // Loading state on initial cold fetch
                    if (profilesState is StreamUiState.Loading && reelsState is StreamUiState.Loading) {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                                Text(
                                    text = "Loading your Reel Studio...",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    } else if (selectedReel != null) {
                        ReelDetailScreen(
                            reel = selectedReel,
                            aiWorkState = aiWorkState,
                            voicePlayer = voicePlayer,
                            onBack = {
                                voicePlayer.stop()
                                selectedReelId = null
                            },
                            onStageChange = { newStage ->
                                viewModel.updateReelStage(selectedReel.id, newStage)
                            },
                            onRefine = { instruction ->
                                viewModel.refineReel(selectedReel, instruction)
                            },
                            onDelete = {
                                voicePlayer.stop()
                                viewModel.deleteReel(selectedReel.id) {
                                    selectedReelId = null
                                }
                            }
                        )
                    } else {
                        when (currentTab) {
                            StudioTab.TODAY -> TodayStudioScreen(
                                profile = activeProfile,
                                reels = reels,
                                aiWorkState = aiWorkState,
                                voicePlayer = voicePlayer,
                                onGenerateReels = { profile, focusTopic, dayCount ->
                                    viewModel.generateReels(profile, focusTopic, dayCount) { firstId ->
                                        if (dayCount == 1 && firstId != null) {
                                            selectedReelId = firstId
                                        }
                                    }
                                },
                                onOpenReel = { id -> selectedReelId = id },
                                onToggleStage = { reelId, nextStage ->
                                    viewModel.updateReelStage(reelId, nextStage)
                                },
                                onNavigateToAnalyzer = { currentTab = StudioTab.ANALYZE }
                            )

                            StudioTab.CALENDAR -> CalendarLibraryScreen(
                                profile = activeProfile,
                                reels = reels,
                                aiWorkState = aiWorkState,
                                onGenerateBatch = { profile ->
                                    viewModel.generateReels(profile, "", 3)
                                },
                                onOpenReel = { id -> selectedReelId = id },
                                onToggleStage = { reelId, nextStage ->
                                    viewModel.updateReelStage(reelId, nextStage)
                                }
                            )

                            StudioTab.ANALYZE -> ProfileAnalyzerScreen(
                                existingProfile = activeProfile,
                                aiWorkState = aiWorkState,
                                onAnalyzeAndSave = { handle, niche, audience, voice, goal, bio, uris ->
                                    viewModel.analyzeAndSaveProfile(
                                        context = context,
                                        existingProfileId = activeProfile?.id,
                                        handle = handle,
                                        niche = niche,
                                        targetAudience = audience,
                                        brandVoice = voice,
                                        contentGoal = goal,
                                        bioSummary = bio,
                                        screenshotUris = uris
                                    )
                                },
                                onNavigateToToday = { currentTab = StudioTab.TODAY }
                            )
                        }
                    }
                }
            }
        }
    }
}
