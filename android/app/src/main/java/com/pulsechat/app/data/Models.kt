package com.pulsechat.app.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class UserDto(
    val id: String,
    val username: String,
    @SerialName("display_name") val displayName: String,
    val bio: String = "",
    @SerialName("avatar_color") val avatarColor: String = "#0D9488",
    val online: Boolean = false,
    @SerialName("last_seen") val lastSeen: Long = 0L
)

@Serializable
data class MessageDto(
    val id: String,
    @SerialName("conversation_id") val conversationId: String,
    @SerialName("sender_id") val senderId: String,
    @SerialName("sender_username") val senderUsername: String,
    val type: String, // "text" | "image" | "video"
    val text: String = "",
    @SerialName("media_url") val mediaUrl: String? = null,
    @SerialName("media_mime") val mediaMime: String? = null,
    @SerialName("media_size") val mediaSize: Long? = null,
    @SerialName("media_name") val mediaName: String? = null,
    @SerialName("created_at") val createdAt: Long = 0L,
    @SerialName("read_by_other") val readByOther: Boolean = false,
    @SerialName("client_temp_id") val clientTempId: String? = null
)

@Serializable
data class ConversationDto(
    val id: String,
    val peer: UserDto,
    @SerialName("last_message") val lastMessage: MessageDto? = null,
    @SerialName("unread_count") val unreadCount: Int = 0,
    @SerialName("updated_at") val updatedAt: Long = 0L
)

@Serializable
data class AuthResponse(
    val token: String,
    val user: UserDto
)

sealed interface WsEvent {
    data class Connected(val userId: String, val onlineUserIds: List<String>) : WsEvent
    data class Presence(val userId: String, val online: Boolean, val lastSeen: Long) : WsEvent
    data class MessageNew(val message: MessageDto, val conversationId: String) : WsEvent
    data class MessageDeleted(val messageId: String, val conversationId: String) : WsEvent
    data class Typing(val conversationId: String, val userId: String, val isTyping: Boolean) : WsEvent
    data class ReadReceipt(val conversationId: String, val userId: String, val readAt: Long) : WsEvent
}

// Internal request / response envelopes for PulseChat REST API

@Serializable
internal data class HealthResponse(
    val status: String = "",
    val version: String = "",
    @SerialName("users_count") val usersCount: Int = 0
)

@Serializable
internal data class ErrorEnvelope(
    val error: String? = null,
    val message: String? = null
)

@Serializable
internal data class RegisterRequest(
    val username: String,
    @SerialName("display_name") val displayName: String,
    val password: String
)

@Serializable
internal data class LoginRequest(
    val username: String,
    val password: String
)

@Serializable
internal data class UpdateProfileRequest(
    @SerialName("display_name") val displayName: String,
    val bio: String
)

@Serializable
internal data class UsersListResponse(
    val users: List<UserDto> = emptyList()
)

@Serializable
internal data class ConversationsListResponse(
    val conversations: List<ConversationDto> = emptyList()
)

@Serializable
internal data class CreateConversationRequest(
    val username: String
)

@Serializable
internal data class MessagesListResponse(
    val messages: List<MessageDto> = emptyList()
)

@Serializable
internal data class SendTextMessageRequest(
    val text: String,
    @SerialName("client_temp_id") val clientTempId: String? = null
)

@Serializable
internal data class ReadReceiptResponse(
    @SerialName("read_at") val readAt: Long = 0L,
    @SerialName("conversation_id") val conversationId: String = ""
)
