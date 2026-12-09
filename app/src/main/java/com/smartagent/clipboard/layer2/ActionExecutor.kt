package com.smartagent.clipboard.layer2

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.CalendarContract
import androidx.core.content.ContextCompat
import com.smartagent.clipboard.data.LogRepository
import com.smartagent.clipboard.layer1.AiClient
import com.smartagent.clipboard.layer1.SuggestedAction
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

sealed class ExecutionResult {
    data class Done(val message: String, val undoData: String? = null) : ExecutionResult()
    data class NeedsUserFile(val suggestedName: String, val text: String) : ExecutionResult()
    data class Failed(val reason: String) : ExecutionResult()
}

/**
 * Layer 2: deterministic, allowlist-only execution handlers.
 * Every result is appended to the audit log. No handler ever treats captured
 * text as a command - parameters come only from validated suggestions that the
 * user explicitly approved.
 */
class ActionExecutor(
    private val context: Context,
    private val logs: LogRepository,
    private val aiClient: AiClient,
) {

    suspend fun execute(action: SuggestedAction, source: String, risk: Risk): ExecutionResult {
        val type = ActionType.fromWire(action.actionType)
            ?: return fail(source, action.actionType, risk, action.parameters,
                "action_type not in allowlist: ${action.actionType}")

        val result = try {
            dispatch(type, action.parameters)
        } catch (e: Exception) {
            ExecutionResult.Failed(e.message ?: e.javaClass.simpleName)
        }

        return when (result) {
            is ExecutionResult.Done -> {
                logs.log(source, type.wire, risk.name, action.parameters.toString(),
                    "SUCCESS", result.message, result.undoData)
                result
            }
            is ExecutionResult.NeedsUserFile -> {
                logs.log(source, type.wire, risk.name, action.parameters.toString(),
                    "PENDING_USER_FILE", result.suggestedName)
                result
            }
            is ExecutionResult.Failed ->
                fail(source, type.wire, risk, action.parameters, result.reason)
        }
    }

    private suspend fun fail(
        source: String,
        actionType: String,
        risk: Risk,
        params: JsonObject,
        reason: String,
    ): ExecutionResult.Failed {
        logs.log(source, actionType, risk.name, params.toString(), "FAILED", reason)
        return ExecutionResult.Failed(reason)
    }

    private suspend fun dispatch(type: ActionType, p: JsonObject): ExecutionResult =
        when (type) {
            ActionType.OPEN_APP -> openApp(p)
            ActionType.OPEN_URL -> openUrl(p)
            ActionType.ADD_CALENDAR_EVENT -> addCalendarEvent(p)
            ActionType.CREATE_NOTE -> createNote(p)
            ActionType.COPY_TO_CLIPBOARD -> copyToClipboard(p)
            ActionType.TRANSLATE_TEXT -> aiTransform(p, translate = true)
            ActionType.SUMMARIZE_TEXT -> aiTransform(p, translate = false)
            ActionType.SAVE_TO_FILE -> saveToFile(p)
            ActionType.SEND_MESSAGE -> sendMessage(p)
        }

    // ---- handlers ----

    private fun openApp(p: JsonObject): ExecutionResult {
        val pkg = p.str("package") ?: return ExecutionResult.Failed("missing parameter: package")
        val intent = context.packageManager.getLaunchIntentForPackage(pkg)
            ?: return ExecutionResult.Failed("no launchable activity for $pkg")
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        return ExecutionResult.Done("Launched app $pkg")
    }

    private fun openUrl(p: JsonObject): ExecutionResult {
        val url = p.str("url") ?: return ExecutionResult.Failed("missing parameter: url")
        if (!url.startsWith("https://") && !url.startsWith("http://")) {
            return ExecutionResult.Failed("rejected non-http(s) url")
        }
        context.startActivity(
            Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
        return ExecutionResult.Done("Opened $url")
    }

    private fun addCalendarEvent(p: JsonObject): ExecutionResult {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_CALENDAR) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return ExecutionResult.Failed("WRITE_CALENDAR permission not granted")
        }
        val title = p.str("title") ?: return ExecutionResult.Failed("missing parameter: title")
        val start = p.longOrNull("start_time_epoch_ms")
            ?: return ExecutionResult.Failed("missing parameter: start_time_epoch_ms")
        val end = p.longOrNull("end_time_epoch_ms")
            ?: start + (p.longOrNull("duration_minutes") ?: 30L) * 60_000L
        val calId = defaultCalendarId() ?: return ExecutionResult.Failed("no calendar account found")

        val values = ContentValues().apply {
            put(CalendarContract.Events.CALENDAR_ID, calId)
            put(CalendarContract.Events.TITLE, title)
            p.str("description")?.let { put(CalendarContract.Events.DESCRIPTION, it) }
            put(CalendarContract.Events.DTSTART, start)
            put(CalendarContract.Events.DTEND, end)
            put(CalendarContract.Events.EVENT_TIMEZONE, java.util.TimeZone.getDefault().id)
        }
        val uri = context.contentResolver.insert(CalendarContract.Events.CONTENT_URI, values)
            ?: return ExecutionResult.Failed("calendar insert failed")
        val when_ = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date(start))
        return ExecutionResult.Done("Calendar event '$title' at $when_", undoData = uri.toString())
    }

    private fun createNote(p: JsonObject): ExecutionResult {
        val text = p.str("text") ?: return ExecutionResult.Failed("missing parameter: text")
        val file = File(context.filesDir, "notes.txt")
        val previousLength = if (file.exists()) file.length() else 0L
        val header = p.str("title")?.let { "## $it\n" } ?: ""
        file.appendText(header + text + "\n\n")
        return ExecutionResult.Done("Note saved to private notes.txt", undoData = previousLength.toString())
    }

    private fun copyToClipboard(p: JsonObject): ExecutionResult {
        val text = p.str("text") ?: return ExecutionResult.Failed("missing parameter: text")
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val previous = cm.primaryClip?.getItemAt(0)?.text?.toString()
        cm.setPrimaryClip(ClipData.newPlainText("agent", text))
        val undo = buildJsonObject { previous?.let { put("previous", it) } }.toString()
        return ExecutionResult.Done("Copied to clipboard", undoData = undo)
    }

    private suspend fun aiTransform(p: JsonObject, translate: Boolean): ExecutionResult {
        val text = p.str("text") ?: return ExecutionResult.Failed("missing parameter: text")
        val system = if (translate) {
            "You are a deterministic translation engine. Output ONLY the translation into the requested language. No commentary, no quotes."
        } else {
            "You are a deterministic summarization engine. Output ONLY a concise summary of the user text. No commentary."
        }
        val user = if (translate) {
            "Target language: ${p.str("target_language") ?: "English"}\nText:\n$text"
        } else {
            "Summarize:\n$text"
        }
        val output = aiClient.complete(system, user)
            .getOrElse { return ExecutionResult.Failed("AI transform failed: ${it.message}") }

        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("agent", output))
        val what = if (translate) "Translation" else "Summary"
        return ExecutionResult.Done("$what done and copied to clipboard")
    }

    /** Deferred: the actual file creation goes through the SAF picker (user chooses location). */
    private fun saveToFile(p: JsonObject): ExecutionResult {
        val text = p.str("text") ?: return ExecutionResult.Failed("missing parameter: text")
        return ExecutionResult.NeedsUserFile(
            suggestedName = p.str("suggested_name") ?: "agent_note.txt",
            text = text,
        )
    }

    /** Called by the UI after the user picked a destination with the SAF document creator. */
    suspend fun completeSaveToUri(uri: Uri, text: String): ExecutionResult {
        return try {
            context.contentResolver.openOutputStream(uri, "wt")?.use {
                it.write(text.toByteArray(Charsets.UTF_8))
            } ?: return logs.failSave(uri, "could not open output stream")
            logs.log("execution", ActionType.SAVE_TO_FILE.wire, Risk.SAFE.name,
                uri.toString(), "SUCCESS", "Saved via SAF to user-chosen location")
            ExecutionResult.Done("Saved to $uri")
        } catch (e: Exception) {
            logs.failSave(uri, e.message ?: e.javaClass.simpleName)
        }
    }

    private suspend fun LogRepository.failSave(uri: Uri, reason: String): ExecutionResult.Failed {
        log("execution", ActionType.SAVE_TO_FILE.wire, Risk.SAFE.name,
            uri.toString(), "FAILED", reason)
        return ExecutionResult.Failed(reason)
    }

    /** Irreversible, draft-only: opens the SMS app with a prefilled draft the user must send. */
    private fun sendMessage(p: JsonObject): ExecutionResult {
        val message = p.str("message") ?: return ExecutionResult.Failed("missing parameter: message")
        val phone = p.str("phone_or_uri")
            ?: return ExecutionResult.Failed("missing parameter: phone_or_uri")
        val uri = if (phone.startsWith("sms:") || phone.startsWith("smsto:")) {
            Uri.parse(phone)
        } else {
            Uri.parse("smsto:$phone")
        }
        context.startActivity(
            Intent(Intent.ACTION_SENDTO, uri)
                .putExtra("sms_body", message)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
        return ExecutionResult.Done(
            "Draft opened in messaging app - the user must send it manually",
        )
    }

    // ---- helpers ----

    private fun defaultCalendarId(): Long? {
        context.contentResolver.query(
            CalendarContract.Calendars.CONTENT_URI,
            arrayOf(CalendarContract.Calendars._ID),
            null, null, null,
        )?.use { cursor ->
            if (cursor.moveToFirst()) return cursor.getLong(0)
        }
        return null
    }
}

private fun JsonObject.str(key: String): String? =
    (this[key] as? kotlinx.serialization.json.JsonPrimitive)?.takeIf { it.isString }?.content

private fun JsonObject.longOrNull(key: String): Long? =
    (this[key] as? kotlinx.serialization.json.JsonPrimitive)?.content?.toLongOrNull()
