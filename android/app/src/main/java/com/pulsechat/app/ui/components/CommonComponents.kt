package com.pulsechat.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pulsechat.app.ui.theme.OnlineIndicatorGreen
import com.pulsechat.app.ui.theme.PulseTealLight
import com.pulsechat.app.ui.theme.WarningAmberContainerDark
import com.pulsechat.app.ui.theme.WarningAmberContainerLight
import com.pulsechat.app.ui.theme.WarningAmberDark
import com.pulsechat.app.ui.theme.WarningAmberLight
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.abs

@Composable
fun UserAvatar(
    displayName: String,
    avatarColorHex: String,
    size: Dp = 48.dp,
    online: Boolean? = null,
    modifier: Modifier = Modifier
) {
    val bgColor = remember(avatarColorHex) { parseHexColor(avatarColorHex) }
    val contentColor = remember(bgColor) {
        if (bgColor.luminance() > 0.55f) Color(0xFF141C1B) else Color.White
    }
    val initials = remember(displayName) { computeInitials(displayName) }
    val fontSize = remember(size) { (size.value * 0.37f).coerceIn(10f, 36f).sp }
    val dotSize = remember(size) { (size.value * 0.28f).coerceIn(9f, 20f).dp }

    Box(modifier = modifier.size(size)) {
        Box(
            modifier = Modifier
                .size(size)
                .clip(CircleShape)
                .background(bgColor),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = initials,
                color = contentColor,
                fontSize = fontSize,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1
            )
        }

        if (online != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .size(dotSize)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surface)
                    .padding(1.5.dp)
                    .clip(CircleShape)
                    .background(if (online) OnlineIndicatorGreen else Color(0xFF94A3B8))
                    .border(
                        width = 0.5.dp,
                        color = Color.Black.copy(alpha = 0.08f),
                        shape = CircleShape
                    )
            )
        }
    }
}

@Composable
fun ConnectionBanner(
    isConnected: Boolean,
    serverUrl: String,
    modifier: Modifier = Modifier
) {
    val dark = isSystemInDarkTheme()
    val containerColor = if (dark) WarningAmberContainerDark else WarningAmberContainerLight
    val contentColor = if (dark) WarningAmberDark else WarningAmberLight

    AnimatedVisibility(
        visible = !isConnected,
        enter = expandVertically() + fadeIn(),
        exit = shrinkVertically() + fadeOut(),
        modifier = modifier
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(containerColor)
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.CloudOff,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = "Reconnecting to $serverUrl…",
                color = contentColor,
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

fun formatRelativeTime(timestampMs: Long): String {
    if (timestampMs <= 0L) return ""
    val now = System.currentTimeMillis()
    val diff = now - timestampMs
    if (diff < 60_000L && diff >= -60_000L) return "now"

    val today = Calendar.getInstance()
    val target = Calendar.getInstance().apply { timeInMillis = timestampMs }

    return when {
        isSameDay(today, target) ->
            SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date(timestampMs))
        isYesterday(today, target) -> "Yesterday"
        abs(diff) < 7L * 24 * 60 * 60 * 1000L ->
            SimpleDateFormat("EEE", Locale.getDefault()).format(Date(timestampMs))
        today.get(Calendar.YEAR) == target.get(Calendar.YEAR) ->
            SimpleDateFormat("MMM d", Locale.getDefault()).format(Date(timestampMs))
        else ->
            SimpleDateFormat("MM/dd/yy", Locale.getDefault()).format(Date(timestampMs))
    }
}

fun formatMessageTime(timestampMs: Long): String {
    if (timestampMs <= 0L) return ""
    return SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date(timestampMs))
}

fun formatDateHeader(timestampMs: Long): String {
    if (timestampMs <= 0L) return ""
    val today = Calendar.getInstance()
    val target = Calendar.getInstance().apply { timeInMillis = timestampMs }

    return when {
        isSameDay(today, target) -> "Today"
        isYesterday(today, target) -> "Yesterday"
        today.get(Calendar.YEAR) == target.get(Calendar.YEAR) ->
            SimpleDateFormat("EEEE, MMM d", Locale.getDefault()).format(Date(timestampMs))
        else ->
            SimpleDateFormat("MMM d, yyyy", Locale.getDefault()).format(Date(timestampMs))
    }
}

fun formatFileSize(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    val kb = 1024.0
    val mb = kb * 1024.0
    val gb = mb * 1024.0
    return when {
        bytes < kb -> "$bytes B"
        bytes < mb -> String.format(Locale.getDefault(), "%.1f KB", bytes / kb)
        bytes < gb -> String.format(Locale.getDefault(), "%.1f MB", bytes / mb)
        else -> String.format(Locale.getDefault(), "%.2f GB", bytes / gb)
    }
}

private fun parseHexColor(hex: String): Color {
    val cleaned = hex.trim().removePrefix("#")
    return try {
        val colorInt = android.graphics.Color.parseColor(
            when (cleaned.length) {
                6 -> "#$cleaned"
                8 -> "#$cleaned"
                else -> return PulseTealLight
            }
        )
        Color(colorInt)
    } catch (_: Exception) {
        PulseTealLight
    }
}

private fun computeInitials(displayName: String): String {
    val parts = displayName.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
    return when {
        parts.isEmpty() -> "?"
        parts.size == 1 -> parts[0].take(2).uppercase(Locale.getDefault())
        else -> (parts[0].take(1) + parts[1].take(1)).uppercase(Locale.getDefault())
    }
}

private fun isSameDay(a: Calendar, b: Calendar): Boolean =
    a.get(Calendar.YEAR) == b.get(Calendar.YEAR) &&
        a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR)

private fun isYesterday(today: Calendar, target: Calendar): Boolean {
    val yesterday = (today.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, -1) }
    return isSameDay(yesterday, target)
}
