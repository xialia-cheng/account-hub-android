package com.accounthub.app.gateway

import com.accounthub.app.domain.model.Account
import com.accounthub.app.domain.model.AuthType
import com.accounthub.app.domain.model.Category
import com.accounthub.app.domain.model.RelayRoute
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AccountSchedulerTest {
    private val affinity = AccountScheduler.Affinity("sandbox", RelayRoute.CHAT, "fast", "session")
    private val first = candidate("first", rank = 1)
    private val second = candidate("second", rank = 2)

    @Test
    fun stickyLeaseFallsBackImmediatelyWhenItsSlotIsOccupied() {
        val scheduler = AccountScheduler()
        val pool = listOf(first, second)
        scheduler.acquire(pool, affinity)!!.use { active ->
            assertEquals("first", active.candidate.account.id)
            active.bind(affinity)
            scheduler.acquire(pool, affinity)!!.use { fallback ->
                assertEquals("second", fallback.candidate.account.id)
                assertNull(scheduler.acquire(pool, affinity))
            }
        }
        scheduler.acquire(pool, affinity)!!.use {
            assertEquals("first", it.candidate.account.id)
        }
    }

    @Test
    fun nativeRouteAndCooldownOverrideAffinity() {
        var time = 100L
        val scheduler = AccountScheduler(clock = { time })
        val pool = listOf(first, second)
        scheduler.acquire(pool, affinity)!!.use { active ->
            active.bind(affinity)
            active.coolDown(20)
        }
        scheduler.acquire(pool, affinity)!!.use { assertEquals(second, it.candidate) }
        time = 121
        scheduler.acquire(listOf(first.copy(hops = 1), second), affinity)!!.use { assertEquals(second, it.candidate) }
        scheduler.acquire(pool, affinity)!!.use { assertEquals(first, it.candidate) }
    }

    @Test
    fun statefulRequestRequiresExistingBindingAndCannotMoveToSecondAccount() {
        val scheduler = AccountScheduler()
        val pool = listOf(first, second)
        assertNull(scheduler.acquire(pool, affinity, pinnedOnly = true))
        scheduler.acquire(pool, affinity)!!.use { active ->
            active.bind(affinity)
            assertNull(scheduler.acquire(pool, affinity, pinnedOnly = true))
        }
        scheduler.acquire(pool, affinity, pinnedOnly = true)!!.use { assertEquals(first, it.candidate) }
    }

    private fun candidate(id: String, rank: Int) = AccountScheduler.Candidate(
        Account(id, "custom", id, Category.API, AuthType.API_KEY, concurrencyLimit = 1, popularityRank = rank),
        RelayRoute.CHAT,
        0,
        "real-model",
    )
}
