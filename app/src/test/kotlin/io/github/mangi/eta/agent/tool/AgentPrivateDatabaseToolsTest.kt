package io.github.mangi.eta.agent.tool

import android.database.sqlite.SQLiteDatabase
import io.github.mangi.eta.agent.device.BoundedRootCommandExecutor
import io.github.mangi.eta.core.AgentLogger
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import io.github.mangi.eta.testsupport.EtaRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * 私有库读取异常对齐（ETA2-022 闹钟部分，L1）。
 *
 * 旧实现 tableColumns 用 runCatching 包住 PRAGMA，数据库打不开 / 查询失败被吞成空表，
 * list_alarms 恒返回空还看不出原因。现在异常直接抛出，由 readDatabase 统一归类：
 * SQLiteException → CLOCK_SNAPSHOT_OPEN_FAILED，其余 Exception → 不可用码；
 * OOM 这类严重 Error 不在 catch 范围，照常向外抛（JVM 单测无法伪造 OOM，靠代码审查兜底）。
 */
@RunWith(EtaRobolectricTestRunner::class)
@Config(sdk = [36])
class AgentPrivateDatabaseToolsTest {

    private fun tools(rootAvailable: Boolean) =
        AgentPrivateDatabaseTools(
            RuntimeEnvironment.getApplication(),
            BoundedRootCommandExecutor(NoOpLogger, rootAvailable = { rootAvailable }),
        )

    @Test
    fun closedDatabaseSchemaQueryThrowsInsteadOfReturningEmptySet() {
        val db = SQLiteDatabase.create(null)
        db.close()
        // 以前这里被 runCatching 吞成 emptySet；现在必须把数据库已关闭的异常抛出来。
        assertThrows(Throwable::class.java) {
            db.tableColumns("alarms")
        }
    }

    @Test
    fun missingTableSchemaQueryReadsRealColumnsWhenPresent() {
        val db = SQLiteDatabase.create(null)
        try {
            db.execSQL("CREATE TABLE alarms (_id INTEGER, hour INTEGER, minutes INTEGER)")
            val columns = db.tableColumns("alarms")
            org.junit.Assert.assertEquals(setOf("_id", "hour", "minutes"), columns)
            org.junit.Assert.assertTrue(db.hasColumns("alarms", setOf("_id", "hour", "minutes")))
        } finally {
            db.close()
        }
    }

    @Test
    fun rootDeniedReturnsUnavailableCodeInsteadOfThrowing() {
        val result = tools(rootAvailable = false).execute("list_alarms", JSONObject())
        assertNotNull(result)
        val json = JSONObject(result!!.content)
        assertFalse(json.getBoolean("ok"))
        assertEquals("CLOCK_DATA_UNAVAILABLE", json.getString("code"))
    }

    private object NoOpLogger : AgentLogger {
        override fun debug(message: () -> String) = Unit
        override fun info(message: String) = Unit
        override fun warn(message: String) = Unit
        override fun error(message: String, throwable: Throwable?) = Unit
    }
}

