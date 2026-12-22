package com.danidipp.sneakynpcs

import com.danidipp.sneakynpcs.bank.BankService
import com.danidipp.sneakynpcs.money.NpcMoney
import com.danidipp.sneakynpcs.shop.BalanceService
import com.danidipp.sneakynpcs.shop.DragonCoinUnlocks
import com.danidipp.sneakynpcs.shop.GiftWrap
import com.danidipp.sneakynpcs.shop.ReflectiveDragonCoinUnlocks
import com.danidipp.sneakynpcs.shop.ReflectiveGiftWrap
import com.danidipp.sneakynpcs.shop.NpcWalletService
import com.danidipp.sneakynpcs.shop.RequirementService
import com.danidipp.sneakynpcs.shop.ShopItemStockService
import com.danidipp.sneakynpcs.shop.ShopTransactionService
import com.danidipp.sneakynpcs.shop.SneakyMobileCreditCards
import com.nisovin.magicspells.MagicSpells
import com.sneakyeconomy.api.SneakyEconomy
import com.nisovin.magicspells.events.MagicSpellsLoadedEvent
import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.JoinConfiguration
import net.kyori.adventure.text.format.NamedTextColor
import org.bukkit.Bukkit
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.plugin.java.JavaPlugin
import java.util.concurrent.atomic.AtomicBoolean

class SneakyNPCs : JavaPlugin() {
    var prefix = Component.join(JoinConfiguration.noSeparators(),
        Component.text("[", NamedTextColor.GRAY),
        Component.text("SneakyNPCs", NamedTextColor.GOLD),
        Component.text("]", NamedTextColor.GRAY),
        Component.space()
    )
    lateinit var configManager: ConfigManager
    lateinit var persistenceManager: PersistenceManager
    lateinit var balanceService: BalanceService
    lateinit var requirementService: RequirementService
    lateinit var npcWalletService: NpcWalletService
    lateinit var shopItemStockService: ShopItemStockService
    lateinit var inventoryTransactionLogger: InventoryTransactionLogger
    lateinit var shopTransactionService: ShopTransactionService
    /** SneakyDragonCoins' Dragon Coin item unlocks (optional plugin, by reflection). */
    val dragonCoinItems: DragonCoinUnlocks = ReflectiveDragonCoinUnlocks()
    /** SneakyChristmas' presents, for Dragon Coin items bought as a gift (optional plugin, by reflection). */
    val giftWrap: GiftWrap = ReflectiveGiftWrap()
    lateinit var questDebugService: QuestDebugService
    lateinit var bankService: BankService
    /** All money goes through SneakyEconomy, a required dependency enabled before this plugin. */
    lateinit var money: NpcMoney
    val npcs = mutableMapOf<String, NPC>()
    private val configReloadInProgress = AtomicBoolean(false)

    override fun onLoad() {
        instance = this
    }
    override fun onEnable() {
        logger.info("Starting initialization")
        if(!Bukkit.getPluginManager().isPluginEnabled("MagicSpells")) {
            logger.severe("MagicSpells is not enabled. Aborting.")
            Bukkit.getPluginManager().disablePlugin(this)
            return
        }
        money = NpcMoney(SneakyEconomy.books(), SneakyEconomy.counter(), SneakyEconomy.currencies(), logger)
        configManager = ConfigManager(this)
        persistenceManager = PersistenceManager(this)
        balanceService = BalanceService()
        // a requirement on an old money variable reads the player's bank through the economy
        requirementService = RequirementService { player, name -> money.moneyVariableValue(player.uniqueId, name) ?: Variables.getNumber(player, name) }
        npcWalletService = NpcWalletService(money.coin)
        shopItemStockService = ShopItemStockService()
        inventoryTransactionLogger = CoreProtectInventoryTransactionLogger.create(this) ?: NoOpInventoryTransactionLogger
        questDebugService = QuestDebugService()
        shopTransactionService = ShopTransactionService(
            money,
            balanceService,
            requirementService,
            npcWalletService,
            shopItemStockService,
            inventoryTransactionLogger,
            SneakyMobileCreditCards(),
            dragonCoinItems,
            giftWrap,
        )
        bankService = BankService(this)

        //commands
        @Suppress("UnstableApiUsage")
        lifecycleManager.registerEventHandler(LifecycleEvents.COMMANDS) {
            it.registrar().register(SneakNPCCommand.root.build())
            it.registrar().register(com.danidipp.sneakynpcs.commands.QuestLogCommand.playerCommand().build(), "Your quest log: every NPC quest you've taken on")
        }
        //events
        Bukkit.getServer().pluginManager.registerEvents(NPCGui.GuiListener, this)
        Bukkit.getServer().pluginManager.registerEvents(com.danidipp.sneakynpcs.screens3.Npc3Screen.Listener, this)
        Bukkit.getServer().pluginManager.registerEvents(com.danidipp.sneakynpcs.screens3.Npc3Talk.Listener, this)
        Bukkit.getServer().pluginManager.registerEvents(com.danidipp.sneakynpcs.screens3.Npc3Gift.Listener, this)
        Bukkit.getServer().pluginManager.registerEvents(com.danidipp.sneakynpcs.screens3.Npc3QuestLog.Listener, this)
        Bukkit.getServer().pluginManager.registerEvents(com.danidipp.sneakynpcs.screens3.Npc3Journal.Listener, this)
        Bukkit.getServer().pluginManager.registerEvents(com.danidipp.sneakynpcs.screens3.QuestingJournal, this)
        com.danidipp.sneakynpcs.screens3.QuestingJournal.register(this)
        com.danidipp.sneakynpcs.talk.Dialogue.logger = logger
        com.danidipp.sneakynpcs.talk.Dialogue.knowsUnit = { currency, unit -> money.currency(currency)?.unit(unit)?.isPresent == true }
        com.danidipp.sneakynpcs.talk.QuestBook.isCash = money::isCash
        com.danidipp.sneakynpcs.screens3.Npc3Config.loadTable(getResource("npc3/screens.yml"))
        Bukkit.getServer().pluginManager.registerEvents(persistenceManager, this)
        Bukkit.getServer().pluginManager.registerEvents(questDebugService, this)
        Bukkit.getServer().pluginManager.registerEvents(MagicSpellsListener(this), this)
        Bukkit.getServer().pluginManager.registerEvents(com.danidipp.sneakynpcs.screens3.Npc3Money.Listener, this)
        registerWalletScreen()
        Bukkit.getServer().pluginManager.registerEvents(NameplateLift(this), this)

        logger.info("Plugin initialized. Waiting for MagicSpellsLoadedEvent before loading NPC configs.")

        // MagicSpells is a hard dependency and may already be fully loaded before this plugin enables.
        if (MagicSpells.isLoaded()) {
            logger.info("MagicSpells is already loaded. Triggering NPC config load immediately.")
            reloadNpcConfigs("onEnable")
        }

        if (Bukkit.getPluginManager().isPluginEnabled("PlaceholderAPI")) {
            Placeholders().register();
        }
    }

    /** The wallet page, for the plugins that have a button for it: /char (SneakyCharacterManager) and purses (SneakyWishes). */
    private fun registerWalletScreen() {
        try {
            val screen = net.sneakycharactermanager.paper.api.wallet.WalletScreen { player, back ->
                com.danidipp.sneakynpcs.screens3.Npc3Money(this, player, NpcMoney.Place.WALLET) { back.run() }.open()
            }
            server.servicesManager.register(net.sneakycharactermanager.paper.api.wallet.WalletScreen::class.java, screen, this, org.bukkit.plugin.ServicePriority.Normal)
        } catch (missing: NoClassDefFoundError) {
            logger.severe("This SneakyCharacterManager is too old for the wallet screen; /char and purses can't open it. The bank works.")
        }
    }

    override fun onDisable() {
        logger.warning("Disabling SneakyNPCs")
        runCatching { com.sneakyitems.api.SneakyItemsAPI.clearOwner(this) } // the Questing Journal definition
        if (this::persistenceManager.isInitialized) {
            persistenceManager.onDisable()
        }
    }

    fun reloadNpcConfigs(trigger: String, callback: ((ConfigReloadResult) -> Unit)? = null) {
        if (!configReloadInProgress.compareAndSet(false, true)) {
            deliverReloadResult(
                ConfigReloadResult(
                loadedCount = npcs.size,
                keptCount = 0,
                errors = emptyList(),
                throwable = IllegalStateException("Config reload already in progress.")
                ),
                callback
            )
            return
        }

        logger.info("Reloading NPC configs (trigger=$trigger)")
        closeOpenNpcGuis()
        configManager.loadConfigs().handle { loadResult, throwable ->
            try {
                val resolvedThrowable = unwrapAsyncThrowable(throwable)
                if (resolvedThrowable != null) {
                    if (resolvedThrowable is ConfigValidationException) {
                        logger.warning(
                            "Reload failed validation (trigger=$trigger): ${resolvedThrowable.validationErrors.size} error groups"
                        )
                        deliverReloadResult(
                            ConfigReloadResult(
                                loadedCount = 0,
                                keptCount = npcs.size,
                                errors = resolvedThrowable.validationErrors,
                                throwable = null
                            ),
                            callback
                        )
                        return@handle
                    }

                    logger.severe("Failed to reload NPC configs (trigger=$trigger): ${resolvedThrowable.message}")
                    deliverReloadResult(
                        ConfigReloadResult(
                            loadedCount = npcs.size,
                            keptCount = 0,
                            errors = emptyList(),
                            throwable = resolvedThrowable
                        ),
                        callback
                    )
                    return@handle
                }

                val (configs, errors, warnings) = loadResult ?: ConfigLoadResult(
                    mutableMapOf<String, NPC>(),
                    emptyList(),
                    emptyList(),
                )
                val loadedCount = configs.size
                // Keep working NPCs when replacements fail validation; removed files stay removed.
                for (error in errors) {
                    configs[error.sourceId] = npcs[error.sourceId] ?: continue
                }

                npcs.clear()
                npcs.putAll(configs)
                val keptCount = npcs.size - loadedCount

                if (errors.isNotEmpty()) {
                    logger.warning("Encountered ${errors.size} config error groups while reloading (trigger=$trigger).")
                }
                logger.info(
                    "Reload complete (trigger=$trigger): loaded=$loadedCount, kept=$keptCount, total=${npcs.size}"
                )

                deliverReloadResult(
                    ConfigReloadResult(
                        loadedCount = loadedCount,
                        keptCount = keptCount,
                        errors = errors,
                        throwable = null,
                        warnings = warnings,
                    ),
                    callback
                )
            } finally {
                configReloadInProgress.set(false)
            }
        }
    }

    private fun deliverReloadResult(
        result: ConfigReloadResult,
        callback: ((ConfigReloadResult) -> Unit)?,
    ) {
        if (callback == null) return
        if (Bukkit.isPrimaryThread()) {
            callback(result)
            return
        }

        server.scheduler.runTask(this, Runnable {
            callback(result)
        })
    }

    private fun closeOpenNpcGuis() {
        val closeTask = Runnable {
            for (player in server.onlinePlayers) {
                val gui = player.openInventory.topInventory.holder as? NPCGui ?: continue
                gui.closeAllLevels()
            }
        }

        if (Bukkit.isPrimaryThread()) {
            closeTask.run()
            return
        }

        server.scheduler.runTask(this, closeTask)
    }

    data class ConfigReloadResult(
        val loadedCount: Int,
        val keptCount: Int,
        val errors: List<ConfigErrorInfo>,
        val throwable: Throwable?,
        /** Config warnings. Unlike [errors], they don't make reload keep the previous version of an NPC. */
        val warnings: List<ConfigErrorInfo> = emptyList(),
    )

    private class MagicSpellsListener(private val plugin: SneakyNPCs) : Listener {
        @EventHandler
        fun onMagicSpellsLoaded(event: MagicSpellsLoadedEvent) {
            if (event.plugin.name != "MagicSpells") return
            plugin.reloadNpcConfigs("MagicSpellsLoadedEvent")
        }
    }

    companion object {
        const val IDENTIFIER = "sneakynpcs"
        const val AUTHORS = "Team Sneakymouse"
        const val VERSION = "1.0"
        private lateinit var instance: SneakyNPCs

        fun getInstance(): SneakyNPCs {
            return instance
        }
    }
}
