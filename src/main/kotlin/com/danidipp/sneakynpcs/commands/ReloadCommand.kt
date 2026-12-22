@file:Suppress("UnstableApiUsage")
package com.danidipp.sneakynpcs.commands

import com.danidipp.sneakynpcs.SneakyNPCs
import com.danidipp.sneakynpcs.ShopOfferAvailabilityReport
import com.danidipp.sneakynpcs.content.LoadMessages
import com.mojang.brigadier.Command
import com.mojang.brigadier.builder.LiteralArgumentBuilder
import io.papermc.paper.command.brigadier.CommandSourceStack
import io.papermc.paper.command.brigadier.Commands
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.JoinConfiguration
import net.kyori.adventure.text.event.HoverEvent
import net.kyori.adventure.text.format.NamedTextColor

object ReloadCommand {
    fun createCommand(): LiteralArgumentBuilder<CommandSourceStack> {
        val plugin = SneakyNPCs.getInstance()
        return Commands.literal("reload").executes { command ->
            val sender = command.source.sender

            fun say(message: Component) = sender.sendMessage(plugin.prefix.append(message))

            say(Component.text("Reading the NPCs again...", NamedTextColor.GRAY))
            val started = plugin.reloadNpcs { report ->
                if (report.failure != null) {
                    say(Component.text("The NPCs couldn't be loaded and stay as they were: ${report.failure.message}", NamedTextColor.RED))
                    return@reloadNpcs
                }
                val (withProblems, fine) = report.statuses.partition { it.problems.isNotEmpty() }
                withProblems.sortedBy { it.loaded }.forEach { say(LoadMessages.problems(it, it.id in report.kept)) }
                val loaded = report.statuses.count { it.loaded }
                say(Component.join(JoinConfiguration.separator(Component.space()),
                    Component.text("Loaded $loaded of ${report.statuses.size} NPCs, ${fine.size} without problems.", if (withProblems.isEmpty()) NamedTextColor.GREEN else NamedTextColor.YELLOW),
                    buildAvailabilitySummary(report.availability),
                ))
            }
            if (!started) say(Component.text("There is no database to read: its migrations haven't run, or failed (see the console).", NamedTextColor.RED))
            Command.SINGLE_SUCCESS
        }
    }

    private fun buildAvailabilitySummary(report: ShopOfferAvailabilityReport): Component {
        return Component.text(
            "Availability for ${report.shopDate}: " +
                "${report.visibleOfferIds.size} visible, " +
                "${report.hiddenOfferIds.size} hidden, " +
                "${report.randomGroupCount} random groups.",
            NamedTextColor.GRAY,
        ).hoverEvent(HoverEvent.showText(buildAvailabilityHover(report)))
    }

    private fun buildAvailabilityHover(report: ShopOfferAvailabilityReport): Component {
        return Component.join(
            JoinConfiguration.newlines(),
            listOf(
                Component.text("Visible offers", NamedTextColor.GREEN),
                buildIdLines(report.visibleOfferIds),
                Component.text("Hidden offers", NamedTextColor.RED),
                buildIdLines(report.hiddenOfferIds),
                Component.text("Random groups", NamedTextColor.GOLD),
                buildIdLines(report.randomGroupSelections.map { "${it.groupId} -> ${it.selectedItemId}" }),
            )
        )
    }

    private fun buildIdLines(ids: List<String>): Component {
        if (ids.isEmpty()) return Component.text("(none)", NamedTextColor.DARK_GRAY)
        return Component.join(
            JoinConfiguration.newlines(),
            ids.map { Component.text(it, NamedTextColor.GRAY) },
        )
    }
}
