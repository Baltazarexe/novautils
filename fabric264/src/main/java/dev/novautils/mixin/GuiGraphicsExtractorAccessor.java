package dev.novautils.mixin;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** MC 26.4: the tooltip queued for the end of the frame, wrapped by ShulkerPeek (ContainerScreenMixin). */
@Mixin(GuiGraphicsExtractor.class)
public interface GuiGraphicsExtractorAccessor {
    @Accessor("deferredTooltip")
    Runnable novautils$getDeferredTooltip();

    @Accessor("deferredTooltip")
    void novautils$setDeferredTooltip(Runnable tooltip);
}
