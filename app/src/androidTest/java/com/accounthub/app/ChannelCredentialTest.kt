package com.accounthub.app

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.accounthub.app.data.local.AppDatabase
import com.accounthub.app.data.repository.RoomAccountRepository
import com.accounthub.app.domain.channel.Channel
import com.accounthub.app.domain.model.Account
import com.accounthub.app.domain.model.AuthType
import com.accounthub.app.domain.model.Category
import com.accounthub.app.domain.model.Credentials
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ChannelCredentialTest {
    @Test
    fun regionCanBeClearedAndStaleCredentialWritesAreRejected() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        try {
            val repository = RoomAccountRepository(database)
            val account = Account("channel", Channel.QODER.presetId, "Qoder", Category.API, AuthType.API_KEY)
            val original = Credentials(apiKey = "unrelated-key", channelRefreshToken = "old-refresh", channelRegion = "intl")
            repository.save(account, original)
            assertEquals(false, repository.credentialPresence.first()[account.id])
            repository.save(account.copy(title = "Renamed"))
            val signedIn = original.copy(channelAccessToken = "signed-in", channelRegion = null)
            assertTrue(repository.replaceChannelCredentials(account.id, account.presetId, original, signedIn))
            assertEquals(signedIn, repository.credentials(account.id))
            assertEquals("Renamed", repository.find(account.id)?.title)
            assertEquals(true, repository.credentialPresence.first()[account.id])
            assertFalse(repository.replaceChannelCredentials(account.id, account.presetId, original, original))
            assertFalse(repository.replaceChannelCredentials(account.id, "different-preset", signedIn, original))
            repository.delete(account.id)
            assertFalse(repository.replaceChannelCredentials(account.id, account.presetId, signedIn, original))
        } finally {
            database.close()
        }
    }
}
