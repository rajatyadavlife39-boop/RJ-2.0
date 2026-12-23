package com.example.ai

import com.example.core.SafetyGuard
import com.example.data.MemoryCategory
import com.example.phone.KnownApp
import com.example.phone.PhoneActionExecutor

sealed interface LocalIntent {
    data class OpenApp(val app: KnownApp) : LocalIntent
    data class OpenPaymentApp(val app: KnownApp) : LocalIntent
    data class CallContact(val targetNameOrNumber: String) : LocalIntent
    data class SendSms(val targetNameOrNumber: String, val messageBody: String) : LocalIntent
    data object ReadMessagesPrivacyNotice : LocalIntent
    data class SetAlarm(val hour: Int, val minute: Int, val label: String) : LocalIntent
    data class SetTimer(val seconds: Int, val label: String) : LocalIntent
    data class ToggleTorch(val enable: Boolean) : LocalIntent
    data class SetVolumePercent(val percent: Int) : LocalIntent
    data object OpenWifiPanel : LocalIntent
    data object OpenBluetoothSettings : LocalIntent
    data class ShareContent(val text: String) : LocalIntent
    data class AddReminder(val title: String, val dueText: String) : LocalIntent
    data object None : LocalIntent
}

data class MemoryCandidate(
    val category: MemoryCategory,
    val title: String,
    val content: String
)

object CommandRouter {

    private val timeRegex = Regex("""(\d{1,2})(?:[:.](\d{2}))?\s*(am|pm|baje|बजे)?""", RegexOption.IGNORE_CASE)
    private val timerMinRegex = Regex("""(\d{1,3})\s*(min|minute|minutes|मिनट)""", RegexOption.IGNORE_CASE)
    private val timerSecRegex = Regex("""(\d{1,3})\s*(sec|second|seconds|सेकंड)""", RegexOption.IGNORE_CASE)
    private val volumeRegex = Regex("""(\d{1,3})\s*%?""")
    private val phoneNumberRegex = Regex("""\+?\d[\d\s\-]{6,14}\d""")

    fun parseIntent(rawInput: String): LocalIntent {
        val text = rawInput.trim()
        val lower = text.lowercase()
        if (text.isBlank()) return LocalIntent.None

        // Privacy rule: Never read SMS inbox directly
        val asksReadSms = (lower.contains("message") || lower.contains("sms") || lower.contains("inbox") || lower.contains("मैसेज")) &&
            (lower.contains("padh") || lower.contains("read") || lower.contains("check") || lower.contains("sunao") || lower.contains("show") || lower.contains("dikhao") || lower.contains("पढ़"))
        if (asksReadSms && !lower.contains("bhej") && !lower.contains("send")) {
            return LocalIntent.ReadMessagesPrivacyNotice
        }

        // Torch control
        if (lower.contains("torch") || lower.contains("flashlight") || lower.contains("flash light") || lower.contains("टॉर्च") || lower.contains("फ्लैश")) {
            if (lower.contains("off") || lower.contains("band") || lower.contains("बंद")) {
                return LocalIntent.ToggleTorch(false)
            }
            if (lower.contains("on") || lower.contains("chalu") || lower.contains("jalao") || lower.contains("start") || lower.contains("चालू") || lower.contains("जला")) {
                return LocalIntent.ToggleTorch(true)
            }
        }

        // Wi-Fi panel
        if (lower.contains("wi-fi") || lower.contains("wifi") || lower.contains("वाईफाई")) {
            return LocalIntent.OpenWifiPanel
        }

        // Bluetooth settings
        if (lower.contains("bluetooth") || lower.contains("ब्लूटूथ")) {
            return LocalIntent.OpenBluetoothSettings
        }

        // Volume control
        if (lower.contains("volume") || lower.contains("awaz") || lower.contains("sound") || lower.contains("वॉल्यूम") || lower.contains("आवाज")) {
            val pct = when {
                lower.contains("mute") || lower.contains("band") || lower.contains("zero") -> 0
                lower.contains("full") || lower.contains("max") -> 100
                lower.contains("half") || lower.contains("medium") || lower.contains("aadha") -> 50
                else -> volumeRegex.find(lower)?.groupValues?.getOrNull(1)?.toIntOrNull()
            }
            if (pct != null && pct in 0..100) {
                return LocalIntent.SetVolumePercent(pct)
            }
        }

        // Alarm
        if (lower.contains("alarm") || lower.contains("अलार्म")) {
            val match = timeRegex.find(lower)
            if (match != null) {
                var hour = match.groupValues[1].toIntOrNull() ?: 7
                val minute = match.groupValues[2].toIntOrNull() ?: 0
                val meridiem = match.groupValues[3].lowercase()
                if (meridiem == "pm" && hour in 1..11) hour += 12
                if (meridiem == "am" && hour == 12) hour = 0
                if (lower.contains("sham") || lower.contains("shaam") || lower.contains("raat")) {
                    if (hour in 1..11) hour += 12
                }
                return LocalIntent.SetAlarm(hour.coerceIn(0, 23), minute.coerceIn(0, 59), "RJ Alarm")
            }
        }

        // Timer
        if (lower.contains("timer") || lower.contains("टाइमर")) {
            val mins = timerMinRegex.find(lower)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
            val secs = timerSecRegex.find(lower)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
            val totalSeconds = mins * 60 + secs
            if (totalSeconds > 0) {
                return LocalIntent.SetTimer(totalSeconds, "RJ Timer")
            }
        }

        // Payment intent -> open UPI app ONLY behind confirmation gate
        val matchedPaymentApp = PhoneActionExecutor.KNOWN_APPS.firstOrNull { app ->
            app.isPaymentApp && app.aliases.any { lower.contains(it) }
        }
        if (matchedPaymentApp != null || lower.contains("upi") || lower.contains("pay ") || lower.contains("paisa bhej") || lower.contains("payment")) {
            val app = matchedPaymentApp ?: PhoneActionExecutor.KNOWN_APPS.first { it.displayName == "GPay" }
            return LocalIntent.OpenPaymentApp(app)
        }

        // SMS send -> confirmation gate mandatory
        if (lower.startsWith("sms ") || lower.contains("sms bhej") || lower.contains("send sms") ||
            lower.contains("message bhej") || lower.contains("send message") || lower.contains("text ")
        ) {
            val phoneMatch = phoneNumberRegex.find(text)?.value
            val cleanedBody = text
                .replace(Regex("(?i)(send\\s+)?(sms|message|text)\\s+(to|ko)?\\s*"), "")
                .trim()
            val (target, body) = when {
                phoneMatch != null -> {
                    val msg = cleanedBody.replace(phoneMatch, "").replace(Regex("(?i)^(saying|ki|that|:|-)\\s*"), "").trim()
                    phoneMatch.trim() to msg.ifBlank { "Hi" }
                }
                cleanedBody.contains(" ko ") -> {
                    val parts = cleanedBody.split(Regex("(?i)\\s+ko\\s+"), limit = 2)
                    parts[0].trim() to parts.getOrNull(1)?.replace(Regex("(?i)(sms|message)?\\s*(bhej|bhejo|send|likh|likho).*$"), "")?.trim().orEmpty().ifBlank { "Hi" }
                }
                cleanedBody.contains(":") -> {
                    val parts = cleanedBody.split(":", limit = 2)
                    parts[0].trim() to parts[1].trim().ifBlank { "Hi" }
                }
                cleanedBody.contains(" saying ") -> {
                    val parts = cleanedBody.split(Regex("(?i)\\s+saying\\s+"), limit = 2)
                    parts[0].trim() to parts[1].trim().ifBlank { "Hi" }
                }
                else -> {
                    val tokens = cleanedBody.split(" ", limit = 2)
                    tokens.getOrElse(0) { "Contact" } to tokens.getOrElse(1) { "Hi" }
                }
            }
            if (target.isNotBlank()) {
                return LocalIntent.SendSms(target, body.take(300))
            }
        }

        // Call intent -> confirmation gate + contact disambiguation
        val asksCall = lower.startsWith("call ") || lower.contains("call karo") || lower.contains("call lagao") ||
            lower.contains("phone lagao") || lower.contains("ko call") || lower.contains("कॉल")
        if (asksCall) {
            val phoneMatch = phoneNumberRegex.find(text)?.value
            val target = phoneMatch ?: text
                .replace(Regex("(?i)\\b(hey rj|suno rj|please|call|phone|karo|karna|lagao|laga|do|ko|to|कॉल|करो|लगाओ|को)\\b"), " ")
                .replace(Regex("\\s+"), " ")
                .trim()
            if (target.isNotBlank()) {
                return LocalIntent.CallContact(target)
            }
        }

        // Share intent -> confirmation gate
        if (lower.startsWith("share ") || lower.contains("share karo")) {
            val content = text.replace(Regex("(?i)^(share\\s+|share karo\\s*)"), "").trim()
            if (content.isNotBlank()) {
                return LocalIntent.ShareContent(content)
            }
        }

        // Reminder intent
        if (lower.contains("remind me") || lower.contains("reminder") || lower.contains("yaad dila") || lower.contains("याद दिला")) {
            val clean = text
                .replace(Regex("(?i)\\b(hey rj|suno rj|remind me to|remind me|add reminder|reminder lagao|reminder|yaad dilana|yaad dila do|set|please)\\b"), " ")
                .replace(Regex("\\s+"), " ")
                .trim()
            if (clean.isNotBlank()) {
                val timeHint = timeRegex.find(clean)?.value?.trim().orEmpty()
                return LocalIntent.AddReminder(clean.take(120), timeHint)
            }
        }

        // Open app intent
        val asksOpen = lower.contains("open") || lower.contains("khol") || lower.contains("chala") ||
            lower.contains("start") || lower.contains("खोल")
        if (asksOpen) {
            val app = PhoneActionExecutor.KNOWN_APPS.firstOrNull { known ->
                known.aliases.any { alias -> lower.contains(alias) }
            }
            if (app != null) {
                return if (app.isPaymentApp) LocalIntent.OpenPaymentApp(app) else LocalIntent.OpenApp(app)
            }
        }

        return LocalIntent.None
    }

    fun extractAutoMemory(rawInput: String): MemoryCandidate? {
        val text = rawInput.trim()
        if (text.length < 6 || !SafetyGuard.isSafeForMemory(text)) return null
        val lower = text.lowercase()

        // Name pattern
        Regex("""(?i)(?:mera naam|my name is)\s+([a-zA-Z\u0900-\u097F][a-zA-Z\u0900-\u097F\s]{1,30})""").find(text)?.let { m ->
            val name = m.groupValues[1].replace(Regex("(?i)\\s+(hai|he|h)$"), "").trim()
            if (name.isNotBlank()) {
                return MemoryCandidate(MemoryCategory.NAAM, "Mera Naam", name)
            }
        }

        // Language preference
        if (lower.contains("mein baat karo") || lower.contains("speak in")) {
            val lang = when {
                lower.contains("hindi") -> "Hindi"
                lower.contains("hinglish") -> "Hinglish"
                lower.contains("english") -> "English"
                else -> ""
            }
            if (lang.isNotBlank()) {
                return MemoryCandidate(MemoryCategory.BHASHA, "Pasandida Bhasha", lang)
            }
        }

        // Likes / Pasand
        Regex("""(?i)(?:mujhe|i like|i love)\s+(.{3,80}?)(?:\s+pasand hai|\s+bahut pasand hai|\.?$)""").find(text)?.let { m ->
            if (lower.contains("pasand") || lower.startsWith("i like") || lower.startsWith("i love")) {
                val fav = m.groupValues[1].trim()
                if (fav.length in 3..80 && !fav.contains("call") && !fav.contains("open")) {
                    return MemoryCandidate(MemoryCategory.PASAND, "Pasand", fav)
                }
            }
        }

        // Habit / Aadat
        if (lower.contains("meri aadat") || lower.contains("main roz") || lower.contains("every morning i")) {
            return MemoryCandidate(MemoryCategory.AADAT, "Aadat", text.take(160))
        }

        // Explicit remember
        Regex("""(?i)(?:yaad rakhna|remember that|save this memory)\s*[:\-]?\s*(.{3,160})""").find(text)?.let { m ->
            val detail = m.groupValues[1].trim()
            if (detail.isNotBlank()) {
                return MemoryCandidate(MemoryCategory.DUSRA, detail.take(40), detail)
            }
        }

        return null
    }
}
