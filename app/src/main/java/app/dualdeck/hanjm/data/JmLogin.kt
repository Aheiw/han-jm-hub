/*
 * Adapted from JQ-Viewer CredentialStore.java and AuthPluginHandler.java.
 * MIT, Copyright (c) 2026 JUKOMU. Persistence is opt-in and serialized with login.
 */
@file:Suppress("DEPRECATION")
package app.dualdeck.hanjm.data

import android.content.Context
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal class JmLogin(
    context: Context,
    private val account: JmAccount,
    private val filename: String = "jm_login"
) {
    private val app = context.applicationContext
    private val lock = Mutex()
    private val marker = app.getSharedPreferences("${filename}_settings", Context.MODE_PRIVATE)
    val saved get() = marker.getBoolean("remember", false)
    val readerChanged get() = marker.getBoolean("changedInReader", false)
    private val store by lazy {
        val key = MasterKey.Builder(app, "${filename}_key").setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
        EncryptedSharedPreferences.create(app, filename, key,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM)
    }

    private fun forget() {
        if (!saved) return
        check(marker.edit().clear().commit())
        check(store.edit().clear().commit())
    }

    suspend fun clear() = withContext(Dispatchers.IO) { lock.withLock { forget() } }

    suspend fun signIn(name: String, password: String, remember: Boolean) = withContext(Dispatchers.IO) {
        lock.withLock {
            forget()
            account.signIn(name, password)
            if (remember) withContext(NonCancellable) {
                check(store.edit().putString("name", name).putString("password", password).commit())
                check(marker.edit().putBoolean("remember", true).commit())
            }
            Unit
        }
    }

    suspend fun restore(): Boolean = withContext(Dispatchers.IO) {
        lock.withLock {
            if (readerChanged) {
                if (account.member.value != null) {
                    try {
                        account.signOut()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        if (account.member.value != null) return@withLock false
                    }
                }
                marker.edit().remove("changedInReader").apply()
            }
            if (!saved || account.member.value != null) return@withLock true
            try {
                val name = checkNotNull(store.getString("name", null))
                val password = checkNotNull(store.getString("password", null))
                account.signIn(name, password)
                true
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                false
            }
        }
    }

    suspend fun signOut() = withContext(Dispatchers.IO + NonCancellable) {
        lock.withLock {
            try { forget() } finally { account.signOut() }
        }
    }
}
