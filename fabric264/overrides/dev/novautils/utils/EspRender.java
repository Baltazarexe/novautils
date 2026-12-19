package dev.novautils.utils;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.renderpearl.api.pipeline.BlendFunction;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.CompareOp;
import com.mojang.renderpearl.api.pipeline.DepthStencilState;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import dev.novautils.NovaUtils;
import net.minecraft.client.renderer.BindGroupLayouts;
import net.minecraft.client.renderer.pipeline.RenderPipelines;
import net.minecraft.client.renderer.pipeline.variant.EntityRenderPipelineVariant;
import net.minecraft.client.renderer.rendertype.RenderSetup;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.resources.Identifier;

import java.lang.reflect.Method;

/**
 * MC 26.4 version. Pipelines are built per variant and OIT stage there (RenderPipelines.entity /
 * debugPrimitive) and the old snippets are gone, so both render types are rebuilt from the same
 * pieces vanilla uses, as non-OIT pipelines whose depth test always passes: what they draw shows
 * through walls. RenderType.create is still private, hence the reflection.
 */
public final class EspRender {
    private static RenderType cached;
    private static boolean failed;

    private EspRender() {}

    private static RenderType create(String name, RenderSetup setup) throws ReflectiveOperationException {
        Method create = RenderType.class.getDeclaredMethod("create", String.class, RenderSetup.class);
        create.setAccessible(true);
        return (RenderType) create.invoke(null, name, setup);
    }

    /** Vanilla's debug filled box (position + colour quads, translucent), never depth-tested. */
    public static RenderType filledNoDepth() {
        if (cached != null) return cached;
        if (failed) return RenderTypes.debugFilledBox();

        try {
            RenderPipeline.Builder builder = RenderPipeline.builder(RenderPipelines.GLOBALS_SNIPPET)
                .withBindGroupLayout(BindGroupLayouts.PROJECTION)
                .withBindGroupLayout(BindGroupLayouts.DYNAMIC_TRANSFORMS)
                .withVertexShader("core/position_color")
                .withFragmentShader("core/position_color")
                .withVertexBinding(0, DefaultVertexFormat.POSITION_COLOR)
                .withCull(false)
                .withPrimitiveTopology(PrimitiveTopology.QUADS)
                .withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT))
                .withDepthStencilState(new DepthStencilState(CompareOp.ALWAYS_PASS, false))
                .withLocation(Identifier.fromNamespaceAndPath(NovaUtils.MOD_ID, "pipeline/esp_filled"));
            RenderPipeline pipeline = builder.build();

            RenderSetup setup = RenderSetup.nonOitBuilder(pipeline).createRenderSetup();
            cached = create("novautils_esp_filled", setup);
            NovaUtils.LOG.info("ESP no-depth render type created");
            return cached;
        } catch (Throwable t) {
            failed = true;
            NovaUtils.LOG.error("Could not create no-depth render type, ESP will be occluded by walls", t);
            return RenderTypes.debugFilledBox();
        }
    }

    // ---- chams: the entity's own model again, through walls ----

    /**
     * Vanilla's translucent entity variant (per-face lighting, overlay, alpha cutout), without
     * back-face culling or OIT and with a depth test that always passes.
     */
    private static final EntityRenderPipelineVariant CHAMS_VARIANT = new EntityRenderPipelineVariant(
        "novautils_chams",
        new ColorTargetState(BlendFunction.TRANSLUCENT),
        new DepthStencilState(CompareOp.ALWAYS_PASS, false),
        EntityRenderPipelineVariant.Lighting.PER_FACE,
        false, // supportsOit
        true,  // hasOverlay
        true,  // hasAlphaCutout
        false, // hasBackFaceCulling
        false, // hasGlint
        false, // isEmissive
        false, // applyTextureMatrix
        false, // dissolve
        false  // additive
    );

    private static RenderPipeline chamsPipeline;
    private static final java.util.Map<Identifier, RenderType> CHAMS = new java.util.HashMap<>();
    private static boolean chamsFailed;

    /**
     * The model drawn with this shows through walls. One per texture (the mob's own, or plain
     * white for a solid colour). Null if this version's internals don't allow it.
     */
    public static RenderType chams(Identifier texture) {
        if (chamsFailed) return null;
        RenderType cachedType = CHAMS.get(texture);
        if (cachedType != null) return cachedType;
        try {
            if (chamsPipeline == null) {
                chamsPipeline = RenderPipelines.entity(new RenderPipelines.EntityParameters(CHAMS_VARIANT, null));
            }
            RenderSetup setup = RenderSetup.nonOitBuilder(chamsPipeline)
                .withTexture("Sampler0", texture).useLightmap().useOverlay().createRenderSetup();
            RenderType type = create("novautils_chams_" + CHAMS.size(), setup);
            CHAMS.put(texture, type);
            return type;
        } catch (Throwable t) {
            chamsFailed = true;
            NovaUtils.LOG.error("Could not create the chams render type, chams falls back to glow", t);
            return null;
        }
    }
}
