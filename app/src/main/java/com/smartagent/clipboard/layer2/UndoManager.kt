package com.smartagent.clipboard.layer2

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import com.smartagent.clipboard.data.LogRepository
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File

/**
 * Best-effort undo. Only truly reversible operations support it:
 * - copy_to_clipboard: restore the previous clip.
 * - create_note: truncate the appended text.
 * Others (calendar events, sent drafts, opened urls) cannot be undone reliably.
 */
class UndoManager(private val context: Context, private val logs: LogRepository) {

    suspend fun undo(logId: Long): Boolean {
        val entry = logs.getById(logId) ?: return false
        if (entry.result != "SUCCESS") return false

        val ok = when (entry.actionType) {
            ActionType.COPY_TO_CLIPBOARD.wire -> restoreClipboard(entry.undoData)
            ActionType.CREATE_NOTE.wire -> truncateNote(entry.undoData)
            else -> false
        }
        if (ok) logs.markUndone(logId)
        return ok
    }

    private fun restoreClipboard(undoData: String?): Boolean {
        return try {
            val previous = undoData?.let {
                Json.parseToJsonElement(it).jsonObject["previous"]?.jsonPrimitive?.content
            }
            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("agent", previous ?: ""))
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun truncateNote(undoData: String?): Boolean {
        val previousLength = undoData?.toLongOrNull() ?: return false
        val file = File(context.filesDir, "notes.txt")
        if (!file.exists() || file.length() <= previousLength) return true
        return try {
            val kept = file.readBytes().copyOfRange(0, previousLength.toInt())
            file.writeBytes(kept)
            true
        } catch (_: Exception) {
            false
        }
    }
}
