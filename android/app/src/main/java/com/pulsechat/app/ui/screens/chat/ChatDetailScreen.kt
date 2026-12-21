package com.pulsechat.app.ui.screens.chat

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.BrokenImage
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Done
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import coil.compose.SubcomposeAsyncImage
import coil.request.ImageRequest
import com.pulsechat.app.data.ChatRepository
import com.pulsechat.app.data.MessageDto
import com.pulsechat.app.ui.components.UserAvatar
import com.pulsechat.app.ui.components.formatDateHeader
import com.pulsechat.app.ui.components.formatFileSize
import com.pulsechat.app.ui.components.formatMessageTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Calendar

private const val TYPING_IDLE_TIMEOUT_MS = 2500L
private const val GROUP_WINDOW_MS = 3 * 60 * 1000L

private data class PendingMedia(
    val uri: Uri,
    val type: String, // "image" | "video"
    val tempFile: File? = null
)

private data class UploadState(
    val uri: Uri,
    val type: String
)

private sealed interface ChatListItem {
    val itemKey: String

    data class DateHeader(val label: String, override val itemKey: String) : ChatListItem
    data class MessageItem(
        val message: MessageDto,
        val isFirstInGroup: Boolean,
        val isLastInGroup: Boolean
    ) : ChatListItem {
        override val itemKey: String = message.id
    }

    data object TypingIndicator : ChatListItem {
        override val itemKey: String = "__typing_indicator__"
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatDetailScreen(
    repository: ChatRepository,
    conversationId: String,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val clipboardManager = LocalClipboardManager.current
    val snackbarHostState = remember { SnackbarHostState() }

    val currentUser by repository.currentUser.collectAsState()
    val isConnected by repository.isConnected.collectAsState()
    val serverUrl by repository.serverUrl.collectAsState()
    val authToken by repository.authToken.collectAsState()
    val conversations by repository.conversations.collectAsState()
    val allMessages by repository.messagesByConversation.collectAsState()
    val typingUsersMap by repository.typingUsers.collectAsState()

    val peer = remember(conversations, conversationId) { repository.getPeer(conversationId) }
    val messages = allMessages[conversationId].orEmpty()
    val isPeerTyping = remember(typingUsersMap, conversationId, currentUser?.id) {
        typingUsersMap[conversationId].orEmpty().any { it != currentUser?.id }
    }

    var isLoadingInitial by remember(conversationId) { mutableStateOf(messages.isEmpty()) }
    var loadError by remember(conversationId) { mutableStateOf<String?>(null) }
    var draftText by rememberSaveable(conversationId) { mutableStateOf("") }
    var isSendingText by remember { mutableStateOf(false) }

    var showAttachmentSheet by remember { mutableStateOf(false) }
    var pendingMedia by remember { mutableStateOf<PendingMedia?>(null) }
    var uploadState by remember { mutableStateOf<UploadState?>(null) }
    val uploadProgressFlow = remember { MutableStateFlow(0f) }
    val uploadProgress by uploadProgressFlow.collectAsState()

    var viewerMessage by remember { mutableStateOf<MessageDto?>(null) }
    var messagePendingDelete by remember { mutableStateOf<MessageDto?>(null) }

    // Camera capture tracking
    var pendingCameraAction by remember { mutableStateOf<String?>(null) }
    var activeCameraFile by remember { mutableStateOf<File?>(null) }
    var activeCameraUri by remember { mutableStateOf<Uri?>(null) }

    // Typing debounce tracking
    var typingStopJob by remember { mutableStateOf<Job?>(null) }
    var sentTypingTrue by remember { mutableStateOf(false) }

    fun stopTypingImmediately() {
        typingStopJob?.cancel()
        typingStopJob = null
        if (sentTypingTrue) {
            sentTypingTrue = false
            repository.sendTyping(conversationId, false)
        }
    }

    fun onDraftChanged(newValue: String) {
        draftText = newValue
        if (newValue.isNotBlank()) {
            if (!sentTypingTrue) {
                sentTypingTrue = true
                repository.sendTyping(conversationId, true)
            }
            typingStopJob?.cancel()
            typingStopJob = scope.launch {
                delay(TYPING_IDLE_TIMEOUT_MS)
                if (sentTypingTrue) {
                    sentTypingTrue = false
                    repository.sendTyping(conversationId, false)
                }
            }
        } else {
            stopTypingImmediately()
        }
    }

    DisposableEffect(conversationId) {
        onDispose {
            stopTypingImmediately()
        }
    }

    // Load messages & mark read on open
    LaunchedEffect(conversationId) {
        loadError = null
        val result = repository.loadMessages(conversationId)
        isLoadingInitial = false
        result.onFailure { error ->
            if (messages.isEmpty()) {
                loadError = error.message ?: "Failed to load messages"
            } else {
                snackbarHostState.showSnackbar(error.message ?: "Failed to refresh messages")
            }
        }
        repository.markRead(conversationId)
    }

    // Mark incoming messages read while this screen is visible
    val lastIncomingId = remember(messages, currentUser?.id) {
        messages.lastOrNull { it.senderId != currentUser?.id }?.id
    }
    LaunchedEffect(lastIncomingId) {
        if (lastIncomingId != null) {
            repository.markRead(conversationId)
        }
    }

    // Build display items with date headers and bubble grouping
    val listItems = remember(messages, isPeerTyping) {
        buildChatListItems(messages, isPeerTyping)
    }

    val listState = rememberLazyListState()
    var hasDoneInitialScroll by remember(conversationId) { mutableStateOf(false) }

    val isAtBottom by remember {
        derivedStateOf {
            val layoutInfo = listState.layoutInfo
            val totalItems = layoutInfo.totalItemsCount
            if (totalItems == 0) return@derivedStateOf true
            val lastVisible = layoutInfo.visibleItemsInfo.lastOrNull() ?: return@derivedStateOf true
            lastVisible.index >= totalItems - 2
        }
    }

    // Initial jump to newest message
    LaunchedEffect(isLoadingInitial, listItems.size) {
        if (!isLoadingInitial && listItems.isNotEmpty() && !hasDoneInitialScroll) {
            listState.scrollToItem(listItems.lastIndex)
            hasDoneInitialScroll = true
        }
    }

    // Smooth auto-scroll on new messages or typing bubble when near bottom (or when sending)
    val lastMessage = messages.lastOrNull()
    LaunchedEffect(lastMessage?.id, isPeerTyping) {
        if (!hasDoneInitialScroll || listItems.isEmpty()) return@LaunchedEffect
        val isOwnLatest = lastMessage?.senderId == currentUser?.id
        if (isAtBottom || isOwnLatest) {
            listState.animateScrollToItem(listItems.lastIndex)
        }
    }

    // Activity result launchers for media picking & camera capture
    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            pendingMedia = PendingMedia(uri = uri, type = "image")
        }
    }

    val videoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            pendingMedia = PendingMedia(uri = uri, type = "video")
        }
    }

    val takePhotoLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { success ->
        val uri = activeCameraUri
        val file = activeCameraFile
        activeCameraUri = null
        activeCameraFile = null
        if (success && uri != null) {
            pendingMedia = PendingMedia(uri = uri, type = "image", tempFile = file)
        } else {
            file?.delete()
        }
    }

    val captureVideoLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CaptureVideo()
    ) { success ->
        val uri = activeCameraUri
        val file = activeCameraFile
        activeCameraUri = null
        activeCameraFile = null
        if (success && uri != null) {
            pendingMedia = PendingMedia(uri = uri, type = "video", tempFile = file)
        } else {
            file?.delete()
        }
    }

    fun launchCameraCapture(action: String) {
        try {
            val isVideo = action == "video"
            val (file, uri) = createCameraTempUri(context, isVideo = isVideo)
            activeCameraFile = file
            activeCameraUri = uri
            if (isVideo) {
                captureVideoLauncher.launch(uri)
            } else {
                takePhotoLauncher.launch(uri)
            }
        } catch (_: ActivityNotFoundException) {
            activeCameraFile?.delete()
            activeCameraFile = null
            activeCameraUri = null
            scope.launch {
                snackbarHostState.showSnackbar("No camera app available on this device.")
            }
        } catch (e: Exception) {
            activeCameraFile?.delete()
            activeCameraFile = null
            activeCameraUri = null
            scope.launch {
                snackbarHostState.showSnackbar(e.message ?: "Unable to open camera.")
            }
        }
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        val action = pendingCameraAction
        pendingCameraAction = null
        if (granted && action != null) {
            launchCameraCapture(action)
        } else if (!granted) {
            scope.launch {
                snackbarHostState.showSnackbar("Camera permission is needed to capture photos and videos.")
            }
        }
    }

    fun requestCameraAction(action: String) {
        val hasPermission = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED
        if (hasPermission) {
            launchCameraCapture(action)
        } else {
            pendingCameraAction = action
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    fun sendCurrentText() {
        val text = draftText.trim()
        if (text.isEmpty() || isSendingText) return
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        stopTypingImmediately()
        draftText = ""
        isSendingText = true
        scope.launch {
            val result = repository.sendTextMessage(conversationId, text)
            isSendingText = false
            result.onFailure { error ->
                if (draftText.isBlank()) draftText = text
                snackbarHostState.showSnackbar(error.message ?: "Failed to send message")
            }
        }
    }

    fun startMediaUpload(media: PendingMedia, caption: String) {
        if (uploadState != null) {
            scope.launch { snackbarHostState.showSnackbar("Please wait for the current upload to finish.") }
            return
        }
        pendingMedia = null
        uploadProgressFlow.value = 0f
        uploadState = UploadState(uri = media.uri, type = media.type)
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        scope.launch {
            val result = repository.sendMediaMessage(
                conversationId = conversationId,
                uri = media.uri,
                type = media.type,
                caption = caption.trim(),
                onProgress = { progress ->
                    uploadProgressFlow.value = progress.coerceIn(0f, 1f)
                }
            )
            uploadState = null
            media.tempFile?.delete()
            result.onFailure { error ->
                snackbarHostState.showSnackbar(error.message ?: "Failed to upload media")
            }
        }
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.surface,
        contentWindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal),
        snackbarHost = {
            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier
                    .navigationBarsPadding()
                    .imePadding()
            )
        },
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    titleContentColor = MaterialTheme.colorScheme.onSurface
                ),
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Back"
                        )
                    }
                },
                title = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        UserAvatar(
                            displayName = peer?.displayName ?: "Chat",
                            avatarColorHex = peer?.avatarColor ?: "#0D9488",
                            size = 38.dp,
                            online = peer?.online
                        )
                        Column(verticalArrangement = Arrangement.Center) {
                            Text(
                                text = peer?.displayName ?: "PulseChat",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            val subtitleText = when {
                                isPeerTyping -> "typing..."
                                !isConnected -> "Reconnecting..."
                                peer?.online == true -> "Online"
                                peer != null -> "@${peer.username} · Offline"
                                else -> "Offline"
                            }
                            val targetColor = when {
                                isPeerTyping -> MaterialTheme.colorScheme.primary
                                peer?.online == true && isConnected -> MaterialTheme.colorScheme.primary
                                else -> MaterialTheme.colorScheme.onSurfaceVariant
                            }
                            val subtitleColor by animateColorAsState(
                                targetValue = targetColor,
                                animationSpec = tween(250),
                                label = "subtitleColor"
                            )
                            Text(
                                text = subtitleText,
                                style = MaterialTheme.typography.bodySmall,
                                color = subtitleColor,
                                fontWeight = if (isPeerTyping) FontWeight.Medium else FontWeight.Normal,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = innerPadding.calculateTopPadding())
                .background(MaterialTheme.colorScheme.surface)
        ) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))

            // Message list region
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                when {
                    isLoadingInitial && messages.isEmpty() -> {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(strokeWidth = 3.dp)
                        }
                    }

                    loadError != null && messages.isEmpty() -> {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(32.dp),
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = loadError.orEmpty(),
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                            Spacer(modifier = Modifier.height(12.dp))
                            TextButton(
                                onClick = {
                                    isLoadingInitial = true
                                    loadError = null
                                    scope.launch {
                                        val res = repository.loadMessages(conversationId)
                                        isLoadingInitial = false
                                        res.onFailure {
                                            loadError = it.message ?: "Failed to load messages"
                                        }
                                    }
                                }
                            ) {
                                Text("Retry")
                            }
                        }
                    }

                    messages.isEmpty() && !isPeerTyping -> {
                        EmptyConversationState(
                            peerName = peer?.displayName ?: "your contact",
                            peerUsername = peer?.username
                        )
                    }

                    else -> {
                        LazyColumn(
                            state = listState,
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(
                                start = 12.dp,
                                end = 12.dp,
                                top = 12.dp,
                                bottom = 14.dp
                            )
                        ) {
                            items(
                                items = listItems,
                                key = { it.itemKey }
                            ) { item ->
                                when (item) {
                                    is ChatListItem.DateHeader -> {
                                        DateHeaderPill(label = item.label)
                                    }

                                    is ChatListItem.MessageItem -> {
                                        val isOutgoing = item.message.senderId == currentUser?.id
                                        val resolvedMediaUrl = remember(item.message.mediaUrl, serverUrl, authToken) {
                                            item.message.mediaUrl?.let { repository.resolveMediaUrl(it) }
                                        }
                                        MessageBubbleRow(
                                            message = item.message,
                                            isOutgoing = isOutgoing,
                                            isFirstInGroup = item.isFirstInGroup,
                                            isLastInGroup = item.isLastInGroup,
                                            mediaUrl = resolvedMediaUrl,
                                            onOpenMedia = { viewerMessage = item.message },
                                            onCopyText = {
                                                clipboardManager.setText(AnnotatedString(item.message.text))
                                                scope.launch {
                                                    snackbarHostState.showSnackbar("Message copied")
                                                }
                                            },
                                            onRequestDelete = { messagePendingDelete = item.message }
                                        )
                                    }

                                    ChatListItem.TypingIndicator -> {
                                        TypingIndicatorBubble()
                                    }
                                }
                            }
                        }
                    }
                }

                // Scroll to bottom FAB when scrolled up
                androidx.compose.animation.AnimatedVisibility(
                    visible = !isAtBottom && listItems.isNotEmpty(),
                    enter = fadeIn() + scaleIn(initialScale = 0.8f),
                    exit = fadeOut() + scaleOut(targetScale = 0.8f),
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = 16.dp, bottom = 12.dp)
                ) {
                    SmallFloatingActionButton(
                        onClick = {
                            scope.launch {
                                if (listItems.isNotEmpty()) {
                                    listState.animateScrollToItem(listItems.lastIndex)
                                }
                            }
                        },
                        shape = CircleShape,
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        contentColor = MaterialTheme.colorScheme.onSurface
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.KeyboardArrowDown,
                            contentDescription = "Scroll to newest message"
                        )
                    }
                }
            }

            // Inline upload progress strip
            AnimatedVisibility(
                visible = uploadState != null,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut()
            ) {
                val activeUpload = uploadState
                if (activeUpload != null) {
                    UploadProgressBanner(
                        uri = activeUpload.uri,
                        type = activeUpload.type,
                        progress = uploadProgress
                    )
                }
            }

            // Bottom Composer Bar
            ComposerBar(
                text = draftText,
                onTextChange = ::onDraftChanged,
                isSending = isSendingText,
                isUploading = uploadState != null,
                onAttachClick = { showAttachmentSheet = true },
                onCameraClick = { requestCameraAction("photo") },
                onSendClick = ::sendCurrentText
            )
        }
    }

    // Attachment Bottom Sheet
    if (showAttachmentSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showAttachmentSheet = false },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        ) {
            AttachmentSheetContent(
                onPickPhoto = {
                    showAttachmentSheet = false
                    photoPickerLauncher.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                    )
                },
                onPickVideo = {
                    showAttachmentSheet = false
                    videoPickerLauncher.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
                    )
                },
                onTakePhoto = {
                    showAttachmentSheet = false
                    requestCameraAction("photo")
                },
                onRecordVideo = {
                    showAttachmentSheet = false
                    requestCameraAction("video")
                }
            )
        }
    }

    // Media Preview Composer before uploading
    val preview = pendingMedia
    if (preview != null) {
        MediaPreviewComposerDialog(
            pendingMedia = preview,
            onDismiss = {
                preview.tempFile?.delete()
                pendingMedia = null
            },
            onSend = { caption -> startMediaUpload(preview, caption) }
        )
    }

    // Fullscreen photo/video viewer
    val activeViewerMsg = viewerMessage
    if (activeViewerMsg != null && !activeViewerMsg.mediaUrl.isNullOrBlank()) {
        val resolvedUrl = remember(activeViewerMsg.mediaUrl, serverUrl, authToken) {
            repository.resolveMediaUrl(activeViewerMsg.mediaUrl.orEmpty())
        }
        val senderName = if (activeViewerMsg.senderId == currentUser?.id) {
            "You"
        } else {
            peer?.displayName ?: activeViewerMsg.senderUsername
        }
        MediaViewerDialog(
            message = activeViewerMsg,
            mediaUrl = resolvedUrl,
            senderDisplayName = senderName,
            onDismiss = { viewerMessage = null }
        )
    }

    // Delete confirmation dialog
    val toDelete = messagePendingDelete
    if (toDelete != null) {
        AlertDialog(
            onDismissRequest = { messagePendingDelete = null },
            title = { Text("Delete message?") },
            text = {
                Text("This message will be permanently deleted for everyone in this chat.")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        messagePendingDelete = null
                        scope.launch {
                            val result = repository.deleteMessage(conversationId, toDelete.id)
                            result.onFailure { error ->
                                snackbarHostState.showSnackbar(
                                    error.message ?: "Failed to delete message"
                                )
                            }
                        }
                    }
                ) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { messagePendingDelete = null }) {
                    Text("Cancel")
                }
            }
        )
    }
}

private fun buildChatListItems(
    messages: List<MessageDto>,
    isPeerTyping: Boolean
): List<ChatListItem> {
    val result = ArrayList<ChatListItem>(messages.size + 4)
    val calA = Calendar.getInstance()
    val calB = Calendar.getInstance()

    fun sameDay(t1: Long, t2: Long): Boolean {
        calA.timeInMillis = t1
        calB.timeInMillis = t2
        return calA.get(Calendar.YEAR) == calB.get(Calendar.YEAR) &&
            calA.get(Calendar.DAY_OF_YEAR) == calB.get(Calendar.DAY_OF_YEAR)
    }

    messages.forEachIndexed { index, msg ->
        val prev = messages.getOrNull(index - 1)
        val next = messages.getOrNull(index + 1)

        if (prev == null || !sameDay(prev.createdAt, msg.createdAt)) {
            result.add(
                ChatListItem.DateHeader(
                    label = formatDateHeader(msg.createdAt),
                    itemKey = "date_${msg.createdAt}_${msg.id}"
                )
            )
        }

        val isFirstInGroup = prev == null ||
            prev.senderId != msg.senderId ||
            !sameDay(prev.createdAt, msg.createdAt) ||
            (msg.createdAt - prev.createdAt) > GROUP_WINDOW_MS

        val isLastInGroup = next == null ||
            next.senderId != msg.senderId ||
            !sameDay(msg.createdAt, next.createdAt) ||
            (next.createdAt - msg.createdAt) > GROUP_WINDOW_MS

        result.add(
            ChatListItem.MessageItem(
                message = msg,
                isFirstInGroup = isFirstInGroup,
                isLastInGroup = isLastInGroup
            )
        )
    }

    if (isPeerTyping) {
        result.add(ChatListItem.TypingIndicator)
    }

    return result
}

private fun createCameraTempUri(context: Context, isVideo: Boolean): Pair<File, Uri> {
    val cameraDir = File(context.cacheDir, "camera").apply { mkdirs() }
    val prefix = if (isVideo) "video_" else "photo_"
    val suffix = if (isVideo) ".mp4" else ".jpg"
    val file = File.createTempFile(prefix, suffix, cameraDir)
    val uri = FileProvider.getUriForFile(
        context,
        "${context.packageName}.fileprovider",
        file
    )
    return file to uri
}

@Composable
private fun DateHeaderPill(label: String) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            shape = RoundedCornerShape(50),
            tonalElevation = 1.dp
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
            )
        }
    }
}

@Composable
private fun EmptyConversationState(peerName: String, peerUsername: String?) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Surface(
            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f),
            shape = CircleShape,
            modifier = Modifier.size(64.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Rounded.PhotoCamera,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(28.dp)
                )
            }
        }
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = "Say hello to $peerName",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = if (!peerUsername.isNullOrBlank()) {
                "Send a message, photo, or video to @$peerUsername."
            } else {
                "Send a message, photo, or video to start the conversation."
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MessageBubbleRow(
    message: MessageDto,
    isOutgoing: Boolean,
    isFirstInGroup: Boolean,
    isLastInGroup: Boolean,
    mediaUrl: String?,
    onOpenMedia: () -> Unit,
    onCopyText: () -> Unit,
    onRequestDelete: () -> Unit
) {
    val haptic = LocalHapticFeedback.current
    val screenWidthDp = LocalConfiguration.current.screenWidthDp.dp
    val maxBubbleWidth = (screenWidthDp * 0.80f).coerceAtMost(340.dp)
    var menuExpanded by remember { mutableStateOf(false) }

    val bubbleShape = remember(isOutgoing, isFirstInGroup, isLastInGroup) {
        if (isOutgoing) {
            RoundedCornerShape(
                topStart = 18.dp,
                bottomStart = 18.dp,
                topEnd = if (isFirstInGroup) 18.dp else 5.dp,
                bottomEnd = if (isLastInGroup) 4.dp else 5.dp
            )
        } else {
            RoundedCornerShape(
                topStart = if (isFirstInGroup) 18.dp else 5.dp,
                bottomStart = if (isLastInGroup) 4.dp else 5.dp,
                topEnd = 18.dp,
                bottomEnd = 18.dp
            )
        }
    }

    val bubbleColor = if (isOutgoing) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val contentColor = if (isOutgoing) {
        MaterialTheme.colorScheme.onPrimary
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    val secondaryTextColor = if (isOutgoing) {
        contentColor.copy(alpha = 0.78f)
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    val readTickColor = if (message.readByOther) {
        if (bubbleColor.luminance() < 0.5f) Color(0xFF99F6E4) else Color(0xFF0369A1)
    } else {
        secondaryTextColor
    }

    val isMedia = (message.type == "image" || message.type == "video") && !mediaUrl.isNullOrBlank()
    val topPadding = if (isFirstInGroup) 6.dp else 2.dp
    val bottomPadding = if (isLastInGroup) 4.dp else 1.dp

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = topPadding, bottom = bottomPadding),
        horizontalArrangement = if (isOutgoing) Arrangement.End else Arrangement.Start
    ) {
        Box {
            Surface(
                color = bubbleColor,
                contentColor = contentColor,
                shape = bubbleShape,
                tonalElevation = if (isOutgoing) 1.dp else 0.dp,
                modifier = Modifier
                    .widthIn(max = maxBubbleWidth)
                    .clip(bubbleShape)
                    .combinedClickable(
                        onClick = {
                            if (isMedia) {
                                onOpenMedia()
                            }
                        },
                        onLongClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            menuExpanded = true
                        }
                    )
            ) {
                if (isMedia && mediaUrl != null) {
                    MediaBubbleContent(
                        message = message,
                        mediaUrl = mediaUrl,
                        contentColor = contentColor,
                        secondaryTextColor = secondaryTextColor,
                        readTickColor = readTickColor,
                        isOutgoing = isOutgoing
                    )
                } else {
                    TextBubbleContent(
                        message = message,
                        contentColor = contentColor,
                        secondaryTextColor = secondaryTextColor,
                        readTickColor = readTickColor,
                        isOutgoing = isOutgoing
                    )
                }
            }

            DropdownMenu(
                expanded = menuExpanded,
                onDismissRequest = { menuExpanded = false }
            ) {
                if (message.text.isNotBlank()) {
                    DropdownMenuItem(
                        text = { Text("Copy text") },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.ContentCopy,
                                contentDescription = null,
                                modifier = Modifier.size(20.dp)
                            )
                        },
                        onClick = {
                            menuExpanded = false
                            onCopyText()
                        }
                    )
                }
                if (isMedia) {
                    DropdownMenuItem(
                        text = { Text(if (message.type == "video") "Play video" else "View photo") },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.OpenInFull,
                                contentDescription = null,
                                modifier = Modifier.size(20.dp)
                            )
                        },
                        onClick = {
                            menuExpanded = false
                            onOpenMedia()
                        }
                    )
                }
                if (isOutgoing) {
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = "Delete",
                                color = MaterialTheme.colorScheme.error
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.DeleteOutline,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(20.dp)
                            )
                        },
                        onClick = {
                            menuExpanded = false
                            onRequestDelete()
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun TextBubbleContent(
    message: MessageDto,
    contentColor: Color,
    secondaryTextColor: Color,
    readTickColor: Color,
    isOutgoing: Boolean
) {
    Column(
        modifier = Modifier.padding(horizontal = 13.dp, vertical = 8.dp)
    ) {
        Text(
            text = message.text,
            style = MaterialTheme.typography.bodyLarge,
            color = contentColor
        )
        Spacer(modifier = Modifier.height(3.dp))
        Row(
            modifier = Modifier.align(Alignment.End),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = formatMessageTime(message.createdAt),
                style = MaterialTheme.typography.labelSmall,
                color = secondaryTextColor
            )
            if (isOutgoing) {
                ReadReceiptIcon(
                    readByOther = message.readByOther,
                    tint = readTickColor
                )
            }
        }
    }
}

@Composable
private fun MediaBubbleContent(
    message: MessageDto,
    mediaUrl: String,
    contentColor: Color,
    secondaryTextColor: Color,
    readTickColor: Color,
    isOutgoing: Boolean
) {
    val context = LocalContext.current
    val isVideo = message.type == "video"
    val imageRequest = remember(mediaUrl) {
        ImageRequest.Builder(context)
            .data(mediaUrl)
            .crossfade(true)
            .build()
    }

    Column(modifier = Modifier.width(248.dp)) {
        Box(
            modifier = Modifier
                .padding(4.dp)
                .fillMaxWidth()
                .aspectRatio(if (isVideo) 16f / 10f else 4f / 3f)
                .clip(RoundedCornerShape(14.dp))
                .background(
                    if (isVideo) {
                        Brush.linearGradient(
                            colors = listOf(Color(0xFF10201E), Color(0xFF1B3A35))
                        )
                    } else {
                        SolidColor(MaterialTheme.colorScheme.surfaceContainerHighest)
                    }
                ),
            contentAlignment = Alignment.Center
        ) {
            SubcomposeAsyncImage(
                model = imageRequest,
                contentDescription = message.text.ifBlank { if (isVideo) "Video message" else "Photo message" },
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
                loading = {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(
                            strokeWidth = 2.dp,
                            color = if (isVideo) Color.White else MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(28.dp)
                        )
                    }
                },
                error = {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                if (isVideo) Color(0xFF152926)
                                else MaterialTheme.colorScheme.surfaceContainerHighest
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        if (!isVideo) {
                            Icon(
                                imageVector = Icons.Rounded.BrokenImage,
                                contentDescription = "Image unavailable",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(32.dp)
                            )
                        }
                    }
                }
            )

            // Play button overlay for videos
            if (isVideo) {
                Box(
                    modifier = Modifier
                        .size(54.dp)
                        .background(Color.Black.copy(alpha = 0.56f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = "Play video",
                        tint = Color.White,
                        modifier = Modifier.size(34.dp)
                    )
                }
            }

            // File size badge at top-start
            val mediaSize = message.mediaSize
            if (mediaSize != null && mediaSize > 0L) {
                Surface(
                    color = Color.Black.copy(alpha = 0.56f),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(8.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                    ) {
                        if (isVideo) {
                            Icon(
                                imageVector = Icons.Rounded.Videocam,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(12.dp)
                            )
                        }
                        Text(
                            text = formatFileSize(mediaSize),
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White
                        )
                    }
                }
            }

            // Overlaid timestamp pill when there's no caption
            if (message.text.isBlank()) {
                Surface(
                    color = Color.Black.copy(alpha = 0.56f),
                    shape = RoundedCornerShape(50),
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(8.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    ) {
                        Text(
                            text = formatMessageTime(message.createdAt),
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White
                        )
                        if (isOutgoing) {
                            ReadReceiptIcon(
                                readByOther = message.readByOther,
                                tint = if (message.readByOther) Color(0xFF5EEAD4) else Color.White.copy(alpha = 0.85f)
                            )
                        }
                    }
                }
            }
        }

        // Caption + footer when text is present
        if (message.text.isNotBlank()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 11.dp, vertical = 6.dp)
            ) {
                Text(
                    text = message.text,
                    style = MaterialTheme.typography.bodyMedium,
                    color = contentColor
                )
                Spacer(modifier = Modifier.height(3.dp))
                Row(
                    modifier = Modifier.align(Alignment.End),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = formatMessageTime(message.createdAt),
                        style = MaterialTheme.typography.labelSmall,
                        color = secondaryTextColor
                    )
                    if (isOutgoing) {
                        ReadReceiptIcon(
                            readByOther = message.readByOther,
                            tint = readTickColor
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ReadReceiptIcon(readByOther: Boolean, tint: Color) {
    Icon(
        imageVector = if (readByOther) Icons.Rounded.DoneAll else Icons.Rounded.Done,
        contentDescription = if (readByOther) "Read" else "Sent",
        tint = tint,
        modifier = Modifier.size(15.dp)
    )
}

@Composable
private fun TypingIndicatorBubble() {
    val transition = rememberInfiniteTransition(label = "typingDots")
    val dotAlpha0 by transition.animateFloat(
        initialValue = 0.3f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(550, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "dot0"
    )
    val dotAlpha1 by transition.animateFloat(
        initialValue = 0.3f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(550, delayMillis = 160, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "dot1"
    )
    val dotAlpha2 by transition.animateFloat(
        initialValue = 0.3f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(550, delayMillis = 320, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "dot2"
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 6.dp, bottom = 4.dp),
        horizontalArrangement = Arrangement.Start
    ) {
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            shape = RoundedCornerShape(
                topStart = 18.dp,
                topEnd = 18.dp,
                bottomEnd = 18.dp,
                bottomStart = 4.dp
            )
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                listOf(dotAlpha0, dotAlpha1, dotAlpha2).forEach { alpha ->
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .alpha(alpha)
                            .background(MaterialTheme.colorScheme.onSurfaceVariant, CircleShape)
                    )
                }
            }
        }
    }
}

@Composable
private fun UploadProgressBanner(
    uri: Uri,
    type: String,
    progress: Float
) {
    val context = LocalContext.current
    val pct = (progress * 100f).toInt().coerceIn(0, 100)
    val label = if (type == "video") "Uploading video..." else "Uploading photo..."
    val imageRequest = remember(uri) {
        ImageRequest.Builder(context).data(uri).crossfade(true).build()
    }

    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = 2.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                contentAlignment = Alignment.Center
            ) {
                SubcomposeAsyncImage(
                    model = imageRequest,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
                if (type == "video") {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier
                            .size(20.dp)
                            .background(Color.Black.copy(alpha = 0.5f), CircleShape)
                    )
                }
            }

            Column(modifier = Modifier.weight(1f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "$pct%",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))
                LinearProgressIndicator(
                    progress = { progress.coerceIn(0f, 1f) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(RoundedCornerShape(50))
                )
            }
        }
    }
}

@Composable
private fun ComposerBar(
    text: String,
    onTextChange: (String) -> Unit,
    isSending: Boolean,
    isUploading: Boolean,
    onAttachClick: () -> Unit,
    onCameraClick: () -> Unit,
    onSendClick: () -> Unit
) {
    val canSend = text.isNotBlank() && !isSending

    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        tonalElevation = 1.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Pill text input container
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                shape = RoundedCornerShape(26.dp),
                modifier = Modifier.weight(1f)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.Bottom
                ) {
                    IconButton(
                        onClick = onAttachClick,
                        enabled = !isUploading,
                        modifier = Modifier.size(44.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = "Attach photo or video",
                            tint = if (isUploading) {
                                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                    }

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .padding(vertical = 11.dp),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        if (text.isEmpty()) {
                            Text(
                                text = "Message",
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        BasicTextField(
                            value = text,
                            onValueChange = onTextChange,
                            textStyle = MaterialTheme.typography.bodyLarge.copy(
                                color = MaterialTheme.colorScheme.onSurface
                            ),
                            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                            maxLines = 5,
                            keyboardOptions = KeyboardOptions(
                                capitalization = KeyboardCapitalization.Sentences
                            ),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    AnimatedVisibility(visible = text.isEmpty()) {
                        IconButton(
                            onClick = onCameraClick,
                            enabled = !isUploading,
                            modifier = Modifier.size(44.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PhotoCamera,
                                contentDescription = "Take photo",
                                tint = if (isUploading) {
                                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                        }
                    }
                }
            }

            // Send button
            FilledIconButton(
                onClick = onSendClick,
                enabled = canSend,
                shape = CircleShape,
                colors = IconButtonDefaults.filledIconButtonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    disabledContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
                ),
                modifier = Modifier.size(48.dp)
            ) {
                if (isSending) {
                    CircularProgressIndicator(
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(20.dp)
                    )
                } else {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.Send,
                        contentDescription = "Send message",
                        modifier = Modifier.size(21.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun AttachmentSheetContent(
    onPickPhoto: () -> Unit,
    onPickVideo: () -> Unit,
    onTakePhoto: () -> Unit,
    onRecordVideo: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 20.dp)
            .padding(bottom = 24.dp)
    ) {
        Text(
            text = "Share media",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(bottom = 16.dp)
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            AttachmentTile(
                icon = Icons.Rounded.PhotoLibrary,
                label = "Photo\nLibrary",
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                iconTint = MaterialTheme.colorScheme.onPrimaryContainer,
                onClick = onPickPhoto,
                modifier = Modifier.weight(1f)
            )
            AttachmentTile(
                icon = Icons.Rounded.VideoLibrary,
                label = "Video\nLibrary",
                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                iconTint = MaterialTheme.colorScheme.onSecondaryContainer,
                onClick = onPickVideo,
                modifier = Modifier.weight(1f)
            )
        }
        Spacer(modifier = Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            AttachmentTile(
                icon = Icons.Rounded.PhotoCamera,
                label = "Take\nPhoto",
                containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                iconTint = MaterialTheme.colorScheme.onTertiaryContainer,
                onClick = onTakePhoto,
                modifier = Modifier.weight(1f)
            )
            AttachmentTile(
                icon = Icons.Rounded.Videocam,
                label = "Record\nVideo",
                containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                iconTint = MaterialTheme.colorScheme.onSurface,
                onClick = onRecordVideo,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun AttachmentTile(
    icon: ImageVector,
    label: String,
    containerColor: Color,
    iconTint: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        color = containerColor,
        shape = RoundedCornerShape(18.dp),
        modifier = modifier
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(
                color = iconTint.copy(alpha = 0.14f),
                shape = CircleShape,
                modifier = Modifier.size(42.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = iconTint,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = iconTint,
                fontWeight = FontWeight.Medium
            )
        }
    }
}

@Composable
private fun MediaPreviewComposerDialog(
    pendingMedia: PendingMedia,
    onDismiss: () -> Unit,
    onSend: (caption: String) -> Unit
) {
    val context = LocalContext.current
    val isVideo = pendingMedia.type == "video"
    var caption by remember { mutableStateOf("") }
    var fileMeta by remember { mutableStateOf<Pair<String?, Long?>>(null to null) }

    LaunchedEffect(pendingMedia.uri) {
        fileMeta = withContext(Dispatchers.IO) {
            queryUriMetadata(context, pendingMedia.uri)
        }
    }

    val imageRequest = remember(pendingMedia.uri) {
        ImageRequest.Builder(context)
            .data(pendingMedia.uri)
            .crossfade(true)
            .build()
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xFF070A0A))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {}
                )
        ) {
            // Top bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 8.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .size(44.dp)
                        .background(Color.White.copy(alpha = 0.12f), CircleShape)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Cancel",
                        tint = Color.White
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (isVideo) "Send video" else "Send photo",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White
                    )
                    val subtitleParts = buildList {
                        fileMeta.first?.takeIf { it.isNotBlank() }?.let { add(it) }
                        fileMeta.second?.takeIf { it > 0L }?.let { add(formatFileSize(it)) }
                    }
                    if (subtitleParts.isNotEmpty()) {
                        Text(
                            text = subtitleParts.joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.White.copy(alpha = 0.72f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            // Center thumbnail preview
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center
            ) {
                SubcomposeAsyncImage(
                    model = imageRequest,
                    contentDescription = if (isVideo) "Selected video preview" else "Selected photo preview",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(16.dp)),
                    loading = {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(color = Color.White, strokeWidth = 3.dp)
                        }
                    },
                    error = {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color(0xFF152926), RoundedCornerShape(16.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = if (isVideo) Icons.Rounded.Videocam else Icons.Rounded.BrokenImage,
                                contentDescription = null,
                                tint = Color.White.copy(alpha = 0.7f),
                                modifier = Modifier.size(56.dp)
                            )
                        }
                    }
                )

                if (isVideo) {
                    Surface(
                        color = Color.Black.copy(alpha = 0.62f),
                        shape = RoundedCornerShape(50),
                        modifier = Modifier.align(Alignment.Center)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Videocam,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(20.dp)
                            )
                            Text(
                                text = "Video ready to send",
                                style = MaterialTheme.typography.labelLarge,
                                color = Color.White
                            )
                        }
                    }
                }
            }

            // Caption + Cancel / Send bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color.Black.copy(alpha = 0.75f))
                    .navigationBarsPadding()
                    .imePadding()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = caption,
                    onValueChange = { caption = it },
                    placeholder = {
                        Text(
                            text = "Add a caption...",
                            color = Color.White.copy(alpha = 0.6f)
                        )
                    },
                    maxLines = 4,
                    shape = RoundedCornerShape(24.dp),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White,
                        focusedContainerColor = Color.White.copy(alpha = 0.1f),
                        unfocusedContainerColor = Color.White.copy(alpha = 0.08f),
                        focusedBorderColor = MaterialTheme.colorScheme.primary,
                        unfocusedBorderColor = Color.White.copy(alpha = 0.25f),
                        cursorColor = MaterialTheme.colorScheme.primary
                    ),
                    modifier = Modifier.weight(1f)
                )

                FilledIconButton(
                    onClick = { onSend(caption) },
                    shape = CircleShape,
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    ),
                    modifier = Modifier.size(52.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.Send,
                        contentDescription = "Send media",
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
        }
    }
}
