package dev.novautils.utils;

import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.core.Holder;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.item.DyeColor;

/**
 * Small vanilla helpers that Minecraft removed or changed in 26.4 (Mth.clamp, DyeColor's texture
 * colour), written out here so the same code compiles on every 26.x target.
 */
public final class VanillaCompat {
    private VanillaCompat() {}

    /** Same as the old Mth.clamp: never throws, the max wins if min > max. */
    public static double clamp(double value, double min, double max) {
        return value < min ? min : Math.min(value, max);
    }

    public static float clamp(float value, float min, float max) {
        return value < min ? min : Math.min(value, max);
    }

    /** A UI sound (no position, no attenuation), what SimpleSoundInstance.forUI made before 26.4. */
    public static SimpleSoundInstance uiSound(Holder<SoundEvent> sound, float pitch, float volume) {
        return new SimpleSoundInstance(sound.value().location(), SoundSource.UI, volume, pitch,
            SoundInstance.createUnseededRandom(), false, 0, SoundInstance.Attenuation.NONE, 0.0, 0.0, 0.0, true);
    }

    /** Vanilla's default UI volume (0.25). */
    public static SimpleSoundInstance uiSound(Holder<SoundEvent> sound, float pitch) {
        return uiSound(sound, pitch, 0.25f);
    }

    /** Vanilla's texture (diffuse) colour of each dye, RGB, indexed by DyeColor id. */
    private static final int[] DYE_RGB = {
        0xF9FFFE, 0xF9801D, 0xC74EBD, 0x3AB3DA, 0xFED83D, 0x80C71F, 0xF38BAA, 0x474F52,
        0x9D9D97, 0x169C9C, 0x8932B8, 0x3C44AA, 0x835432, 0x5E7C16, 0xB02E26, 0x1D1D21
    };

    public static int dyeRgb(DyeColor color) {
        int id = color.getId();
        return id >= 0 && id < DYE_RGB.length ? DYE_RGB[id] : 0xFFFFFF;
    }
}
