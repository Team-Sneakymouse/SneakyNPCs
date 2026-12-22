package com.danidipp.sneakynpcs.content

import net.kyori.adventure.text.Component
import net.kyori.adventure.text.JoinConfiguration
import net.kyori.adventure.text.format.NamedTextColor

/** How an NPC's problems read, in the console and to whoever ran the reload. */
object LoadMessages {
    fun problems(status: NpcStatus, kept: Boolean): Component {
        val (verdict, colour) = when {
            status.loaded -> " has problems" to NamedTextColor.YELLOW
            kept -> " can't be read; it stays as it was" to NamedTextColor.RED
            else -> " can't be read, so it doesn't open" to NamedTextColor.RED
        }
        val title = Component.text("NPC '${status.id}'", NamedTextColor.GOLD).append(Component.text(verdict, colour))
        return Component.join(JoinConfiguration.newlines(), listOf(title) + status.problems.map { line(it, colour) })
    }

    private fun line(problem: Problem, colour: NamedTextColor): Component {
        val dash = Component.text(" - ", colour)
        val path = if (problem.path.isEmpty()) dash else dash.append(Component.text(problem.path, NamedTextColor.YELLOW)).append(Component.text(": ", NamedTextColor.DARK_GRAY))
        return path.append(Component.text(problem.message, NamedTextColor.GRAY))
    }
}
