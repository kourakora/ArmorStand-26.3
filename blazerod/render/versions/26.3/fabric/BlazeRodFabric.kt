package top.fifthlight.blazerod.render.version_1_21_8.fabric

import net.fabricmc.api.ClientModInitializer
import net.fabricmc.fabric.api.client.rendering.v1.FeatureRendererRegistry
import net.minecraft.client.Minecraft
import org.slf4j.LoggerFactory
import top.fifthlight.blazerod.physics.PhysicsInterface
import top.fifthlight.blazerod.render.common.BlazeRod
import top.fifthlight.blazerod.render.api.event.RenderEvents
import top.fifthlight.blazerod.render.common.debug.*
import top.fifthlight.blazerod.render.version_1_21_8.util.dispatchers.BlockableEventLoopDispatcher
import top.fifthlight.blazerod.render.version_1_21_8.runtime.renderer.gpu.SkinnedFeatureRenderer
import top.fifthlight.blazerod.render.version_1_21_8.runtime.resource.RenderTexture
import javax.swing.SwingUtilities

object BlazeRodFabric : ClientModInitializer {
    private val LOGGER = LoggerFactory.getLogger(BlazeRodFabric::class.java)

    override fun onInitializeClient() {
        BlazeRod.mainDispatcher = BlockableEventLoopDispatcher(Minecraft.getInstance())

        PhysicsInterface.load()

        // 26.3: the GPU path draws with its own feature renderer. The game makes its feature renderers once,
        // after the mods are initialized, and the Fabric API adds the registered ones then.
        FeatureRendererRegistry.register(SkinnedFeatureRenderer.TYPE) { SkinnedFeatureRenderer.create() }

        if (System.getProperty("blazerod.debug") == "true") {
            BlazeRod.debug = true
            if (System.getProperty("blazerod.debug.gui") == "true") {
                ResourceCountTracker.initialize()
                UniformBufferTracker.initialize()
                System.setProperty("java.awt.headless", "false")
                SwingUtilities.invokeLater {
                    try {
                        ResourceCountTrackerFrame().isVisible = true
                        UniformBufferTrackerFrame().isVisible = true
                    } catch (ex: Exception) {
                        LOGGER.info("Failed to show debug windows", ex)
                    }
                }
            }
        }

        RenderEvents.INITIALIZE_DEVICE.register {
            // Trigger its loading in render thread
            RenderTexture.WHITE_RGBA_TEXTURE
        }
    }
}
