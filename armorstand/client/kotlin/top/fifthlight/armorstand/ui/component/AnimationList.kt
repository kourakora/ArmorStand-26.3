package top.fifthlight.armorstand.ui.component

import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.ObjectSelectionList
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.network.chat.Component
import net.minecraft.util.CommonColors
import top.fifthlight.armorstand.ui.state.AnimationScreenState

class AnimationList(
    client: Minecraft,
    width: Int = 0,
    height: Int = 0,
    x: Int = 0,
    y: Int = 0,
    val onClicked: (AnimationScreenState.AnimationItem) -> Unit,
) : ObjectSelectionList<AnimationList.Entry>(
    client,
    width,
    height,
    y,
    42,
) {
    override fun extractListBackground(context: GuiGraphicsExtractor) = Unit
    override fun extractListSeparators(context: GuiGraphicsExtractor) = Unit

    init {
        this.x = x
    }

    companion object {
        private const val ENTRY_PADDING = 8
    }

    override fun scrollBarX() = right - 6

    override fun getRowLeft() = x

    override fun getRowWidth() = width - 9

    override fun extractSelection(
        context: GuiGraphicsExtractor,
        entry: Entry,
        borderColor: Int,
    ) {
        // 26.3: the entry knows its own box. The inner fill is black, the same as the vanilla list.
        context.fill(rowLeft, entry.y, rowRight, entry.y + entry.height, borderColor)
        context.fill(rowLeft + 1, entry.y + 1, rowRight - 1, entry.y + entry.height - 1, CommonColors.BLACK)
    }

    fun setEntries(entries: List<AnimationScreenState.AnimationItem>) {
        clearEntries()
        for (item in entries) {
            addEntry(Entry(item))
        }
        // 26.3: rows keep their own position. Line them up again after the list changes.
        refreshScrollAmount()
    }

    inner class Entry(val item: AnimationScreenState.AnimationItem) : ObjectSelectionList.Entry<Entry>() {
        private val name =
            item.name?.let { name -> Component.literal(name) } ?: Component.translatable("armorstand.animation.name.unnamed")
        private val length = item.duration?.let { duration ->
            val minutes = (duration / 60).toInt().toString().padStart(2, '0')
            val seconds = (duration % 60).toInt().toString().padStart(2, '0')
            Component.literal("$minutes:$seconds")
        }
        private val source = when (val source = item.source) {
            is AnimationScreenState.AnimationItem.Source.Embed -> Component.translatable("armorstand.animation.source.embed")
            is AnimationScreenState.AnimationItem.Source.External -> Component.translatable(
                "armorstand.animation.source.external",
                source.path.fileName
            )
        }

        override fun getNarration(): Component = Component.empty()

        override fun extractContent(
            context: GuiGraphicsExtractor,
            mouseX: Int,
            mouseY: Int,
            hovered: Boolean,
            tickProgress: Float,
        ) {
            val x = contentX
            val y = contentY
            val entryWidth = contentWidth
            val entryHeight = contentHeight
            val font = minecraft.font
            val length = length
            val timeWidth = length?.let { length -> font.width(length) }
            val nameTextWidth = font.width(name)
            val timeExtraPadding = 2
            val nameAreaWidth = if (timeWidth != null) {
                entryWidth - ENTRY_PADDING * 3 - timeWidth - timeExtraPadding
            } else {
                entryWidth - ENTRY_PADDING * 2
            }
            context.textRenderer().acceptScrolling(
                name,
                x + ENTRY_PADDING + nameTextWidth / 2,
                x + ENTRY_PADDING,
                x + ENTRY_PADDING + nameAreaWidth,
                y + ENTRY_PADDING,
                y + ENTRY_PADDING + font.lineHeight,
            )
            length?.let { length ->
                context.text(
                    font,
                    length,
                    x + entryWidth - ENTRY_PADDING - timeWidth!! - timeExtraPadding,
                    y + ENTRY_PADDING,
                    CommonColors.GRAY,
                )
            }
            val sourceTextWidth = font.width(source)
            // 26.3: the scrolling text is drawn white, so the gray comes from the text's own color.
            context.textRenderer().acceptScrolling(
                source.copy().withColor(CommonColors.GRAY),
                x + ENTRY_PADDING + sourceTextWidth / 2,
                x + ENTRY_PADDING,
                x + entryWidth - ENTRY_PADDING,
                y + entryHeight - ENTRY_PADDING - font.lineHeight,
                y + entryHeight - ENTRY_PADDING,
            )
        }

        override fun mouseClicked(event: MouseButtonEvent, doubleClick: Boolean): Boolean {
            onClicked(item)
            return true
        }
    }
}
