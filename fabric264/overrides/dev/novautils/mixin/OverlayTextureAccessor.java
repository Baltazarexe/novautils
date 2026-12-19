package dev.novautils.mixin;

import com.mojang.renderpearl.api.textures.GpuTextureView;
import net.minecraft.client.renderer.texture.OverlayTexture;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * MC 26.4 version: the overlay texture lives only on the GPU now (no CPU-side image to edit), so
 * HitColor swaps in a texture of its own.
 */
@Mixin(OverlayTexture.class)
public interface OverlayTextureAccessor {
    @Mutable
    @Accessor("textureView")
    void novautils$setTextureView(GpuTextureView view);
}
