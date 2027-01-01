package net.alpaka.addons.features.playernotes

import net.alpaka.addons.config.AlpakaConfig
import net.fabricmc.loader.api.FabricLoader
import net.minecraft.client.gui.screens.Screen

/** The screenshot tour's notes: a file of its own with a few players, and the windows on them. */
object PlayerNotesTour {
    @JvmStatic
    fun seed() {
        AlpakaConfig.instance.playerNotesEnabled = true
        val file = FabricLoader.getInstance().configDir.resolve("alpaka-player-notes").resolve("tour-notes.json").toFile()
        file.delete()
        PlayerNotesStore.useFile(file)
        val day = 86_400_000L
        val now = System.currentTimeMillis()
        fun add(name: String, text: String, age: Long, vararg tags: String, former: List<String> = emptyList()) {
            val note = PlayerNote("", name)
            note.text = text
            note.tags.addAll(tags)
            note.formerNames.addAll(former)
            note.updated = now - age
            PlayerNotesStore.keep(note)
        }
        add("DctrBean", "Healed through the whole M5 boss, ask again for M6 and M7 runs. Plays evenings, usually with a party of three.",
            0L, "good_healer", "friend", former = listOf("Bean_Doctor"))
        add("FP5DROP", "Left at Necron twice", 3 * day, "leaver")
        add("Throwpo", "", 20 * day, "carry")
        add("Ari_58_", "Asked for coins, then blocked me", 90 * day, "scammer", "toxic")
    }

    @JvmStatic
    fun editor(vararg names: String): Screen = PlayerNoteScreen(null, names.map { PlayerNotesFeature.Target(it, null) })

    @JvmStatic
    fun list(): Screen = PlayerNotesScreen(null, "", false)

    @JvmStatic
    fun search(text: String): Screen = PlayerNotesScreen(null, text, false)

    @JvmStatic
    fun tags(): Screen = PlayerNotesScreen(null, "", true)
}
