package com.accounthub.app.gateway

import com.accounthub.app.domain.model.Account
import com.accounthub.app.domain.model.RelayRoute

class AccountScheduler(
    private val clock: () -> Long = { System.nanoTime() / 1_000_000 },
    private val stickyTtlMs: Long = 24 * 60 * 60 * 1000L,
    private val stickyLimit: Int = 1024,
) {
    data class Candidate(val account: Account, val route: RelayRoute, val hops: Int, val model: String)
    data class Affinity(val pool: String, val route: RelayRoute, val model: String, val session: String)
    private data class Binding(val accountId: String, val expiresAt: Long)

    private val lock = Any()
    private val inflight = mutableMapOf<String, Int>()
    private val cooldowns = mutableMapOf<String, Long>()
    private val sticky = LinkedHashMap<Affinity, Binding>(16, 0.75f, true)

    fun acquire(
        candidates: List<Candidate>,
        affinity: Affinity?,
        excluded: Set<String> = emptySet(),
        pinnedOnly: Boolean = false,
    ): Lease? = synchronized(lock) {
        val now = clock()
        cooldowns.values.removeAll { it <= now }
        sticky.values.removeAll { it.expiresAt <= now }
        val pinned = affinity?.let { sticky[it]?.accountId }

        val preferred = candidates.asSequence()
            .filter {
                val id = it.account.id
                (!pinnedOnly || id == pinned) && id !in excluded && id !in cooldowns &&
                    (inflight[id] ?: 0) < it.account.concurrencyLimit
            }
            .minWithOrNull(
                compareBy<Candidate>(
                    { it.hops },
                    { it.account.id != pinned },
                    { (inflight[it.account.id] ?: 0).toDouble() / it.account.concurrencyLimit },
                    { it.account.popularityRank },
                    { it.account.id },
                ),
            ) ?: return@synchronized null

        val id = preferred.account.id
        inflight[id] = (inflight[id] ?: 0) + 1
        Lease(preferred)
    }

    inner class Lease internal constructor(val candidate: Candidate) : AutoCloseable {
        private val id = candidate.account.id
        private var closed = false

        fun bind(affinity: Affinity?) = synchronized(lock) {
            if (!closed && affinity != null) {
                sticky[affinity] = Binding(id, clock() + stickyTtlMs)
                while (sticky.size > stickyLimit) {
                    sticky.remove(sticky.entries.first().key)
                }
            }
        }

        fun coolDown(durationMs: Long) = synchronized(lock) {
            if (!closed) {
                cooldowns[id] = maxOf(cooldowns[id] ?: Long.MIN_VALUE, clock() + durationMs.coerceIn(1, 3_600_000))
            }
        }

        override fun close() {
            synchronized(lock) {
                if (closed) return
                val count = inflight.getValue(id) - 1
                if (count == 0) inflight.remove(id) else inflight[id] = count
                closed = true
            }
        }
    }
}
