package org.siloserver.silo.model.profile

import kotlin.test.Test
import kotlin.test.assertEquals

class DavyFlixAvatarCatalogTest {
    @Test
    fun offersDiceBearAvatarsButNoPictureFromAnotherOrigin() {
        val picture = "https://api.dicebear.com/9.x/fun-emoji/svg?seed=neon-fox"
        val presets = listOf(
            AvatarPreset("dicebear:fun-emoji:neon-fox", "Fun Emoji 1", picture),
            AvatarPreset("dicebear:fun-emoji:other", "Fun Emoji 2", "https://example.com/9.x/fun-emoji/svg?seed=other"),
            AvatarPreset("farm-davyflix-fox", "Vos", "/profile-avatars/farm-davyflix-fox.png"),
        )

        val shown = AvatarCatalog(listOf(AvatarCategory("all", "Alles", presets))).pickerCategories().single().presets

        assertEquals(listOf("dicebear:fun-emoji:neon-fox" to picture, "farm-davyflix-fox" to null), shown.map { it.id to it.imageUrl })
    }
}
