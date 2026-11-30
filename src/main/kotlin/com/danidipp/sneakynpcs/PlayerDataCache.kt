package com.danidipp.sneakynpcs

import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentMap
import java.util.concurrent.Executor
import java.util.concurrent.ForkJoinPool

/**
 * Loaded player data plus the loads still in flight. A finished load always leaves its data in
 * [loaded] and drops its future from the in-flight map, so evicting [loaded] later starts a fresh load.
 */
internal class PlayerDataCache(
    private val load: (UUID) -> PlayerData,
    private val executor: Executor = ForkJoinPool.commonPool(),
) {
    val loaded: ConcurrentMap<UUID, PlayerData> = ConcurrentHashMap()
    private val loading = ConcurrentHashMap<UUID, CompletableFuture<PlayerData>>()

    fun get(uuid: UUID): CompletableFuture<PlayerData> {
        loaded[uuid]?.let { return CompletableFuture.completedFuture(it) }

        val future = loading.computeIfAbsent(uuid) {
            CompletableFuture.supplyAsync({ load(uuid) }, executor)
                .thenApply { loaded.putIfAbsent(uuid, it) ?: it }
        }
        // Registered outside computeIfAbsent: a load that has already finished runs this inline,
        // and removing from the map inside its own computeIfAbsent would leave the future stuck there.
        future.whenComplete { _, _ -> loading.remove(uuid, future) }
        return future
    }

    internal fun isLoading(uuid: UUID): Boolean = loading.containsKey(uuid)
}
