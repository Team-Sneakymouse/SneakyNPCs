package com.danidipp.sneakynpcs

import com.danidipp.sneakynpcs.bank.BankService
import com.danidipp.sneakynpcs.content.Catalogue
import com.danidipp.sneakynpcs.content.LiveServerThings
import com.danidipp.sneakynpcs.content.LoadMessages
import com.danidipp.sneakynpcs.content.LoadReport
import com.danidipp.sneakynpcs.content.NpcContent
import com.danidipp.sneakynpcs.content.NpcSnapshot
import com.danidipp.sneakynpcs.content.NpcStore
import com.danidipp.sneakynpcs.money.NpcMoney
import com.danidipp.sneakynpcs.shop.BackIssues
import com.danidipp.sneakynpcs.shop.BulkPricingRank
import com.danidipp.sneakynpcs.shop.DailySeeds
import com.danidipp.sneakynpcs.shop.BalanceService
import com.danidipp.sneakynpcs.shop.DragonCoinShops
import com.danidipp.sneakynpcs.shop.DragonCoinUnlocks
import com.danidipp.sneakynpcs.shop.GiftWrap
import com.danidipp.sneakynpcs.shop.NpcWalletService
import com.danidipp.sneakynpcs.shop.RequirementService
import com.danidipp.sneakynpcs.shop.ShopItemStockService
import com.danidipp.sneakynpcs.shop.ShopTransactionService
import com.danidipp.sneakynpcs.shop.SneakyChristmasGiftWrap
import com.danidipp.sneakynpcs.shop.SneakyDragonCoinsUnlocks
import com.danidipp.sneakynpcs.shop.SneakyDrugsOrdinarySeeds
import com.danidipp.sneakynpcs.shop.SneakyGossipGirlBackIssues
import com.danidipp.sneakynpcs.shop.SneakyLevelingBulkPricingRank
import com.danidipp.sneakynpcs.shop.SneakyMobileCreditCards
import com.nisovin.magicspells.MagicSpells
import com.sneakydb.SneakyDBApi
import com.sneakydb.SneakyDBProvider
import com.sneakyeconomy.api.SneakyEconomy
import com.nisovin.magicspells.events.MagicSpellsLoadedEvent
import com.sneakyitems.events.SneakyItemsDefinitionsChangedEvent
import com.sneakyutils.util.ServerUtil
import com.sneakyvariables.api.SneakyVariables
import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.JoinConfiguration
import net.kyori.adventure.text.format.NamedTextColor
import org.bukkit.Bukkit
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.plugin.IllegalPluginAccessException
import org.bukkit.plugin.java.JavaPlugin
import java.util.logging.Level

class SneakyNPCs : JavaPlugin() {
    var prefix = Component.join(JoinConfiguration.noSeparators(),
        Component.text("[", NamedTextColor.GRAY),
        Component.text("SneakyNPCs", NamedTextColor.GOLD),
        Component.text("]", NamedTextColor.GRAY),
        Component.space()
    )
    lateinit var persistenceManager: PersistenceManager
    lateinit var balanceService: BalanceService
    lateinit var requirementService: RequirementService
    lateinit var npcWalletService: NpcWalletService
    lateinit var shopItemStockService: ShopItemStockService
    lateinit var inventoryTransactionLogger: InventoryTransactionLogger
    lateinit var shopTransactionService: ShopTransactionService
    /** SneakyDragonCoins' Dragon Coin item unlocks (optional plugin). */
    val dragonCoinItems: DragonCoinUnlocks = SneakyDragonCoinsUnlocks()
    /** The switch that closes everything sold for Dragon Coins (`/sneakynpcs dragoncoinshops`). */
    val dragonCoinShops = DragonCoinShops { SneakyVariables.api().global() }
    /** SneakyChristmas' presents, for Dragon Coin items bought as a gift (optional plugin). */
    val giftWrap: GiftWrap = SneakyChristmasGiftWrap()
    /** SneakyGossipGirl's past issues (optional plugin). */
    val backIssues: BackIssues = SneakyGossipGirlBackIssues()
    /** SneakyDrugs' seeds that aren't bred (optional plugin). */
    private val ordinarySeeds = SneakyDrugsOrdinarySeeds()
    val bulkPricingRank: BulkPricingRank = SneakyLevelingBulkPricingRank()
    val friendlyPeasantRank: FriendlyPeasantRank = SneakyLevelingFriendlyPeasantRank()
    lateinit var bankService: BankService
    /** The Duel Disks' card bonuses at NPCs. */
    internal lateinit var cards: com.danidipp.sneakynpcs.cards.NpcCards
    /** All money goes through SneakyEconomy, a required dependency enabled before this plugin. */
    lateinit var money: NpcMoney
    /** The wallet's pages of special notes. */
    lateinit var noteService: com.danidipp.sneakynpcs.bank.NoteService
        private set
    /** The NPCs of the database; null until its migrations have run, and for good when they fail. */
    @Volatile
    private var content: NpcContent? = null
    private var subscription: AutoCloseable? = null
    /** Every NPC as it is now. */
    val npcs: NpcSnapshot get() = content?.snapshot ?: NpcSnapshot.EMPTY

    /** The weed seeds of the day, as [player] can buy them. */
    fun dailySeeds(player: org.bukkit.entity.Player) = DailySeeds(ordinarySeeds) { DailySeeds.limitOf(player) }

    /** What each account bought today of the offers with a daily limit. */
    internal val dailyPurchases = com.danidipp.sneakynpcs.shop.DailyPurchases { SneakyVariables.api().player(it) }

    /** Talks for people who aren't players here; other plugins get it with `TalkScreens.get()`. */
    internal val talkScreens = com.danidipp.sneakynpcs.api.TalkScreens({ npcs })

    /** The quests players track, on their HUD. */
    internal val questTracker by lazy { com.danidipp.sneakynpcs.talk.QuestTracker(this, { npcs }, com.danidipp.sneakynpcs.screens3.Npc3QuestLog::itemName) }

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
        noteService = com.danidipp.sneakynpcs.bank.NoteService(SneakyEconomy.notes()) { player, removed, added ->
            if (removed.isNotEmpty() || added.isNotEmpty()) inventoryTransactionLogger.log(player, removed, added)
        }
        SneakyVariables.api().define(this, DragonCoinShops.DEFINITION)
        persistenceManager = PersistenceManager(this)
        balanceService = BalanceService()
        SneakyVariables.api().define(this, DailySeeds.DEFINITION)
        SneakyVariables.api().define(this, com.danidipp.sneakynpcs.shop.DailyPurchases.DEFINITION)
        // a requirement on an old money variable reads the player's bank through the economy
        requirementService = RequirementService { player, name -> money.moneyVariableValue(player.uniqueId, name) ?: Variables.getNumber(player, name) }
        npcWalletService = NpcWalletService(money.coin)
        shopItemStockService = ShopItemStockService()
        inventoryTransactionLogger = CoreProtectInventoryTransactionLogger.create(this) ?: NoOpInventoryTransactionLogger
        cards = com.danidipp.sneakynpcs.cards.NpcCards(this)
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
            isClosed = dragonCoinShops::closes,
            cards = cards,
            dailyPurchases = dailyPurchases,
        )
        bankService = BankService(this)

        //commands
        @Suppress("UnstableApiUsage")
        lifecycleManager.registerEventHandler(LifecycleEvents.COMMANDS) {
            it.registrar().register(SneakNPCCommand.root.build())
            it.registrar().register(com.danidipp.sneakynpcs.commands.QuestLogCommand.playerCommand().build(), "Your quest log: every NPC quest you've taken on")
        }
        //events
        cards.start()
        Bukkit.getServer().pluginManager.registerEvents(NPCGui.GuiListener, this)
        Bukkit.getServer().pluginManager.registerEvents(com.danidipp.sneakynpcs.screens3.Npc3Screen.Listener, this)
        Bukkit.getServer().pluginManager.registerEvents(com.danidipp.sneakynpcs.screens3.Npc3Talk.Listener, this)
        Bukkit.getServer().pluginManager.registerEvents(com.danidipp.sneakynpcs.screens3.Npc3Papers.Listener, this)
        Bukkit.getServer().pluginManager.registerEvents(com.danidipp.sneakynpcs.screens3.Npc3QuestLog.Listener, this)
        Bukkit.getServer().pluginManager.registerEvents(com.danidipp.sneakynpcs.screens3.Npc3Journal.Listener, this)
        Bukkit.getServer().pluginManager.registerEvents(com.danidipp.sneakynpcs.screens3.QuestingJournal, this)
        com.danidipp.sneakynpcs.screens3.QuestingJournal.register(this)
        com.danidipp.sneakynpcs.talk.QuestBook.isCash = money::isCash
        startQuestTracker()
        Bukkit.getServer().pluginManager.registerEvents(persistenceManager, this)
        Bukkit.getServer().pluginManager.registerEvents(ItemListener(), this)
        Bukkit.getServer().pluginManager.registerEvents(com.danidipp.sneakynpcs.screens3.Npc3Money.Listener, this)
        registerWalletScreen()
        Bukkit.getServer().pluginManager.registerEvents(NameplateLift(this), this)

        connectDatabase()

        if (Bukkit.getPluginManager().isPluginEnabled("PlaceholderAPI")) {
            Placeholders().register();
        }
    }

    private var sneakymonCheck: AutoCloseable? = null

    private fun startQuestTracker() {
        server.pluginManager.registerEvents(questTracker, this)
        com.danidipp.sneakynpcs.talk.DialogueMemory.changed = questTracker::refreshSoon
        com.danidipp.sneakynpcs.api.ClosedNpcs.changed = questTracker::refreshAll
        sneakymonCheck = com.sneakyutils.SneakyUtils.getTriggers().every(this, com.danidipp.sneakynpcs.talk.QuestTracker.SNEAKYMON_TICKS) { questTracker.sneakymonCheck() }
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
        runCatching { subscription?.close() }
        content = null
        sneakymonCheck?.let { check -> // only once it was started
            runCatching { check.close() }
            com.danidipp.sneakynpcs.talk.DialogueMemory.changed = {}
            com.danidipp.sneakynpcs.api.ClosedNpcs.changed = {}
            runCatching { questTracker.stop() }
        }
        runCatching { SneakyVariables.api().undefineAll(this) }
        runCatching { com.sneakyitems.api.SneakyItemsAPI.clearOwner(this) } // the Questing Journal definition
        if (this::persistenceManager.isInitialized) {
            persistenceManager.onDisable()
        }
    }

    /** Runs the migrations, then loads the NPCs now and whenever they change. */
    private fun connectDatabase() {
        val db = SneakyDBProvider.getApi()
        db.migrate(IDENTIFIER, SneakyNPCs::class.java).whenComplete { _, failure ->
            onMain {
                if (failure != null) logger.severe("The database migrations failed, so there are no NPCs until a restart: ${(failure.cause ?: failure).message}")
                else startContent(db)
            }
        }
    }

    private fun startContent(db: SneakyDBApi) {
        val server = ServerUtil.getServerId()?.takeIf { it in MAIN_SERVERS }
        val npcs = NpcContent(NpcStore(db), LiveServerThings(money), ContentHost(server))
        content = npcs
        // the first connect loads everything; so does every later one, as notifications in between are lost
        subscription = db.listen(CHANNEL, { id -> onMain { if (MagicSpells.isLoaded()) npcs.load(id) } }) { onMain { loadNpcs(thingsChanged = false) } }
    }

    /** Loads every NPC, once MagicSpells has its items and spells: its event calls this otherwise. */
    private fun loadNpcs(thingsChanged: Boolean) {
        if (MagicSpells.isLoaded()) content?.loadAll(thingsChanged)
    }

    /** `/sneakynpcs reload`: reads everything again. False when there is no database to read. */
    fun reloadNpcs(done: (LoadReport) -> Unit): Boolean {
        val npcs = content ?: return false
        npcs.loadAll(thingsChanged = true, done)
        return true
    }

    private fun onMain(task: () -> Unit) {
        try {
            server.scheduler.runTask(this, Runnable { if (isEnabled) task() })
        } catch (_: IllegalPluginAccessException) {
            // disabled meanwhile
        }
    }

    private inner class ContentHost(override val reportsAs: String?) : NpcContent.Host {
        override fun onMain(task: () -> Unit) = this@SneakyNPCs.onMain(task)
        override fun retryLater(task: () -> Unit) { server.scheduler.runTaskLater(this@SneakyNPCs, Runnable(task), 20L * 30) }
        override fun catalogue() = Catalogue.build(money)

        override fun loaded(report: LoadReport) {
            if (report.failure != null) return logger.log(Level.SEVERE,
                if (report.retries) "The NPCs couldn't be read from the database; trying again in 30 seconds" else "The NPCs couldn't be loaded and stay as they were", report.failure)
            for (status in report.statuses.filter { it.problems.isNotEmpty() }) {
                val message = LoadMessages.problems(status, status.id in report.kept)
                if (status.loaded) componentLogger.warn(message) else componentLogger.error(message)
            }
            questTracker.refreshAll()
            val broken = report.statuses.count { !it.loaded }
            if (!report.everything) return logger.info("Reloaded ${report.statuses.joinToString { it.id }.ifEmpty { "a deleted NPC" }}")
            logger.info("Loaded ${report.statuses.size - broken} NPCs, $broken can't be read (${report.kept.size} of them stay as they were)")
            val offers = report.availability
            logger.info("Shop offers for ${offers.shopDate}: ${offers.visibleOfferIds.size} visible, ${offers.hiddenOfferIds.size} hidden, ${offers.randomGroupCount} random groups")
            offers.randomGroupSelections.forEach { logger.info("Shop offer random group for ${offers.shopDate}: ${it.groupId} -> ${it.selectedItemId}") }
        }

        override fun trouble(what: String, failure: Throwable) = logger.log(Level.WARNING, "$what failed", failure)
    }

    /** Items, spells and variables may have changed, and with them what the NPCs can offer. */
    private inner class ItemListener : Listener {
        @EventHandler
        fun onMagicSpellsLoaded(event: MagicSpellsLoadedEvent) {
            if (event.plugin.name == "MagicSpells") content?.loadAll(thingsChanged = true)
        }

        @EventHandler
        fun onItemsChanged(event: SneakyItemsDefinitionsChangedEvent) = loadNpcs(thingsChanged = true)
    }

    companion object {
        const val IDENTIFIER = "sneakynpcs"
        const val AUTHORS = "Team Sneakymouse"
        const val VERSION = "1.0"
        /** save_npc and delete_npc notify it with the NPC's id. */
        private const val CHANNEL = "sneakynpcs"
        /** The servers that fill npc_status and catalogue; others on their databases only read. */
        private val MAIN_SERVERS = setOf("dev-main", "staging", "live")
        private lateinit var instance: SneakyNPCs

        fun getInstance(): SneakyNPCs {
            return instance
        }
    }
}
