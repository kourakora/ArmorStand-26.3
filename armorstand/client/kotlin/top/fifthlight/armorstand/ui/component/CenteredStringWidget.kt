package top.fifthlight.armorstand.ui.component

import net.minecraft.client.gui.ActiveTextCollector
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.TextAlignment
import net.minecraft.client.gui.components.StringWidget
import net.minecraft.network.chat.Component

// 26.3: StringWidget always draws its text from the left edge. In 1.21.8 it was centered by default,
// so draw the text in the middle when it fits, and fall back to the vanilla (clipped) drawing when it doesn't.
class CenteredStringWidget : StringWidget {
    constructor(message: Component, font: Font) : super(message, font)
    constructor(width: Int, height: Int, message: Component, font: Font) : super(width, height, message, font)

    override fun visitLines(output: ActiveTextCollector) {
        val textWidth = font.width(message)
        if (textWidth > width) {
            super.visitLines(output)
            return
        }
        output.accept(TextAlignment.CENTER, x + width / 2, y + (height - font.lineHeight) / 2, message)
    }
}
