package com.danidipp.sneakynpcs.importer

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import org.bukkit.configuration.file.YamlConfiguration
import java.io.Reader

/** TEMPORARY, with the rest of this package: the NPC content that used to ship in the jar, under `import/`. */
internal object JarContent {
    data class Offer(val npc: String, val shop: String, val item: String, val currency: String, val amount: Int, val note: String?)

    /** NPCs whose whole file was in the jar; a server file of the same name replaced it. */
    val NPCS = listOf("JessebelleBellini", "UrsaArkadios")

    /** The dialogue files' names: NPC ids in lower case. */
    val DIALOGUES = listOf(
            "carlthekobold", "jessebellebellini", "jimmybrickton", "jimmydarkvale", "jimmydwarven", "jimmygoattown",
            "jimmygrove", "jimmymagicschool", "jimmymoonbay", "jimmyroyal", "jimmyslums", "jimmysouthshire",
            "jimmysticky", "urcarell", "urceciliabriggs", "urcoober", "urdaveydavedavidson", "urfoxsunsword",
            "urfriarveseran", "urgalensunsword", "urgwynethsunsword", "urjenathornbarringster", "urjohnnyfeo",
            "urkallarkgandolin", "urlannmcroberts", "urnisovin", "urphineasebarringster", "ursaarkadios",
            "ursallazharsintour", "urtempletonbarringstervii", "urtrandonbarringster", "urtrustyneconni",
            "urvirgosunsword", "urxaviusbarringster",
    )

    /** NPC id to its old ids. */
    val RENAMED = mapOf("JessebelleBellini" to listOf("PosyThistledown"))

    /**
     * Ids whose files are spelled differently on Dev and Live. Always Live's spelling, as players' standing, stock and
     * finished quests are saved under it there.
     */
    private val SPELLING = listOf("VivianAzveltara")

    fun spelled(id: String): String = SPELLING.firstOrNull { it.equals(id, ignoreCase = true) } ?: id

    /** The first shop of these doesn't carry the Questing Journal (Rob, 2026-12-21). */
    val WITHOUT_JOURNAL = setOf("MrChapeau")

    /** Items at the very front of a shop, ahead of the offers of offers.yml (Rob, 2026-12-21). */
    val FRONT = mapOf(("MrChapeau" to "shop") to listOf("item-characterCrystal", "item-prototypekit"))

    private val offersFile by lazy { yaml("offers.yml") }

    val offers: List<Offer> by lazy {
        offersFile.getMapList("offers").map {
            Offer(it["npc"] as String, it["shop"] as String, it["item"] as String, it["currency"] as String, it["amount"] as Int, it["note"] as String?)
        }
    }

    /** How the windows read: names, titles, portraits, row labels and icons by NPC id. */
    val screens: YamlConfiguration by lazy { yaml("screens.yml") }

    fun note(npcId: String): String? = offersFile.getString("notes.$npcId")
    fun npc(id: String): String = open("npc/$id.yml").use { it.readText() }
    fun dialogue(id: String): JsonObject = open("dialogue/${id.lowercase()}.json").use { JsonParser.parseReader(it).asJsonObject }

    private fun yaml(name: String) = open(name).use(YamlConfiguration::loadConfiguration)

    private fun open(name: String): Reader =
        checkNotNull(JarContent::class.java.getResourceAsStream("/import/$name")) { "import/$name is not in the plugin jar" }.reader(Charsets.UTF_8)
}
