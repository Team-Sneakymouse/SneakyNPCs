package com.danidipp.sneakynpcs.content

import com.danidipp.sneakynpcs.ShopItemLimitConfig
import com.danidipp.sneakynpcs.ShopOfferAvailabilityConfig
import com.danidipp.sneakynpcs.menus.ExternalMenuAction
import com.danidipp.sneakynpcs.menus.TailorButtonConfig
import com.danidipp.sneakynpcs.shop.ShopDiscount
import com.danidipp.sneakynpcs.shop.ShopItemRequirement
import com.danidipp.sneakynpcs.shop.DailyLimit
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
    val wallet: List<String>?,
    val till: Till?,
    val journal: Boolean,
    val buysContraband: Boolean,
    val rows: List<Row>,
    /** the ids alone; nothing uses what else a job says */
    val jobs: List<String>,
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
        val daily: DailyLimit?,
        val requirements: List<ShopItemRequirement>,
        val availability: ShopOfferAvailabilityConfig?,
        val disabled: Boolean,
    )
}
