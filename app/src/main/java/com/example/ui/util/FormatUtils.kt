package com.example.ui.util

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.core.content.FileProvider
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object FormatUtils {

    fun formatBytes(bytes: Long): String {
        if (bytes <= 0) return "0 B"
        val units = arrayOf("B", "KB", "MB", "GB")
        var size = bytes.toDouble()
        var unitIndex = 0
        while (size >= 1024 && unitIndex < units.size - 1) {
            size /= 1024
            unitIndex++
        }
        return String.format(Locale.US, "%.1f %s", size, units[unitIndex])
    }

    fun formatSpeed(bytesPerSec: Long): String {
        return "${formatBytes(bytesPerSec)}/s"
    }

    fun formatCount(count: Long): String {
        return when {
            count >= 1_000_000 -> String.format(Locale.US, "%.1fM", count / 1_000_000.0)
            count >= 1_000 -> String.format(Locale.US, "%.1fK", count / 1_000.0)
            else -> count.toString()
        }
    }

    fun formatDuration(seconds: Int): String {
        val safeSec = seconds.coerceAtLeast(0)
        val m = safeSec / 60
        val s = safeSec % 60
        return String.format(Locale.US, "%02d:%02d", m, s)
    }

    fun formatDate(timeMillis: Long): String {
        val sdf = SimpleDateFormat("MMM d, yyyy", Locale.getDefault())
        return sdf.format(Date(timeMillis))
    }

    fun detectMimeType(filePathOrUri: String, qualityName: String = ""): String {
        val lower = filePathOrUri.lowercase(Locale.US)
        return when {
            lower.endsWith(".mp3") || lower.endsWith(".m4a") || lower.endsWith(".wav") ||
                lower.contains("/audio/") || qualityName.startsWith("AUDIO_") -> "audio/mpeg"
            lower.endsWith(".jpg") || lower.endsWith(".jpeg") || lower.endsWith(".png") ||
                lower.endsWith(".webp") || lower.contains("/images/") ||
                qualityName == "COVER_IMAGE" || qualityName == "PHOTO_SLIDE_ULTRA" -> "image/jpeg"
            else -> "video/mp4"
        }
    }

    private fun resolveShareableUri(context: Context, pathOrUri: String): Uri? {
        if (pathOrUri.isBlank()) return null
        if (pathOrUri.startsWith("content://")) {
            return runCatching { Uri.parse(pathOrUri) }.getOrNull()
        }
        if (pathOrUri.startsWith("http://") || pathOrUri.startsWith("https://")) {
            return runCatching { Uri.parse(pathOrUri) }.getOrNull()
        }
        val file = File(pathOrUri)
        if (!file.exists()) return null
        return runCatching {
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        }.getOrNull()
    }

    fun shareFile(context: Context, filePath: String, mimeType: String? = null) {
        try {
            val contentUri = resolveShareableUri(context, filePath)
            if (contentUri == null) {
                Toast.makeText(context, "Media file was removed from device storage", Toast.LENGTH_SHORT).show()
                return
            }

            val resolvedMime = mimeType ?: detectMimeType(filePath)
            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                type = resolvedMime
                putExtra(Intent.EXTRA_STREAM, contentUri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(shareIntent, "Share TikSave Media"))
        } catch (_: Exception) {
            Toast.makeText(context, "No compatible app found to share this file", Toast.LENGTH_SHORT).show()
        }
    }

    fun openFileExternally(context: Context, filePath: String, mimeType: String = "video/*") {
        try {
            val contentUri = resolveShareableUri(context, filePath)
            if (contentUri == null) {
                Toast.makeText(context, "Media file no longer exists on device", Toast.LENGTH_SHORT).show()
                return
            }

            val viewIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(contentUri, mimeType)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(Intent.createChooser(viewIntent, "Open in Gallery / Player"))
        } catch (_: Exception) {
            Toast.makeText(context, "No compatible player or gallery app found", Toast.LENGTH_SHORT).show()
        }
    }

    fun openDeviceGallery(context: Context, filePath: String, qualityName: String = "") {
        val detected = detectMimeType(filePath, qualityName)
        val wildcard = when {
            detected.startsWith("audio/") -> "audio/*"
            detected.startsWith("image/") -> "image/*"
            else -> "video/*"
        }
        openFileExternally(context, filePath, wildcard)
    }
}
