package com.smartagent.clipboard

import com.smartagent.clipboard.data.ActionLogDao
import com.smartagent.clipboard.data.ActionLogEntity
import com.smartagent.clipboard.data.LogRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** In-memory fake DAO so the logger can be tested without Android/Room. */
private class FakeLogDao : ActionLogDao {

    val store = mutableListOf<ActionLogEntity>()
    private val flow = MutableStateFlow(0)

    override suspend fun insert(entry: ActionLogEntity): Long {
        val id = (store.maxOfOrNull { it.id } ?: 0L) + 1
        store.add(entry.copy(id = id))
        flow.value = store.size
        return id
    }

    override suspend fun update(entry: ActionLogEntity) {
        val index = store.indexOfFirst { it.id == entry.id }
        if (index >= 0) store[index] = entry
        flow.value = store.size
    }

    override fun observeAll(): Flow<List<ActionLogEntity>> =
        flow.map { store.sortedByDescending { e -> e.timestamp } }

    override suspend fun getById(id: Long): ActionLogEntity? =
        store.firstOrNull { it.id == id }
}

class ActionLoggerTest {

    private val dao = FakeLogDao()
    private val repository = LogRepository(dao)

    @Test
    fun `log appends an entry with timestamp`() = runTest {
        val before = System.currentTimeMillis()
        val id = repository.log(
            source = "execution",
            actionType = "open_url",
            risk = "SAFE",
            parametersJson = "{\"url\":\"https://example.com\"}",
            result = "SUCCESS",
            detail = "Opened https://example.com",
        )
        val entry = repository.getById(id)
        assertNotNull(entry)
        assertEquals("open_url", entry!!.actionType)
        assertEquals("SUCCESS", entry.result)
        assertTrue(entry.timestamp >= before)
        assertEquals(1, dao.store.size)
    }

    @Test
    fun `every execution attempt is recorded`() = runTest {
        repository.log("execution", "send_message", "IRREVERSIBLE", "{}", "FAILED", "missing param")
        repository.log("schedule", "open_url", "SAFE", "{}", "DENIED", "policy re-check failed")
        repository.log("autonomy", "create_note", "SAFE", "{}", "SUCCESS", "note saved")
        assertEquals(3, dao.store.size)
        assertEquals(setOf("FAILED", "DENIED", "SUCCESS"), dao.store.map { it.result }.toSet())
        assertEquals(setOf("execution", "schedule", "autonomy"), dao.store.map { it.source }.toSet())
    }

    @Test
    fun `markUndone flips result without deleting the entry`() = runTest {
        val id = repository.log(
            "execution", "copy_to_clipboard", "SAFE", "{}", "SUCCESS", "copied",
            undoData = "{\"previous\":\"old\"}",
        )
        assertTrue(repository.markUndone(id))
        val entry = repository.getById(id)
        assertNotNull(entry)
        assertEquals("UNDONE", entry!!.result)
        assertEquals(1, dao.store.size) // append-only: entry still present
        assertTrue(entry.detail.contains("undone"))
    }

    @Test
    fun `markUndone on unknown id returns false`() = runTest {
        assertFalse(repository.markUndone(999L))
    }

    @Test
    fun `undoData is preserved for reversible actions`() = runTest {
        val id = repository.log(
            "execution", "create_note", "SAFE", "{}", "SUCCESS", "note saved",
            undoData = "128",
        )
        assertEquals("128", repository.getById(id)!!.undoData)
    }

    @Test
    fun `long parameters and detail are truncated`() = runTest {
        val longParams = "{\"text\":\"${"a".repeat(5_000)}\"}"
        val id = repository.log(
            "execution", "create_note", "SAFE", longParams, "SUCCESS", "d".repeat(2_000),
        )
        val entry = repository.getById(id)!!
        assertTrue(entry.parametersJson.length <= 2_000)
        assertTrue(entry.detail.length <= 1_000)
    }
}
