package top.fifthlight.armorstand.ui.component

import net.minecraft.client.gui.components.AbstractWidget
import net.minecraft.client.gui.components.tabs.Tab
import net.minecraft.client.gui.layouts.Layout
import net.minecraft.client.gui.navigation.ScreenRectangle
import net.minecraft.network.chat.Component
import java.util.function.Consumer

class LayoutScreenTab<T>(
    private val title: Component,
    val padding: Insets = Insets.ZERO,
    private val layoutFactory: () -> T,
) : Tab where T : ResizableLayout, T : Layout {
    override fun getTabTitle(): Component = this.title

    override fun getTabExtraNarration(): Component = Component.empty()

    private val content by lazy {
        layoutFactory()
    }

    // 26.3: Tab asks for its layout.
    override fun getLayout(): Layout = content

    override fun visitChildren(consumer: Consumer<AbstractWidget>) = content.visitWidgets(consumer)

    override fun doLayout(tabArea: ScreenRectangle) {
        content.setPosition(
            tabArea.position.x + padding.left,
            tabArea.position.y + padding.top,
        )
        content.setDimensions(
            width = tabArea.width - padding.left - padding.right,
            height = tabArea.height - padding.top - padding.bottom,
        )
        content.arrangeElements()
    }
}
