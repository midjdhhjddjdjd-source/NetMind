package com.smartagent.clipboard.data

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

/**
 * Append-only audit log. Every execution attempt (success, failure, denial,
 * undo, scheduled run, autonomy step) is recorded here. Entries are never
 * deleted by the app; undo only marks the result as UNDONE.
 */
@Entity(tableName = "action_log")
data class ActionLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timestamp: Long,
    val source: String,            // "execution" | "schedule" | "autonomy"
    val actionType: String,        // wire name, e.g. "open_url"
    val risk: String,              // SAFE | SENSITIVE | IRREVERSIBLE
    val parametersJson: String,
    val result: String,            // SUCCESS | FAILED | DENIED | PENDING_USER_FILE | UNDONE
    val detail: String,
    val undoData: String? = null   // JSON blob enabling undo, when possible
)

@Dao
interface ActionLogDao {
    @Insert
    suspend fun insert(entry: ActionLogEntity): Long

    @Update
    suspend fun update(entry: ActionLogEntity)

    @Query("SELECT * FROM action_log ORDER BY timestamp DESC")
    fun observeAll(): Flow<List<ActionLogEntity>>

    @Query("SELECT * FROM action_log WHERE id = :id")
    suspend fun getById(id: Long): ActionLogEntity?
}
