package com.danidipp.sneakynpcs.screens3

import com.danidipp.sneakynpcs.shop.GiftTag

/**
 * The steps of buying one Dragon Coin item (Rob, 2026-12-24): "for yourself or as a gift for others?", then the
 * confirmation, or for a gift the wrapping paper, the tag and the confirmation. Only which step leads where; [ui] shows
 * them and does the buying. Nothing is paid before a yes.
 *
 * What a step offers works until one of it is used: a second click, or a button of a pop-up that is already gone, does
 * nothing. So one yes buys once.
 */
internal class DragonCoinFlow(
    private val ui: Ui,
    /** The account has it: "for myself" leads to its copy, not to buying it again. */
    private val owned: Boolean,
    /** The wrapping papers; without any there are no gifts, and nothing is asked. */
    private val papers: List<String>,
    /** The sender's name the tag starts with. */
    private val from: String,
) {
    interface Ui {
        fun question(owned: Boolean, mine: () -> Unit, gift: () -> Unit, cancel: () -> Unit)
        fun papers(papers: List<String>, pick: (String) -> Unit, back: () -> Unit)
        /** [next] and [back] get the tag as it was typed. */
        fun tag(tag: GiftTag, next: (GiftTag) -> Unit, back: (GiftTag) -> Unit, cancel: () -> Unit)
        /** [back] is null when nothing came before. */
        fun confirmMine(yes: () -> Unit, back: (() -> Unit)?, cancel: () -> Unit)
        fun confirmGift(tag: GiftTag, yes: () -> Unit, back: () -> Unit, cancel: () -> Unit)
        fun buyMine()
        fun buyGift(tag: GiftTag)
        /** The Dragon Coin inventory, with the copy they have. */
        fun openItems()
        fun shop()
    }

    private var step = 0
    private var asked = false
    private var tag = GiftTag("", "", from)

    fun start() = when {
        papers.isNotEmpty() -> question()
        owned -> ui.openItems()
        else -> confirmMine()
    }

    /** Straight to the gift (right-click in the shop). */
    fun startGift() = if (papers.isEmpty()) start() else pickPaper()

    private fun question() {
        asked = true
        step++
        ui.question(owned, once { if (owned) ui.openItems() else confirmMine() }, once(::pickPaper), once(ui::shop))
    }

    private fun confirmMine() {
        step++
        ui.confirmMine(once(ui::buyMine), if (asked) once(::question) else null, once(ui::shop))
    }

    private fun pickPaper() {
        step++
        ui.papers(papers, onceWith { tag = tag.copy(paper = it); writeTag() }, once { if (asked) question() else ui.shop() })
    }

    private fun writeTag() {
        step++
        ui.tag(tag, onceWith { tag = it; confirmGift() }, onceWith { tag = it; pickPaper() }, once(ui::shop))
    }

    private fun confirmGift() {
        step++
        ui.confirmGift(tag, once { ui.buyGift(tag) }, once(::writeTag), once(ui::shop))
    }

    /** [action], as long as the step shown now is still the last one and none of its choices was used. */
    private fun once(action: () -> Unit): () -> Unit {
        val run = onceWith<Unit> { action() }
        return { run(Unit) }
    }

    private fun <A> onceWith(action: (A) -> Unit): (A) -> Unit {
        val mine = step
        return { if (step == mine) { step++; action(it) } }
    }
}
