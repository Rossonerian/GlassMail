package com.glassmail.core.security

import android.content.Context
import android.util.Base64
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.security.KeyStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AndroidKeystoreCredentialStoreTest {

    private lateinit var credentialStore: AndroidKeystoreCredentialStore
    private val accountId = "test_account_id"
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Before
    fun setup() {
        credentialStore = AndroidKeystoreCredentialStore(context)
    }

    @After
    fun teardown() = runBlocking {
        credentialStore.delete(accountId)
    }

    @Test
    fun storeAndRetrieveCredentialSuccessfully() = runBlocking {
        val originalPassword = "my_super_secret_password"
        val charArray = originalPassword.toCharArray()

        // Store credential
        credentialStore.store(accountId, charArray)

        // Retrieve credential
        val result = credentialStore.withCredential(accountId) { retrievedCharArray ->
            String(retrievedCharArray)
        }

        assertEquals(originalPassword, result)
    }

    @Test
    fun missingCredentialReturnsNull() = runBlocking {
        val result = credentialStore.withCredential("non_existent_account") {
            "should_not_reach_here"
        }

        assertNull(result)
    }

    @Test
    fun deleteCredentialSuccessfully() = runBlocking {
        val password = "password_to_delete"
        credentialStore.store(accountId, password.toCharArray())

        // Ensure it was saved
        val resultBeforeDelete = credentialStore.withCredential(accountId) { String(it) }
        assertEquals(password, resultBeforeDelete)

        // Delete credential
        credentialStore.delete(accountId)

        // Try to retrieve it again
        val resultAfterDelete = credentialStore.withCredential(accountId) { String(it) }
        assertNull(resultAfterDelete)
    }

    @Test
    fun credentialStringIsZeroedOutAfterStoring() = runBlocking {
        val charArray = "secret".toCharArray()

        credentialStore.store(accountId, charArray)

        // After storing, the passed char array should be filled with '\u0000'
        assertTrue(charArray.all { it == '\u0000' })
    }

    @Test
    fun credentialStringIsZeroedOutAfterRetrieval() = runBlocking {
        val password = "secret_password"
        credentialStore.store(accountId, password.toCharArray())

        var capturedArray: CharArray? = null

        credentialStore.withCredential(accountId) { retrievedCharArray ->
            capturedArray = retrievedCharArray
            assertEquals(password, String(retrievedCharArray))
            // While inside the block, the array should have the correct password
            Unit
        }

        // After the block has executed, the array should be zeroed out
        assertTrue("Array should be zeroed out", capturedArray!!.all { it == '\u0000' })
    }

    @Test
    fun returnsNullOnTruncatedBase64() = runBlocking {
        val prefs = context.getSharedPreferences("glassmail.credentials.v1", Context.MODE_PRIVATE)
        prefs.edit().putString("credential.$accountId", "abc").commit()

        val result = credentialStore.withCredential(accountId) {
            "should_not_reach_here"
        }

        assertNull(result)
    }

    @Test
    fun returnsNullOnTruncatedCiphertextBlob() = runBlocking {
        val prefs = context.getSharedPreferences("glassmail.credentials.v1", Context.MODE_PRIVATE)
        val truncatedBlob = Base64.encodeToString(ByteArray(28), Base64.NO_WRAP)
        prefs.edit().putString("credential.$accountId", truncatedBlob).commit()

        val result = credentialStore.withCredential(accountId) {
            "should_not_reach_here"
        }

        assertNull(result)
    }

    @Test
    fun cancellationInsideWithCredentialZeroesCredentialBuffer() = runBlocking {
        val password = "cancel_secret_password"
        credentialStore.store(accountId, password.toCharArray())

        var capturedArray: CharArray? = null
        val entered = CompletableDeferred<Unit>()
        val job = launch {
            credentialStore.withCredential(accountId) { retrievedCharArray ->
                capturedArray = retrievedCharArray
                assertEquals(password, String(retrievedCharArray))
                entered.complete(Unit)
                awaitCancellation()
            }
        }
        entered.await()
        job.cancelAndJoin()

        assertTrue(job.isCancelled)
        assertNotNull(capturedArray)
        assertTrue("Credential buffer should be zeroed on coroutine cancellation", capturedArray!!.all { it == '\u0000' })

        var thrownBuffer: CharArray? = null
        var caughtCancellation = false
        try {
            credentialStore.withCredential(accountId) { retrievedCharArray ->
                thrownBuffer = retrievedCharArray
                throw CancellationException("explicit cancellation")
            }
        } catch (_: CancellationException) {
            caughtCancellation = true
        }
        assertTrue(caughtCancellation)
        assertNotNull(thrownBuffer)
        assertTrue("Credential buffer should be zeroed when block throws CancellationException", thrownBuffer!!.all { it == '\u0000' })
    }

    @Test
    fun withCredentialOnMissingOrDeletedAccountDoesNotCreateKeystoreKey() = runBlocking {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val alias = "glassmail.app-password.v1"
        if (keyStore.containsAlias(alias)) {
            keyStore.deleteEntry(alias)
        }
        assertFalse(keyStore.containsAlias(alias))

        val missingResult = credentialStore.withCredential("non_existent_account") {
            "should_not_reach_here"
        }
        assertNull(missingResult)
        assertFalse("Missing account lookup must not create Keystore key", keyStore.containsAlias(alias))

        val prefs = context.getSharedPreferences("glassmail.credentials.v1", Context.MODE_PRIVATE)
        val staleBlob = Base64.encodeToString(ByteArray(48) { it.toByte() }, Base64.NO_WRAP)
        prefs.edit().putString("credential.$accountId", staleBlob).commit()

        val staleResult = credentialStore.withCredential(accountId) {
            "should_not_reach_here"
        }
        assertNull(staleResult)
        assertFalse("existingKey() lookup must not create Keystore key", keyStore.containsAlias(alias))
    }

    @Test
    fun concurrentStoreAndWithCredentialSucceedWithoutKeystoreRace() = runBlocking {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val alias = "glassmail.app-password.v1"
        if (keyStore.containsAlias(alias)) {
            keyStore.deleteEntry(alias)
        }
        credentialStore.delete(accountId)

        // Race multiple store() coroutines when the Keystore alias does not exist yet.
        val initialStores = (0 until 8).map {
            async(Dispatchers.IO) {
                credentialStore.store(accountId, "init_secret".toCharArray())
            }
        }
        initialStores.awaitAll()

        val validPasswords = setOf("init_secret") + (0 until 12).map { "concurrent_secret_$it" }
        val storeJobs = (0 until 12).map { index ->
            async(Dispatchers.IO) {
                credentialStore.store(accountId, "concurrent_secret_$index".toCharArray())
            }
        }
        val readJobs = (0 until 12).map {
            async(Dispatchers.IO) {
                credentialStore.withCredential(accountId) { String(it) }
            }
        }
        storeJobs.awaitAll()
        val readResults = readJobs.awaitAll()

        assertTrue(readResults.all { it != null && it in validPasswords })
        val finalRead = credentialStore.withCredential(accountId) { String(it) }
        assertNotNull(finalRead)
        assertTrue(finalRead in validPasswords)
    }
}
