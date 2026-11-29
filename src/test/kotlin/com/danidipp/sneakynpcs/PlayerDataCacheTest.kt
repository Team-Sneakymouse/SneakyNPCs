package com.danidipp.sneakynpcs

import java.util.UUID
import java.util.concurrent.Executor
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame

class PlayerDataCacheTest {
    private fun emptyData(uuid: UUID) = PlayerData(
        uuid = uuid,
        completedQuests = mutableSetOf(),
        reputation = mutableMapOf(),
        npcWallets = mutableMapOf(),
        shopItemStocks = mutableMapOf(),
    )

    // Runs the load inline, so it has finished before get() registers its cleanup:
    // the ordering that left a completed future stuck on Live (2026-11-29).
    private val inline = Executor { it.run() }

    @Test
    fun `load that finishes before cleanup is registered can be reloaded after eviction`() {
        val uuid = UUID.randomUUID()
        var loads = 0
        val cache = PlayerDataCache({ loads++; emptyData(it) }, inline)

        val first = cache.get(uuid).join()
        assertFalse(cache.isLoading(uuid))
        assertSame(first, cache.loaded[uuid])

        cache.loaded.remove(uuid) // the save task evicts clean data of offline players

        val second = cache.get(uuid).join()
        assertEquals(2, loads)
        assertSame(second, cache.loaded[uuid])
    }

    @Test
    fun `get completes with the cached instance when data is already cached`() {
        val uuid = UUID.randomUUID()
        val cache = PlayerDataCache({ emptyData(it) }, inline)
        val cached = emptyData(uuid)
        cache.loaded[uuid] = cached

        assertSame(cached, cache.get(uuid).join())
    }

    @Test
    fun `a load racing an existing cache entry keeps the existing instance`() {
        val uuid = UUID.randomUUID()
        val existing = emptyData(uuid)
        lateinit var cache: PlayerDataCache
        cache = PlayerDataCache({
            cache.loaded[uuid] = existing // another load finished while this one read the file
            emptyData(it)
        }, inline)

        assertSame(existing, cache.get(uuid).join())
        assertSame(existing, cache.loaded[uuid])
    }
}
