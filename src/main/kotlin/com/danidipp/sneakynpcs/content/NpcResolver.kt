package com.danidipp.sneakynpcs.content

import com.danidipp.sneakynpcs.ConfiguredShopOfferAvailability
import com.danidipp.sneakynpcs.HubRow
import com.danidipp.sneakynpcs.NPC
import com.danidipp.sneakynpcs.NpcWalletConfig
import com.danidipp.sneakynpcs.RowAction
import com.danidipp.sneakynpcs.ShopOfferAvailabilityReport
import com.danidipp.sneakynpcs.ShopOfferAvailabilitySeedContext
import com.danidipp.sneakynpcs.content.NpcDocument.Job
import com.danidipp.sneakynpcs.content.NpcDocument.Offer
import com.danidipp.sneakynpcs.content.NpcDocument.Reward
import com.danidipp.sneakynpcs.content.NpcDocument.RowContent
import com.danidipp.sneakynpcs.evaluateShopOfferAvailability
import com.danidipp.sneakynpcs.menus.ExternalMenu
import com.danidipp.sneakynpcs.menus.ExternalMenuAction
import com.danidipp.sneakynpcs.menus.NPCQuest
import com.danidipp.sneakynpcs.menus.NPCQuestItem
import com.danidipp.sneakynpcs.menus.NPCQuestItemReward
import com.danidipp.sneakynpcs.menus.NPCQuestMoneyReward
import com.danidipp.sneakynpcs.menus.NPCQuestReward
import com.danidipp.sneakynpcs.menus.NPCQuestVariableReward
import com.danidipp.sneakynpcs.menus.ShopMenu
import com.danidipp.sneakynpcs.menus.ShopMenuItem
import com.danidipp.sneakynpcs.menus.TailorMenu
import com.danidipp.sneakynpcs.shop.ShopDiscount
import com.danidipp.sneakynpcs.shop.ShopPrice
import com.danidipp.sneakynpcs.shop.VariableShopRequirement
import com.danidipp.sneakynpcs.shop.applyTo
import com.danidipp.sneakynpcs.talk.Action
import com.danidipp.sneakynpcs.talk.Dialogue
import org.bukkit.Material
import java.time.LocalDate

/** A usable NPC, what its document names that this server doesn't have, and which offers its shops show today. */
data class ResolvedNpc(val npc: NPC, val problems: List<Problem>, val availability: ShopOfferAvailabilityReport)

/**
 * Turns read documents into [NPC]s for this server on Shop Date [shopDate]. An offer or tailor row that names something
 * the server doesn't have is left out, and so is the whole job list (its order matters); the rest of the NPC works.
 */
class NpcResolver(private val things: ServerThings, private val shopDate: LocalDate) {

    fun resolve(npcId: String, document: NpcDocument): ResolvedNpc = One(npcId, document).resolve()

    private inner class One(private val npcId: String, private val document: NpcDocument) {
        private val problems = mutableListOf<Problem>()
        private val visible = mutableListOf<String>()
        private val hidden = mutableListOf<String>()
        private val picks = mutableListOf<com.danidipp.sneakynpcs.ShopOfferRandomGroupSelection>()
        private var shopNumber = 0

        private fun problem(path: String, message: String) { problems += Problem(path, message) }

        fun resolve(): ResolvedNpc {
            val portrait = document.portrait?.lowercase()
            if (portrait != null && !things.hasPortrait(portrait)) problem("portrait", "unknown portrait '$portrait'; the default shows")
            document.wallet?.forEachIndexed { i, unit -> if (!things.hasUnit(unit)) problem("wallet[$i]", "unknown currency '$unit'") }
            val npc = NPC(
                id = npcId,
                name = document.name,
                title = document.title,
                portrait = portrait ?: NPC.DEFAULT_PORTRAIT,
                style = document.style,
                aliases = document.aliases,
                walletUnits = document.wallet ?: NPC.DEFAULT_WALLET,
                wallet = document.till?.let(::till) ?: NpcWalletConfig.NONE,
                sellsJournal = document.journal,
                rows = document.rows.mapIndexedNotNull { i, row -> row(row, "rows[$i]") },
                jobs = jobs(),
                dialogue = document.dialogue?.let(::dialogue),
            )
            return ResolvedNpc(npc, problems, ShopOfferAvailabilityReport(shopDate, visible, hidden, picks))
        }

        private fun till(till: NpcDocument.Till): NpcWalletConfig {
            if (!things.isShopCurrency(till.currency)) problem("till.currency", "unknown currency '${till.currency}'; this NPC buys nothing from players")
            return NpcWalletConfig(till.currency, till.max, till.restockSeconds, till.restockAmount, buys = things.isCoinUnit(till.currency))
        }

        // --- the hub's rows, with each type's own label, hint and icon where the row has none

        private fun row(row: NpcDocument.Row, path: String): HubRow? {
            fun hubRow(label: String, hint: String, icon: Material, action: RowAction, iconModel: String? = null) =
                HubRow(row.label ?: label, row.hint ?: hint, icon, action, row.icon ?: iconModel)
            return when (val content = row.content) {
                RowContent.Talk -> hubRow(document.dialogue!!.label, document.dialogue.hint, Material.WRITABLE_BOOK, RowAction.Talk, TALK_ICON)
                RowContent.Quests -> hubRow("Quests", "Quests you've taken on", Material.WRITABLE_BOOK, RowAction.Quests, QUESTS_ICON)
                RowContent.Bank -> hubRow("Banking", "Your bank and wallet", Material.GOLD_INGOT, RowAction.Bank, BANK_ICON)
                is RowContent.Shop -> {
                    shopNumber++
                    val several = document.rows.count { it.content is RowContent.Shop } > 1
                    hubRow(if (several) "Wares $shopNumber" else "Browse wares", "See what's for sale", Material.CHEST, RowAction.Shop(shop(content, path)), WARES_ICON)
                }
                is RowContent.Tailor -> {
                    val buttons = mapOf("shirt" to content.shirt, "pants" to content.pants, "both" to content.both)
                    val unknown = buttons.filterValues { !things.hasUnit(it.price.currencyId) }
                    unknown.forEach { (key, button) -> problem("$path.$key.price.currency", "unknown currency '${button.price.currencyId}'; the row is left out") }
                    if (unknown.isNotEmpty()) null
                    else hubRow("Tailoring", "Pack up an outfit", Material.LEATHER_CHESTPLATE, RowAction.Menu(TailorMenu(content.shirt, content.pants, content.both)))
                }
                is RowContent.External -> {
                    val spell = (content.action as? ExternalMenuAction.MagicSpell)?.spellId
                    if (spell != null && !things.hasSpell(spell)) problem("$path.spell", "unknown spell '$spell'; the row does nothing until MagicSpells has it")
                    hubRow(externalLabel(spell), "Step this way", Material.ENDER_EYE, RowAction.Menu(ExternalMenu(content.action)))
                }
            }
        }

        // --- shops

        private fun shop(shop: RowContent.Shop, path: String): ShopMenu {
            val offers = shop.offers.mapIndexedNotNull { i, offer -> if (offer.disabled) null else offer(offer, "$path.offers[$i]")?.let { offer to it } }
            val today = evaluateShopOfferAvailability(
                offers.map { (offer, _) -> ConfiguredShopOfferAvailability(offer.id, offer.item, offer.availability) },
                shopDate,
                ShopOfferAvailabilitySeedContext(npcId, shop.id),
            )
            visible += today.visibleOfferIds.map { "$npcId:$it" }
            hidden += today.hiddenOfferIds.map { "$npcId:$it" }
            picks += today.randomGroupSelections
            val shown = today.visibleOfferIds.toSet()
            return ShopMenu(shop.id, offers.filter { (offer, _) -> offer.id in shown }.map { it.second })
        }

        /** The offer as the shop sells it, or null with the reasons when this server can't. */
        private fun offer(offer: Offer, path: String): ShopMenuItem? {
            val before = problems.size
            fun missing(key: String, message: String) = problem("$path.$key", "$message; the offer is left out")

            val item = things.item(offer.item)
            if (item == null) missing("item", "unknown item '${offer.item}'")
            offer.requirements.forEachIndexed { i, requirement ->
                if (requirement is VariableShopRequirement && !things.hasVariable(requirement.variableName)) {
                    missing("requirements[$i].variable", "unknown variable '${requirement.variableName}'")
                }
            }
            val regular = offer.price ?: item?.let(things::storedValue)
            when {
                regular == null -> if (item != null) missing("price", "'${offer.item}' has no stored value, so the offer needs a price")
                !things.isShopCurrency(regular.currencyId) -> missing("price", "unknown currency '${regular.currencyId}'")
                offer.discount != null -> discountProblem(offer.discount, regular)?.let { missing("discount", it) }
            }
            if (problems.size > before || item == null || regular == null) return null
            return ShopMenuItem(
                itemId = offer.item,
                magicItem = item,
                stockEntryId = offer.id,
                buyStacks = offer.stacks ?: stacksByDefault(offer.item),
                requirements = offer.requirements,
                price = offer.discount?.applyTo(regular) ?: regular,
                regularPrice = regular.takeIf { offer.discount != null },
                limits = offer.stock,
            )
        }

        private fun discountProblem(discount: ShopDiscount, regular: ShopPrice): String? = when (discount) {
            is ShopDiscount.PercentOff -> if (regular.amount <= 0) "the regular price is 0, so there is nothing to take off" else null
            is ShopDiscount.FixedPrice -> if (discount.amount >= regular.amount) "${discount.amount} is not below the regular price ${regular.amount}" else null
        }

        // --- jobs

        private fun jobs(): List<NPCQuest> {
            val before = problems.size
            val jobs = document.jobs.mapIndexed { i, job -> job(job, "jobs[$i]") }
            if (problems.size == before) return jobs.filterNotNull()
            problem("jobs", "none of the jobs work until the problems above are fixed")
            return emptyList()
        }

        private fun job(job: Job, path: String): NPCQuest? {
            val before = problems.size
            fun item(count: NpcDocument.ItemCount, at: String) = things.item(count.item) ?: null.also { problem("$at.item", "unknown item '${count.item}'") }
            val items = job.items.mapIndexedNotNull { i, count ->
                val at = "$path.items[$i]"
                item(count, at)?.let { item ->
                    val most = things.maxStack(item)
                    if (count.amount > most) problem("$at.amount", "must be at most $most (a stack of '${count.item}'); use several entries for more")
                    NPCQuestItem(item, count.amount)
                }
            }
            val rewards = job.rewards.mapIndexedNotNull { i, reward ->
                val at = "$path.rewards[$i]"
                val resolved: NPCQuestReward? = when (reward) {
                    is Reward.Items -> item(reward.items, at)?.let { NPCQuestItemReward(it, reward.items.amount) }
                    is Reward.Money -> {
                        if (!things.hasUnit(reward.currency, reward.unit)) problem("$at.currency", noUnit(reward.currency, reward.unit))
                        NPCQuestMoneyReward(reward.unit, reward.amount)
                    }
                    is Reward.Other -> reward.reward.also {
                        if (it is NPCQuestVariableReward && !things.hasVariable(it.variableName)) problem("$at.variable", "unknown variable '${it.variableName}'")
                    }
                }
                resolved
            }
            if (problems.size > before) return null
            return NPCQuest("$npcId-${job.id}", job.dialogue, job.hint, job.completion, items, rewards)
        }

        private fun noUnit(currency: String, unit: String) = "currency '$currency' has no unit '$unit' (coin needs a unit: penny, silver or gold)"

        // --- the dialogue: money the economy doesn't know isn't paid; an unknown item is only reported

        private fun dialogue(dialogue: Dialogue): Dialogue = dialogue.copy(nodes = dialogue.nodes.mapValues { (id, node) ->
            val path = "dialogue.nodes.$id"
            node.copy(
                actions = usable(node.actions, path),
                options = node.options.mapIndexed { i, option -> option.copy(actions = usable(option.actions, "$path.options[$i]")) },
            )
        })

        private fun usable(actions: List<Action>, path: String): List<Action> = actions.filter { listed ->
            when (val action = if (listed is Action.Once) listed.action else listed) {
                is Action.Money -> things.hasUnit(action.currency, action.unit)
                    .also { if (!it) problem(path, "${noUnit(action.currency, action.unit)}; the payment is left out") }
                is Action.GiveItem -> true.also { knownItem(action.item, path) }
                is Action.TakeItem -> true.also { knownItem(action.item, path) }
                else -> true
            }
        }

        private fun knownItem(id: String, path: String) {
            if (things.item(id) == null) problem(path, "unknown item '$id'")
        }
    }

    companion object {
        /** the hub's own row icons (item models drawn by tools/npc3_art.py) */
        const val TALK_ICON = "lom:npc3_icon_talk"
        const val QUESTS_ICON = "lom:npc3_icon_quests"
        const val WARES_ICON = "lom:npc3_icon_wares"
        /** the 10,000 gold note, as SneakyEconomy's item-goldNote10k looks (Rob, 2026-12-16) */
        const val BANK_ICON = "lom:monica_note_engraved_gold_10k"

        /** "npc-carlthekobold-gamblingMenu" -> "Gambling"; a command (no [spell]) is "More" */
        private fun externalLabel(spell: String?): String =
            spacedName(spell.orEmpty().substringAfterLast('-').removeSuffix("Menu").removeSuffix("menu")).ifBlank { "More" }
    }
}

/** "CarlTheKobold" -> "Carl The Kobold" */
internal fun spacedName(id: String): String =
    id.replace(Regex("(?<=[a-z])(?=[A-Z])"), " ").replaceFirstChar { it.uppercase() }

private val STACKED_BLOCKS = listOf("_sign", "_fence", "_fence_gate", "_trapdoor")

/**
 * Whether a shop sells [itemId] by the stack when its offer doesn't say `stacks`: signs, fences, gates and trapdoors
 * do, like the blocks they match. Doors and other pricier things stay one at a time.
 */
internal fun stacksByDefault(itemId: String): Boolean =
    itemId.startsWith("item-block-") && STACKED_BLOCKS.any(itemId::endsWith)
