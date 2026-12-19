package dev.novautils.modules.render;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import dev.novautils.modules.Category;
import dev.novautils.modules.Module;
import dev.novautils.settings.Setting;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.util.ARGB;

/**
 * The flash a creature gets when it's hit: any colour and strength, or none at all. Replaces the
 * game's small overlay texture (the "red" half of it), so it covers every mob and player model.
 * MC 26.4 version: that texture is GPU-only and can't be written once made, so a new one with the
 * same layout as vanilla's is built and swapped in.
 */
public class HitColor extends Module {
    private static final int VANILLA = 0xB2FF0000;

    private final Setting<Integer> color = register(Setting.builder(Integer.class, "color")
        .description("Hit flash colour; the alpha is how strong it is (0 = no flash).").defaultValue(0xB255E6FF).asColor().build());

    private int applied = VANILLA;

    public HitColor() {
        super("HitColor", "Change (or remove) the red flash when something takes damage.", Category.RENDER);
    }

    @Override
    public void onTick() {
        if (color.get() != applied) apply(color.get());
    }

    @Override
    public void onDisable() {
        apply(VANILLA);
    }

    private void apply(int argb) {
        applied = argb;
        try {
            OverlayTexture overlay = mc.gameRenderer.overlayTexture();
            GpuTextureView old = overlay.getTextureView();
            GpuDevice device = RenderSystem.getDevice();
            GpuTexture texture = device.createTexture(() -> "NovaUtils Entity Color Overlay",
                GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_TEXTURE_BINDING, GpuFormat.RGBA8_UNORM, 16, 16, 1, 1);
            GpuTextureView view = device.createTextureView(texture);
            try (NativeImage pixels = new NativeImage(16, 16, false)) {
                for (int y = 0; y < 16; y++) {
                    for (int x = 0; x < 16; x++) {
                        if (y < 8) {
                            pixels.setPixel(x, y, argb);
                        } else {
                            int a = (int) ((1.0F - x / 15.0F * 0.75F) * 255.0F);
                            pixels.setPixel(x, y, ARGB.white(a));
                        }
                    }
                }
                pixels.writeToGpuTexture(device.createCommandEncoder(), texture);
            }
            texture.close();
            ((dev.novautils.mixin.OverlayTextureAccessor) overlay).novautils$setTextureView(view);
            old.close();
        } catch (Throwable t) {
            dev.novautils.NovaUtils.LOG.warn("HitColor could not change the overlay texture", t);
        }
    }
}
