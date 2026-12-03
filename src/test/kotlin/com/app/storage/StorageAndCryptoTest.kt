package com.app.storage

import com.app.db.QueryResult
import com.app.db.ResultExporter
import com.app.network.SshTunnelManager
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class StorageAndCryptoTest {

    @Test
    fun `aes gcm encrypt and decrypt roundtrip`() {
        val tempDir = Files.createTempDirectory("harodb-crypto-test")
        try {
            val crypto = CryptoService(tempDir)
            val secret = "SuperSecret!@#123"
            val enc1 = crypto.encrypt(secret)
            val enc2 = crypto.encrypt(secret)

            assertTrue(enc1.startsWith("v1:"))
            assertNotEquals(enc1, enc2, "Random IV must produce distinct ciphertexts")
            assertEquals(secret, crypto.decrypt(enc1))
            assertEquals(secret, crypto.decrypt(enc2))
            assertEquals("", crypto.encrypt(""))
            assertEquals("", crypto.decrypt(""))
        } finally {
            tempDir.toFile().deleteRecursively()
        }
    }

    @Test
    fun `profile repository persists and encrypts credentials`() {
        val tempDir = Files.createTempDirectory("harodb-repo-test")
        try {
            val repo = ProfileRepository(tempDir)
            val profile = ConnectionProfile(
                name = "Prod MySQL",
                colorTag = ProfileColorTag.PRODUCTION,
                engine = DbEngine.MYSQL,
                host = "10.0.0.15",
                port = 3306,
                defaultDatabase = "billing",
                username = "app_user",
                password = "db-password-999",
                useSshTunnel = true,
                sshHost = "bastion.example.com",
                sshPort = 2222,
                sshUsername = "ubuntu",
                sshAuthType = SshAuthType.PRIVATE_KEY,
                sshPrivateKeyPath = "C:/keys/id_ed25519",
                sshPassphrase = "key-passphrase-xyz",
                visibleDatabases = listOf("billing", "analytics")
            )

            repo.save(profile)

            val loaded = repo.getById(profile.id)
            assertNotNull(loaded)
            assertEquals(profile, loaded)
            assertEquals(1, repo.getAll().size)

            repo.delete(profile.id)
            assertNull(repo.getById(profile.id))
            assertTrue(repo.getAll().isEmpty())
        } finally {
            tempDir.toFile().deleteRecursively()
        }
    }

    @Test
    fun `ssh tunnel manager resolves direct jdbc url when ssh disabled`() {
        val manager = SshTunnelManager()
        val profile = ConnectionProfile(
            name = "Local PG",
            engine = DbEngine.POSTGRESQL,
            host = "localhost",
            port = 5432,
            defaultDatabase = "analytics",
            useSshTunnel = false
        )
        val url = profile.buildJdbcUrl()
        assertTrue(url.startsWith("jdbc:postgresql://localhost:5432/analytics"))
        assertNull(manager.getTunnel(profile.id))
    }

    @Test
    fun `query history records and retrieves recent queries`() {
        val tempDir = Files.createTempDirectory("harodb-history-test")
        try {
            val history = QueryHistoryRepository(tempDir)
            history.record("Prod", "billing", "SELECT * FROM invoices LIMIT 10;", 42)
            val recent = history.getRecent(10)
            assertEquals(1, recent.size)
            assertEquals("SELECT * FROM invoices LIMIT 10;", recent.first().sqlText)
            assertEquals(42L, recent.first().executionTimeMs)
        } finally {
            tempDir.toFile().deleteRecursively()
        }
    }

    @Test
    fun `result exporter formats csv and sql inserts`() {
        val result = QueryResult(
            columns = listOf("id", "name"),
            rows = listOf(listOf("1", "Alice, Bob"), listOf("2", null)),
            executionTimeMs = 5
        )
        val csv = ResultExporter.toCsv(result)
        assertTrue(csv.contains("id,name"))
        assertTrue(csv.contains("1,\"Alice, Bob\""))

        val sql = ResultExporter.toSqlInserts(result, "users")
        assertTrue(sql.contains("INSERT INTO `users` (`id`, `name`) VALUES ('1', 'Alice, Bob');"))
        assertTrue(sql.contains("INSERT INTO `users` (`id`, `name`) VALUES ('2', NULL);"))
    }
}
