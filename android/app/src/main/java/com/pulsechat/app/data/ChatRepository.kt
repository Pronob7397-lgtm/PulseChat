package com.pulsechat.app.data

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

class ChatRepository(
    context: Context,
    private val preferencesStore: PreferencesStore = PreferencesStore(context.applicationContext),
    private val apiClient: ApiClient = ApiClient()
) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val wsManager = WebSocketManager(apiClient.okHttpClient, apiClient.json)

    private val _serverUrl = MutableStateFlow(PreferencesStore.DEFAULT_SERVER_URL)
    val serverUrl: StateFlow<String> = _serverUrl.asStateFlow()

    private val _currentUser = MutableStateFlow<UserDto?>(null)
    val currentUser: StateFlow<UserDto?> = _currentUser.asStateFlow()

    private val _authToken = MutableStateFlow<String?>(null)
    val authToken: StateFlow<String?> = _authToken.asStateFlow()

    val isConnected: StateFlow<Boolean> = wsManager.isConnected

    private val _isInitialized = MutableStateFlow(false)
    val isInitialized: StateFlow<Boolean> = _isInitialized.asStateFlow()

    private val _conversations = MutableStateFlow<List<ConversationDto>>(emptyList())
    val conversations: StateFlow<List<ConversationDto>> = _conversations.asStateFlow()

    private val _messagesByConversation = MutableStateFlow<Map<String, List<MessageDto>>>(emptyMap())
    val messagesByConversation: StateFlow<Map<String, List<MessageDto>>> = _messagesByConversation.asStateFlow()

    private val _typingUsers = MutableStateFlow<Map<String, Set<String>>>(emptyMap())
    val typingUsers: StateFlow<Map<String, Set<String>>> = _typingUsers.asStateFlow()

    private val typingExpiryJobs = ConcurrentHashMap<String, Job>()

    init {
        scope.launch {
            wsManager.events.collect { event ->
                handleWsEvent(event)
            }
        }

        scope.launch {
            val session = preferencesStore.loadSession()
            _serverUrl.value = session.serverUrl
            _authToken.value = session.token
            _currentUser.value = session.user
            _isInitialized.value = true

            if (!session.token.isNullOrBlank()) {
                wsManager.connect(session.serverUrl, session.token)
                // Verify profile and hydrate conversations in background
                apiClient.getMe(session.serverUrl, session.token)
                    .onSuccess { user ->
                        _currentUser.value = user
                        preferencesStore.saveUser(user)
                    }
                    .onFailure { err ->
                        if (err is ApiException && err.statusCode == 401) {
                            logout()
                            return@launch
                        }
                    }
                refreshConversations()
            }
        }
    }

    suspend fun testServer(url: String): Result<Unit> =
        apiClient.testHealth(url).map { Unit }

    suspend fun setServerUrl(url: String) {
        val normalized = preferencesStore.saveServerUrl(url)
        val changed = normalized != _serverUrl.value
        _serverUrl.value = normalized

        val token = _authToken.value
        if (!token.isNullOrBlank()) {
            wsManager.disconnect()
            wsManager.connect(normalized, token)
            if (changed) {
                refreshConversations()
            }
        }
    }

    suspend fun register(username: String, displayName: String, password: String): Result<UserDto> {
        val base = _serverUrl.value
        return apiClient.register(base, username, displayName, password).map { auth ->
            onAuthenticated(base, auth)
            auth.user
        }
    }

    suspend fun login(username: String, password: String): Result<UserDto> {
        val base = _serverUrl.value
        return apiClient.login(base, username, password).map { auth ->
            onAuthenticated(base, auth)
            auth.user
        }
    }

    private suspend fun onAuthenticated(serverUrl: String, auth: AuthResponse) {
        preferencesStore.saveAuthSession(auth.token, auth.user)
        _authToken.value = auth.token
        _currentUser.value = auth.user
        _conversations.value = emptyList()
        _messagesByConversation.value = emptyMap()
        _typingUsers.value = emptyMap()
        wsManager.connect(serverUrl, auth.token)
        refreshConversations()
    }

    suspend fun logout() {
        wsManager.disconnect()
        typingExpiryJobs.values.forEach { it.cancel() }
        typingExpiryJobs.clear()
        preferencesStore.clearAuthSession()
        _authToken.value = null
        _currentUser.value = null
        _conversations.value = emptyList()
        _messagesByConversation.value = emptyMap()
        _typingUsers.value = emptyMap()
    }

    suspend fun updateProfile(displayName: String, bio: String): Result<UserDto> {
        val token = requireToken().getOrElse { return Result.failure(it) }
        return apiClient.updateProfile(_serverUrl.value, token, displayName, bio).onSuccess { updated ->
            _currentUser.value = updated
            preferencesStore.saveUser(updated)
        }
    }

    suspend fun searchUsers(query: String): Result<List<UserDto>> {
        val token = requireToken().getOrElse { return Result.failure(it) }
        return apiClient.searchUsers(_serverUrl.value, token, query)
    }

    suspend fun refreshConversations(): Result<List<ConversationDto>> {
        val token = requireToken().getOrElse { return Result.failure(it) }
        return apiClient.getConversations(_serverUrl.value, token).onSuccess { list ->
            _conversations.value = list.sortedByDescending { it.updatedAt }
        }
    }

    suspend fun openOrCreateConversation(username: String): Result<ConversationDto> {
        val token = requireToken().getOrElse { return Result.failure(it) }
        return apiClient.openOrCreateConversation(_serverUrl.value, token, username).onSuccess { conv ->
            upsertConversation(conv)
        }
    }

    suspend fun loadMessages(conversationId: String): Result<List<MessageDto>> {
        val token = requireToken().getOrElse { return Result.failure(it) }
        return apiClient.getMessages(_serverUrl.value, token, conversationId).onSuccess { messages ->
            val sorted = messages.sortedBy { it.createdAt }
            _messagesByConversation.update { current ->
                current + (conversationId to sorted)
            }
        }
    }

    suspend fun sendTextMessage(conversationId: String, text: String): Result<MessageDto> {
        val token = requireToken().getOrElse { return Result.failure(it) }
        val tempId = UUID.randomUUID().toString()
        return apiClient.sendTextMessage(
            serverUrl = _serverUrl.value,
            token = token,
            conversationId = conversationId,
            text = text,
            clientTempId = tempId
        ).onSuccess { sent ->
            appendOrReplaceMessage(sent, incrementUnreadIfIncoming = false)
        }
    }

    suspend fun sendMediaMessage(
        conversationId: String,
        uri: Uri,
        type: String,
        caption: String = "",
        onProgress: (Float) -> Unit = {}
    ): Result<MessageDto> {
        val token = requireToken().getOrElse { return Result.failure(it) }
        val tempId = UUID.randomUUID().toString()
        return apiClient.sendMediaMessage(
            serverUrl = _serverUrl.value,
            token = token,
            conversationId = conversationId,
            contentResolver = appContext.contentResolver,
            uri = uri,
            type = type,
            caption = caption,
            clientTempId = tempId,
            onProgress = { progress ->
                scope.launch(Dispatchers.Main.immediate) {
                    onProgress(progress)
                }
            }
        ).onSuccess { sent ->
            appendOrReplaceMessage(sent, incrementUnreadIfIncoming = false)
        }
    }

    suspend fun markRead(conversationId: String) {
        val token = _authToken.value ?: return
        _conversations.update { list ->
            list.map { conv ->
                if (conv.id == conversationId && conv.unreadCount > 0) {
                    conv.copy(unreadCount = 0)
                } else {
                    conv
                }
            }
        }
        apiClient.markRead(_serverUrl.value, token, conversationId)
    }

    suspend fun deleteMessage(conversationId: String, messageId: String): Result<Unit> {
        val token = requireToken().getOrElse { return Result.failure(it) }
        return apiClient.deleteMessage(_serverUrl.value, token, messageId).onSuccess {
            removeMessage(conversationId, messageId)
        }
    }

    fun sendTyping(conversationId: String, isTyping: Boolean) {
        wsManager.sendTyping(conversationId, isTyping)
    }

    fun resolveMediaUrl(relativeOrAbsoluteUrl: String): String {
        val base = PreferencesStore.normalizeServerUrl(_serverUrl.value)
        val fullUrl = when {
            relativeOrAbsoluteUrl.startsWith("http://", ignoreCase = true) ||
                relativeOrAbsoluteUrl.startsWith("https://", ignoreCase = true) -> relativeOrAbsoluteUrl
            relativeOrAbsoluteUrl.startsWith("/") -> "$base$relativeOrAbsoluteUrl"
            else -> "$base/$relativeOrAbsoluteUrl"
        }

        val token = _authToken.value
        if (token.isNullOrBlank() || TOKEN_QUERY_REGEX.containsMatchIn(fullUrl)) {
            return fullUrl
        }
        val encoded = URLEncoder.encode(token, StandardCharsets.UTF_8.name())
        val separator = if (fullUrl.contains("?")) "&" else "?"
        return "$fullUrl${separator}token=$encoded"
    }

    fun getPeer(conversationId: String): UserDto? =
        _conversations.value.firstOrNull { it.id == conversationId }?.peer

    private fun requireToken(): Result<String> {
        val token = _authToken.value
        return if (!token.isNullOrBlank()) {
            Result.success(token)
        } else {
            Result.failure(IllegalStateException("Not signed in."))
        }
    }

    private fun handleWsEvent(event: WsEvent) {
        when (event) {
            is WsEvent.Connected -> {
                val onlineSet = event.onlineUserIds.toSet()
                _conversations.update { list ->
                    list.map { conv ->
                        val isOnline = onlineSet.contains(conv.peer.id)
                        if (conv.peer.online != isOnline) {
                            conv.copy(peer = conv.peer.copy(online = isOnline))
                        } else {
                            conv
                        }
                    }
                }
            }

            is WsEvent.Presence -> {
                _conversations.update { list ->
                    list.map { conv ->
                        if (conv.peer.id == event.userId) {
                            conv.copy(
                                peer = conv.peer.copy(
                                    online = event.online,
                                    lastSeen = if (event.lastSeen > 0L) event.lastSeen else conv.peer.lastSeen
                                )
                            )
                        } else {
                            conv
                        }
                    }
                }
            }

            is WsEvent.MessageNew -> {
                val convExists = _conversations.value.any { it.id == event.conversationId }
                appendOrReplaceMessage(event.message, incrementUnreadIfIncoming = true)
                clearTypingUser(event.conversationId, event.message.senderId)
                if (!convExists) {
                    scope.launch { refreshConversations() }
                }
            }

            is WsEvent.MessageDeleted -> {
                removeMessage(event.conversationId, event.messageId)
            }

            is WsEvent.Typing -> {
                if (event.userId == _currentUser.value?.id) return
                if (event.isTyping) {
                    addTypingUser(event.conversationId, event.userId)
                } else {
                    clearTypingUser(event.conversationId, event.userId)
                }
            }

            is WsEvent.ReadReceipt -> {
                val myId = _currentUser.value?.id ?: return
                if (event.userId == myId) {
                    _conversations.update { list ->
                        list.map { conv ->
                            if (conv.id == event.conversationId && conv.unreadCount > 0) {
                                conv.copy(unreadCount = 0)
                            } else {
                                conv
                            }
                        }
                    }
                    return
                }

                _messagesByConversation.update { map ->
                    val existing = map[event.conversationId] ?: return@update map
                    val updated = existing.map { msg ->
                        if (msg.senderId == myId && !msg.readByOther && msg.createdAt <= event.readAt) {
                            msg.copy(readByOther = true)
                        } else {
                            msg
                        }
                    }
                    map + (event.conversationId to updated)
                }

                _conversations.update { list ->
                    list.map { conv ->
                        val last = conv.lastMessage
                        if (conv.id == event.conversationId && last != null &&
                            last.senderId == myId && !last.readByOther && last.createdAt <= event.readAt
                        ) {
                            conv.copy(lastMessage = last.copy(readByOther = true))
                        } else {
                            conv
                        }
                    }
                }
            }
        }
    }

    private fun appendOrReplaceMessage(message: MessageDto, incrementUnreadIfIncoming: Boolean) {
        val convId = message.conversationId
        var wasNewMessage = false

        _messagesByConversation.update { map ->
            val current = map[convId].orEmpty()
            val existingIdx = current.indexOfFirst {
                it.id == message.id ||
                    (!message.clientTempId.isNullOrBlank() && it.clientTempId == message.clientTempId)
            }
            val updatedList = if (existingIdx >= 0) {
                current.toMutableList().apply { set(existingIdx, message) }
            } else {
                wasNewMessage = true
                (current + message).sortedBy { it.createdAt }
            }
            map + (convId to updatedList)
        }

        val isIncoming = message.senderId != _currentUser.value?.id
        _conversations.update { list ->
            val idx = list.indexOfFirst { it.id == convId }
            if (idx < 0) return@update list
            val conv = list[idx]
            val shouldIncrementUnread = incrementUnreadIfIncoming && wasNewMessage && isIncoming
            val updated = conv.copy(
                lastMessage = if ((conv.lastMessage?.createdAt ?: 0L) <= message.createdAt) {
                    message
                } else {
                    conv.lastMessage
                },
                unreadCount = if (shouldIncrementUnread) conv.unreadCount + 1 else conv.unreadCount,
                updatedAt = maxOf(conv.updatedAt, message.createdAt)
            )
            list.toMutableList().apply { set(idx, updated) }.sortedByDescending { it.updatedAt }
        }
    }

    private fun removeMessage(conversationId: String, messageId: String) {
        var remainingLast: MessageDto? = null
        var hadConversationMessages = false

        _messagesByConversation.update { map ->
            val current = map[conversationId] ?: return@update map
            hadConversationMessages = true
            val filtered = current.filterNot { it.id == messageId }
            remainingLast = filtered.lastOrNull()
            map + (conversationId to filtered)
        }

        var needsRefresh = false
        _conversations.update { list ->
            list.map { conv ->
                if (conv.id == conversationId && conv.lastMessage?.id == messageId) {
                    if (hadConversationMessages) {
                        conv.copy(lastMessage = remainingLast)
                    } else {
                        needsRefresh = true
                        conv
                    }
                } else {
                    conv
                }
            }
        }
        if (needsRefresh) {
            scope.launch { refreshConversations() }
        }
    }

    private fun upsertConversation(conversation: ConversationDto) {
        _conversations.update { list ->
            val filtered = list.filterNot { it.id == conversation.id }
            (filtered + conversation).sortedByDescending { it.updatedAt }
        }
    }

    private fun addTypingUser(conversationId: String, userId: String) {
        _typingUsers.update { map ->
            val set = map[conversationId].orEmpty() + userId
            map + (conversationId to set)
        }
        val key = "$conversationId:$userId"
        typingExpiryJobs[key]?.cancel()
        typingExpiryJobs[key] = scope.launch {
            delay(5_000L)
            clearTypingUser(conversationId, userId)
        }
    }

    private fun clearTypingUser(conversationId: String, userId: String) {
        val key = "$conversationId:$userId"
        typingExpiryJobs.remove(key)?.cancel()
        _typingUsers.update { map ->
            val current = map[conversationId] ?: return@update map
            val updated = current - userId
            if (updated.isEmpty()) map - conversationId else map + (conversationId to updated)
        }
    }

    companion object {
        private val TOKEN_QUERY_REGEX = Regex("[?&]token=")
    }
}
