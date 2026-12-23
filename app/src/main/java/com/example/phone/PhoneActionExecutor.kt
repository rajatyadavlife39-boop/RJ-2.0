package com.example.phone

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.provider.AlarmClock
import android.provider.ContactsContract
import android.provider.OpenableColumns
import android.provider.Settings
import android.util.Log
import com.example.core.SafetyGuard
import com.example.data.AttachmentPayload
import com.example.data.ContactMatch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class KnownApp(
    val displayName: String,
    val packageName: String,
    val aliases: List<String>,
    val isPaymentApp: Boolean = false
)

class PhoneActionExecutor(private val context: Context) {

    companion object {
        private const val TAG = "PhoneActionExecutor"
        const val MAX_ATTACHMENT_BYTES = 15L * 1024L * 1024L // 15 MB

        val KNOWN_APPS = listOf(
            KnownApp("YouTube", "com.google.android.youtube", listOf("youtube", "yt", "यूट्यूब")),
            KnownApp("WhatsApp", "com.whatsapp", listOf("whatsapp", "whats app", "व्हाट्सएप")),
            KnownApp("Chrome", "com.android.chrome", listOf("chrome", "browser", "क्रोम")),
            KnownApp("Maps", "com.google.android.apps.maps", listOf("maps", "google maps", "map", "मैप्स")),
            KnownApp("Gmail", "com.google.android.gm", listOf("gmail", "email", "mail", "जीमेल")),
            KnownApp("Spotify", "com.spotify.music", listOf("spotify", "music", "स्पॉटिफाई")),
            KnownApp("Instagram", "com.instagram.android", listOf("instagram", "insta", "इंस्टाग्राम")),
            KnownApp("Calculator", "com.google.android.calculator", listOf("calculator", "calc", "कैलकुलेटर")),
            KnownApp("Calendar", "com.google.android.calendar", listOf("calendar", "कैलेन्डर", "कैलेंडर")),
            KnownApp("Clock", "com.google.android.deskclock", listOf("clock", "alarm app", "घड़ी")),
            KnownApp("Messages", "com.google.android.apps.messaging", listOf("messages", "sms app", "message app", "मैसेज")),
            KnownApp("GPay", "com.google.android.apps.nbu.paisa.user", listOf("gpay", "google pay", "tez", "जीपे"), isPaymentApp = true),
            KnownApp("PhonePe", "com.phonepe.app", listOf("phonepe", "phone pe", "फोनपे"), isPaymentApp = true),
            KnownApp("Paytm", "net.one97.paytm", listOf("paytm", "pay tm", "पेटीएम"), isPaymentApp = true)
        )
    }

    private val cameraManager: CameraManager? =
        context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager

    private val audioManager: AudioManager? =
        context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager

    private var torchEnabled = false

    fun isTorchEnabled(): Boolean = torchEnabled

    fun findAppByQuery(text: String): KnownApp? {
        val lower = text.lowercase()
        return KNOWN_APPS.firstOrNull { app ->
            app.aliases.any { alias -> lower.contains(alias) }
        }
    }

    fun openApp(packageName: String, displayName: String): Result<String> {
        return try {
            val intent = context.packageManager.getLaunchIntentForPackage(packageName)
            if (intent != null) {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(intent)
                Result.success("$displayName khol diya.")
            } else {
                // Graceful fallback for Calculator/Messages/Clock generic intents
                val fallback = when (packageName) {
                    "com.google.android.calculator" -> Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_CALCULATOR)
                    "com.google.android.apps.messaging" -> Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_MESSAGING)
                    "com.google.android.calendar" -> Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_CALENDAR)
                    "com.google.android.deskclock" -> Intent(AlarmClock.ACTION_SHOW_ALARMS)
                    else -> null
                }
                if (fallback != null) {
                    fallback.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    context.startActivity(fallback)
                    Result.success("$displayName khol diya.")
                } else {
                    Result.failure(IllegalStateException("$displayName is phone mein installed nahi mila."))
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed opening $packageName: ${e.message}")
            Result.failure(IllegalStateException("$displayName open nahi ho paaya."))
        }
    }

    fun openDialer(phoneNumber: String): Result<String> {
        return try {
            val clean = phoneNumber.filter { it.isDigit() || it == '+' }
            val intent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:$clean")).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            Result.success("Dialer khol diya ($clean).")
        } catch (e: Exception) {
            Result.failure(IllegalStateException("Dialer open nahi ho paaya."))
        }
    }

    fun openSmsComposer(phoneNumber: String, message: String): Result<String> {
        return try {
            val clean = phoneNumber.filter { it.isDigit() || it == '+' }
            val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:$clean")).apply {
                putExtra("sms_body", message)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            Result.success("SMS composer khol diya — send button aap khud dabaiye.")
        } catch (e: Exception) {
            Result.failure(IllegalStateException("SMS app open nahi ho paaya."))
        }
    }

    fun shareText(text: String): Result<String> {
        return try {
            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, SafetyGuard.redact(text))
            }
            val chooser = Intent.createChooser(sendIntent, "Share via").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(chooser)
            Result.success("Share sheet khol diya.")
        } catch (e: Exception) {
            Result.failure(IllegalStateException("Share sheet open nahi ho paaya."))
        }
    }

    fun openUrl(url: String): Result<Unit> {
        return try {
            val parsed = Uri.parse(url)
            if (parsed.scheme != "https" && parsed.scheme != "http") {
                return Result.failure(IllegalArgumentException("Unsupported URL scheme"))
            }
            val intent = Intent(Intent.ACTION_VIEW, parsed).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun setAlarm(hour: Int, minute: Int, label: String = "RJ Alarm"): Result<String> {
        return try {
            val intent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
                putExtra(AlarmClock.EXTRA_HOUR, hour.coerceIn(0, 23))
                putExtra(AlarmClock.EXTRA_MINUTES, minute.coerceIn(0, 59))
                putExtra(AlarmClock.EXTRA_MESSAGE, label.take(60))
                putExtra(AlarmClock.EXTRA_SKIP_UI, false)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            val timeStr = "%02d:%02d".format(hour.coerceIn(0, 23), minute.coerceIn(0, 59))
            Result.success("$timeStr ka alarm Clock app mein set karne ke liye khol diya.")
        } catch (e: Exception) {
            Result.failure(IllegalStateException("Alarm set nahi ho paaya (Clock app check karein)."))
        }
    }

    fun setTimer(seconds: Int, label: String = "RJ Timer"): Result<String> {
        return try {
            val safeSeconds = seconds.coerceIn(5, 86400)
            val intent = Intent(AlarmClock.ACTION_SET_TIMER).apply {
                putExtra(AlarmClock.EXTRA_LENGTH, safeSeconds)
                putExtra(AlarmClock.EXTRA_MESSAGE, label.take(60))
                putExtra(AlarmClock.EXTRA_SKIP_UI, false)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            val mins = safeSeconds / 60
            val labelOut = if (mins >= 1) "$mins min" else "$safeSeconds sec"
            Result.success("$labelOut ka timer khol diya.")
        } catch (e: Exception) {
            Result.failure(IllegalStateException("Timer set nahi ho paaya."))
        }
    }

    fun setTorch(enable: Boolean): Result<String> {
        return try {
            val manager = cameraManager ?: return Result.failure(IllegalStateException("Flashlight available nahi hai."))
            val cameraId = manager.cameraIdList.firstOrNull { id ->
                manager.getCameraCharacteristics(id)
                    .get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            } ?: return Result.failure(IllegalStateException("Is device par torch available nahi hai."))
            manager.setTorchMode(cameraId, enable)
            torchEnabled = enable
            Result.success(if (enable) "Torch on kar di." else "Torch off kar di.")
        } catch (e: Exception) {
            Log.w(TAG, "Torch toggle error: ${e.message}")
            Result.failure(IllegalStateException("Torch control fail ho gaya."))
        }
    }

    fun getMediaVolumeFraction(): Float {
        val manager = audioManager ?: return 0.5f
        val max = manager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val current = manager.getStreamVolume(AudioManager.STREAM_MUSIC)
        return (current.toFloat() / max.toFloat()).coerceIn(0f, 1f)
    }

    fun setMediaVolumeFraction(fraction: Float): Float {
        val manager = audioManager ?: return fraction
        val clamped = fraction.coerceIn(0f, 1f)
        val max = manager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val target = (clamped * max).toInt()
        try {
            manager.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0)
        } catch (e: Exception) {
            Log.w(TAG, "Volume update failed: ${e.message}")
        }
        return getMediaVolumeFraction()
    }

    fun openWifiPanel(): Result<String> {
        return try {
            val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                Intent(Settings.Panel.ACTION_WIFI)
            } else {
                Intent(Settings.ACTION_WIFI_SETTINGS)
            }.apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            Result.success("Wi-Fi panel khol diya.")
        } catch (e: Exception) {
            Result.failure(IllegalStateException("Wi-Fi settings open nahi ho paayi."))
        }
    }

    fun openBluetoothSettings(): Result<String> {
        return try {
            val intent = Intent(Settings.ACTION_BLUETOOTH_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            Result.success("Bluetooth settings khol di.")
        } catch (e: Exception) {
            Result.failure(IllegalStateException("Bluetooth settings open nahi ho paayi."))
        }
    }

    suspend fun lookupContactsByName(queryName: String): List<ContactMatch> = withContext(Dispatchers.IO) {
        val cleanQuery = queryName.trim()
        if (cleanQuery.isBlank()) return@withContext emptyList()
        val matches = mutableListOf<ContactMatch>()
        try {
            val uri = ContactsContract.CommonDataKinds.Phone.CONTENT_URI
            val projection = arrayOf(
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                ContactsContract.CommonDataKinds.Phone.NUMBER,
                ContactsContract.CommonDataKinds.Phone.TYPE
            )
            val selection = "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} LIKE ?"
            val args = arrayOf("%$cleanQuery%")
            context.contentResolver.query(uri, projection, selection, args, null)?.use { cursor ->
                val seen = mutableSetOf<String>()
                while (cursor.moveToNext() && matches.size < 6) {
                    val name = cursor.getString(0).orEmpty().trim()
                    val number = cursor.getString(1).orEmpty().trim()
                    val type = cursor.getInt(2)
                    val dedupKey = "$name|${number.filter { it.isDigit() }}"
                    if (name.isNotBlank() && number.isNotBlank() && seen.add(dedupKey)) {
                        val label = ContactsContract.CommonDataKinds.Phone.getTypeLabel(
                            context.resources,
                            type,
                            "Mobile"
                        ).toString()
                        matches.add(ContactMatch(name, number, label))
                    }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Contact lookup failed: ${e.message}")
        }
        matches
    }

    suspend fun inspectAttachment(uri: Uri, forcedType: String? = null): Result<AttachmentPayload> =
        withContext(Dispatchers.IO) {
            try {
                var displayName = "attachment"
                var sizeBytes = 0L
                context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                        if (nameIdx >= 0) displayName = cursor.getString(nameIdx) ?: displayName
                        if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) sizeBytes = cursor.getLong(sizeIdx)
                    }
                }

                if (sizeBytes > MAX_ATTACHMENT_BYTES) {
                    return@withContext Result.failure(
                        IllegalArgumentException("File 15 MB se badi hai. Kripya chhoti file chunein.")
                    )
                }

                val mimeType = context.contentResolver.getType(uri) ?: "application/octet-stream"
                val type = forcedType ?: when {
                    mimeType.startsWith("image/") -> "IMAGE"
                    mimeType == "application/pdf" || displayName.endsWith(".pdf", true) -> "PDF"
                    mimeType.startsWith("text/") || displayName.endsWith(".txt", true) -> "TEXT"
                    else -> "TEXT"
                }

                var extractedText = ""
                var injectionDetected = false
                if (type == "TEXT") {
                    val raw = context.contentResolver.openInputStream(uri)?.use { input ->
                        val bytes = input.readBytes()
                        if (bytes.size.toLong() > MAX_ATTACHMENT_BYTES) {
                            return@withContext Result.failure(
                                IllegalArgumentException("File 15 MB se badi hai.")
                            )
                        }
                        String(bytes, Charsets.UTF_8)
                    }.orEmpty()
                    injectionDetected = SafetyGuard.containsPromptInjection(raw)
                    extractedText = SafetyGuard.sanitizeUntrustedTextForPrompt(raw.take(24_000))
                } else {
                    // Verify stream size isn't over 15MB even when OpenableColumns.SIZE was null
                    if (sizeBytes == 0L) {
                        context.contentResolver.openInputStream(uri)?.use { input ->
                            val buffer = ByteArray(8192)
                            var total = 0L
                            while (true) {
                                val read = input.read(buffer)
                                if (read <= 0) break
                                total += read
                                if (total > MAX_ATTACHMENT_BYTES) {
                                    return@withContext Result.failure(
                                        IllegalArgumentException("File 15 MB se badi hai.")
                                    )
                                }
                            }
                            sizeBytes = total
                        }
                    }
                }

                Result.success(
                    AttachmentPayload(
                        name = displayName.take(180),
                        type = type,
                        mimeType = mimeType,
                        sizeBytes = sizeBytes,
                        uriString = uri.toString(),
                        extractedText = extractedText,
                        injectionDetected = injectionDetected
                    )
                )
            } catch (e: Exception) {
                Result.failure(IllegalStateException("File read nahi ho paayi: ${e.localizedMessage}"))
            }
        }

    suspend fun loadDownsampledBitmap(uriString: String, maxDimension: Int = 1280): Bitmap? =
        withContext(Dispatchers.IO) {
            try {
                val uri = Uri.parse(uriString)
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                context.contentResolver.openInputStream(uri)?.use {
                    BitmapFactory.decodeStream(it, null, bounds)
                }
                var sampleSize = 1
                while (bounds.outWidth / sampleSize > maxDimension || bounds.outHeight / sampleSize > maxDimension) {
                    sampleSize *= 2
                }
                val decodeOptions = BitmapFactory.Options().apply { inSampleSize = sampleSize }
                context.contentResolver.openInputStream(uri)?.use {
                    BitmapFactory.decodeStream(it, null, decodeOptions)
                }
            } catch (e: Exception) {
                Log.w(TAG, "Bitmap load failed: ${e.message}")
                null
            }
        }

    suspend fun readAttachmentBytes(uriString: String): ByteArray? = withContext(Dispatchers.IO) {
        try {
            val uri = Uri.parse(uriString)
            context.contentResolver.openInputStream(uri)?.use { input ->
                val bytes = input.readBytes()
                if (bytes.size.toLong() <= MAX_ATTACHMENT_BYTES) bytes else null
            }
        } catch (e: Exception) {
            Log.w(TAG, "Attachment bytes read failed: ${e.message}")
            null
        }
    }
}
