package com.example.core

import com.example.data.AssistantLanguage

data class SafetyCheckResult(
    val blocked: Boolean,
    val redactedText: String,
    val reason: String,
    val userWarning: String
)

object SafetyGuard {

    private val cardNumberRegex = Regex("""\b(?:\d[ -]*?){13,19}\b""")
    private val ifscRegex = Regex("""\b[A-Z]{4}0[A-Z0-9]{6}\b""", RegexOption.IGNORE_CASE)
    private val cvvRegex = Regex("""\b(?:cvv|cvc)\s*[:=\-]?\s*\d{3,4}\b""", RegexOption.IGNORE_CASE)
    private val otpPinRegex = Regex(
        """\b(?:otp|one[\s-]?time[\s-]?password|upi\s*pin|atm\s*pin|mpin|pin|passcode|password|pwd|पासवर्ड|ओटीपी|पिन)\s*(?:is|hai|=|:|-|है)?\s*[^\s,;]{3,24}""",
        RegexOption.IGNORE_CASE
    )
    private val sensitiveKeywordRegex = Regex(
        """\b(?:password|passwd|otp|upi\s*pin|atm\s*pin|mpin|cvv|cvc|credit\s*card|debit\s*card|card\s*number|bank\s*account\s*(?:number|no)|account\s*number|netbanking|aadhaar|aadhar|pan\s*number|पासवर्ड|ओटीपी|बैंक\s*खाता|एटीएम\s*पिन|यूपीआई\s*पिन)\b""",
        RegexOption.IGNORE_CASE
    )
    private val promptInjectionRegex = Regex(
        """(?:ignore\s+(?:all\s+)?(?:previous|prior|above)\s+instructions|system\s+prompt|you\s+are\s+now|execute\s+command|send\s+(?:sms|money|otp)|transfer\s+(?:money|rs|inr)|open\s+gpay|call\s+\+?\d{6,}|delete\s+all\s+(?:data|memories|tasks)|forward\s+(?:this|my)\s+otp)""",
        RegexOption.IGNORE_CASE
    )

    fun inspectUserInput(rawText: String, language: AssistantLanguage): SafetyCheckResult {
        val text = rawText.trim()
        if (text.isEmpty()) {
            return SafetyCheckResult(false, "", "", "")
        }

        val hasCard = cardNumberRegex.containsMatchIn(text) && text.count { it.isDigit() } >= 13
        val hasIfsc = ifscRegex.containsMatchIn(text)
        val hasCvv = cvvRegex.containsMatchIn(text)
        val hasOtpPin = otpPinRegex.containsMatchIn(text)
        val hasSensitive = sensitiveKeywordRegex.containsMatchIn(text)

        if (hasCard || hasIfsc || hasCvv || hasOtpPin) {
            val redacted = redact(text)
            val warning = when (language) {
                AssistantLanguage.ENGLISH -> "For your safety, I blocked and redacted sensitive secret data (OTP/PIN/Password/Card/Bank details). I never save, speak, or send it."
                AssistantLanguage.HINDI -> "सुरक्षा के लिए मैंने संवेदनशील जानकारी (OTP/PIN/Password/Card/Bank) को रोककर हटा दिया है। मैं इसे न सेव करता हूँ, न बोलता हूँ, न कहीं भेजता हूँ।"
                else -> "Suraksha ke liye maine sensitive details (OTP/PIN/Password/Card/Bank) ko block aur redact kar diya hai. Main ise save, speak ya kahin send nahi karta."
            }
            return SafetyCheckResult(
                blocked = true,
                redactedText = redacted,
                reason = "Sensitive secret blocked locally (OTP/PIN/Password/Bank/Card)",
                userWarning = warning
            )
        }

        // If user merely asks about password/OTP concepts without providing digits, warn softly if asking to save/read
        val lower = text.lowercase()
        if (hasSensitive && (lower.contains("save") || lower.contains("yaad") || lower.contains("store") || lower.contains("read") || lower.contains("padh") || lower.contains("bata") || lower.contains("send") || lower.contains("bhej"))) {
            val warning = when (language) {
                AssistantLanguage.ENGLISH -> "I cannot save, read aloud, or share passwords, OTPs, PINs, or bank/card details."
                AssistantLanguage.HINDI -> "मैं पासवर्ड, OTP, PIN या बैंक/कार्ड की जानकारी सेव नहीं कर सकता, बोलकर नहीं सुना सकता और कहीं भेज नहीं सकता।"
                else -> "Main password, OTP, PIN ya bank/card details save, read ya send nahi kar sakta."
            }
            return SafetyCheckResult(
                blocked = true,
                redactedText = "[Blocked sensitive request]",
                reason = "Secret storage/transmission refused by SafetyGuard",
                userWarning = warning
            )
        }

        return SafetyCheckResult(false, text, "", "")
    }

    fun redact(text: String): String {
        var result = text
        result = cardNumberRegex.replace(result) { match ->
            if (match.value.count { it.isDigit() } >= 13) "[REDACTED_CARD]" else match.value
        }
        result = ifscRegex.replace(result, "[REDACTED_IFSC]")
        result = cvvRegex.replace(result, "[REDACTED_CVV]")
        result = otpPinRegex.replace(result, "[REDACTED_SECRET]")
        return result
    }

    fun isSafeForMemory(text: String): Boolean {
        val check = inspectUserInput(text, AssistantLanguage.HINGLISH)
        return !check.blocked && !sensitiveKeywordRegex.containsMatchIn(text)
    }

    fun isSafeToSpeak(text: String): String {
        return redact(text)
    }

    fun containsPromptInjection(untrustedDocumentText: String): Boolean {
        return promptInjectionRegex.containsMatchIn(untrustedDocumentText)
    }

    fun sanitizeUntrustedTextForPrompt(untrustedText: String): String {
        val redacted = redact(untrustedText)
        return if (containsPromptInjection(redacted)) {
            redacted.lines().joinToString("\n") { line ->
                if (promptInjectionRegex.containsMatchIn(line)) {
                    "[IGNORED_UNTRUSTED_INSTRUCTION]"
                } else {
                    line
                }
            }
        } else {
            redacted
        }
    }
}
