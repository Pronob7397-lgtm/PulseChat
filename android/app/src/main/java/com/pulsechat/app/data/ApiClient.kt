package com.pulsechat.app.data

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okio.BufferedSink
import java.io.IOException
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.concurrent.TimeUnit

class ApiException(val statusCode: Int, override val message: String) : IOException(message)

class ApiClient(
    val okHttpClient: OkHttpClient = defaultOkHttpClient(),
    val json: Json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        encodeDefaults = true
    }
) {
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    suspend fun testHealth(serverUrl: String): Result<HealthResponse> = runApiCall {
        val base = PreferencesStore.normalizeServerUrl(serverUrl)
        val request = Request.Builder()
            .url("$base/api/health")
            .get()
            .build()
        executeAndDecode(request)
    }

    suspend fun register(
        serverUrl: String,
        username: String,
        displayName: String,
        password: String
    ): Result<AuthResponse> = runApiCall {
        val base = PreferencesStore.normalizeServerUrl(serverUrl)
        val body = json.encodeToString(
            RegisterRequest(
                username = username.trim().lowercase(),
                displayName = displayName.trim(),
                password = password
            )
        ).toRequestBody(jsonMediaType)

        val request = Request.Builder()
            .url("$base/api/auth/register")
            .post(body)
            .build()
        executeAndDecode(request)
    }

    suspend fun login(
        serverUrl: String,
        username: String,
        password: String
    ): Result<AuthResponse> = runApiCall {
        val base = PreferencesStore.normalizeServerUrl(serverUrl)
        val body = json.encodeToString(
            LoginRequest(
                username = username.trim().lowercase(),
                password = password
            )
        ).toRequestBody(jsonMediaType)

        val request = Request.Builder()
            .url("$base/api/auth/login")
            .post(body)
            .build()
        executeAndDecode(request)
    }

    suspend fun getMe(serverUrl: String, token: String): Result<UserDto> = runApiCall {
        val base = PreferencesStore.normalizeServerUrl(serverUrl)
        val request = Request.Builder()
            .url("$base/api/users/me")
            .header("Authorization", "Bearer $token")
            .get()
            .build()
        executeAndDecode(request)
    }

    suspend fun updateProfile(
        serverUrl: String,
        token: String,
        displayName: String,
        bio: String
    ): Result<UserDto> = runApiCall {
        val base = PreferencesStore.normalizeServerUrl(serverUrl)
        val body = json.encodeToString(
            UpdateProfileRequest(
                displayName = displayName.trim(),
                bio = bio.trim()
            )
        ).toRequestBody(jsonMediaType)

        val request = Request.Builder()
            .url("$base/api/users/me")
            .header("Authorization", "Bearer $token")
            .patch(body)
            .build()
        executeAndDecode(request)
    }

    suspend fun searchUsers(
        serverUrl: String,
        token: String,
        query: String
    ): Result<List<UserDto>> = runApiCall {
        val base = PreferencesStore.normalizeServerUrl(serverUrl)
        val encoded = URLEncoder.encode(query.trim(), StandardCharsets.UTF_8.name())
        val request = Request.Builder()
            .url("$base/api/users/search?q=$encoded")
            .header("Authorization", "Bearer $token")
            .get()
            .build()
        executeAndDecode<UsersListResponse>(request).users
    }

    suspend fun getConversations(
        serverUrl: String,
        token: String
    ): Result<List<ConversationDto>> = runApiCall {
        val base = PreferencesStore.normalizeServerUrl(serverUrl)
        val request = Request.Builder()
            .url("$base/api/conversations")
            .header("Authorization", "Bearer $token")
            .get()
            .build()
        executeAndDecode<ConversationsListResponse>(request).conversations
    }

    suspend fun openOrCreateConversation(
        serverUrl: String,
        token: String,
        username: String
    ): Result<ConversationDto> = runApiCall {
        val base = PreferencesStore.normalizeServerUrl(serverUrl)
        val body = json.encodeToString(
            CreateConversationRequest(username = username.trim().lowercase())
        ).toRequestBody(jsonMediaType)

        val request = Request.Builder()
            .url("$base/api/conversations")
            .header("Authorization", "Bearer $token")
            .post(body)
            .build()
        executeAndDecode(request)
    }

    suspend fun getMessages(
        serverUrl: String,
        token: String,
        conversationId: String,
        limit: Int = 100
    ): Result<List<MessageDto>> = runApiCall {
        val base = PreferencesStore.normalizeServerUrl(serverUrl)
        val safeConvId = encodePathSegment(conversationId)
        val request = Request.Builder()
            .url("$base/api/conversations/$safeConvId/messages?limit=$limit")
            .header("Authorization", "Bearer $token")
            .get()
            .build()
        executeAndDecode<MessagesListResponse>(request).messages
    }

    suspend fun sendTextMessage(
        serverUrl: String,
        token: String,
        conversationId: String,
        text: String,
        clientTempId: String? = null
    ): Result<MessageDto> = runApiCall {
        val base = PreferencesStore.normalizeServerUrl(serverUrl)
        val safeConvId = encodePathSegment(conversationId)
        val body = json.encodeToString(
            SendTextMessageRequest(text = text, clientTempId = clientTempId)
        ).toRequestBody(jsonMediaType)

        val request = Request.Builder()
            .url("$base/api/conversations/$safeConvId/messages")
            .header("Authorization", "Bearer $token")
            .post(body)
            .build()
        executeAndDecode(request)
    }

    suspend fun sendMediaMessage(
        serverUrl: String,
        token: String,
        conversationId: String,
        contentResolver: ContentResolver,
        uri: Uri,
        type: String,
        caption: String = "",
        clientTempId: String? = null,
        onProgress: (Float) -> Unit = {}
    ): Result<MessageDto> = runApiCall {
        val base = PreferencesStore.normalizeServerUrl(serverUrl)
        val safeConvId = encodePathSegment(conversationId)

        val (fileName, fileSize) = queryUriMetadata(contentResolver, uri, type)
        val rawMime = contentResolver.getType(uri)
            ?: guessMimeType(fileName, type)
        val mediaType = rawMime.toMediaTypeOrNull()
            ?: if (type == "video") "video/mp4".toMediaType() else "image/jpeg".toMediaType()

        val streamingBody = StreamingUriRequestBody(
            contentResolver = contentResolver,
            uri = uri,
            contentType = mediaType,
            knownLength = fileSize,
            onProgress = onProgress
        )

        val multipartBuilder = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("type", type)
            .addFormDataPart("file", fileName, streamingBody)

        if (caption.isNotBlank()) {
            multipartBuilder.addFormDataPart("text", caption.trim())
        }
        if (!clientTempId.isNullOrBlank()) {
            multipartBuilder.addFormDataPart("client_temp_id", clientTempId)
        }

        val request = Request.Builder()
            .url("$base/api/conversations/$safeConvId/messages")
            .header("Authorization", "Bearer $token")
            .post(multipartBuilder.build())
            .build()

        executeAndDecode(request)
    }

    suspend fun markRead(
        serverUrl: String,
        token: String,
        conversationId: String
    ): Result<Long> = runApiCall {
        val base = PreferencesStore.normalizeServerUrl(serverUrl)
        val safeConvId = encodePathSegment(conversationId)
        val request = Request.Builder()
            .url("$base/api/conversations/$safeConvId/read")
            .header("Authorization", "Bearer $token")
            .post("{}".toRequestBody(jsonMediaType))
            .build()
        executeAndDecode<ReadReceiptResponse>(request).readAt
    }

    suspend fun deleteMessage(
        serverUrl: String,
        token: String,
        messageId: String
    ): Result<Unit> = runApiCall {
        val base = PreferencesStore.normalizeServerUrl(serverUrl)
        val safeId = encodePathSegment(messageId)
        val request = Request.Builder()
            .url("$base/api/messages/$safeId")
            .header("Authorization", "Bearer $token")
            .delete()
            .build()

        okHttpClient.newCall(request).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw ApiException(response.code, parseErrorMessage(raw, response.code))
            }
        }
    }

    private suspend inline fun <T> runApiCall(crossinline block: () -> T): Result<T> =
        withContext(Dispatchers.IO) {
            try {
                Result.success(block())
            } catch (e: ApiException) {
                Result.failure(e)
            } catch (e: IOException) {
                val friendly = e.localizedMessage?.takeIf { it.isNotBlank() }
                    ?: "Could not reach server. Check the URL and Wi-Fi connection."
                Result.failure(IOException(friendly, e))
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    private inline fun <reified T> executeAndDecode(request: Request): T {
        okHttpClient.newCall(request).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw ApiException(response.code, parseErrorMessage(raw, response.code))
            }
            return json.decodeFromString(raw)
        }
    }

    private fun parseErrorMessage(rawBody: String, statusCode: Int): String {
        if (rawBody.isNotBlank()) {
            val parsed = runCatching { json.decodeFromString<ErrorEnvelope>(rawBody) }.getOrNull()
            val msg = parsed?.error ?: parsed?.message
            if (!msg.isNullOrBlank()) return msg
        }
        return when (statusCode) {
            400 -> "Invalid request."
            401 -> "Invalid credentials or session expired."
            403 -> "You don't have permission for that action."
            404 -> "Not found."
            409 -> "Already exists."
            413 -> "File is too large (max 100 MB)."
            in 500..599 -> "Server error ($statusCode)."
            else -> "Request failed (HTTP $statusCode)."
        }
    }

    private fun encodePathSegment(value: String): String =
        URLEncoder.encode(value, StandardCharsets.UTF_8.name()).replace("+", "%20")

    private fun queryUriMetadata(
        contentResolver: ContentResolver,
        uri: Uri,
        type: String
    ): Pair<String, Long> {
        var displayName: String? = null
        var size = -1L

        runCatching {
            contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (nameIdx >= 0 && !cursor.isNull(nameIdx)) {
                        displayName = cursor.getString(nameIdx)
                    }
                    val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) {
                        size = cursor.getLong(sizeIdx)
                    }
                }
            }
        }

        if (size <= 0L) {
            runCatching {
                contentResolver.openAssetFileDescriptor(uri, "r")?.use { afd ->
                    if (afd.length >= 0L) size = afd.length
                }
            }
        }

        val defaultExt = if (type == "video") "mp4" else "jpg"
        val resolvedName = displayName?.takeIf { it.isNotBlank() }
            ?: run {
                val mime = contentResolver.getType(uri)
                val ext = mime?.let { MimeTypeMap.getSingleton().getExtensionFromMimeType(it) }
                    ?: defaultExt
                "${type}_${System.currentTimeMillis()}.$ext"
            }

        return resolvedName to size
    }

    private fun guessMimeType(fileName: String, type: String): String {
        val ext = fileName.substringAfterLast('.', "").lowercase()
        val fromMap = if (ext.isNotEmpty()) {
            MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
        } else {
            null
        }
        return fromMap ?: if (type == "video") "video/mp4" else "image/jpeg"
    }

    /**
     * Streams a ContentResolver Uri directly into OkHttp's sink in small chunks so large videos
     * never load completely into memory while reporting smooth upload progress.
     */
    private class StreamingUriRequestBody(
        private val contentResolver: ContentResolver,
        private val uri: Uri,
        private val contentType: MediaType,
        private val knownLength: Long,
        private val onProgress: (Float) -> Unit
    ) : RequestBody() {

        override fun contentType(): MediaType = contentType

        override fun contentLength(): Long = if (knownLength > 0L) knownLength else -1L

        override fun writeTo(sink: BufferedSink) {
            val input = contentResolver.openInputStream(uri)
                ?: throw IOException("Unable to open selected file")

            input.use { stream ->
                val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                var totalRead = 0L
                var lastReported = -1f
                var lastReportTime = 0L

                while (true) {
                    val read = stream.read(buffer)
                    if (read == -1) break
                    sink.write(buffer, 0, read)
                    totalRead += read

                    if (knownLength > 0L) {
                        val progress = (totalRead.toFloat() / knownLength.toFloat()).coerceIn(0f, 1f)
                        val now = System.currentTimeMillis()
                        if (progress >= 1f || progress - lastReported >= 0.02f || now - lastReportTime >= 100L) {
                            lastReported = progress
                            lastReportTime = now
                            onProgress(progress)
                        }
                    }
                }
                if (knownLength > 0L && lastReported < 1f) {
                    onProgress(1f)
                }
            }
        }
    }

    companion object {
        private const val DEFAULT_BUFFER_SIZE = 16 * 1024

        fun defaultOkHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(180, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }
}
