package com.pulsechat.app.ui.screens.chats

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.pulsechat.app.data.ChatRepository
import com.pulsechat.app.ui.components.UserAvatar
import kotlinx.coroutines.launch

private const val MaxBioLength = 160

private sealed interface ProfileServerStatus {
    data object Idle : ProfileServerStatus
    data object Testing : ProfileServerStatus
    data class Success(val message: String) : ProfileServerStatus
    data class Error(val message: String) : ProfileServerStatus
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileSettingsScreen(
    repository: ChatRepository,
    onBack: () -> Unit,
    onLoggedOut: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    val haptics = LocalHapticFeedback.current
    val snackbarHostState = remember { SnackbarHostState() }
    val scrollState = rememberScrollState()

    val currentUser by repository.currentUser.collectAsState()
    val isConnected by repository.isConnected.collectAsState()
    val savedServerUrl by repository.serverUrl.collectAsState()

    var displayName by rememberSaveable { mutableStateOf(currentUser?.displayName.orEmpty()) }
    var bio by rememberSaveable { mutableStateOf(currentUser?.bio.orEmpty()) }
    var profileDirty by rememberSaveable { mutableStateOf(false) }
    var isSavingProfile by remember { mutableStateOf(false) }

    var serverUrlInput by rememberSaveable { mutableStateOf(savedServerUrl) }
    var serverDirty by rememberSaveable { mutableStateOf(false) }
    var serverStatus by remember { mutableStateOf<ProfileServerStatus>(ProfileServerStatus.Idle) }
    var isSavingUrl by remember { mutableStateOf(false) }

    var showSignOutDialog by rememberSaveable { mutableStateOf(false) }
    var isSigningOut by remember { mutableStateOf(false) }

    LaunchedEffect(currentUser?.id, currentUser?.displayName, currentUser?.bio) {
        if (!profileDirty && currentUser != null) {
            displayName = currentUser!!.displayName
            bio = currentUser!!.bio
        }
    }

    LaunchedEffect(savedServerUrl) {
        if (!serverDirty) {
            serverUrlInput = savedServerUrl
        }
    }

    val hasProfileChanges = currentUser != null && (
        displayName.trim() != currentUser!!.displayName ||
            bio.trim() != currentUser!!.bio
        )

    fun saveProfile() {
        val trimmedName = displayName.trim()
        val trimmedBio = bio.trim()
        if (trimmedName.isBlank()) {
            scope.launch { snackbarHostState.showSnackbar("Display name can't be empty") }
            return
        }
        focusManager.clearFocus()
        isSavingProfile = true
        scope.launch {
            val result = repository.updateProfile(trimmedName, trimmedBio)
            isSavingProfile = false
            result.onSuccess { updated ->
                displayName = updated.displayName
                bio = updated.bio
                profileDirty = false
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                snackbarHostState.showSnackbar("Profile updated")
            }.onFailure { err ->
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                snackbarHostState.showSnackbar(
                    err.message?.takeIf { it.isNotBlank() } ?: "Couldn't update profile"
                )
            }
        }
    }

    fun testServer() {
        val candidate = serverUrlInput.trim().trimEnd('/')
        if (candidate.isBlank() || (!candidate.startsWith("http://", ignoreCase = true) && !candidate.startsWith("https://", ignoreCase = true))) {
            serverStatus = ProfileServerStatus.Error("URL must start with http:// or https://")
            return
        }
        focusManager.clearFocus()
        serverStatus = ProfileServerStatus.Testing
        scope.launch {
            val result = repository.testServer(candidate)
            result.onSuccess {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                serverStatus = ProfileServerStatus.Success("Server is reachable at $candidate")
            }.onFailure { err ->
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                serverStatus = ProfileServerStatus.Error(
                    err.message?.takeIf { it.isNotBlank() } ?: "Server unreachable at $candidate"
                )
            }
        }
    }

    fun saveServerUrl() {
        val candidate = serverUrlInput.trim().trimEnd('/')
        if (candidate.isBlank() || (!candidate.startsWith("http://", ignoreCase = true) && !candidate.startsWith("https://", ignoreCase = true))) {
            serverStatus = ProfileServerStatus.Error("URL must start with http:// or https://")
            return
        }
        focusManager.clearFocus()
        isSavingUrl = true
        scope.launch {
            repository.setServerUrl(candidate)
            serverUrlInput = candidate
            serverDirty = false
            isSavingUrl = false
            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            serverStatus = ProfileServerStatus.Success("Saved server URL")
            snackbarHostState.showSnackbar("Server URL saved")
        }
    }

    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                ),
                title = {
                    Text(
                        text = "Profile & Server",
                        fontWeight = FontWeight.SemiBold
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Back"
                        )
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .background(MaterialTheme.colorScheme.background)
                .verticalScroll(scrollState)
                .imePadding()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Avatar Hero Card
            ElevatedCard(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(24.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 24.dp, horizontal = 20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    UserAvatar(
                        displayName = displayName.ifBlank { currentUser?.displayName ?: "?" },
                        avatarColorHex = currentUser?.avatarColor ?: "#0D9488",
                        size = 88.dp,
                        online = isConnected
                    )

                    Text(
                        text = currentUser?.displayName ?: "Your Profile",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )

                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer
                    ) {
                        Text(
                            text = "@${currentUser?.username ?: "user"}",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                        )
                    }

                    Text(
                        text = if (isConnected) "Online · Connected to server" else "Offline · Reconnecting",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (isConnected) Color(0xFF16A34A) else Color(0xFFD97706),
                        fontWeight = FontWeight.Medium
                    )
                }
            }

            // Profile Details Card
            ElevatedCard(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(24.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Person,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = "Profile details",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                    }

                    OutlinedTextField(
                        value = displayName,
                        onValueChange = {
                            displayName = it.take(40)
                            profileDirty = true
                        },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Display Name") },
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp),
                        keyboardOptions = KeyboardOptions(
                            capitalization = KeyboardCapitalization.Words,
                            imeAction = ImeAction.Next
                        ),
                        enabled = !isSavingProfile
                    )

                    OutlinedTextField(
                        value = bio,
                        onValueChange = {
                            bio = it.take(MaxBioLength)
                            profileDirty = true
                        },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Bio") },
                        placeholder = { Text("Tell others a bit about you") },
                        minLines = 2,
                        maxLines = 4,
                        supportingText = {
                            Text("${bio.length}/$MaxBioLength")
                        },
                        shape = RoundedCornerShape(16.dp),
                        keyboardOptions = KeyboardOptions(
                            capitalization = KeyboardCapitalization.Sentences
                        ),
                        enabled = !isSavingProfile
                    )

                    Button(
                        onClick = { saveProfile() },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp),
                        enabled = hasProfileChanges && displayName.isNotBlank() && !isSavingProfile,
                        shape = RoundedCornerShape(16.dp)
                    ) {
                        if (isSavingProfile) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text("Saving...")
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Save Profile",
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }

            // Server Settings Card
            ElevatedCard(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(24.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Dns,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = "Server settings",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                    }

                    OutlinedTextField(
                        value = serverUrlInput,
                        onValueChange = {
                            serverUrlInput = it
                            serverDirty = true
                            if (serverStatus !is ProfileServerStatus.Idle) {
                                serverStatus = ProfileServerStatus.Idle
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Server URL") },
                        placeholder = { Text("http://10.0.2.2:3000") },
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp),
                        keyboardOptions = KeyboardOptions(
                            autoCorrectEnabled = false,
                            keyboardType = KeyboardType.Uri,
                            imeAction = ImeAction.Done
                        ),
                        keyboardActions = KeyboardActions(
                            onDone = { testServer() }
                        ),
                        enabled = !isSavingUrl && serverStatus !is ProfileServerStatus.Testing
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        OutlinedButton(
                            onClick = { testServer() },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp),
                            enabled = !isSavingUrl && serverStatus !is ProfileServerStatus.Testing,
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            if (serverStatus is ProfileServerStatus.Testing) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp
                                )
                            } else {
                                Text("Test")
                            }
                        }

                        FilledTonalButton(
                            onClick = { saveServerUrl() },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp),
                            enabled = !isSavingUrl && serverUrlInput.isNotBlank(),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            if (isSavingUrl) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp
                                )
                            } else {
                                Text(
                                    text = "Save URL",
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }

                    AnimatedVisibility(
                        visible = serverStatus is ProfileServerStatus.Success ||
                            serverStatus is ProfileServerStatus.Error,
                        enter = expandVertically() + fadeIn(),
                        exit = shrinkVertically() + fadeOut()
                    ) {
                        when (val status = serverStatus) {
                            is ProfileServerStatus.Success -> {
                                Surface(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(12.dp),
                                    color = Color(0xFF16A34A).copy(alpha = 0.12f)
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.CheckCircle,
                                            contentDescription = null,
                                            tint = Color(0xFF16A34A),
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Text(
                                            text = status.message,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = Color(0xFF15803D)
                                        )
                                    }
                                }
                            }

                            is ProfileServerStatus.Error -> {
                                Surface(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.errorContainer
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.ErrorOutline,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onErrorContainer,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Text(
                                            text = status.message,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onErrorContainer
                                        )
                                    }
                                }
                            }

                            else -> Unit
                        }
                    }

                    // LAN IP Guidance Card
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Info,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier
                                    .size(18.dp)
                                    .padding(top = 2.dp)
                            )
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    text = "Connecting over your network",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "• Android Emulator: http://10.0.2.2:3000\n" +
                                        "• Phone on same Wi-Fi: http://<PC-LAN-IP>:3000\n" +
                                        "Check the PulseChat server terminal on startup for your LAN IP address.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(4.dp))

            // Sign Out Button
            OutlinedButton(
                onClick = { showSignOutDialog = true },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.outlinedButtonColors(
                    contentColor = MaterialTheme.colorScheme.error
                ),
                border = BorderStroke(
                    width = 1.dp,
                    color = MaterialTheme.colorScheme.error.copy(alpha = 0.5f)
                )
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.Logout,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Sign Out",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }

    if (showSignOutDialog) {
        AlertDialog(
            onDismissRequest = { if (!isSigningOut) showSignOutDialog = false },
            icon = {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.Logout,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error
                )
            },
            title = { Text("Sign out of PulseChat?") },
            text = {
                Text(
                    "You can sign back in anytime using @${currentUser?.username ?: "your username"} and your password."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        isSigningOut = true
                        scope.launch {
                            repository.logout()
                            isSigningOut = false
                            showSignOutDialog = false
                            onLoggedOut()
                        }
                    },
                    enabled = !isSigningOut,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    ),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    if (isSigningOut) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onError
                        )
                    } else {
                        Text("Sign Out")
                    }
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showSignOutDialog = false },
                    enabled = !isSigningOut
                ) {
                    Text("Cancel")
                }
            }
        )
    }
}
