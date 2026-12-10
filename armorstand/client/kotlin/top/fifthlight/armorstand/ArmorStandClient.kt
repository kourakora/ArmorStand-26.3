package top.fifthlight.armorstand

import com.mojang.blaze3d.platform.InputConstants
import net.minecraft.client.KeyMapping
import net.minecraft.resources.Identifier

interface ArmorStandClient : ArmorStand {
    companion object {
        lateinit var instance: ArmorStandClient

        // 26.3: the key settings group is a KeyMapping.Category (registered once) instead of a string.
        // Its name comes from the language key "key.category.armorstand.armorstand".
        private val keyCategory by lazy {
            KeyMapping.Category.register(Identifier.fromNamespaceAndPath("armorstand", "armorstand"))
        }

        val configKeyBinding by lazy {
            KeyMapping(
                "armorstand.keybinding.config",
                InputConstants.KEY_I,
                keyCategory,
            )
        }
        val animationKeyBinding by lazy {
            KeyMapping(
                "armorstand.keybinding.animation",
                InputConstants.KEY_K,
                keyCategory,
            )
        }
        val modelSwitchKeyBinding by lazy {
            KeyMapping(
                "armorstand.keybinding.model_switch",
                InputConstants.KEY_U,
                keyCategory,
            )
        }
    }

    val debug: Boolean
    val debugBone: Boolean
}
