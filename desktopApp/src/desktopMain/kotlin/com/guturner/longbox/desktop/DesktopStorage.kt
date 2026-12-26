package com.guturner.longbox.desktop

import com.github.javakeyring.Keyring
import com.guturner.longbox.data.common.entities.StoredTokens
import com.guturner.longbox.data.common.stores.KeyValueStore
import com.guturner.longbox.data.common.stores.TokenStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * %APPDATA%\Longbox — roaming user data that survives jpackage per-user MSI reinstalls.
 * Falls back to ~/.config/Longbox on non-Windows (Linux desktop app).
 */
internal fun appDataDir(): File {
    val base = System.getenv("APPDATA") ?: (System.getProperty("user.home") + "/.config")
    return File(base, "Longbox").apply { mkdirs() }
}

/** Per-user app data; atomic replace so a crash can't corrupt the outbox. */
internal class FileKeyValueStore(private val dir: File) : KeyValueStore {
    override suspend fun read(key: String): String? = withContext(Dispatchers.IO) {
        File(dir, "$key.json").takeIf { it.exists() }?.readText()
    }

    override suspend fun write(
        key: String,
        value: String,
    ) = withContext(Dispatchers.IO) {
        val target = File(dir, "$key.json").toPath()
        val temp = Files.createTempFile(dir.toPath(), key, ".tmp")
        Files.writeString(temp, value)
        Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        Unit
    }

    override suspend fun delete(key: String) = withContext(Dispatchers.IO) {
        File(dir, "$key.json").delete()
        Unit
    }
}

/** Windows Credential Manager (DPAPI-protected, per Windows user) via java-keyring. */
internal class WindowsCredentialTokenStore : TokenStore {
    private val keyring by lazy { Keyring.create() }

    override suspend fun load(): StoredTokens? = withContext(Dispatchers.IO) {
        runCatching {
            StoredTokens(keyring.getPassword(SERVICE, "access"), keyring.getPassword(SERVICE, "refresh"))
        }.getOrNull()
    }

    override suspend fun save(tokens: StoredTokens) = withContext(Dispatchers.IO) {
        keyring.setPassword(SERVICE, "access", tokens.accessToken)
        keyring.setPassword(SERVICE, "refresh", tokens.refreshToken)
    }

    override suspend fun clear() = withContext(Dispatchers.IO) {
        runCatching { keyring.deletePassword(SERVICE, "access") }
        runCatching { keyring.deletePassword(SERVICE, "refresh") }
        Unit
    }

    private companion object {
        const val SERVICE = "Longbox"
    }
}
