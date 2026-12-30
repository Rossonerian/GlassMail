package com.glassmail.app

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import kotlinx.coroutines.flow.MutableStateFlow

internal object NotificationOpenHolder {
    val pendingMessageId = MutableStateFlow<String?>(null)

    fun deliver(messageId: String?) {
        val trimmed = messageId?.takeIf(String::isNotBlank) ?: return
        pendingMessageId.value = trimmed
    }

    fun clear(messageId: String? = null) {
        if (messageId == null || pendingMessageId.value == messageId) {
            pendingMessageId.value = null
        }
    }
}

internal fun shouldHandleNotificationLaunch(flags: Int, messageId: String?): Boolean =
    (flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) == 0 && !messageId.isNullOrBlank()

internal fun extractNotificationMessageId(intent: Intent?): String? {
    if (intent == null) return null
    val messageId = intent.getStringExtra(NotificationOpenActivity.EXTRA_MESSAGE_ID)
    return if (shouldHandleNotificationLaunch(intent.flags, messageId)) messageId else null
}

class NotificationOpenActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val messageId = extractNotificationMessageId(intent)
        if (messageId != null) {
            NotificationOpenHolder.deliver(messageId)
            startActivity(
                Intent(this, MainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                },
            )
        }
        finish()
    }

    companion object {
        const val EXTRA_MESSAGE_ID = "notification_message_id"
    }
}
