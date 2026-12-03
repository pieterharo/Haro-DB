package com.app.sync

import com.app.network.SshTunnelManager
import com.app.storage.DbEngine
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DatabaseCopyEngineTest {

    @Test
    fun `buildInsertSql quotes identifiers per engine`() {
        val engine = DatabaseCopyEngine(SshTunnelManager())
        val mysqlSql = engine.buildInsertSql(DbEngine.MYSQL, "users", listOf("id", "email"))
        assertEquals("INSERT INTO `users` (`id`, `email`) VALUES (?, ?)", mysqlSql)

        val pgSql = engine.buildInsertSql(DbEngine.POSTGRESQL, "users", listOf("id", "email"))
        assertEquals("INSERT INTO \"users\" (\"id\", \"email\") VALUES (?, ?)", pgSql)
    }

    @Test
    fun `adaptDdlIfCrossEngine normalizes quotes between mysql and postgresql`() {
        val engine = DatabaseCopyEngine(SshTunnelManager())
        val mysqlDdl = "CREATE TABLE `items` (`id` INT AUTO_INCREMENT, `name` VARCHAR(50)) ENGINE=InnoDB"
        val pgDdl = engine.adaptDdlIfCrossEngine(mysqlDdl, DbEngine.MYSQL, DbEngine.POSTGRESQL, "items")

        assertTrue(pgDdl.contains("\"items\""))
        assertFalse(pgDdl.contains("AUTO_INCREMENT"))
        assertFalse(pgDdl.contains("ENGINE=InnoDB"))
    }

    @Test
    fun `ensureCreateIfNotExists adds IF NOT EXISTS only when missing`() {
        val engine = DatabaseCopyEngine(SshTunnelManager())
        val raw = "CREATE TABLE `users` (`id` INT)"
        val updated = engine.ensureCreateIfNotExists(raw)
        assertTrue(updated.startsWith("CREATE TABLE IF NOT EXISTS `users`"))
        assertEquals(updated, engine.ensureCreateIfNotExists(updated))
    }

    @Test
    fun `buildUpsertSql generates dialect-specific upsert clauses`() {
        val engine = DatabaseCopyEngine(SshTunnelManager())
        val mysqlUpsert = engine.buildUpsertSql(
            engine = DbEngine.MYSQL,
            tableName = "users",
            columns = listOf("id", "name", "email"),
            primaryKeys = listOf("id")
        )
        assertTrue(mysqlUpsert.contains("ON DUPLICATE KEY UPDATE `name` = VALUES(`name`), `email` = VALUES(`email`)"))

        val pgUpsert = engine.buildUpsertSql(
            engine = DbEngine.POSTGRESQL,
            tableName = "users",
            columns = listOf("id", "name", "email"),
            primaryKeys = listOf("id")
        )
        assertTrue(pgUpsert.contains("ON CONFLICT (\"id\") DO UPDATE SET \"name\" = EXCLUDED.\"name\", \"email\" = EXCLUDED.\"email\""))
    }
}
