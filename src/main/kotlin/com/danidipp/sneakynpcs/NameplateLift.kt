package com.danidipp.sneakynpcs

import com.destroystokyo.paper.event.entity.EntityAddToWorldEvent
import net.kyori.adventure.key.Key
import net.kyori.adventure.text.Component
import org.bukkit.Bukkit
import org.bukkit.entity.TextDisplay
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.plugin.Plugin
import org.bukkit.util.Transformation
import org.joml.Vector3f

/**
 * Lifts Citizens name holograms that use the `lom:npc` font so they clear NPC hats.
 *
 * The lift used to be a `shift` in the font itself, but a font shift only moves the
 * letters: the text display's black background box stayed at the old height. Moving
 * the display's translation moves the box and the text together. Citizens only ever
 * rewrites the display's scale, so the translation sticks. (Rob, 2026-12-04)
 */
class NameplateLift(private val plugin: Plugin) : Listener {
    companion object {
        /** 0.3 blocks, the same height the old 12 px font shift gave the letters. */
        const val LIFT = 0.3f
        val NPC_FONT: Key = Key.key("lom", "npc")
    }

    @EventHandler
    fun onAdd(event: EntityAddToWorldEvent) {
        val display = event.entity as? TextDisplay ?: return
        // Citizens may set the text right after spawning, so look a moment later.
        Bukkit.getScheduler().runTaskLater(plugin, Runnable { lift(display) }, 2L)
    }

    private fun lift(display: TextDisplay) {
        if (!display.isValid || !display.hasMetadata("NPC")) return
        if (!usesNpcFont(display.text())) return
        val t = display.transformation
        if (t.translation.y == LIFT) return
        display.transformation = Transformation(
            Vector3f(t.translation.x, LIFT, t.translation.z),
            t.leftRotation, t.scale, t.rightRotation,
        )
    }

    private fun usesNpcFont(component: Component): Boolean =
        component.font() == NPC_FONT || component.children().any { usesNpcFont(it) }
}
