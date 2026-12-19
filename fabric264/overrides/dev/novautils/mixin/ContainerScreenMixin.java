package dev.novautils.mixin;

import dev.novautils.modules.ModuleManager;
import dev.novautils.modules.render.ShulkerPeek;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.inventory.SlotWidget;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * ShulkerPeek: a hovered shulker box shows its contents instead of the plain tooltip.
 * MC 26.4 version: each slot is its own widget that queues its tooltip on the graphics extractor,
 * so the queued tooltip is wrapped: the preview is drawn in its place, or the vanilla tooltip
 * when ShulkerPeek has nothing to show (not a shulker, shift held, ...).
 */
@Mixin(SlotWidget.class)
public abstract class ContainerScreenMixin {
    @Shadow
    @Final
    private Slot slot;

    @Inject(method = "extractTooltipForNextRenderPass", at = @At("TAIL"))
    private void novautils$shulkerPeek(GuiGraphicsExtractor g, CallbackInfo ci) {
        if (!dev.novautils.NovaUtils.modulesReady || !((AbstractWidget) (Object) this).isHovered() || !slot.hasItem()) return;
        if (!ModuleManager.get().isActive(ShulkerPeek.class)) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || !mc.player.containerMenu.getCarried().isEmpty()) return;

        GuiGraphicsExtractorAccessor acc = (GuiGraphicsExtractorAccessor) g;
        Runnable vanilla = acc.novautils$getDeferredTooltip();
        ItemStack item = slot.getItem();
        int x = g.mouseX(), y = g.mouseY();
        acc.novautils$setDeferredTooltip(() -> {
            if (!ModuleManager.get().get(ShulkerPeek.class).draw(g, item, x, y) && vanilla != null) vanilla.run();
        });
    }
}
