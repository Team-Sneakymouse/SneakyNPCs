package com.danidipp.sneakynpcs

import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import org.bukkit.Bukkit
import org.bukkit.configuration.InvalidConfigurationException
import org.bukkit.configuration.file.YamlConfiguration
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.event.player.PlayerJoinEvent
import org.bukkit.event.player.PlayerQuitEvent
import org.bukkit.scheduler.BukkitTask
import java.io.File
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentMap

class PlayerData(
    val uuid: UUID,
    private val completedQuests: MutableSet<String>,
    private val reputation: MutableMap<String, Double>,
    private val npcWallets: MutableMap<String, NpcWalletState>,
    private val shopItemStocks: MutableMap<String, MutableMap<String, ShopItemStockState>>,
) {
    @Volatile
    var isDirty = false

    /** Held for a whole save (snapshot and file write), so two saves of one player never write the same temp file at once. */
    internal val saveLock = Any()

    @Synchronized
    fun getCompletedQuests(prefix: String?): Set<String> {
        if (prefix == null) return completedQuests.toSet()
        return completedQuests.filter{ it.startsWith(prefix) }.toSet()
    }
//    @Synchronized
//    fun hasCompletedQuest(questId: String): Boolean {
//        return completedQuests.contains(questId)
//    }
    @Synchronized
    fun completeQuest(questId: String) {
        if (completedQuests.add(questId))
            isDirty = true
    }
    @Synchronized
    fun removeQuest(questId: String) {
        if (completedQuests.remove(questId))
            isDirty = true
    }

    @Synchronized
    fun getReputation(npcId: String): Double {
        return reputation.getOrDefault(npcId, 0.0).coerceAtLeast(0.0)  // older saves may hold negatives
    }
    /** Reputation never goes below 0 (Rob, 2026-12-03): penalties stop at 0. */
    @Synchronized
    fun setReputation(npcId: String, value: Double) {
        val amount = value.coerceAtLeast(0.0)
        if (amount == 0.0) {
            if (reputation.remove(npcId) != null) {
                isDirty = true
            }
            return
        }
        if (reputation[npcId] != amount) {
            reputation[npcId] = amount
            isDirty = true
        }
    }

    @Synchronized
    fun addReputation(npcId: String, amount: Double) {
        setReputation(npcId, getReputation(npcId) + amount)
    }

    @Synchronized
    fun getReputationEntries(): Map<String, Double> = reputation.toMap()

    @Synchronized
    fun getNpcWalletState(npcId: String): NpcWalletState? {
        // Return a snapshot; persist changes through setNpcWalletState so dirty tracking runs.
        return npcWallets[npcId]?.deepCopy()
    }

    @Synchronized
    fun setNpcWalletState(npcId: String, state: NpcWalletState) {
        val normalized = state.deepCopy()
        if (npcWallets[npcId] != normalized) {
            npcWallets[npcId] = normalized
            isDirty = true
        }
    }

    @Synchronized
    fun getNpcWalletCount(): Int = npcWallets.size

    @Synchronized
    fun getShopItemStockState(npcId: String, stockEntryId: String): ShopItemStockState? {
        return shopItemStocks[npcId]?.get(stockEntryId)?.deepCopy()
    }

    @Synchronized
    fun setShopItemStockState(npcId: String, stockEntryId: String, state: ShopItemStockState) {
        val normalized = state.deepCopy()
        val npcStocks = shopItemStocks.getOrPut(npcId) { mutableMapOf() }
        if (npcStocks[stockEntryId] != normalized) {
            npcStocks[stockEntryId] = normalized
            isDirty = true
        }
    }

    @Synchronized
    fun getShopItemStockCount(): Int = shopItemStocks.values.sumOf { it.size }

    @Synchronized
    fun toYaml(): YamlConfiguration {
        val config = YamlConfiguration()
        config.set("completedQuests", completedQuests.toList())
        for ((npcId, amount) in reputation) {
            if (amount != 0.0) {
                config.set("reputation.$npcId", amount)
            }
        }
        for ((npcId, walletState) in npcWallets) {
            config.set("npcWallets.$npcId.nativeCurrency", walletState.nativeCurrencyId)
            config.set("npcWallets.$npcId.lastRestockAt", walletState.lastRestockAtEpochMillis)
            for ((currencyId, amount) in walletState.balances) {
                config.set("npcWallets.$npcId.balances.$currencyId", amount)
            }
        }
        for ((npcId, stockStates) in shopItemStocks) {
            for ((stockEntryId, stockState) in stockStates) {
                config.set("shopItemStocks.$npcId.$stockEntryId.remainingQuantity", stockState.remainingQuantity)
                config.set("shopItemStocks.$npcId.$stockEntryId.lastRestockAt", stockState.lastRestockAtEpochMillis)
            }
        }
        return config
    }
}

internal fun loadPlayerDataFromConfig(
    uuid: UUID,
    config: YamlConfiguration,
): PlayerData {
    val completedQuests = config.getStringList("completedQuests").toMutableSet()

    val reputation = mutableMapOf<String, Double>()
    // every key is kept, also of an NPC that isn't loaded right now: the next save writes only what was read here
    config.getConfigurationSection("reputation")?.let { section ->
        for (key in section.getKeys(false)) {
            val amount = section.getDouble(key)
            if (amount != 0.0) {
                reputation[key] = amount
            }
        }
    }

    val npcWallets = mutableMapOf<String, NpcWalletState>()
    config.getConfigurationSection("npcWallets")?.let { walletSection ->
        for (npcId in walletSection.getKeys(false)) {
            val npcSection = walletSection.getConfigurationSection(npcId) ?: continue
            val nativeCurrencyId = npcSection.getString("nativeCurrency")?.takeIf { it.isNotBlank() } ?: continue
            val balances = mutableMapOf<String, Long>()
            npcSection.getConfigurationSection("balances")?.let { balanceSection ->
                for (currencyId in balanceSection.getKeys(false)) {
                    val amount = balanceSection.getLong(currencyId)
                    if (amount > 0L) balances[currencyId] = amount
                }
            }
            npcWallets[npcId] = NpcWalletState(
                nativeCurrencyId = nativeCurrencyId,
                lastRestockAtEpochMillis = npcSection.getLong("lastRestockAt"),
                balances = balances
            )
        }
    }

    val shopItemStocks = mutableMapOf<String, MutableMap<String, ShopItemStockState>>()
    config.getConfigurationSection("shopItemStocks")?.let { stockSection ->
        for (npcId in stockSection.getKeys(false)) {
            val npcSection = stockSection.getConfigurationSection(npcId) ?: continue
            val npcStocks = mutableMapOf<String, ShopItemStockState>()
            for (stockEntryId in npcSection.getKeys(false)) {
                val stockEntrySection = npcSection.getConfigurationSection(stockEntryId) ?: continue
                npcStocks[stockEntryId] = ShopItemStockState(
                    remainingQuantity = stockEntrySection.getInt("remainingQuantity"),
                    lastRestockAtEpochMillis = stockEntrySection.getLong("lastRestockAt")
                )
            }
            if (npcStocks.isNotEmpty()) {
                shopItemStocks[npcId] = npcStocks
            }
        }
    }

    return PlayerData(
        uuid = uuid,
        completedQuests = completedQuests,
        reputation = reputation,
        npcWallets = npcWallets,
        shopItemStocks = shopItemStocks,
    )
}

class PersistenceManager(val plugin: SneakyNPCs): Listener {
    private val cache = PlayerDataCache(::loadPlayerData)
    val dataCache: ConcurrentMap<UUID, PlayerData> get() = cache.loaded
    val saveTask: BukkitTask;

    /** Every reputation change a player's own actions bring, on the character they play: a gain grows with their perk. */
    fun changeReputation(player: Player, npcId: String, amount: Double) {
        dataCache[player.uniqueId]?.addReputation(npcId, FriendlyPeasant.gain(amount) { plugin.friendlyPeasantRank.of(player) })
    }

    init {
        val dataFolder = plugin.dataFolder.resolve("players")
        if (!dataFolder.exists()) dataFolder.mkdirs()

        // Warm cache with currently online players
        for (player in Bukkit.getOnlinePlayers())
            getPlayerData(player.uniqueId)

        val saveFrequency = 20L * 60L * 5L // every 5 minutes
        saveTask = Bukkit.getScheduler().runTaskTimerAsynchronously(plugin, Runnable {
            for (data in dataCache.values.filter { it.isDirty }.toList()) { // iterate over snapshot
                savePlayerData(data)
            }

            // Evict clean data of offline players. Runs on the main thread, so a join can't slip in between check and removal.
            Bukkit.getScheduler().runTask(plugin, Runnable {
                for ((uuid, data) in dataCache.entries.toList()) {
                    if (Bukkit.getPlayer(uuid) != null) continue
                    if (data.isDirty) continue // data either got dirty again just now or there is a saving problem. do nothing for now.
                    dataCache.remove(uuid, data)
                }
            })
        }, saveFrequency, saveFrequency)
    }

    @EventHandler
    fun onPlayerJoin(event: PlayerJoinEvent){
        getPlayerData(event.player.uniqueId)
    }
    @EventHandler
    fun onPlayerQuit(event: PlayerQuitEvent){
        Bukkit.getScheduler().runTaskAsynchronously(plugin, Runnable {
            val uuid = event.player.uniqueId
            val data = dataCache[uuid] ?: return@Runnable
            if (data.isDirty) savePlayerData(data)
        })
    }

    // Called on main thread when the plugin is disabled
    fun onDisable() {
        saveTask.cancel()
        for (data in dataCache.values) {
            if(!data.isDirty) continue
            savePlayerData(data) // Don't switch to async. Data integrity > performance on shutdown
        }
    }

    /** Completes with the instance held in [dataCache], loading it from disk first if needed. */
    fun getPlayerData(uuid: UUID): CompletableFuture<PlayerData> = cache.get(uuid)

    // Runs off the main thread
    private fun loadPlayerData(uuid: UUID): PlayerData {
        val playerFile = plugin.dataFolder.resolve("players").resolve("$uuid.yaml")

        if (!playerFile.exists()) {
            plugin.logger.fine("Creating new player data for $uuid")
            return PlayerData(
                uuid = uuid,
                completedQuests = mutableSetOf(),
                reputation = mutableMapOf(),
                npcWallets = mutableMapOf(),
                shopItemStocks = mutableMapOf(),
            )
        }

        plugin.logger.fine("Loading player data for $uuid")
        val config = YamlConfiguration()
        try {
            playerFile.reader().use { reader -> config.load(reader) }
        } catch (e: Exception) {
            when (e) {
                is IOException, is InvalidConfigurationException -> {
                    plugin.logger.severe("CORRUPT DATA for $uuid (${e.message})! Backing up and creating new data.")
                    Bukkit.getPlayer(uuid)?.sendMessage(plugin.prefix.append(
                        Component.text("Failed to load player data. Please tell Dani so we can check what can be recovered!", NamedTextColor.RED)
                    ))
                    try {
                        val backupFile = plugin.dataFolder.resolve("players")
                            .resolve("$uuid.corrupt-${System.currentTimeMillis()}.yaml")
                        moveFile(playerFile, backupFile)
                    } catch (backupException: IOException) {
                        plugin.logger.severe("Failed to backup corrupt file for $uuid: ${backupException.message}")
                        plugin.logger.warning(playerFile.readText())
                    }
                }

                else -> throw e
            }
        }

        val playerData = loadPlayerDataFromConfig(uuid, config)
        plugin.logger.fine(
            "Loaded player data for $uuid: ${playerData.getCompletedQuests(null).size} completed quests, " +
                "${playerData.getReputationEntries().size} reputation entries, ${playerData.getNpcWalletCount()} npc wallets, " +
                "${playerData.getShopItemStockCount()} shop item stocks"
        )
        return playerData
    }

    // The autosave and a quit save both run async and can overlap for one player; they share the temp file name, so
    // they take turns. The snapshot is taken inside the turn, so the newer snapshot is always the one left on disk.
    private fun savePlayerData(data: PlayerData) = synchronized(data.saveLock) { savePlayerDataLocked(data) }

    private fun savePlayerDataLocked(data: PlayerData) {
        var config: YamlConfiguration
        synchronized(data) {
            if (!data.isDirty) return // lost race condition
            data.isDirty = false
            config = data.toYaml()
        }

        val dataFolder = plugin.dataFolder.resolve("players")
        val playerFile = dataFolder.resolve("${data.uuid}.yaml")
        val tempFile = dataFolder.resolve("${data.uuid}.tmp.yaml")

        try {
            // Finish the snapshot before replacing the last saved file.
            config.save(tempFile)
            moveFile(tempFile, playerFile)
        } catch (e: IOException){
            synchronized(data) { // re-set isDirty since saving failed
                if (!data.isDirty) data.isDirty = true
            }
            val player = Bukkit.getOfflinePlayer(data.uuid)
            plugin.logger.severe("Failed to save data for player ${player.name} (${player.uniqueId}): ${e.message}")
        }
    }

    private fun moveFile(from: File, to: File){
        try {
            Files.move(
                from.toPath(),
                to.toPath(),
                StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING
            )
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(
                from.toPath(),
                to.toPath(),
                StandardCopyOption.REPLACE_EXISTING
            )
        }
    }
}
