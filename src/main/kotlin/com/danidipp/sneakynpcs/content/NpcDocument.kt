package com.danidipp.sneakynpcs.content

import com.danidipp.sneakynpcs.ShopItemLimitConfig
import com.danidipp.sneakynpcs.ShopOfferAvailabilityConfig
import com.danidipp.sneakynpcs.menus.ExternalMenuAction
import com.danidipp.sneakynpcs.menus.NPCQuestHint
import com.danidipp.sneakynpcs.menus.NPCQuestReward
import com.danidipp.sneakynpcs.menus.TailorButtonConfig
import com.danidipp.sneakynpcs.shop.ShopDiscount
import com.danidipp.sneakynpcs.shop.ShopItemRequirement
import com.danidipp.sneakynpcs.shop.ShopPrice
import com.danidipp.sneakynpcs.talk.Dialogue

/**
 * An NPC as its document says it (docs/npc-content.md), read by [NpcDocumentParser] without asking the server anything:
 * items, variables, currencies and spells are still names. [NpcResolver] looks them up.
 */
data class NpcDocument(
    val name: String,
    val title: String,
    val portrait: String?,
    val style: String,
    val aliases: List<String>,
    val wallet: List<String>?,
    val till: Till?,
    val journal: Boolean,
    val rows: List<Row>,
    val jobs: List<Job>,
    val dialogue: Dialogue?,
) {
    data class Till(val currency: String, val max: Long, val restockSeconds: Long, val restockAmount: Long)

    data class Row(val content: RowContent, val label: String?, val hint: String?, val icon: String?)

    sealed interface RowContent {
        data object Talk : RowContent
        data object Quests : RowContent
        data object Bank : RowContent
        data class Shop(val id: String, val offers: List<Offer>) : RowContent
        data class Tailor(val shirt: TailorButtonConfig, val pants: TailorButtonConfig, val both: TailorButtonConfig) : RowContent
        data class External(val action: ExternalMenuAction) : RowContent
    }

    data class Offer(
        val id: String,
        val item: String,
        /** null: the item's stored value */
        val price: ShopPrice?,
        val discount: ShopDiscount?,
        /** null: what [stacksByDefault] says */
        val stacks: Boolean?,
        val stock: ShopItemLimitConfig?,
        val requirements: List<ShopItemRequirement>,
        val availability: ShopOfferAvailabilityConfig?,
        val disabled: Boolean,
    )

    data class Job(
        val id: String,
        val dialogue: String,
        val hint: NPCQuestHint?,
        val completion: NPCQuestHint?,
        val items: List<ItemCount>,
        val rewards: List<Reward>,
    )

    data class ItemCount(val item: String, val amount: Int)

    sealed interface Reward {
        data class Items(val items: ItemCount) : Reward
        data class Money(val currency: String, val unit: String, val amount: Long) : Reward
        /** A reward that is complete as written (a variable's name is still checked). */
        data class Other(val reward: NPCQuestReward) : Reward
    }
}
