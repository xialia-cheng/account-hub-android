package com.accounthub.app

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.accounthub.app.data.local.AppDatabase
import com.accounthub.app.data.repository.RoomAccountRepository
import com.accounthub.app.domain.model.Account
import com.accounthub.app.domain.model.AuthType
import com.accounthub.app.domain.model.Category
import com.accounthub.app.domain.model.Credentials
import com.accounthub.app.domain.model.ImportedOutlookSession
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MailboxImportRepositoryTest {
    @Test
    fun batchDeduplicatesAcrossAliasesAndTransactions() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        try {
            val repository = RoomAccountRepository(database)
            val account = Account("a", "google_workspace", "Sales", Category.EMAIL, AuthType.IMAP_APP_PASSWORD)
            val credentials = Credentials(username = "owner@example.test")
            val batch = listOf(
                account to credentials,
                account.copy(id = "b") to Credentials(username = "OWNER@example.test"),
                account.copy(id = "c") to Credentials(username = "other@example.test"),
            )
            assertEquals(setOf("a", "c"), repository.addMailboxBatch(batch))
            assertEquals(emptySet<String>(), repository.addMailboxBatch(batch))
            assertEquals(credentials, repository.credentials("a"))
            assertNull(repository.credentials("b"))
        } finally {
            database.close()
        }
    }

    @Test
    fun simultaneousImportsKeepOneMailboxAndPreserveItsCredentials() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        try {
            val repository = RoomAccountRepository(database)
            val account = Account("first", "outlook", "Personal", Category.EMAIL, AuthType.OAUTH2)
            val other = account.copy(id = "second", title = "Other")
            val credentials = Credentials(
                username = "Owner@outlook.com",
                oauthClientId = "mock-client",
                importedOutlookSession = ImportedOutlookSession("fake-refresh", "fake-access", 1234),
            )
            val inserted = listOf(
                async { repository.insertImportedMailbox(account, credentials) },
                async { repository.insertImportedMailbox(other, credentials.copy(username = "OWNER@OUTLOOK.COM")) },
            ).awaitAll()
            assertEquals(1, inserted.count { it })
            val saved = if (inserted.first()) account else other
            val expected = if (inserted.first()) credentials else credentials.copy(username = "OWNER@OUTLOOK.COM")

            assertEquals(setOf("owner@outlook.com"), repository.mailboxAddresses())
            assertFalse(repository.insertImportedMailbox(account.copy(id = "third"), Credentials(username = "owner@outlook.com")))
            assertEquals(expected, repository.credentials(saved.id))
            repository.save(saved, Credentials(oauthClientId = "different-client"))
            assertNull(repository.credentials(saved.id)?.importedOutlookSession)
        } finally {
            database.close()
        }
    }
}
