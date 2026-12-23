package com.example.data

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

enum class AssistantLanguage(val label: String, val speechLocale: String) {
    AUTO("Auto", "en-IN"),
    HINDI("Hindi", "hi-IN"),
    HINGLISH("Hinglish", "en-IN"),
    ENGLISH("English", "en-IN");

    companion object {
        fun fromRaw(raw: String?): AssistantLanguage =
            entries.firstOrNull { it.name == raw } ?: AUTO
    }
}

enum class MemoryCategory(val label: String) {
    NAAM("Naam"),
    BHASHA("Bhasha"),
    AADAT("Aadat"),
    PASAND("Pasand"),
    CONTACT("Contact"),
    DUSRA("Dusra");

    companion object {
        fun fromRaw(raw: String?): MemoryCategory =
            entries.firstOrNull { it.name == raw } ?: DUSRA
    }
}

enum class MemorySource {
    MANUAL,
    AUTO;

    companion object {
        fun fromRaw(raw: String?): MemorySource =
            entries.firstOrNull { it.name == raw } ?: MANUAL
    }
}

enum class MessageRole {
    USER,
    ASSISTANT,
    SYSTEM;

    companion object {
        fun fromRaw(raw: String?): MessageRole =
            entries.firstOrNull { it.name == raw } ?: ASSISTANT
    }
}

@Keep
@IgnoreExtraProperties
data class WebSource(
    val title: String = "",
    val url: String = ""
)

@Keep
@IgnoreExtraProperties
data class UserProfile(
    @DocumentId val id: String = "",
    val userId: String = "",
    val displayName: String = "",
    val preferredLanguage: String = AssistantLanguage.AUTO.name,
    val voiceEnabled: Boolean = true,
    val themeMode: String = "DARK",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class MemoryItem(
    @DocumentId val id: String = "",
    val userId: String = "",
    val category: String = MemoryCategory.DUSRA.name,
    val title: String = "",
    val content: String = "",
    val source: String = MemorySource.MANUAL.name,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class ReminderItem(
    @DocumentId val id: String = "",
    val userId: String = "",
    val title: String = "",
    val details: String = "",
    val dueText: String = "",
    val completed: Boolean = false,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class ChatMessage(
    @DocumentId val id: String = "",
    val userId: String = "",
    val role: String = MessageRole.ASSISTANT.name,
    val text: String = "",
    val language: String = AssistantLanguage.HINGLISH.name,
    val actionSummary: String = "",
    val attachmentName: String = "",
    val attachmentType: String = "",
    val webSources: List<WebSource> = emptyList(),
    val safetyFlag: Boolean = false,
    val safetyReason: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

sealed interface StreamUiState<out T> {
    data object Loading : StreamUiState<Nothing>
    data class Success<T>(val data: T) : StreamUiState<T>
    data class Error(val message: String) : StreamUiState<Nothing>
}

data class AttachmentPayload(
    val name: String,
    val type: String, // IMAGE, PDF, TEXT
    val mimeType: String,
    val sizeBytes: Long,
    val uriString: String,
    val extractedText: String = "",
    val injectionDetected: Boolean = false
)

data class ContactMatch(
    val name: String,
    val phoneNumber: String,
    val label: String = "Mobile"
)

sealed interface PendingConfirmation {
    val title: String
    val summary: String
    val confirmLabel: String

    data class CallConfirm(
        val contactName: String,
        val phoneNumber: String
    ) : PendingConfirmation {
        override val title: String = "Call Confirm karein"
        override val summary: String = "$contactName ($phoneNumber) ko dialer mein kholun?"
        override val confirmLabel: String = "Dialer Kholen"
    }

    data class SmsConfirm(
        val contactName: String,
        val phoneNumber: String,
        val messageBody: String
    ) : PendingConfirmation {
        override val title: String = "SMS Confirm karein"
        override val summary: String = "To: $contactName ($phoneNumber)\nMessage: \"$messageBody\""
        override val confirmLabel: String = "SMS App Kholen"
    }

    data class PaymentConfirm(
        val appName: String,
        val packageName: String,
        val note: String = ""
    ) : PendingConfirmation {
        override val title: String = "Payment App Confirmation"
        override val summary: String = "$appName sirf open karunga. Amount aur UPI PIN aap khud daalein."
        override val confirmLabel: String = "$appName Kholen"
    }

    data class ShareConfirm(
        val textToShare: String
    ) : PendingConfirmation {
        override val title: String = "Share Confirm karein"
        override val summary: String = "Yeh text share sheet mein bhejun?\n\"${textToShare.take(180)}\""
        override val confirmLabel: String = "Share karein"
    }

    data class DeleteReminderConfirm(
        val reminderId: String,
        val reminderTitle: String
    ) : PendingConfirmation {
        override val title: String = "Reminder Delete karein?"
        override val summary: String = "\"$reminderTitle\" ko hamesha ke liye delete karna hai?"
        override val confirmLabel: String = "Delete"
    }

    data class DeleteMemoryConfirm(
        val memoryId: String,
        val memoryTitle: String
    ) : PendingConfirmation {
        override val title: String = "Yaaddasht Delete karein?"
        override val summary: String = "\"$memoryTitle\" ko memory se hatana hai?"
        override val confirmLabel: String = "Delete"
    }

    data object ClearChatConfirm : PendingConfirmation {
        override val title: String = "Clear Chat History?"
        override val summary: String = "Poori chat history cloud se delete ho jayegi."
        override val confirmLabel: String = "Clear All"
    }

    data class DisambiguateContact(
        val queryName: String,
        val isSms: Boolean,
        val smsBody: String,
        val matches: List<ContactMatch>
    ) : PendingConfirmation {
        override val title: String = "Kaun sa $queryName?"
        override val summary: String = "Ek se zyada contacts mile. Sahi contact chunein:"
        override val confirmLabel: String = "Select"
    }
}
