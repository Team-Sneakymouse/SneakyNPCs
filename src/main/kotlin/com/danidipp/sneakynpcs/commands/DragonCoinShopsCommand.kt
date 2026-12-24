@file:Suppress("UnstableApiUsage")
package com.danidipp.sneakynpcs.commands

import com.danidipp.sneakynpcs.shop.DragonCoinShops
import com.mojang.brigadier.Command
import com.mojang.brigadier.builder.LiteralArgumentBuilder
import io.papermc.paper.command.brigadier.CommandSourceStack
import io.papermc.paper.command.brigadier.Commands
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import org.bukkit.command.CommandSender
import java.util.logging.Logger

/**
 * `/sneakynpcs dragoncoinshops [status|on|off|toggle]`: [DragonCoinShops] for staff, the console and event scripts. It
 * has a permission of its own, which neither needs nor comes with `sneakynpcs`.
 */
class DragonCoinShopsCommand(private val shops: DragonCoinShops, private val prefix: Component, private val log: Logger) {
    fun createCommand(): LiteralArgumentBuilder<CommandSourceStack> = Commands.literal("dragoncoinshops")
        .requires { it.sender.hasPermission(PERMISSION) }
        .executes { status(it.source.sender) }
        .then(Commands.literal("status").executes { status(it.source.sender) })
        .then(Commands.literal("on").executes { set(it.source.sender, true) })
        .then(Commands.literal("off").executes { set(it.source.sender, false) })
        .then(Commands.literal("toggle").executes { set(it.source.sender, !shops.open) })

    private fun status(sender: CommandSender): Int {
        say(sender, "The Dragon Coin shops are ", shops.open)
        return Command.SINGLE_SUCCESS
    }

    private fun set(sender: CommandSender, open: Boolean): Int {
        // written even when it already is: the last write may not have reached the database
        val before = shops.open
        if (!shops.set(open)) {
            sender.sendMessage(prefix.append(Component.text("That couldn't be saved, so nothing changed (see the console).", NamedTextColor.RED)))
            return 0
        }
        if (before != open) log.info("${sender.name} turned the Dragon Coin shops ${word(open)}")
        say(sender, if (before == open) "The Dragon Coin shops were already " else "The Dragon Coin shops are now ", open)
        return Command.SINGLE_SUCCESS
    }

    private fun say(sender: CommandSender, text: String, open: Boolean) = sender.sendMessage(
        prefix.append(Component.text(text, NamedTextColor.GRAY))
            .append(Component.text(word(open), if (open) NamedTextColor.GREEN else NamedTextColor.RED))
            .append(Component.text(".", NamedTextColor.GRAY)),
    )

    private fun word(open: Boolean) = if (open) "on" else "off"

    companion object {
        const val PERMISSION = "sneakynpcs.dragoncoinshops"
    }
}
