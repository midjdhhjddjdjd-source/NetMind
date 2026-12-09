package com.smartagent.clipboard.data

import kotlinx.coroutines.flow.Flow

/**
 * Thin repository over the append-only audit log.
 * Kept free of Android dependencies so it can be unit-tested with a fake DAO.
 */
class LogRepository(private val dao: ActionLogDao) {

    fun observeAll(): Flow<List<ActionLogEntity>> = dao.observeAll()

    suspend fun log(
        source: String,
        actionType: String,
        risk: String,
        parametersJson: String,
        result: String,
        detail: String,
        undoData: String? = null,
    ): Long = dao.insert(
        ActionLogEntity(
            timestamp = System.currentTimeMillis(),
            source = source,
            actionType = actionType,
            risk = risk,
            parametersJson = parametersJson.take(2_000),
            result = result,
            detail = detail.take(1_000),
            undoData = undoData,
        ),
    )

    suspend fun getById(id: Long): ActionLogEntity? = dao.getById(id)

    suspend fun markUndone(id: Long): Boolean {
        val entry = dao.getById(id) ?: return false
        dao.update(entry.copy(result = "UNDONE", detail = entry.detail + " | undone"))
        return true
    }
}
