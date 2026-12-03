@file:Suppress("UnstableApiUsage")
package com.danidipp.sneakynpcs.screens3

import io.papermc.paper.datacomponent.DataComponentTypes
import io.papermc.paper.datacomponent.item.DeathProtection
import net.kyori.adventure.key.Key
import org.bukkit.EntityEffect
import org.bukkit.Material
import org.bukkit.Sound
import org.bukkit.SoundCategory
import org.bukkit.entity.Player
import org.bukkit.inventory.EquipmentSlot
import org.bukkit.inventory.ItemStack

/**
 * The quest-complete pop: the totem of undying animation showing the pack's `lom:quest_complete` model (3D "QUEST /
 * COMPLETE", craftengine-resources `resources/dev`) with the `lom:questcomplete` sound. Played when the player closes
 * the talk window after finishing a quest (Rob, 2026-12-03). Same trick as SneakyLeveling's `LevelUpFx`: the client
 * animates the first hand item with `death_protection` (main hand first), so only this player is shown a fake offhand
 * item with it (and an empty main hand if they hold a real totem there), then the totem event, then their real hands.
 * The server inventory is never touched. The client starts the totem sound itself, so a stop-sound right after cuts it.
 */
internal object QuestComplete {

    val MODEL: Key = Key.key("lom", "quest_complete")
    val SOUND: Key = Key.key("lom", "questcomplete")

    private val totem: ItemStack by lazy {
        ItemStack(Material.PAPER).apply {
            setData(DataComponentTypes.ITEM_MODEL, MODEL)
            setData(DataComponentTypes.DEATH_PROTECTION, DeathProtection.deathProtection(emptyList()))
        }
    }

    fun play(player: Player) {
        val hands = player.inventory
        val mainHand = hands.itemInMainHand
        val offHand = hands.itemInOffHand
        val fake = buildMap {
            if (mainHand.hasData(DataComponentTypes.DEATH_PROTECTION)) put(EquipmentSlot.HAND, ItemStack.empty())
            put(EquipmentSlot.OFF_HAND, totem.clone())
        }
        player.sendEquipmentChange(player, fake)
        player.sendEntityEffect(EntityEffect.PROTECTED_FROM_DEATH, player)
        player.sendEquipmentChange(player, mapOf(EquipmentSlot.HAND to mainHand, EquipmentSlot.OFF_HAND to offHand))
        player.stopSound(Sound.ITEM_TOTEM_USE, SoundCategory.PLAYERS)
        player.playSound(net.kyori.adventure.sound.Sound.sound(SOUND, net.kyori.adventure.sound.Sound.Source.PLAYER, 1f, 1f))
    }
}
