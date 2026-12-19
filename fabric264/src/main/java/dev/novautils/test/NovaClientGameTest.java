package dev.novautils.test;

import com.mojang.blaze3d.platform.InputConstants;
import dev.novautils.modules.movement.AutoSprint;
import dev.novautils.modules.render.Fullbright;

import dev.novautils.config.Config;
import dev.novautils.gui.Theme;
import dev.novautils.gui.Toasts;
import dev.novautils.gui.screens.ClickGuiScreen;
import dev.novautils.gui.screens.HudEditorScreen;
import dev.novautils.modules.Module;
import dev.novautils.modules.ModuleManager;
import dev.novautils.modules.misc.ActiveModules;
import dev.novautils.modules.misc.ArmorHud;
import dev.novautils.modules.misc.HudInfo;
import dev.novautils.modules.misc.KeyStrokes;
import dev.novautils.modules.misc.Notifications;
import dev.novautils.modules.misc.Notifier;
import dev.novautils.modules.misc.PotionHud;
import dev.novautils.modules.misc.TotemCounter;
import dev.novautils.modules.render.Esp;
import dev.novautils.modules.render.StorageEsp;
import dev.novautils.modules.render.Xray;
import dev.novautils.settings.Setting;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.loader.api.FabricLoader;

import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Dev-only in-game test: builds a small scene (ores and a zombie behind a stone wall, some storage)
 * and takes framebuffer screenshots of each feature, plus two assertions that read config from disk.
 * Run with {@code ./gradlew :fabric:runClientGameTest}; screenshots land in
 * fabric/build/run/clientGameTest/screenshots.
 */
@SuppressWarnings("unchecked")
public class NovaClientGameTest implements FabricClientGameTest {

    @SuppressWarnings("rawtypes")
    private static Setting setting(Class<? extends Module> type, String name) {
        for (Setting<?> s : ModuleManager.get().get(type).getSettings()) {
            if (s.name.equals(name)) return s;
        }
        throw new AssertionError("no setting " + name + " on " + type.getSimpleName());
    }

    private static void on(Class<? extends Module> type) {
        ModuleManager.get().get(type).setEnabled(true);
    }

    private static void allOff() {
        for (Module m : ModuleManager.get().getModules()) m.setEnabled(false);
    }

    /** Screenshot; with Sodium the framework's own one crashes, so press F2 instead. */
    /** GET a URL; "" when nothing answers. */
    private static String httpGet(String url) {
        try {
            var conn = (java.net.HttpURLConnection) java.net.URI.create(url).toURL().openConnection();
            conn.setConnectTimeout(2000);
            conn.setReadTimeout(3000);
            try (var in = conn.getInputStream()) {
                return new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
            }
        } catch (Exception e) {
            return "";
        }
    }

    private static void shot(ClientGameTestContext ctx, String name) {
        if (FabricLoader.getInstance().isModLoaded("sodium")) {
            System.out.println("[novautils-test] screenshot (F2): " + name);
            ctx.getInput().pressKey(InputConstants.KEY_F2);
            ctx.waitTicks(2);
        } else {
            ctx.takeScreenshot(name);
        }
    }

    private static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError("menu test: " + what);
        System.out.println("[novautils-test] ok: " + what);
    }

    /** Moves the real cursor to a GUI-space point (converting to window pixels). */
    private static void cursor(ClientGameTestContext ctx, int guiX, int guiY) {
        double[] p = ctx.computeOnClient(c -> {
            var w = c.getWindow();
            double sx = w.getScreenWidth() / (double) w.getGuiScaledWidth();
            double sy = w.getScreenHeight() / (double) w.getGuiScaledHeight();
            return new double[]{(guiX + 0.5) * sx, (guiY + 0.5) * sy};
        });
        ctx.getInput().setCursorPos(p[0], p[1]);
    }

    private static void click(ClientGameTestContext ctx, int[] at, int button) {
        if (at == null) throw new AssertionError("menu test: row to click is not on screen");
        cursor(ctx, at[0], at[1]);
        ctx.waitTicks(2);
        ctx.getInput().pressMouse(button);
        ctx.waitTicks(3);
    }

    private static int[] row(ClientGameTestContext ctx, Class<? extends Module> type, String setting) {
        return ctx.computeOnClient(c -> c.gui.screen() instanceof ClickGuiScreen s
            ? s.rowCenter(ModuleManager.get().get(type), setting) : null);
    }

    private static final int[] RENDER = {60, 80}, MOVEMENT = {185, 80};

    private static void clickCategory(ClientGameTestContext ctx, dev.novautils.modules.Category cat) {
        click(ctx, ctx.computeOnClient(c -> ((ClickGuiScreen) dev.novautils.utils.PlatformCompat.currentScreen(c)).categoryCenter(cat)), 0);
    }

    /** Scrolls the panel under {@code panelAt} with the mouse wheel until the row is fully shown. */
    private static int[] reveal(ClientGameTestContext ctx, int[] panelAt, Class<? extends Module> type, String setting) {
        for (int i = 0; i < 140; i++) {
            int[] r = row(ctx, type, setting);
            if (r != null) return r;
            int[] at = ctx.computeOnClient(c -> dev.novautils.utils.PlatformCompat.currentScreen(c) instanceof ClickGuiScreen s
                ? (setting == null ? s.listCenter() : s.settingsCenter()) : new int[]{0, 0});
            cursor(ctx, at[0], at[1]);
            ctx.waitTick();
            ctx.getInput().scroll(i < 70 ? -1 : 1);
            ctx.waitTicks(2);
        }
        return null;
    }

    private static <T extends Module> T mod(Class<T> type) {
        return ModuleManager.get().get(type);
    }

    /**
     * Drives the menu the way a player does: real key presses, cursor moves and clicks - nothing
     * set directly. Opens it with the keybind, toggles, expands, flips a setting, drags a slider,
     * middle-click resets, searches, binds a key and uses it, and drags a HUD element in the editor.
     */
    private static void menuInteraction(ClientGameTestContext ctx) {
        ctx.runOnClient(client -> {
            allOff();
            for (Module m : ModuleManager.get().getModules()) ClickGuiScreen.setExpanded(m, false);
            mod(AutoSprint.class).setKeyBind(-1);
        });
        ctx.waitTicks(5);

        // open with Right Shift
        ctx.getInput().pressKey(InputConstants.KEY_RSHIFT);
        ctx.waitForScreen(ClickGuiScreen.class);
        ctx.waitTicks(3);
        check(true, "Right Shift opens the menu");
        clickCategory(ctx, dev.novautils.modules.Category.RENDER);
        check(reveal(ctx, RENDER, Fullbright.class, null) != null, "clicking Render in the sidebar lists its modules");
        shot(ctx, "08a_menu_opened");

        // left-click toggles a module on and off
        click(ctx, row(ctx, Fullbright.class, null), 0);
        check(ctx.computeOnClient(c -> mod(Fullbright.class).isEnabled()), "left-click enables Fullbright");
        click(ctx, row(ctx, Fullbright.class, null), 0);
        check(ctx.computeOnClient(c -> !mod(Fullbright.class).isEnabled()), "second left-click disables Fullbright");

        // right-click expands; a boolean setting flips on click
        click(ctx, reveal(ctx, RENDER, Xray.class, null), 1);
        check(reveal(ctx, RENDER, Xray.class, "diamond") != null, "right-click shows Xray settings");
        click(ctx, row(ctx, Xray.class, "diamond"), 0);
        check(ctx.computeOnClient(c -> !((Setting<Boolean>) setting(Xray.class, "diamond")).get()), "click turns diamond off");
        shot(ctx, "08_menu_clicked_settings");
        click(ctx, row(ctx, Xray.class, "diamond"), 0);
        check(ctx.computeOnClient(c -> ((Setting<Boolean>) setting(Xray.class, "diamond")).get()), "click turns diamond back on");

        // slider: click the far left of the radius track -> minimum; middle-click -> default
        int[] radius = reveal(ctx, RENDER, Xray.class, "radius");
        check(radius != null, "radius slider visible");
        click(ctx, ctx.computeOnClient(c -> ((ClickGuiScreen) dev.novautils.utils.PlatformCompat.currentScreen(c)).sliderPoint(mod(Xray.class), "radius", 0f)), 0);
        ctx.getInput().releaseMouse(0);
        int min = ctx.computeOnClient(c -> ((Setting<Integer>) setting(Xray.class, "radius")).get());
        int def = ctx.computeOnClient(c -> (Integer) setting(Xray.class, "radius").defaultValue);
        check(min < def, "slider drag lowers radius (" + def + " -> " + min + ")");
        click(ctx, reveal(ctx, RENDER, Xray.class, "radius"), 2);
        check(ctx.computeOnClient(c -> ((Setting<Integer>) setting(Xray.class, "radius")).get()) == def,
            "middle-click resets radius to " + def);
        click(ctx, reveal(ctx, RENDER, Xray.class, null), 1);
        check(row(ctx, Xray.class, "diamond") == null, "right-click collapses Xray");

        // search filters, ESC clears it without closing
        ctx.getInput().typeChars("sprint");
        ctx.waitTicks(3);
        check(row(ctx, AutoSprint.class, null) != null, "search 'sprint' shows AutoSprint");
        check(row(ctx, Fullbright.class, null) == null, "search 'sprint' hides Fullbright");
        shot(ctx, "09_menu_search");
        ctx.getInput().pressKey(InputConstants.KEY_ESCAPE);
        ctx.waitTicks(3);
        check(ctx.computeOnClient(c -> c.gui.screen() instanceof ClickGuiScreen s && s.searchText().isEmpty()),
            "first ESC clears search, menu stays open");

        // search also finds settings: "two-tone" lists Esp, whose settings then open on that row
        ctx.getInput().typeChars("two-tone");
        ctx.waitTicks(3);
        check(row(ctx, dev.novautils.modules.render.Esp.class, null) != null, "search 'two-tone' finds Esp through its two-tone setting");
        click(ctx, row(ctx, dev.novautils.modules.render.Esp.class, null), 1);
        ctx.waitTicks(5);
        shot(ctx, "09b_menu_search_setting");
        // Reset: once a setting differs from its default, two clicks on Reset put the module back
        ctx.runOnClient(c -> ((Setting<Boolean>) setting(dev.novautils.modules.render.Esp.class, "two-tone")).set(true));
        ctx.waitTicks(2);
        int[] reset = ctx.computeOnClient(c -> ((ClickGuiScreen) dev.novautils.utils.PlatformCompat.currentScreen(c)).resetButtonCenter());
        check(reset != null, "Reset shows once a setting differs from its default");
        click(ctx, reset, 0);
        click(ctx, reset, 0);
        check(ctx.computeOnClient(c -> !((Setting<Boolean>) setting(dev.novautils.modules.render.Esp.class, "two-tone")).get()),
            "Reset (clicked twice) puts the module's settings back to default");
        ctx.getInput().pressKey(InputConstants.KEY_ESCAPE);
        ctx.waitTicks(3);

        // bind AutoSprint to K through the bind row
        clickCategory(ctx, dev.novautils.modules.Category.MOVEMENT);
        click(ctx, row(ctx, AutoSprint.class, null), 1);
        click(ctx, reveal(ctx, MOVEMENT, AutoSprint.class, "bind"), 0);
        ctx.getInput().pressKey(InputConstants.KEY_K);
        ctx.waitTicks(3);
        check(ctx.computeOnClient(c -> mod(AutoSprint.class).getKeyBind()) == InputConstants.KEY_K, "bind row captures K");
        shot(ctx, "10_menu_keybind");

        // ESC closes, then K toggles the module in game
        ctx.getInput().pressKey(InputConstants.KEY_ESCAPE);
        ctx.waitTicks(5);
        check(ctx.computeOnClient(c -> c.gui.screen() == null), "second ESC closes the menu");
        ctx.getInput().pressKey(InputConstants.KEY_K);
        ctx.waitTicks(5);
        check(ctx.computeOnClient(c -> mod(AutoSprint.class).isEnabled()), "K toggles AutoSprint on in game");
        ctx.runOnClient(client -> on(Notifications.class));
        ctx.getInput().pressKey(InputConstants.KEY_K);
        ctx.waitTicks(5);
        check(ctx.computeOnClient(c -> !mod(AutoSprint.class).isEnabled()), "K toggles AutoSprint off again");
        shot(ctx, "11_keybind_toast");

        // reopen, middle-click the bind row clears it
        ctx.getInput().pressKey(InputConstants.KEY_RSHIFT);
        ctx.waitForScreen(ClickGuiScreen.class);
        ctx.waitTicks(3);
        click(ctx, reveal(ctx, MOVEMENT, AutoSprint.class, "bind"), 2);
        check(ctx.computeOnClient(c -> mod(AutoSprint.class).getKeyBind()) == -1, "middle-click clears the keybind");

        // mouse button binds: side button (mouse 4) through the bind row, then use it in game
        click(ctx, reveal(ctx, MOVEMENT, AutoSprint.class, "bind"), 0);
        ctx.getInput().pressMouse(3);
        ctx.waitTicks(3);
        check(ctx.computeOnClient(c -> mod(AutoSprint.class).getKeyBind()) == dev.novautils.utils.Keybinds.mouse(3),
            "bind row takes a mouse side button (" + ctx.computeOnClient(c -> dev.novautils.utils.Keybinds.name(mod(AutoSprint.class).getKeyBind())) + ")");
        ctx.getInput().pressKey(InputConstants.KEY_ESCAPE);
        ctx.waitTicks(5);
        ctx.getInput().pressMouse(3);
        ctx.waitTicks(5);
        check(ctx.computeOnClient(c -> mod(AutoSprint.class).isEnabled()), "mouse 4 toggles AutoSprint on in game");
        ctx.getInput().pressMouse(3);
        ctx.waitTicks(5);
        check(ctx.computeOnClient(c -> !mod(AutoSprint.class).isEnabled()), "mouse 4 toggles it off again");
        ctx.runOnClient(c -> mod(AutoSprint.class).setKeyBind(-1));
        ctx.getInput().pressKey(InputConstants.KEY_RSHIFT);
        ctx.waitForScreen(ClickGuiScreen.class);
        ctx.waitTicks(3);
        click(ctx, reveal(ctx, MOVEMENT, AutoSprint.class, null), 1);

        // Edit HUD button -> editor; drag HudInfo; ESC back to the menu
        ctx.runOnClient(client -> { on(HudInfo.class); mod(HudInfo.class).resetPosition(); });
        ctx.waitTicks(3);
        click(ctx, ctx.computeOnClient(c -> ((ClickGuiScreen) dev.novautils.utils.PlatformCompat.currentScreen(c)).hudButtonCenter()), 0);
        ctx.waitForScreen(HudEditorScreen.class);
        ctx.waitTicks(3);
        check(true, "Edit HUD button opens the editor");

        int[] from = ctx.computeOnClient(c -> {
            HudInfo h = mod(HudInfo.class);
            return new int[]{h.hudX() + 5, h.hudY() + 5};
        });
        cursor(ctx, from[0], from[1]);
        ctx.waitTicks(2);
        ctx.getInput().holdMouse(0);
        ctx.waitTicks(2);
        for (int i = 1; i <= 6; i++) {
            cursor(ctx, from[0] + i * 20, from[1] + i * 15);
            ctx.waitTicks(1);
        }
        ctx.getInput().releaseMouse(0);
        ctx.waitTicks(3);
        int[] to = ctx.computeOnClient(c -> new int[]{mod(HudInfo.class).hudX(), mod(HudInfo.class).hudY()});
        check(to[0] > from[0] + 60 && to[1] > from[1] + 40 && mod(HudInfo.class).isMoved(),
            "dragging HudInfo moves it (" + from[0] + "," + from[1] + " -> " + to[0] + "," + to[1] + ")");
        shot(ctx, "12_editor_dragged");

        ctx.getInput().pressKey(InputConstants.KEY_ESCAPE);
        ctx.waitForScreen(ClickGuiScreen.class);
        check(true, "ESC in the editor goes back to the menu");
        ctx.getInput().pressKey(InputConstants.KEY_ESCAPE);
        ctx.waitTicks(5);
        check(ctx.computeOnClient(c -> c.gui.screen() == null), "ESC closes the menu");
    }

    private static void cmd(TestSingleplayerContext sp, String command) {
        sp.getServer().runCommand(command);
    }

    private static double[] pos(ClientGameTestContext ctx) {
        return ctx.computeOnClient(c -> new double[]{c.player.getX(), c.player.getY(), c.player.getZ()});
    }

    private static void walk(ClientGameTestContext ctx, int ticks) {
        ctx.getInput().holdKey(o -> o.keyUp);
        ctx.waitTicks(ticks);
        ctx.getInput().releaseKey(o -> o.keyUp);
        ctx.waitTicks(3);
    }

    /** Waits for full charge, hits the tagged husk once, returns the damage it took. */
    private static float hitOnce(ClientGameTestContext ctx) {
        ctx.waitTicks(30);
        return ctx.computeOnClient(c -> {
            for (var e : c.level.entitiesForRendering()) {
                if (e instanceof net.minecraft.world.entity.LivingEntity l && e instanceof net.minecraft.world.entity.monster.zombie.Husk) {
                    float before = l.getHealth();
                    c.gameMode.attack(c.player, e);
                    return before;
                }
            }
            throw new AssertionError("no husk");
        }) - huskHealthLater(ctx);
    }

    private static float huskHealthLater(ClientGameTestContext ctx) {
        ctx.waitTicks(15);
        return ctx.computeOnClient(c -> {
            for (var e : c.level.entitiesForRendering()) {
                if (e instanceof net.minecraft.world.entity.monster.zombie.Husk h) return h.getHealth();
            }
            return 0f;
        });
    }

    private static void only(ClientGameTestContext ctx, Class<? extends Module> type) {
        ctx.runOnClient(c -> {
            allOff();
            on(type);
        });
        ctx.waitTicks(2);
    }

    /**
     * Checks that the reworked modules actually do their job in a real (singleplayer) world, in
     * survival: movement through the physics hook, packet edits, silent rotations, block placing
     * and breaking, eating, fighting, plus screenshots of the new world labels.
     */
    private static void featureChecks(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        ctx.runOnClient(c -> {
            c.gui.setScreen(null);
            allOff();
        });
        cmd(sp, "/difficulty easy");
        cmd(sp, "/gamemode survival @a");
        cmd(sp, "/effect clear @a");
        cmd(sp, "/clear @a");
        cmd(sp, "/effect give @a minecraft:instant_health 1 10");
        ctx.waitTicks(10);

        // Speed: 15 ticks of W, walking covers ~3.2 blocks, Speed(0.36) ~5.4
        cmd(sp, "/tp @a 0 200 5 -90 0");
        ctx.waitTicks(5);
        only(ctx, dev.novautils.modules.movement.Speed.class);
        double x0 = pos(ctx)[0];
        walk(ctx, 15);
        double moved = pos(ctx)[0] - x0;
        check(moved > 4.5, "Speed moves faster than walking (" + String.format("%.2f", moved) + " blocks in 15 ticks)");

        // SafeWalk: walk west off the platform edge (x=-4) - must stay on it
        cmd(sp, "/tp @a -2 200 5 90 0");
        ctx.waitTicks(5);
        only(ctx, dev.novautils.modules.movement.SafeWalk.class);
        walk(ctx, 40);
        double[] p = pos(ctx);
        check(p[1] > 199.5 && p[0] > -4.5, "SafeWalk stops at the edge (x=" + String.format("%.2f", p[0]) + ", y=" + String.format("%.2f", p[1]) + ")");

        // NoFall: 25-block drop in survival would nearly kill; must take no damage
        cmd(sp, "/tp @a 0 225 5 -90 0");
        ctx.runOnClient(c -> { allOff(); on(dev.novautils.modules.movement.NoFall.class); });
        ctx.waitTicks(60);
        float hp = ctx.computeOnClient(c -> c.player.getHealth());
        check(hp >= 19.5f && pos(ctx)[1] < 200.5, "NoFall: 25-block fall, health still " + hp);

        // Scaffold: walk east off the platform (ends at x=14) with stone in the hotbar
        cmd(sp, "/give @a minecraft:stone 64");
        cmd(sp, "/tp @a 12 200 5 -90 0");
        ctx.waitTicks(5);
        only(ctx, dev.novautils.modules.movement.Scaffold.class);
        walk(ctx, 50);
        p = pos(ctx);
        boolean bridged = ctx.computeOnClient(c -> !c.level.getBlockState(new net.minecraft.core.BlockPos(15, 199, 5)).isAir());
        check(bridged && p[1] > 199.5 && p[0] > 15, "Scaffold builds a bridge over the void (x=" + String.format("%.1f", p[0]) + ", y=" + String.format("%.1f", p[1]) + ")");
        shot(ctx, "13_scaffold");

        // Jesus: walk from the platform onto a pool
        cmd(sp, "/fill -3 196 7 3 199 11 minecraft:stone");
        cmd(sp, "/fill -2 199 8 2 199 10 minecraft:water");
        cmd(sp, "/tp @a 0 200 6 0 0");
        ctx.waitTicks(10);
        only(ctx, dev.novautils.modules.movement.Jesus.class);
        walk(ctx, 12);
        p = pos(ctx);
        boolean wet = ctx.computeOnClient(c -> c.player.isInWater());
        check(p[2] > 8 && p[1] > 199.9 && !wet, "Jesus walks on water (z=" + String.format("%.1f", p[2]) + ", y=" + String.format("%.2f", p[1]) + ", inWater=" + wet + ")");
        shot(ctx, "14_jesus");

        // AutoEat: drain the food bar, then it must eat the bread by itself
        cmd(sp, "/tp @a -2 200 5 90 0");
        cmd(sp, "/effect give @a minecraft:hunger 30 255");
        ctx.runOnClient(c -> allOff());
        ctx.waitFor(c -> c.player.getFoodData().getFoodLevel() <= 10, 600);
        cmd(sp, "/effect clear @a minecraft:hunger");
        cmd(sp, "/give @a minecraft:bread 16");
        ctx.waitTicks(5);
        int before = ctx.computeOnClient(c -> c.player.getFoodData().getFoodLevel());
        only(ctx, dev.novautils.modules.player.AutoEat.class);
        ctx.waitTicks(80);
        int after = ctx.computeOnClient(c -> c.player.getFoodData().getFoodLevel());
        boolean released = ctx.computeOnClient(c -> !c.options.keyUse.isDown());
        check(after > before + 4 && released, "AutoEat ate bread (food " + before + " -> " + after + ") and let go of the use key");

        // AutoFight: zombie in the open next to us gets hit (with silent rotations)
        cmd(sp, "/tp @a 0 200 5 -90 0");
        cmd(sp, "/summon minecraft:zombie 2 200 5 {NoAI:1b,PersistenceRequired:1b,Tags:[\"fight\"]}");
        ctx.waitTicks(10);
        only(ctx, dev.novautils.modules.combat.AutoFight.class);
        ctx.waitTicks(60);
        float zombieHp = ctx.computeOnClient(c -> {
            for (var e : c.level.entitiesForRendering()) {
                if (e instanceof net.minecraft.world.entity.monster.zombie.Zombie z && e.distanceToSqr(2, 200, 5) < 4) return z.getHealth();
            }
            return 0f;
        });
        check(zombieHp < 18f, "AutoFight hits the zombie (health " + zombieHp + ")");
        cmd(sp, "/kill @e[tag=fight]");

        // AutoFight + neutral mobs: a calm piglin (we wear gold) is left alone, an angry one is fought
        cmd(sp, "/tp @a 0 200 5 -90 0");
        cmd(sp, "/item replace entity @a armor.head with minecraft:golden_helmet");
        cmd(sp, "/summon minecraft:piglin 2 200 5 {NoAI:1b,PersistenceRequired:1b,IsImmuneToZombification:1b,Tags:[\"calm\"]}");
        ctx.waitTicks(10);
        only(ctx, dev.novautils.modules.combat.AutoFight.class);
        ctx.waitTicks(60);
        float calmHp = ctx.computeOnClient(c -> {
            for (var e : c.level.entitiesForRendering()) if (e instanceof net.minecraft.world.entity.monster.piglin.Piglin pg) return pg.getHealth() / pg.getMaxHealth();
            return -1f;
        });
        check(calmHp == 1f, "AutoFight leaves a calm piglin alone (health " + calmHp + ")");
        cmd(sp, "/kill @e[tag=calm]");
        cmd(sp, "/item replace entity @a armor.head with minecraft:air");
        cmd(sp, "/effect give @a minecraft:resistance 30 4 true");
        cmd(sp, "/summon minecraft:piglin 3 200 5 {PersistenceRequired:1b,IsImmuneToZombification:1b,Tags:[\"angry\"],HandItems:[{id:\"minecraft:golden_sword\",count:1},{}]}");
        ctx.waitFor(c -> {
            for (var e : c.level.entitiesForRendering()) if (e instanceof net.minecraft.world.entity.monster.piglin.Piglin pg) return pg.getHealth() < pg.getMaxHealth();
            return false;
        }, 300);
        check(true, "AutoFight fights back against a piglin that's angry at us");
        cmd(sp, "/kill @e[tag=angry]");
        cmd(sp, "/effect clear @a");
        ctx.runOnClient(c -> allOff());

        // AutoFight: shulkers count as hostile, and their bullets get hit out of the air
        cmd(sp, "/tp @a 0 200 5 -90 0");
        cmd(sp, "/effect give @a minecraft:resistance 30 4 true");
        cmd(sp, "/summon minecraft:shulker 2 200 5 {NoAI:1b,PersistenceRequired:1b,Peek:100b,Tags:[\"shul\"]}");
        ctx.waitTicks(5);
        only(ctx, dev.novautils.modules.combat.AutoFight.class);
        ctx.waitFor(c -> {
            for (var e : c.level.entitiesForRendering()) if (e instanceof net.minecraft.world.entity.monster.Shulker sh) return sh.getHealth() < sh.getMaxHealth();
            return false;
        }, 200);
        check(true, "AutoFight attacks shulkers");
        cmd(sp, "/kill @e[tag=shul]");
        cmd(sp, "/summon minecraft:shulker_bullet 2.5 201 5 {NoGravity:1b,Tags:[\"bullet\"]}");
        ctx.waitTicks(3);
        ctx.waitFor(c -> {
            for (var e : c.level.entitiesForRendering()) if (e instanceof net.minecraft.world.entity.projectile.ShulkerBullet) return false;
            return true;
        }, 200);
        check(true, "AutoFight hits a shulker bullet out of the air");
        cmd(sp, "/kill @e[tag=bullet]");
        cmd(sp, "/effect clear @a");
        ctx.runOnClient(c -> allOff());

        // Criticals: one full-charge sword hit without, one with - the second must do ~1.5x
        cmd(sp, "/kill @e[type=minecraft:item]");
        cmd(sp, "/item replace entity @a weapon.mainhand with minecraft:iron_sword");
        cmd(sp, "/tp @a 0 200 5 -90 0");
        cmd(sp, "/summon minecraft:husk 2 200 5 {NoAI:1b,PersistenceRequired:1b,Tags:[\"crit\"]}");
        ctx.waitTicks(10);
        ctx.runOnClient(c -> {
            allOff();
            var inv = c.player.getInventory();
            for (int i = 0; i < 9; i++) if (inv.getItem(i).is(net.minecraft.world.item.Items.IRON_SWORD)) dev.novautils.utils.InvUtils.selectHotbar(i);
        });
        float normal = hitOnce(ctx);
        ctx.runOnClient(c -> on(dev.novautils.modules.combat.Criticals.class));
        float crit = hitOnce(ctx);
        check(crit > normal * 1.3f, "Criticals (MINI_JUMP): normal hit " + normal + " dmg, with Criticals " + crit + " dmg");
        cmd(sp, "/data merge entity @e[type=minecraft:husk,limit=1] {Health:20f}");
        ctx.runOnClient(c -> ((Setting<dev.novautils.modules.combat.Criticals.Mode>) setting(dev.novautils.modules.combat.Criticals.class, "mode")).set(dev.novautils.modules.combat.Criticals.Mode.PACKET));
        float packetCrit = hitOnce(ctx);
        check(packetCrit > normal * 1.3f && ctx.computeOnClient(c -> c.getConnection() != null && c.player != null),
            "Criticals (PACKET): " + packetCrit + " dmg, still connected (one move packet per tick)");
        ctx.runOnClient(c -> ((Setting<dev.novautils.modules.combat.Criticals.Mode>) setting(dev.novautils.modules.combat.Criticals.class, "mode")).reset());
        cmd(sp, "/kill @e[tag=crit]");

        // Nuker (FLATTEN): two dirt blocks next to us, nothing under our feet level
        cmd(sp, "/tp @a -2 200 5 90 0");
        cmd(sp, "/setblock -3 200 3 minecraft:dirt");
        cmd(sp, "/setblock -3 201 3 minecraft:dirt");
        ctx.waitTicks(5);
        only(ctx, dev.novautils.modules.world.Nuker.class);
        ctx.waitFor(c -> c.level.getBlockState(new net.minecraft.core.BlockPos(-3, 200, 3)).isAir()
            && c.level.getBlockState(new net.minecraft.core.BlockPos(-3, 201, 3)).isAir(), 200);
        boolean floorKept = ctx.computeOnClient(c -> !c.level.getBlockState(new net.minecraft.core.BlockPos(-2, 199, 5)).isAir());
        check(floorKept, "Nuker cleared the dirt and left the floor alone");

        // TPS meter: singleplayer runs at ~20
        float tps = ctx.computeOnClient(c -> dev.novautils.utils.ServerStats.tps());
        // the meter must read something sane; how fast this PC runs the test server is not the point
        check(tps > 0.5f && tps <= 20.01f, "TPS meter reads " + tps);

        // Search: a spawner and an end portal frame next to the platform
        cmd(sp, "/setblock -3 200 -5 minecraft:spawner");
        cmd(sp, "/setblock -3 200 -4 minecraft:end_portal_frame");
        only(ctx, dev.novautils.modules.render.Search.class);
        ctx.waitFor(c -> ModuleManager.get().get(dev.novautils.modules.render.Search.class).count() >= 2, 200);
        check(true, "Search found the spawner and the end portal frame");

        // AutoMend: damaged Mending chestplate + XP bottles in the hotbar
        cmd(sp, "/clear @a");
        cmd(sp, "/tp @a -2 200 -2 90 0");
        cmd(sp, "/item replace entity @a armor.chest with minecraft:iron_chestplate[damage=200,enchantments={\"minecraft:mending\":1}]");
        cmd(sp, "/give @a minecraft:experience_bottle 64");
        ctx.waitTicks(5);
        int damageBefore = ctx.computeOnClient(c -> c.player.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.CHEST).getDamageValue());
        only(ctx, dev.novautils.modules.player.AutoMend.class);
        ctx.waitTicks(120);
        int damageAfter = ctx.computeOnClient(c -> c.player.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.CHEST).getDamageValue());
        float pitch = ctx.computeOnClient(c -> c.player.getXRot());
        check(damageAfter < damageBefore - 20 && Math.abs(pitch) < 1f,
            "AutoMend repaired the chestplate (damage " + damageBefore + " -> " + damageAfter + ") without moving the camera");

        // ElytraReplace: worn elytra with 4 uses left, a fresh one in the bag
        cmd(sp, "/clear @a");
        cmd(sp, "/item replace entity @a armor.chest with minecraft:elytra[damage=428]");
        cmd(sp, "/give @a minecraft:elytra");
        ctx.waitTicks(5);
        only(ctx, dev.novautils.modules.player.ElytraReplace.class);
        ctx.waitTicks(20);
        int wornDamage = ctx.computeOnClient(c -> c.player.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.CHEST).getDamageValue());
        check(wornDamage == 0, "ElytraReplace swapped in the fresh elytra (worn damage now " + wornDamage + ")");

        // AutoFish: lure III rod facing the pool; must catch something by itself
        cmd(sp, "/clear @a");
        cmd(sp, "/fill -3 196 7 3 198 11 minecraft:water");
        cmd(sp, "/fill -2 199 8 2 199 10 minecraft:water");
        cmd(sp, "/give @a minecraft:fishing_rod[enchantments={\"minecraft:lure\":3}]");
        cmd(sp, "/tp @a 0 200 6 0 35");
        ctx.waitTicks(10);
        ctx.runOnClient(c -> {
            var inv = c.player.getInventory();
            for (int i = 0; i < 9; i++) if (inv.getItem(i).is(net.minecraft.world.item.Items.FISHING_ROD)) dev.novautils.utils.InvUtils.selectHotbar(i);
        });
        only(ctx, dev.novautils.modules.world.AutoFish.class);
        ctx.waitFor(c -> {
            var inv = c.player.getInventory();
            for (int i = 0; i < 36; i++) {
                var s = inv.getItem(i);
                if (!s.isEmpty() && !s.is(net.minecraft.world.item.Items.FISHING_ROD)) return true;
            }
            return false;
        }, 1200);
        check(true, "AutoFish caught something on its own");
        ctx.runOnClient(c -> allOff());

        // LightOverlay: torch suggestion must actually light what it promises
        cmd(sp, "/tp @a 8 200 -4 90 45");
        ctx.waitTicks(10);
        only(ctx, dev.novautils.modules.render.LightOverlay.class);
        ctx.waitTicks(5);
        int darkBefore = ctx.computeOnClient(c -> ModuleManager.get().get(dev.novautils.modules.render.LightOverlay.class).darkCount());
        var spot = ctx.computeOnClient(c -> {
            var s = ModuleManager.get().get(dev.novautils.modules.render.LightOverlay.class).torchSpots();
            return s.isEmpty() ? null : s.get(0);
        });
        check(spot != null && spot.lights() > 0, "LightOverlay suggests a torch spot (" + (spot == null ? "none" : spot.pos().toShortString() + " lights " + spot.lights()) + " of " + darkBefore + " dark tiles)");
        shot(ctx, "17_light_overlay_torch");
        cmd(sp, "/setblock " + spot.pos().getX() + " " + spot.pos().getY() + " " + spot.pos().getZ() + " minecraft:torch");
        ctx.waitTicks(50);
        int darkAfter = ctx.computeOnClient(c -> ModuleManager.get().get(dev.novautils.modules.render.LightOverlay.class).darkCount());
        int removed = darkBefore - darkAfter;
        check(removed >= spot.lights() * 0.9, "placing the torch there lit " + removed + " tiles (predicted " + spot.lights() + ")");
        ctx.runOnClient(c -> allOff());

        // LightOverlay: suggestions stay put when you take a few steps
        cmd(sp, "/tp @a 8 200 -4 90 45");
        ctx.runOnClient(c -> allOff());
        cmd(sp, "/fill -4 200 -6 14 200 6 minecraft:air replace minecraft:torch");
        ctx.waitTicks(10);
        only(ctx, dev.novautils.modules.render.LightOverlay.class);
        ctx.waitTicks(5);
        var firstSpot = ctx.computeOnClient(c -> ModuleManager.get().get(dev.novautils.modules.render.LightOverlay.class).torchSpots().get(0).pos());
        cmd(sp, "/tp @a 10 200 -2 90 45");
        ctx.waitTicks(45);
        cmd(sp, "/tp @a 7 200 -3 90 45");
        ctx.waitTicks(45);
        var laterSpot = ctx.computeOnClient(c -> ModuleManager.get().get(dev.novautils.modules.render.LightOverlay.class).torchSpots().get(0).pos());
        check(firstSpot.equals(laterSpot), "torch suggestion stays put while walking (" + firstSpot.toShortString() + " -> " + laterSpot.toShortString() + ")");
        ctx.runOnClient(c -> allOff());

        // Freecam: camera flies, body stays
        cmd(sp, "/tp @a 0 200 0 -90 0");
        ctx.waitTicks(10);
        double[] bodyBefore = pos(ctx);
        only(ctx, dev.novautils.modules.render.Freecam.class);
        ctx.waitTicks(5);
        walk(ctx, 30);
        double[] bodyAfter = pos(ctx);
        double camMoved = ctx.computeOnClient(c -> dev.novautils.utils.PlatformCompat.camera(c).position().distanceTo(new net.minecraft.world.phys.Vec3(bodyAfter[0], bodyAfter[1] + 1.62, bodyAfter[2])));
        double bodyMoved = Math.hypot(bodyAfter[0] - bodyBefore[0], bodyAfter[2] - bodyBefore[2]);
        check(bodyMoved < 0.1 && camMoved > 3, "Freecam: camera moved " + String.format("%.1f", camMoved) + " blocks, body " + String.format("%.2f", bodyMoved));
        // turn around (1200 x 0.15 = 180 degrees) to look back at the body we left
        ctx.runOnClient(c -> ModuleManager.get().get(dev.novautils.modules.render.Freecam.class).turn(1200, 60));
        ctx.waitTicks(3);
        shot(ctx, "18_freecam");
        ctx.runOnClient(c -> allOff());
        ctx.waitTicks(5);

        // InventoryMove: walking with the inventory open
        cmd(sp, "/tp @a 0 200 5 -90 0");
        ctx.waitTicks(5);
        only(ctx, dev.novautils.modules.movement.InventoryMove.class);
        ctx.runOnClient(c -> dev.novautils.utils.PlatformCompat.openScreen(c, new net.minecraft.client.gui.screens.inventory.InventoryScreen(c.player)));
        ctx.waitTicks(5);
        double invX = pos(ctx)[0];
        walk(ctx, 20);
        double invMoved = pos(ctx)[0] - invX;
        ctx.runOnClient(c -> dev.novautils.utils.PlatformCompat.openScreen(c, null));
        ctx.waitTicks(5);
        boolean upReleased = ctx.computeOnClient(c -> !c.options.keyUp.isDown());
        check(invMoved > 2 && upReleased, "InventoryMove: walked " + String.format("%.1f", invMoved) + " blocks with the inventory open, key released after");

        // Trajectories: predicted pearl landing vs where the pearl really takes us
        cmd(sp, "/clear @a");
        cmd(sp, "/give @a minecraft:ender_pearl 4");
        cmd(sp, "/tp @a 0 200 0 -90 30");
        ctx.waitTicks(10);
        only(ctx, dev.novautils.modules.render.Trajectories.class);
        ctx.runOnClient(c -> {
            var inv = c.player.getInventory();
            for (int i = 0; i < 9; i++) if (inv.getItem(i).is(net.minecraft.world.item.Items.ENDER_PEARL)) dev.novautils.utils.InvUtils.selectHotbar(i);
        });
        ctx.waitTicks(5);
        var predicted = ctx.computeOnClient(c -> ModuleManager.get().get(dev.novautils.modules.render.Trajectories.class).lastLanding());
        shot(ctx, "19_trajectories");
        ctx.runOnClient(c -> c.gameMode.useItem(c.player, net.minecraft.world.InteractionHand.MAIN_HAND));
        ctx.waitTicks(60);
        double[] landed = pos(ctx);
        double miss = predicted == null ? 99 : Math.hypot(landed[0] - predicted.x, landed[2] - predicted.z);
        check(miss < 1.0, "Trajectories: pearl landed " + String.format("%.2f", miss) + " blocks from the prediction " + (predicted == null ? "" : predicted) + " at " + java.util.Arrays.toString(landed));
        ctx.runOnClient(c -> allOff());

        // BetterChat: repeats collapse into one line with a counter, timestamps, long history
        ctx.runOnClient(c -> {
            on(dev.novautils.modules.misc.BetterChat.class);
            for (int i = 0; i < 3; i++) c.player.sendSystemMessage(net.minecraft.network.chat.Component.literal("spam test"));
        });
        ctx.waitTicks(3);
        String newest = ctx.computeOnClient(c -> dev.novautils.modules.misc.BetterChat.history().get(0).content().getString());
        long copies = ctx.computeOnClient(c -> dev.novautils.modules.misc.BetterChat.history().stream().filter(m -> m.content().getString().contains("spam test")).count());
        check(copies == 1 && newest.contains("(x3)") && newest.startsWith("["), "BetterChat: 3 repeats -> one line \"" + newest + "\"");
        ctx.runOnClient(c -> {
            for (int i = 0; i < 160; i++) c.player.sendSystemMessage(net.minecraft.network.chat.Component.literal("line " + i));
        });
        ctx.waitTicks(3);
        int kept = ctx.computeOnClient(c -> dev.novautils.modules.misc.BetterChat.history().size());
        check(kept > 150, "BetterChat keeps more than vanilla's 100 messages (" + kept + ")");

        // AirPlace: look up into empty air with stone in hand, right-click -> block appears there
        cmd(sp, "/clear @a");
        cmd(sp, "/give @a minecraft:stone 16");
        cmd(sp, "/tp @a -2 200 -5 0 -40");
        ctx.waitTicks(10);
        ctx.runOnClient(c -> {
            var inv = c.player.getInventory();
            for (int i = 0; i < 9; i++) if (inv.getItem(i).is(net.minecraft.world.item.Items.STONE)) dev.novautils.utils.InvUtils.selectHotbar(i);
        });
        only(ctx, dev.novautils.modules.world.AirPlace.class);
        ctx.waitTicks(3);
        var airTarget = ctx.computeOnClient(c -> ModuleManager.get().get(dev.novautils.modules.world.AirPlace.class).target());
        check(airTarget != null, "AirPlace finds a spot in the air (" + airTarget + ")");
        ctx.getInput().pressKey(o -> o.keyUse);
        ctx.waitTicks(10);
        boolean placed = ctx.computeOnClient(c -> c.level.getBlockState(airTarget).is(net.minecraft.world.level.block.Blocks.STONE));
        check(placed, "right-click placed stone in mid-air at " + airTarget.toShortString());
        ctx.runOnClient(c -> allOff());

        // ViewModel: bigger hand, moved right and tilted
        ctx.runOnClient(c -> {
            allOff();
            ((Setting<Double>) setting(dev.novautils.modules.render.ViewModel.class, "scale")).set(1.6);
            ((Setting<Double>) setting(dev.novautils.modules.render.ViewModel.class, "x")).set(0.3);
            ((Setting<Integer>) setting(dev.novautils.modules.render.ViewModel.class, "rotate-z")).set(25);
            on(dev.novautils.modules.render.ViewModel.class);
        });
        ctx.waitTicks(5);
        shot(ctx, "21_viewmodel");
        ctx.runOnClient(c -> allOff());

        // InventoryHUD: screenshot
        cmd(sp, "/give @a minecraft:diamond 23");
        cmd(sp, "/give @a minecraft:cobblestone 640");
        cmd(sp, "/give @a minecraft:oak_log 64");
        cmd(sp, "/give @a minecraft:golden_apple 5");
        ctx.runOnClient(c -> { allOff(); on(dev.novautils.modules.misc.InventoryHud.class); });
        ctx.waitTicks(10);
        shot(ctx, "20_inventory_hud");
        ctx.runOnClient(c -> allOff());

        // Zoom, Nametags and a waypoint label: screenshot only
        cmd(sp, "/tp @a 0 200 0 -90 0");
        cmd(sp, "/summon minecraft:zombie 7 200 1 {NoAI:1b,PersistenceRequired:1b}");
        cmd(sp, "/summon minecraft:villager 2 200 -5 {NoAI:1b,PersistenceRequired:1b}");
        cmd(sp, "/effect give @e[type=minecraft:zombie] minecraft:fire_resistance infinite 0 true");
        ctx.runOnClient(c -> {
            allOff();
            ((Setting<Boolean>) setting(dev.novautils.modules.render.Nametags.class, "mobs")).set(true);
            on(dev.novautils.modules.render.Nametags.class);
            on(dev.novautils.modules.render.Waypoints.class);
            ModuleManager.get().get(dev.novautils.modules.render.Waypoints.class).add("base", 60, 200, 30);
        });
        ctx.waitTicks(20);
        shot(ctx, "15_nametags_waypoint");
        ctx.runOnClient(c -> {
            ((Setting<Boolean>) setting(dev.novautils.modules.render.Zoom.class, "hold")).set(false);
            on(dev.novautils.modules.render.Zoom.class);
        });
        ctx.waitTicks(30);
        shot(ctx, "16_zoom");
        ctx.runOnClient(c -> {
            allOff();
            ModuleManager.get().get(dev.novautils.modules.render.Waypoints.class).remove("base");
        });
        cmd(sp, "/gamemode creative @a");
        ctx.waitTicks(20);
    }

    /** Waits (up to 3 s) until the client sees the block, since server commands land a few ticks late. */
    private static void waitForBlock(ClientGameTestContext ctx, int x, int y, int z, String contains) {
        for (int i = 0; i < 60 && !blockAt(ctx, x, y, z).contains(contains); i++) ctx.waitTick();
    }

    private static String blockAt(ClientGameTestContext ctx, int x, int y, int z) {
        return ctx.computeOnClient(c -> c.level.getBlockState(new net.minecraft.core.BlockPos(x, y, z)).toString());
    }

    /**
     * .locate maths against the game's own structure placement on this world: every candidate
     * chunk in a block of regions must match vanilla's, for every structure set.
     */
    private static void structureFinderChecks(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        String[][] sets = {
            {"village", "villages"}, {"desert_pyramid", "desert_pyramids"}, {"jungle_temple", "jungle_temples"},
            {"igloo", "igloos"}, {"swamp_hut", "swamp_huts"}, {"monument", "ocean_monuments"},
            {"mansion", "woodland_mansions"}, {"ruined_portal", "ruined_portals"}, {"shipwreck", "shipwrecks"},
            {"ocean_ruin", "ocean_ruins"}, {"ancient_city", "ancient_cities"}, {"trail_ruins", "trail_ruins"},
            {"trial_chambers", "trial_chambers"}, {"fortress", "nether_complexes"}, {"end_city", "end_cities"},
            {"outpost", "pillager_outposts"},
        };
        String report = sp.getServer().computeOnServer(server -> {
            long seed = server.overworld().getSeed();
            var reg = server.registryAccess().lookupOrThrow(net.minecraft.core.registries.Registries.STRUCTURE_SET);
            var state = server.overworld().getChunkSource().getGeneratorState();
            StringBuilder bad = new StringBuilder();
            int compared = 0;
            for (String[] s : sets) {
                var set = reg.getOrThrow(net.minecraft.resources.ResourceKey.create(net.minecraft.core.registries.Registries.STRUCTURE_SET,
                    net.minecraft.resources.Identifier.withDefaultNamespace(s[1]))).value();
                var placement = (net.minecraft.world.level.levelgen.structure.placement.RandomSpreadStructurePlacement) set.placement();
                var kind = dev.novautils.utils.StructureFinder.find(s[0]);
                for (int rx = -6; rx <= 6; rx++) {
                    for (int rz = -6; rz <= 6; rz++) {
                        int[] ours = dev.novautils.utils.StructureFinder.candidate(seed, kind, rx, rz);
                        var theirs = placement.getPotentialStructureChunk(seed, rx * placement.spacing(), rz * placement.spacing());
                        compared++;
                        if (ours[0] != theirs.x() || ours[1] != theirs.z()) {
                            bad.append(s[0]).append(" region ").append(rx).append(',').append(rz).append("; ");
                        } else if (s[0].equals("outpost")) {
                            boolean v = placement.isStructureChunk(state, theirs.x(), theirs.z());
                            if (v != dev.novautils.utils.StructureFinder.outpostAllowed(seed, theirs.x(), theirs.z())) {
                                bad.append("outpost filter ").append(rx).append(',').append(rz).append("; ");
                            }
                        }
                    }
                }
            }
            // strongholds: the game nudges each ring spot toward a good biome (up to 112 blocks)
            var sh = reg.getOrThrow(net.minecraft.resources.ResourceKey.create(net.minecraft.core.registries.Registries.STRUCTURE_SET,
                net.minecraft.resources.Identifier.withDefaultNamespace("strongholds"))).value();
            var rings = state.getRingPositionsFor((net.minecraft.world.level.levelgen.structure.placement.ConcentricRingsStructurePlacement) sh.placement());
            // flat worlds place strongholds with ring seed 0, normal worlds with the world seed
            boolean flat = server.overworld().getChunkSource().getGenerator() instanceof net.minecraft.world.level.levelgen.FlatLevelSource;
            var oursSh = dev.novautils.utils.StructureFinder.strongholdChunks(flat ? 0L : seed);
            for (int i = 0; i < 6 && rings != null && i < rings.size(); i++) {
                int dx = Math.abs(rings.get(i).x() - oursSh.get(i)[0]), dz = Math.abs(rings.get(i).z() - oursSh.get(i)[1]);
                if (dx > 7 || dz > 7) bad.append("stronghold ").append(i).append(" off by ").append(dx).append(',').append(dz).append("; ");
            }
            return compared + " compared; " + (bad.length() == 0 ? "all match" : bad);
        });
        System.out.println("[novautils-test] StructureFinder: " + report);
        check(report.endsWith("all match"), ".locate maths matches the game's structure placement");

        // and the command itself, with the singleplayer seed
        ctx.runOnClient(c -> dev.novautils.commands.Commands.handle(".locate village 2"));
        check(ctx.computeOnClient(c -> ModuleManager.get().get(dev.novautils.modules.render.Waypoints.class).list().toString().contains("village")),
            ".locate sets a waypoint on the nearest one");
        ctx.runOnClient(c -> ModuleManager.get().get(dev.novautils.modules.render.Waypoints.class).remove("village"));
    }

    /**
     * Criticals PACKET like a real player: the user's module set on, walking and sprinting at a
     * husk and clicking it with the mouse, many times. Must never get kicked.
     */
    private static void criticalsRealPlayChecks(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        cmd(sp, "/gamemode survival @a");
        cmd(sp, "/kill @e[type=!minecraft:player]");
        cmd(sp, "/fill -10 199 -10 30 199 10 minecraft:stone");
        cmd(sp, "/fill -10 200 -10 30 206 10 minecraft:air");
        cmd(sp, "/tp @a 0 200 0 -90 10");
        cmd(sp, "/item replace entity @a weapon.mainhand with minecraft:iron_sword");
        ctx.runOnClient(c -> {
            allOff();
            for (var t : java.util.List.of(Fullbright.class, Esp.class, dev.novautils.modules.render.Nametags.class,
                dev.novautils.modules.render.Trajectories.class, dev.novautils.modules.render.ViewModel.class,
                dev.novautils.modules.render.ShulkerPeek.class, dev.novautils.modules.render.BreakIndicator.class,
                dev.novautils.modules.render.HealthBars.class, StorageEsp.class, AutoSprint.class, ActiveModules.class,
                Notifications.class, dev.novautils.modules.misc.ChestTracker.class, dev.novautils.modules.combat.Criticals.class)) on(t);
            ((Setting<dev.novautils.modules.combat.Criticals.Mode>) setting(dev.novautils.modules.combat.Criticals.class, "mode")).set(dev.novautils.modules.combat.Criticals.Mode.PACKET);
        });
        ctx.waitTicks(10);
        for (int round = 0; round < 12; round++) {
            cmd(sp, "/summon minecraft:husk 4 200 0 {NoAI:1b,PersistenceRequired:1b,Health:200f,Attributes:[{id:\"minecraft:max_health\",base:200}]}");
            cmd(sp, "/tp @a 0 200 0 -90 10");
            ctx.waitTicks(3);
            ctx.getInput().holdKey(o -> o.keyUp);
            ctx.getInput().holdKey(o -> o.keySprint);
            ctx.waitTicks(4 + round % 3);
            ctx.getInput().pressMouse(0);
            ctx.waitTicks(2 + round % 4);
            ctx.getInput().pressMouse(0);
            ctx.waitTicks(6);
            ctx.getInput().releaseKey(o -> o.keyUp);
            ctx.getInput().releaseKey(o -> o.keySprint);
            ctx.waitTicks(12);
            cmd(sp, "/kill @e[type=minecraft:husk]");
            boolean connected = ctx.computeOnClient(c -> c.getConnection() != null && c.player != null);
            if (!connected) throw new AssertionError("menu test: Criticals PACKET got kicked in round " + round);
        }
        check(true, "Criticals PACKET: 12 rounds of walking/sprinting/clicking, never kicked");
        ctx.runOnClient(c -> {
            ((Setting<?>) setting(dev.novautils.modules.combat.Criticals.class, "mode")).reset();
            allOff();
        });
        cmd(sp, "/gamemode creative @a");
    }

    /** Account manager: button on the multiplayer screen, offline nick swap and back. */
    private static void accountChecks(ClientGameTestContext ctx) {
        ctx.runOnClient(c -> c.gui.setScreen(new net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen(new net.minecraft.client.gui.screens.TitleScreen())));
        ctx.waitTicks(5);
        boolean button = ctx.computeOnClient(c -> c.gui.screen().children().stream().anyMatch(w -> w instanceof net.minecraft.client.gui.components.Button b && b.getMessage().getString().equals("Accounts")));
        check(button, "multiplayer screen has the Accounts button");
        String launcher = ctx.computeOnClient(c -> c.getUser().getName());
        ctx.runOnClient(c -> {
            dev.novautils.utils.Accounts.addOffline("NovaTester");
            c.gui.setScreen(new dev.novautils.gui.screens.AccountScreen(c.gui.screen()));
        });
        ctx.waitTicks(5);
        shot(ctx, "35_accounts");
        ctx.runOnClient(c -> dev.novautils.utils.Accounts.useOffline("NovaTester"));
        check(ctx.computeOnClient(c -> c.getUser().getName().equals("NovaTester")), "switching to an offline nick changes the account");
        ctx.runOnClient(c -> {
            dev.novautils.utils.Accounts.useLauncher();
            dev.novautils.utils.Accounts.removeOffline("NovaTester");
            c.gui.setScreen(null);
        });
        check(ctx.computeOnClient(c -> c.getUser().getName().equals(launcher)), "switching back to the launcher account");
    }

    /**
     * Silent AutoTool (the hand keeps showing the held item while the pickaxe does the mining),
     * GhostHand (chest, chest minecart and lever through a stone wall) and the new visuals.
     */
    private static void silentToolGhostHandAndVisuals(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        cmd(sp, "/gamemode survival @a");
        cmd(sp, "/clear @a");
        cmd(sp, "/kill @e[type=!minecraft:player]");
        cmd(sp, "/fill -6 199 -6 14 199 6 minecraft:stone");
        cmd(sp, "/fill -6 200 -6 14 206 6 minecraft:air");
        cmd(sp, "/tp @a 0.5 200 0.5 -90 0");
        cmd(sp, "/item replace entity @a hotbar.0 with minecraft:stick");
        cmd(sp, "/item replace entity @a hotbar.1 with minecraft:diamond_pickaxe");
        cmd(sp, "/setblock 2 201 0 minecraft:stone");
        ctx.waitTicks(5);
        ctx.runOnClient(c -> {
            allOff();
            dev.novautils.utils.InvUtils.selectHotbar(0);
            on(dev.novautils.modules.player.AutoTool.class);
        });
        ctx.waitTicks(10);

        // --- silent AutoTool: stone falls fast (pickaxe), the selected slot never moves
        ctx.getInput().holdKey(o -> o.keyAttack);
        int ticks = 0;
        boolean slotStayed = true;
        for (; ticks < 100 && !blockAt(ctx, 2, 201, 0).contains("air"); ticks++) {
            ctx.waitTick();
            if (ctx.computeOnClient(c -> c.player.getInventory().getSelectedSlot()) != 0) slotStayed = false;
        }
        ctx.getInput().releaseKey(o -> o.keyAttack);
        System.out.println("[novautils-test] silent AutoTool: stone broke after " + ticks + " ticks, slot stayed=" + slotStayed);
        check(ticks < 40, "silent AutoTool mines with the pickaxe (" + ticks + " ticks, bare hand needs ~150)");
        check(slotStayed, "silent AutoTool never changes the slot you see");
        // the server must really have broken it, and must not "finish digging" later what gets put there
        ctx.waitTicks(10);
        String brokeOnServer = sp.getServer().computeOnServer(s -> s.overworld().getBlockState(new net.minecraft.core.BlockPos(2, 201, 0)).getBlock().toString());
        check(brokeOnServer.contains("air"), "silent AutoTool: the server really broke the block (" + brokeOnServer + ")");
        cmd(sp, "/setblock 2 201 0 minecraft:stone");
        ctx.waitTicks(100);
        String stillThere = sp.getServer().computeOnServer(s -> s.overworld().getBlockState(new net.minecraft.core.BlockPos(2, 201, 0)).getBlock().toString());
        check(stillThere.contains("stone"), "silent AutoTool: a block placed there later is not dug up by a leftover server-side dig (" + stillThere + ")");
        cmd(sp, "/setblock 2 201 0 minecraft:air");
        ctx.runOnClient(c -> allOff());
        cmd(sp, "/clear @a");

        // --- GhostHand: a chest behind a wall
        cmd(sp, "/item replace entity @a hotbar.0 with minecraft:stick");
        cmd(sp, "/setblock 1 201 3 minecraft:stone");
        cmd(sp, "/setblock 2 201 3 minecraft:chest");
        cmd(sp, "/tp @a 0.5 200 3.5 -90 0");
        waitForBlock(ctx, 2, 201, 3, "chest");
        waitForBlock(ctx, 1, 201, 3, "stone");
                ctx.runOnClient(c -> {
            dev.novautils.utils.InvUtils.selectHotbar(0);
            on(dev.novautils.modules.world.GhostHand.class);
        });
        ctx.waitTicks(3);
        ctx.getInput().pressKey(o -> o.keyUse);
        ctx.waitTicks(10);
        check(ctx.computeOnClient(c -> c.player.containerMenu instanceof net.minecraft.world.inventory.ChestMenu), "GhostHand opens a chest through a wall");
        ctx.runOnClient(c -> c.player.closeContainer());
        ctx.waitTicks(3);
        check(ctx.computeOnClient(c -> ModuleManager.get().get(dev.novautils.modules.world.GhostHand.class).reachableCount() >= 1), "GhostHand lists the hidden chest as reachable (outlined)");

        // --- GhostHand: a sign on the wall in front of the chest doesn't take the click
        cmd(sp, "/setblock 2 201 3 minecraft:air");
        cmd(sp, "/setblock 3 201 3 minecraft:chest");
        cmd(sp, "/setblock 2 201 3 minecraft:oak_wall_sign[facing=east]");
        waitForBlock(ctx, 3, 201, 3, "chest");
        waitForBlock(ctx, 2, 201, 3, "sign");
        ctx.waitTicks(3);
        ctx.getInput().pressKey(o -> o.keyUse);
        ctx.waitTicks(10);
        check(ctx.computeOnClient(c -> c.player.containerMenu instanceof net.minecraft.world.inventory.ChestMenu), "GhostHand skips a sign in the way and opens the chest behind it");
        ctx.runOnClient(c -> {
            c.player.closeContainer();
            if (dev.novautils.utils.PlatformCompat.currentScreen(c) != null) dev.novautils.utils.PlatformCompat.openScreen(c, null);
        });
        ctx.waitTicks(3);

        // --- GhostHand: a lever behind the wall
        cmd(sp, "/setblock 2 201 3 minecraft:air");
        cmd(sp, "/setblock 3 201 3 minecraft:stone");
        cmd(sp, "/setblock 2 201 3 minecraft:lever[face=wall,facing=west,powered=false]");
        ctx.waitTicks(5);
        waitForBlock(ctx, 2, 201, 3, "lever");
        ctx.getInput().pressKey(o -> o.keyUse);
        ctx.waitTicks(8);
        check(blockAt(ctx, 2, 201, 3).contains("powered=true"), "GhostHand flips a lever through a wall");

        // --- GhostHand: a creature (chest minecart) behind the wall
        cmd(sp, "/setblock 2 201 3 minecraft:air");
        cmd(sp, "/setblock 3 201 3 minecraft:air");
        cmd(sp, "/summon minecraft:chest_minecart 2.5 201 3.5 {NoGravity:1b,Motion:[0.0,0.0,0.0]}");
        ctx.waitTicks(5);
        for (int i = 0; i < 60 && ctx.computeOnClient(c -> c.level.getEntitiesOfClass(net.minecraft.world.entity.vehicle.minecart.MinecartChest.class, new net.minecraft.world.phys.AABB(1, 200, 2, 4, 203, 5)).isEmpty()); i++) ctx.waitTick();
        ctx.getInput().pressKey(o -> o.keyUse);
        ctx.waitTicks(10);
        check(ctx.computeOnClient(c -> c.player.containerMenu instanceof net.minecraft.world.inventory.ChestMenu), "GhostHand opens a chest minecart through a wall");
        ctx.runOnClient(c -> {
            c.player.closeContainer();
            allOff();
        });
        cmd(sp, "/kill @e[type=!minecraft:player]");
        cmd(sp, "/fill 1 201 3 3 201 3 minecraft:air");

        // --- sneaking turns GhostHand off (placing against walls must still work)
        cmd(sp, "/setblock 2 201 3 minecraft:chest");
        cmd(sp, "/setblock 1 201 3 minecraft:stone");
        waitForBlock(ctx, 2, 201, 3, "chest");
        waitForBlock(ctx, 1, 201, 3, "stone");
        ctx.runOnClient(c -> on(dev.novautils.modules.world.GhostHand.class));
        ctx.getInput().holdKey(o -> o.keyShift);
        ctx.waitTicks(3);
        ctx.getInput().pressKey(o -> o.keyUse);
        ctx.waitTicks(8);
        check(!ctx.computeOnClient(c -> c.player.containerMenu instanceof net.minecraft.world.inventory.ChestMenu), "GhostHand stays off while sneaking");
        ctx.getInput().releaseKey(o -> o.keyShift);
        ctx.runOnClient(c -> allOff());
        cmd(sp, "/fill 1 201 3 3 201 3 minecraft:air");

        // --- BaseFinder: furnaces, redstone lamps and a chest together make a discovery, with its card
        cmd(sp, "/fill 6 200 1 6 200 5 minecraft:furnace");
        cmd(sp, "/fill 7 200 1 7 200 5 minecraft:redstone_lamp");
        cmd(sp, "/setblock 8 200 3 minecraft:chest");
        cmd(sp, "/tp @a 0.5 200 3.5 -90 10");
        waitForBlock(ctx, 8, 200, 3, "chest");
        ctx.runOnClient(c -> on(dev.novautils.modules.render.BaseFinder.class));
        for (int i = 0; i < 200 && ctx.computeOnClient(c -> ModuleManager.get().get(dev.novautils.modules.render.BaseFinder.class).discoveryCount() == 0); i++) ctx.waitTick();
        check(ctx.computeOnClient(c -> ModuleManager.get().get(dev.novautils.modules.render.BaseFinder.class).discoveryCount() >= 1), "BaseFinder finds the machines + redstone + storage spot");
        ctx.waitTicks(10);
        shot(ctx, "44b_basefinder_card");
        // a trial chamber has storage + machines too: a vault next to it marks it as a structure, so it is dropped
        cmd(sp, "/setblock 9 200 3 minecraft:vault");
        for (int i = 0; i < 300 && ctx.computeOnClient(c -> ModuleManager.get().get(dev.novautils.modules.render.BaseFinder.class).discoveryCount() > 0); i++) ctx.waitTick();
        check(ctx.computeOnClient(c -> ModuleManager.get().get(dev.novautils.modules.render.BaseFinder.class).discoveryCount() == 0), "BaseFinder skips a spot next to a structure block (trial chamber vault)");
        cmd(sp, "/setblock 9 200 3 minecraft:air");
        ctx.runOnClient(c -> allOff());
        cmd(sp, "/fill 6 200 1 8 200 5 minecraft:air");

        // --- BetterTab: the tab list's name hook colours you, the limit goes past vanilla's 80
        ctx.runOnClient(c -> on(dev.novautils.modules.misc.BetterTab.class));
        check(ctx.computeOnClient(c -> {
            var info = c.getConnection().getPlayerInfo(c.player.getUUID());
            var name = info == null ? null : dev.novautils.modules.misc.BetterTab.name(info, net.minecraft.network.chat.Component.literal("me"));
            return name != null && name.getStyle().getColor() != null
                && dev.novautils.modules.misc.BetterTab.maxPlayers(80L) == 200L;
        }), "BetterTab highlights your name and lifts the 80-player limit");
        ctx.runOnClient(c -> allOff());

        // --- Tracers through an ice wall (drawn on the HUD now: smooth, never hidden by ice or water)
        cmd(sp, "/fill 3 200 -1 3 202 5 minecraft:ice");
        cmd(sp, "/summon minecraft:zombie 7.5 200 1.5 {NoAI:1b,PersistenceRequired:1b,Silent:1b}");
        cmd(sp, "/summon minecraft:zombie 9.5 200 6.5 {NoAI:1b,PersistenceRequired:1b,Silent:1b}");
        cmd(sp, "/tp @a 0.5 200 3.5 -90 10");
        ctx.runOnClient(c -> on(dev.novautils.modules.render.Tracers.class));
        ctx.waitTicks(15);
        shot(ctx, "44c_tracers_through_ice");
        ctx.runOnClient(c -> allOff());
        cmd(sp, "/kill @e[type=minecraft:zombie]");
        cmd(sp, "/fill 3 200 -1 3 202 5 minecraft:air");

        // --- StashFinder: seven chests in one chunk are a stash
        cmd(sp, "/fill 2 200 -5 8 200 -5 minecraft:chest");
        ctx.runOnClient(c -> on(dev.novautils.modules.render.StashFinder.class));
        for (int i = 0; i < 80 && ctx.computeOnClient(c -> ModuleManager.get().get(dev.novautils.modules.render.StashFinder.class).stashCount() == 0); i++) ctx.waitTick();
        check(ctx.computeOnClient(c -> ModuleManager.get().get(dev.novautils.modules.render.StashFinder.class).stashCount() >= 1), "StashFinder marks a chunk with seven chests");
        ctx.runOnClient(c -> allOff());
        cmd(sp, "/fill 2 200 -5 8 200 -5 minecraft:air");

        // --- DigEsp: a 1x1 shaft dug down a stone pillar
        cmd(sp, "/fill 20 200 0 22 211 2 minecraft:stone");
        cmd(sp, "/fill 21 200 1 21 211 1 minecraft:air");
        waitForBlock(ctx, 22, 211, 2, "stone");
        ctx.runOnClient(c -> on(dev.novautils.modules.render.DigEsp.class));
        for (int i = 0; i < 400 && ctx.computeOnClient(c -> ModuleManager.get().get(dev.novautils.modules.render.DigEsp.class).shaftCount() == 0); i++) ctx.waitTick();
        check(ctx.computeOnClient(c -> ModuleManager.get().get(dev.novautils.modules.render.DigEsp.class).shaftCount() >= 1), "DigEsp finds a 12-deep 1x1 shaft");
        ctx.runOnClient(c -> allOff());
        cmd(sp, "/fill 20 200 0 22 211 2 minecraft:air");

        // --- NewChunks: liquid starting to flow marks chunks as new (world borders + the chunk map)
        ctx.runOnClient(c -> on(dev.novautils.modules.render.NewChunks.class));
        cmd(sp, "/tp @a 5.5 200 0.5 180 35");
        ctx.waitTicks(5);
        cmd(sp, "/setblock -2 200 -3 minecraft:water");
        cmd(sp, "/setblock 10 200 -3 minecraft:water");
        cmd(sp, "/setblock -2 200 4 minecraft:water");
        cmd(sp, "/setblock 10 200 4 minecraft:water");
        for (int i = 0; i < 100 && ctx.computeOnClient(c -> ModuleManager.get().get(dev.novautils.modules.render.NewChunks.class).newCount() < 2); i++) ctx.waitTick();
        check(ctx.computeOnClient(c -> ModuleManager.get().get(dev.novautils.modules.render.NewChunks.class).newCount() >= 2), "NewChunks marks chunks where liquid starts flowing");
        ctx.waitTicks(10);
        shot(ctx, "44d_newchunks");
        ctx.runOnClient(c -> allOff());
        cmd(sp, "/fill -4 200 -6 14 200 6 minecraft:air replace minecraft:water");


        // --- DebugBridge: read-only local HTTP answers with the game state, module settings and server messages
        ctx.runOnClient(c -> on(dev.novautils.modules.misc.DebugBridge.class));
        cmd(sp, "/tellraw @a {\"text\":\"bridge-ping\"}");
        ctx.waitTicks(25);
        String bState = httpGet("http://127.0.0.1:25599/state");
        String bModule = httpGet("http://127.0.0.1:25599/module?name=NewChunks");
        String bLog = httpGet("http://127.0.0.1:25599/log");
        System.out.println("[novautils-test] bridge state: " + bState);
        check(bState.contains("\"dimension\":\"minecraft:overworld\"") && bState.contains("\"DebugBridge\""), "DebugBridge /state has the dimension and the enabled modules");
        check(bModule.contains("\"new-color\""), "DebugBridge /module lists a module's settings");
        check(bLog.contains("bridge-ping"), "DebugBridge /log has server messages");
        ctx.runOnClient(c -> allOff());
        ctx.waitTicks(2);
        check(httpGet("http://127.0.0.1:25599/state").isEmpty(), "DebugBridge stops listening when turned off");

        // --- Search custom blocks: .search add makes an ordinary block findable
        cmd(sp, "/setblock 5 201 3 minecraft:gold_block");
        ctx.waitTicks(5);
        ctx.runOnClient(c -> {
            allOff();
            check(ModuleManager.get().get(dev.novautils.modules.render.Search.class).addCustom("gold_block", 0xFFFFD700) == null, "search add accepts gold_block");
        });
        ctx.waitTicks(60);
        check(ctx.computeOnClient(c -> ModuleManager.get().get(dev.novautils.modules.render.Search.class).count() >= 1), "Search finds the custom block");
        ctx.runOnClient(c -> {
            var sr = ModuleManager.get().get(dev.novautils.modules.render.Search.class);
            check(sr.removeCustom("gold_block"), "search del removes it");
            allOff();
        });
        cmd(sp, "/setblock 5 201 3 minecraft:air");
        // --- Search: a #tag (every diamond ore) and a custom mob
        cmd(sp, "/setblock 5 201 -3 minecraft:deepslate_diamond_ore");
        cmd(sp, "/summon minecraft:pig 3.5 200 -2.5 {NoAI:1b,PersistenceRequired:1b}");
        ctx.waitTicks(5);
        ctx.runOnClient(c -> {
            var sr = ModuleManager.get().get(dev.novautils.modules.render.Search.class);
            check(sr.addCustom("#diamond_ores", null) == null, "search add accepts the #diamond_ores tag");
            check(sr.addEntity("pig", 0xFFFF66CC) == null, "search mob add accepts pig");
        });
        ctx.waitTicks(60);
        check(ctx.computeOnClient(c -> ModuleManager.get().get(dev.novautils.modules.render.Search.class).count() >= 1), "Search finds a deepslate diamond ore through the tag");
        check(ctx.computeOnClient(c -> ModuleManager.get().get(dev.novautils.modules.render.Search.class).entityCount() >= 1), "Search highlights the custom mob");
        ctx.runOnClient(c -> {
            ModuleManager.get().get(dev.novautils.modules.render.Search.class).clearCustoms();
            allOff();
        });
        cmd(sp, "/setblock 5 201 -3 minecraft:air");
        cmd(sp, "/kill @e[type=minecraft:pig]");

        // --- Search list editor from the menu: type, hover (preview), click to add; then the mobs tab
        ctx.runOnClient(c -> ((Setting<Boolean>) setting(dev.novautils.modules.render.Search.class, "open-list-editor")).set(true));
        ctx.waitTicks(10);
        check(ctx.computeOnClient(c -> dev.novautils.utils.PlatformCompat.currentScreen(c) instanceof dev.novautils.gui.screens.SearchEditorScreen), "open-list-editor opens the Search list editor");
        int[] lay = ctx.computeOnClient(c -> {
            var s = dev.novautils.utils.PlatformCompat.currentScreen(c);
            int col = Math.min(210, (s.width - 60) / 3);
            int lx = s.width / 2 - col * 3 / 2 - 10;
            return new int[]{lx, col};
        });
        ctx.getInput().typeChars("diamond_ore");
        ctx.waitTicks(5);
        cursor(ctx, lay[0] + lay[1] / 2, 40 + 24 + 9);
        ctx.waitTicks(5);
        shot(ctx, "45_search_editor_blocks");
        click(ctx, new int[]{lay[0] + lay[1] / 2, 40 + 24 + 9}, 1);
        ctx.waitTicks(3);
        check(ctx.computeOnClient(c -> ModuleManager.get().get(dev.novautils.modules.render.Search.class).customsView().size() == 1), "clicking a result adds it to the Search list");
        // mobs tab
        click(ctx, new int[]{lay[0] + lay[1] / 2 + 2 + (lay[1] / 2 - 2) / 2, 16 + 9}, 1);
        ctx.waitTicks(3);
        click(ctx, new int[]{lay[0] + 20, 40 + 9}, 1);
        ctx.getInput().typeChars("creeper");
        ctx.waitTicks(5);
        click(ctx, new int[]{lay[0] + lay[1] / 2, 40 + 24 + 9}, 1);
        ctx.waitTicks(10);
        shot(ctx, "46_search_editor_mobs");
        check(ctx.computeOnClient(c -> ModuleManager.get().get(dev.novautils.modules.render.Search.class).customsView().stream().anyMatch(x -> x.entity)), "the mobs tab adds a mob");
        ctx.runOnClient(c -> {
            ModuleManager.get().get(dev.novautils.modules.render.Search.class).clearCustoms();
            dev.novautils.utils.PlatformCompat.openScreen(c, null);
            allOff();
        });
        ctx.waitTicks(3);


        // --- the new visuals (screenshots): block highlight, then target hud + compass + rainbow list
        cmd(sp, "/setblock 3 200 1 minecraft:oak_stairs");
        cmd(sp, "/tp @a 0.5 200 0.5 -60 35");
        ctx.runOnClient(c -> {
            on(dev.novautils.modules.render.BlockHighlight.class);
            ((Setting<Boolean>) setting(dev.novautils.modules.render.BlockHighlight.class, "rainbow")).set(true);
        });
        ctx.waitTicks(15);
        shot(ctx, "36_block_highlight");
        cmd(sp, "/summon minecraft:zombie 4.5 200 0.5 {NoAI:1b,PersistenceRequired:1b,Health:11f,ArmorItems:[{},{},{id:\"minecraft:iron_chestplate\",count:1},{}]}");
        cmd(sp, "/tp @a 0.5 200 0.5 -90 0");
        ctx.runOnClient(c -> {
            allOff();
            on(dev.novautils.modules.render.TargetHud.class);
            on(dev.novautils.modules.render.Compass.class);
            on(dev.novautils.modules.misc.ActiveModules.class);
            on(dev.novautils.modules.render.Esp.class);
            on(dev.novautils.modules.render.Waypoints.class);
            ModuleManager.get().get(dev.novautils.modules.render.Waypoints.class).add("home", 30, 200, -25);
            ((Setting<dev.novautils.modules.misc.ActiveModules.ColorMode>) setting(dev.novautils.modules.misc.ActiveModules.class, "color-mode")).set(dev.novautils.modules.misc.ActiveModules.ColorMode.RAINBOW);
        });
        ctx.waitTicks(20);
        shot(ctx, "37_target_compass_rainbow");

        // --- prettier ESP: two-tone chams through a wall + an arrow for the husk behind you, then glow coloured by health
        ctx.runOnClient(c -> allOff());
        cmd(sp, "/fill 2 200 -1 2 202 2 minecraft:stone");
        cmd(sp, "/summon minecraft:husk -5.5 200 0.5 {NoAI:1b,PersistenceRequired:1b,Health:5f}");
        cmd(sp, "/tp @a 0.5 200 0.5 -90 0");
        ctx.waitTicks(5);
        ctx.runOnClient(c -> {
            ModuleManager.get().get(dev.novautils.modules.render.Esp.class).showOnly(dev.novautils.modules.render.Esp.Mode.CHAMS);
            ((Setting<Boolean>) setting(dev.novautils.modules.render.Esp.class, "two-tone")).set(true);
            ((Setting<Boolean>) setting(dev.novautils.modules.render.Esp.class, "passive-mobs")).set(true);
            on(dev.novautils.modules.render.Esp.class);
        });
        ctx.waitTicks(15);
        shot(ctx, "38_esp_two_tone_arrows");
        check(ctx.computeOnClient(c -> {
            var z = c.level.getEntitiesOfClass(net.minecraft.world.entity.LivingEntity.class, c.player.getBoundingBox().inflate(10), x -> "zombie".equals(net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getKey(x.getType()).getPath())).stream().findFirst().orElse(null);
            return z != null && (dev.novautils.modules.render.Esp.chamsColor(z) & 0xFFFFFF) == 0xB48CFF;
        }), "two-tone: the zombie behind the wall gets the behind-wall colour");
        ctx.runOnClient(c -> {
            ModuleManager.get().get(dev.novautils.modules.render.Esp.class).showOnly(dev.novautils.modules.render.Esp.Mode.GLOW);
            ((Setting<Boolean>) setting(dev.novautils.modules.render.Esp.class, "two-tone")).set(false);
            ((Setting<Boolean>) setting(dev.novautils.modules.render.Esp.class, "color-by-health")).set(true);
        });
        cmd(sp, "/fill 2 200 -1 2 202 2 minecraft:air");
        ctx.waitTicks(15);
        shot(ctx, "39_esp_glow_health");
        check(ctx.computeOnClient(c -> {
            var h = c.level.getEntitiesOfClass(net.minecraft.world.entity.LivingEntity.class, c.player.getBoundingBox().inflate(10), x -> "husk".equals(net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getKey(x.getType()).getPath())).stream().findFirst().orElse(null);
            return h != null && (h.getTeamColor() >> 16 & 0xFF) == 255 && (h.getTeamColor() >> 8 & 0xFF) < 200;
        }), "glow takes the exact health colour (low health = red)");
        ctx.runOnClient(c -> {
            ((Setting<Double>) setting(dev.novautils.modules.render.Esp.class, "glow-spread")).set(3.0);
            ((Setting<Double>) setting(dev.novautils.modules.render.Esp.class, "glow-strength")).set(3.0);
        });
        ctx.waitTicks(15);
        shot(ctx, "39b_esp_glow_wide_strong");
        ctx.runOnClient(c -> {
            ((Setting<Double>) setting(dev.novautils.modules.render.Esp.class, "glow-spread")).set(0.4);
            ((Setting<Double>) setting(dev.novautils.modules.render.Esp.class, "glow-strength")).set(0.4);
        });
        ctx.waitTicks(15);
        shot(ctx, "39c_esp_glow_tight_faint");
        ctx.runOnClient(c -> {
            ((Setting<Double>) setting(dev.novautils.modules.render.Esp.class, "glow-spread")).set(1.0);
            ((Setting<Double>) setting(dev.novautils.modules.render.Esp.class, "glow-strength")).set(1.0);
        });
        // --- GearView: armour, held items and enchantments above a zombie dressed in enchanted gear
        ctx.runOnClient(c -> allOff());
        cmd(sp, "/kill @e[type=!minecraft:player]");
        cmd(sp, "/summon minecraft:zombie 4.5 200 0.5 {NoAI:1b,PersistenceRequired:1b,Silent:1b}");
        ctx.waitTicks(3);
        cmd(sp, "/item replace entity @e[type=minecraft:zombie,limit=1] armor.head with minecraft:diamond_helmet[minecraft:enchantments={protection:4,unbreaking:3}]");
        cmd(sp, "/item replace entity @e[type=minecraft:zombie,limit=1] armor.chest with minecraft:diamond_chestplate[minecraft:enchantments={protection:4},minecraft:damage=300]");
        cmd(sp, "/item replace entity @e[type=minecraft:zombie,limit=1] armor.legs with minecraft:iron_leggings");
        cmd(sp, "/item replace entity @e[type=minecraft:zombie,limit=1] armor.feet with minecraft:diamond_boots[minecraft:enchantments={feather_falling:4}]");
        cmd(sp, "/item replace entity @e[type=minecraft:zombie,limit=1] weapon.mainhand with minecraft:diamond_sword[minecraft:enchantments={sharpness:5,knockback:2,fire_aspect:2}]");
        cmd(sp, "/tp @a 0.5 200 0.5 -90 -10");
        ctx.waitTicks(5);
        ctx.runOnClient(c -> {
            ((Setting<Boolean>) setting(dev.novautils.modules.render.GearView.class, "mobs")).set(true);
            on(dev.novautils.modules.render.GearView.class);
        });
        ctx.waitTicks(10);
        shot(ctx, "40_gearview_short");
        ctx.runOnClient(c -> {
            ((Setting<dev.novautils.modules.render.GearView.Names>) setting(dev.novautils.modules.render.GearView.class, "enchantments")).set(dev.novautils.modules.render.GearView.Names.FULL);
            ((Setting<Boolean>) setting(dev.novautils.modules.render.GearView.class, "durability-percent")).set(true);
        });
        ctx.waitTicks(5);
        shot(ctx, "41_gearview_full");
        check(ctx.computeOnClient(c -> c.level.getEntitiesOfClass(net.minecraft.world.entity.LivingEntity.class, c.player.getBoundingBox().inflate(10),
            x -> !x.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.MAINHAND).getEnchantments().isEmpty()).size() == 1), "GearView test zombie wears enchanted gear");
        // --- Nametags styles and the animated health bars (hit the zombie so the ghost bar shows)
        ctx.runOnClient(c -> {
            allOff();
            ((Setting<Boolean>) setting(dev.novautils.modules.render.Nametags.class, "mobs")).set(true);
            on(dev.novautils.modules.render.Nametags.class);
            on(dev.novautils.modules.render.HealthBars.class);
        });
        cmd(sp, "/tp @a 0.5 200 0.5 -90 0");
        ctx.waitTicks(10);
        cmd(sp, "/data merge entity @e[type=minecraft:zombie,limit=1] {CustomName:\"Bob\",CustomNameVisible:1b}");
        cmd(sp, "/damage @e[type=minecraft:zombie,limit=1] 7");
        ctx.waitTicks(4);
        shot(ctx, "42_nametags_card_ghost");
        ctx.runOnClient(c -> ((Setting<dev.novautils.modules.render.Nametags.Style>) setting(dev.novautils.modules.render.Nametags.class, "style")).set(dev.novautils.modules.render.Nametags.Style.CLASSIC));
        ctx.waitTicks(30);
        shot(ctx, "43_nametags_classic");
        ctx.runOnClient(c -> ((Setting<dev.novautils.modules.render.Nametags.Style>) setting(dev.novautils.modules.render.Nametags.class, "style")).set(dev.novautils.modules.render.Nametags.Style.MINIMAL));
        ctx.waitTicks(5);
        shot(ctx, "44_nametags_minimal");

        // --- new visuals: custom crosshair on a mob, purple fog, cyan hit flash, pet owner tag, particle filter
        ctx.runOnClient(c -> {
            allOff();
            on(dev.novautils.modules.render.Crosshair.class);
            on(dev.novautils.modules.render.SkyFog.class);
            ((Setting<Boolean>) setting(dev.novautils.modules.render.SkyFog.class, "fog-color")).set(true);
            on(dev.novautils.modules.render.HitColor.class);
            on(dev.novautils.modules.render.PetOwner.class);
            on(dev.novautils.modules.render.Particles.class);
            ((Setting<Boolean>) setting(dev.novautils.modules.render.Particles.class, "smoke")).set(false);
        });
        int[] uuid = ctx.computeOnClient(c -> net.minecraft.core.UUIDUtil.uuidToIntArray(c.player.getUUID()));
        cmd(sp, "/summon minecraft:wolf 3.5 200 -1.5 {NoAI:1b,PersistenceRequired:1b,Owner:[I;" + uuid[0] + "," + uuid[1] + "," + uuid[2] + "," + uuid[3] + "]}");
        cmd(sp, "/tp @a 0.5 200 0.5 -90 0");
        ctx.waitTicks(10);
        cmd(sp, "/damage @e[type=minecraft:zombie,limit=1] 1");
        ctx.waitTicks(2);
        shot(ctx, "47_crosshair_fog_hitcolor_pet");
        check(ctx.computeOnClient(c -> !dev.novautils.modules.render.Particles.allow(net.minecraft.core.particles.ParticleTypes.SMOKE)), "Particles drops smoke when it's off");
        check(ctx.computeOnClient(c -> dev.novautils.modules.render.Particles.allow(net.minecraft.core.particles.ParticleTypes.CRIT)), "Particles keeps crits");
        check(ctx.computeOnClient(c -> dev.novautils.modules.render.Crosshair.replacesVanilla()), "Crosshair replaces the vanilla one");
        // the CLEAN Esp style on the hit zombie and the wolf
        ctx.runOnClient(c -> {
            ModuleManager.get().get(dev.novautils.modules.render.Esp.class).showOnly(dev.novautils.modules.render.Esp.Mode.CLEAN);
            ((Setting<Boolean>) setting(dev.novautils.modules.render.Esp.class, "color-by-health")).set(false);
            ((Setting<Boolean>) setting(dev.novautils.modules.render.Esp.class, "two-tone")).set(false);
            ((Setting<Boolean>) setting(dev.novautils.modules.render.Esp.class, "passive-mobs")).set(true);
            on(dev.novautils.modules.render.Esp.class);
        });
        cmd(sp, "/damage @e[type=minecraft:zombie,limit=1] 2");
        ctx.waitTicks(4);
        shot(ctx, "48_esp_clean");
        ctx.runOnClient(c -> {
            ((Setting<Boolean>) setting(dev.novautils.modules.render.Esp.class, "chams")).set(true);
            ((Setting<Boolean>) setting(dev.novautils.modules.render.Esp.class, "chams-textured")).set(true);
        });
        ctx.waitTicks(3);
        shot(ctx, "49_esp_clean_plus_chams");
        check(ctx.computeOnClient(c -> dev.novautils.modules.render.Esp.chamsColor(c.level.getEntitiesOfClass(net.minecraft.world.entity.LivingEntity.class, c.player.getBoundingBox().inflate(10), x -> "zombie".equals(net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getKey(x.getType()).getPath())).get(0)) != 0), "Esp: CLEAN box and chams on at the same time");
        ctx.runOnClient(c -> {
            for (Module m : ModuleManager.get().getModules()) for (Setting<?> s : m.getSettings()) if (!s.name.startsWith("hud-")) s.reset();
            allOff();
        });
        cmd(sp, "/kill @e[type=minecraft:wolf]");



        ctx.runOnClient(c -> {
            ModuleManager.get().get(dev.novautils.modules.render.Waypoints.class).remove("home");
            for (Module m : ModuleManager.get().getModules()) for (Setting<?> s : m.getSettings()) if (!s.name.startsWith("hud-")) s.reset();
            allOff();
        });
        cmd(sp, "/kill @e[type=!minecraft:player]");
        cmd(sp, "/gamemode creative @a");
        ctx.waitTicks(10);
    }

    private static int count(ClientGameTestContext ctx, net.minecraft.world.item.Item item) {
        return ctx.computeOnClient(c -> {
            int n = 0;
            var inv = c.player.getInventory();
            for (int i = 0; i < 36; i++) if (inv.getItem(i).is(item)) n += inv.getItem(i).getCount();
            return n;
        });
    }

    private static void useBlock(ClientGameTestContext ctx, int x, int y, int z) {
        ctx.runOnClient(c -> {
            var p = new net.minecraft.core.BlockPos(x, y, z);
            c.gameMode.useItemOn(c.player, net.minecraft.world.InteractionHand.MAIN_HAND,
                new net.minecraft.world.phys.BlockHitResult(net.minecraft.world.phys.Vec3.atCenterOf(p), net.minecraft.core.Direction.UP, p, false));
        });
    }

    /**
     * Commands, profiles, favourites, InventorySort, AutoDrop, AutoCompact, ChestTracker,
     * AutoTunnel, AutoBuild, FallPredict, ChunkBorders.
     */
    private static void toolChecks(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        cmd(sp, "/gamemode survival @a");
        cmd(sp, "/clear @a");
        cmd(sp, "/kill @e[type=!minecraft:player]");
        cmd(sp, "/fill -6 199 -6 14 199 6 minecraft:stone");
        cmd(sp, "/fill -6 200 -6 14 206 6 minecraft:air");
        cmd(sp, "/tp @a 0 200 0 -90 0");
        ctx.runOnClient(c -> allOff());
        ctx.waitTicks(10);

        // --- chat commands and profiles
        ctx.runOnClient(c -> {
            dev.novautils.commands.Commands.handle(".t Fullbright");
            dev.novautils.commands.Commands.handle(".set Zoom zoom 8");
            dev.novautils.commands.Commands.handle(".bind AutoSprint n");
            dev.novautils.commands.Commands.handle(".wp add testhome");
        });
        boolean cmdsOk = ctx.computeOnClient(c -> mod(Fullbright.class).isEnabled()
            && ((Setting<Double>) setting(dev.novautils.modules.render.Zoom.class, "zoom")).get() == 8.0
            && mod(AutoSprint.class).getKeyBind() == InputConstants.KEY_N
            && ModuleManager.get().get(dev.novautils.modules.render.Waypoints.class).list().toString().contains("testhome"));
        check(cmdsOk, "chat commands toggle, set, bind and add waypoints");
        ctx.runOnClient(c -> {
            dev.novautils.commands.Commands.handle(".profile save nova_test");
            allOff();
            mod(AutoSprint.class).setKeyBind(-1);
            dev.novautils.commands.Commands.handle(".profile load nova_test");
        });
        check(ctx.computeOnClient(c -> mod(Fullbright.class).isEnabled() && mod(AutoSprint.class).getKeyBind() == InputConstants.KEY_N),
            "profile save/load restores modules and binds");
        ctx.runOnClient(c -> {
            dev.novautils.commands.Commands.handle(".config export");
            dev.novautils.commands.Commands.handle(".profile del nova_test");
            dev.novautils.commands.Commands.handle(".wp del testhome");
        });
        check(ctx.computeOnClient(c -> c.keyboardHandler.getClipboard().contains("_configVersion")), "config export copies the config");
        boolean sentToServer = ctx.computeOnClient(c -> {
            // the mixin must swallow the command: it never reaches chat as a message
            c.player.connection.sendChat(".t Fullbright");
            return !mod(Fullbright.class).isEnabled();
        });
        check(sentToServer, "typing a . command in chat runs it");
        ctx.runOnClient(c -> {
            allOff();
            mod(AutoSprint.class).setKeyBind(-1);
            ((Setting<Double>) setting(dev.novautils.modules.render.Zoom.class, "zoom")).reset();
        });

        // --- favourites survive a config round trip
        ctx.runOnClient(c -> {
            mod(Xray.class).setFavorite(true);
            ModuleManager.get().saveConfig();
            mod(Xray.class).setFavorite(false);
            Config.get().load(ModuleManager.get().getModules());
        });
        check(ctx.computeOnClient(c -> mod(Xray.class).isFavorite()), "favourite modules are saved");
        ctx.runOnClient(c -> {
            mod(Xray.class).setFavorite(false);
            allOff();
        });

        // --- InventorySort: scrambled main inventory comes out grouped and ordered
        cmd(sp, "/item replace entity @a container.9 with minecraft:stone 5");
        cmd(sp, "/item replace entity @a container.10 with minecraft:apple 3");
        cmd(sp, "/item replace entity @a container.11 with minecraft:stone 7");
        cmd(sp, "/item replace entity @a container.14 with minecraft:bone 2");
        cmd(sp, "/item replace entity @a container.20 with minecraft:apple 1");
        ctx.waitTicks(5);
        ctx.runOnClient(c -> on(dev.novautils.modules.player.InventorySort.class));
        ctx.waitTicks(10);
        String sorted = ctx.computeOnClient(c -> {
            StringBuilder b = new StringBuilder();
            for (int i = 9; i < 15; i++) b.append(net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(c.player.getInventory().getItem(i).getItem()).getPath()).append(',');
            return b.toString();
        });
        System.out.println("[novautils-test] InventorySort: " + sorted);
        check(sorted.startsWith("apple,apple,bone,stone,stone,air"), "InventorySort groups and orders the inventory");
        cmd(sp, "/clear @a");

        // --- AutoDrop throws dirt out of the main inventory
        cmd(sp, "/item replace entity @a container.12 with minecraft:dirt 16");
        ctx.runOnClient(c -> on(dev.novautils.modules.player.AutoDrop.class));
        ctx.waitTicks(10);
        check(count(ctx, net.minecraft.world.item.Items.DIRT) == 0, "AutoDrop throws junk away");
        ctx.runOnClient(c -> allOff());
        cmd(sp, "/kill @e[type=minecraft:item]");
        cmd(sp, "/clear @a");

        // --- AutoCompact: 18 iron ingots at a crafting table become 2 blocks
        cmd(sp, "/setblock 1 200 2 minecraft:crafting_table");
        cmd(sp, "/give @a minecraft:iron_ingot 18");
        ctx.waitTicks(5);
        ctx.runOnClient(c -> on(dev.novautils.modules.world.AutoCompact.class));
        useBlock(ctx, 1, 200, 2);
        ctx.waitTicks(30);
        int blocks = count(ctx, net.minecraft.world.item.Items.IRON_BLOCK);
        System.out.println("[novautils-test] AutoCompact: " + blocks + " iron blocks, " + count(ctx, net.minecraft.world.item.Items.IRON_INGOT) + " ingots left");
        check(blocks == 2, "AutoCompact crafts ingots into blocks");
        ctx.runOnClient(c -> {
            c.player.closeContainer();
            allOff();
        });
        cmd(sp, "/clear @a");
        cmd(sp, "/setblock 1 200 2 minecraft:air");

        // --- ChestTracker remembers a chest's contents, .find points at it
        cmd(sp, "/setblock -2 200 2 minecraft:chest{Items:[{Slot:0b,id:\"minecraft:diamond\",count:7}]}");
        ctx.waitTicks(5);
        ctx.runOnClient(c -> on(dev.novautils.modules.misc.ChestTracker.class));
        useBlock(ctx, -2, 200, 2);
        ctx.waitTicks(10);
        ctx.runOnClient(c -> c.player.closeContainer());
        ctx.waitTicks(3);
        String found = ctx.computeOnClient(c -> mod(dev.novautils.modules.misc.ChestTracker.class).find("diamond").toString());
        System.out.println("[novautils-test] ChestTracker: " + found);
        check(found.contains("7x at -2 200 2"), "ChestTracker finds the diamonds in the chest");
        cmd(sp, "/setblock -2 200 2 minecraft:air");

        // --- AutoTunnel digs a 1x2 tunnel east
        cmd(sp, "/fill 2 200 -1 9 201 1 minecraft:stone");
        cmd(sp, "/give @a minecraft:diamond_pickaxe");
        cmd(sp, "/tp @a 0 200 0 -90 0");
        ctx.waitTicks(10);
        ctx.runOnClient(c -> {
            ((Setting<Integer>) setting(dev.novautils.modules.world.AutoTunnel.class, "max-length")).set(6);
            ((Setting<Boolean>) setting(dev.novautils.modules.world.AutoTunnel.class, "torches")).set(false);
            on(dev.novautils.modules.world.AutoTunnel.class);
        });
        ctx.waitTicks(200);
        String tunnel = ctx.computeOnClient(c -> {
            StringBuilder b = new StringBuilder();
            for (int x = 2; x <= 5; x++) for (int y = 200; y <= 201; y++) b.append(c.level.getBlockState(new net.minecraft.core.BlockPos(x, y, 0)).isAir() ? 'o' : '#');
            return b + " x=" + String.format("%.1f", c.player.getX());
        });
        System.out.println("[novautils-test] AutoTunnel: " + tunnel);
        check(tunnel.startsWith("oooooooo") && ctx.computeOnClient(c -> c.player.getX() > 3), "AutoTunnel digs and walks");
        shot(ctx, "27_autotunnel");
        ctx.runOnClient(c -> allOff());
        cmd(sp, "/fill -6 200 -6 14 206 6 minecraft:air");
        cmd(sp, "/clear @a");
        cmd(sp, "/kill @e[type=minecraft:item]");

        // --- AutoBuild: a 3 wide, 2 tall wall two blocks ahead
        cmd(sp, "/tp @a 0 200 0 -90 0");
        cmd(sp, "/give @a minecraft:cobblestone 32");
        ctx.waitTicks(10);
        ctx.runOnClient(c -> {
            ((Setting<dev.novautils.modules.world.AutoBuild.Shape>) setting(dev.novautils.modules.world.AutoBuild.class, "shape")).set(dev.novautils.modules.world.AutoBuild.Shape.WALL);
            ((Setting<Integer>) setting(dev.novautils.modules.world.AutoBuild.class, "size")).set(3);
            ((Setting<Integer>) setting(dev.novautils.modules.world.AutoBuild.class, "height")).set(2);
            on(dev.novautils.modules.world.AutoBuild.class);
        });
        ctx.waitTicks(40);
        int wall = ctx.computeOnClient(c -> {
            int n = 0;
            for (int z = -1; z <= 1; z++) for (int y = 200; y <= 201; y++) if (c.level.getBlockState(new net.minecraft.core.BlockPos(2, y, z)).is(net.minecraft.world.level.block.Blocks.COBBLESTONE)) n++;
            return n;
        });
        System.out.println("[novautils-test] AutoBuild: " + wall + "/6 wall blocks");
        check(wall == 6, "AutoBuild builds the wall");
        shot(ctx, "28_autobuild");
        ctx.runOnClient(c -> allOff());
        cmd(sp, "/fill -6 200 -6 14 206 6 minecraft:air");
        cmd(sp, "/clear @a");

        // --- menu: the little switch toggles; switching to the classic menu and back
        cmd(sp, "/tp @a 0 200 0 -90 0");
        ctx.runOnClient(c -> {
            allOff();
            dev.novautils.utils.PlatformCompat.openScreen(c, new ClickGuiScreen());
        });
        ctx.waitTicks(5);
        clickCategory(ctx, dev.novautils.modules.Category.RENDER);
        int[] sw = null;
        for (int i = 0; i < 40 && sw == null; i++) {
            sw = ctx.computeOnClient(c -> dev.novautils.utils.PlatformCompat.currentScreen(c) instanceof ClickGuiScreen s ? s.switchCenter(mod(Fullbright.class)) : null);
            if (sw == null) reveal(ctx, null, Fullbright.class, null);
        }
        click(ctx, sw, 0);
        check(ctx.computeOnClient(c -> mod(Fullbright.class).isEnabled()), "clicking a module's switch turns it on");
        click(ctx, ctx.computeOnClient(c -> ((ClickGuiScreen) dev.novautils.utils.PlatformCompat.currentScreen(c)).styleButtonCenter()), 0);
        ctx.waitTicks(5);
        check(ctx.computeOnClient(c -> dev.novautils.utils.PlatformCompat.currentScreen(c) instanceof dev.novautils.gui.screens.ClassicGuiScreen
            && dev.novautils.gui.GuiState.get().isClassic()), "Classic menu button opens the classic menu");
        int[] classicRow = ctx.computeOnClient(c -> ((dev.novautils.gui.screens.ClassicGuiScreen) dev.novautils.utils.PlatformCompat.currentScreen(c)).rowCenter(mod(dev.novautils.modules.render.Zoom.class), null));
        click(ctx, classicRow, 0);
        check(ctx.computeOnClient(c -> mod(dev.novautils.modules.render.Zoom.class).isEnabled()), "left-click in the classic menu toggles a module");
        shot(ctx, "30_classic_menu");
        ctx.runOnClient(c -> dev.novautils.modules.misc.ThemeSettings.setCustom(0x3B82F6));
        ctx.waitTicks(3);
        shot(ctx, "30b_classic_menu_blue");
        check(ctx.computeOnClient(c -> dev.novautils.gui.Theme.accent() == 0xFF3B82F6), "the classic menu colour can be changed");
        ctx.runOnClient(c -> dev.novautils.modules.misc.ThemeSettings.reset());
        click(ctx, new int[]{252, 15}, 0);
        ctx.waitTicks(5);
        check(ctx.computeOnClient(c -> dev.novautils.utils.PlatformCompat.currentScreen(c) instanceof ClickGuiScreen
            && !dev.novautils.gui.GuiState.get().isClassic()), "Nova menu button goes back");
        ctx.runOnClient(c -> {
            dev.novautils.utils.PlatformCompat.openScreen(c, null);
            allOff();
        });

        // --- HealthBars over a mob (screenshot)
        cmd(sp, "/summon minecraft:zombie 4 200 0 {NoAI:1b,PersistenceRequired:1b,Health:12f}");
        cmd(sp, "/summon minecraft:pig 4 200 3 {NoAI:1b,PersistenceRequired:1b}");
        ctx.runOnClient(c -> on(dev.novautils.modules.render.HealthBars.class));
        ctx.waitTicks(20);
        shot(ctx, "31_health_bars");
        ctx.runOnClient(c -> allOff());
        cmd(sp, "/kill @e[type=!minecraft:player]");

        // --- FallPredict sees the landing spot; ChunkBorders knows the singleplayer seed
        cmd(sp, "/tp @a 0 215 0 -90 60");
        ctx.runOnClient(c -> {
            on(dev.novautils.modules.render.FallPredict.class);
            on(dev.novautils.modules.render.ChunkBorders.class);
        });
        ctx.waitTicks(3);
        var landing = ctx.computeOnClient(c -> mod(dev.novautils.modules.render.FallPredict.class).landing());
        System.out.println("[novautils-test] FallPredict: " + landing);
        check(landing != null && Math.abs(landing.y - 200) < 0.6, "FallPredict finds the floor below");
        check(ctx.computeOnClient(c -> mod(dev.novautils.modules.render.ChunkBorders.class).seed() != null), "ChunkBorders knows the seed");
        shot(ctx, "29_fall_predict");
        ctx.waitTicks(40);
        ctx.runOnClient(c -> allOff());
        cmd(sp, "/gamemode creative @a");
        cmd(sp, "/tp @a 0 200 0 -90 0");
        ctx.waitTicks(10);
    }

    /** ShulkerPeek, Minimap, HitsToKill, BreakIndicator, AutoFarm, AutoSmelt, PacketMine, BoatFly. */
    private static void newFeatureChecks(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        cmd(sp, "/gamemode survival @a");
        cmd(sp, "/clear @a");
        cmd(sp, "/fill -6 199 -6 14 199 6 minecraft:stone");
        cmd(sp, "/fill -6 200 -6 14 206 6 minecraft:air");
        cmd(sp, "/kill @e[type=!minecraft:player]");
        cmd(sp, "/tp @a 0 200 0 -90 30");
        ctx.runOnClient(c -> allOff());
        ctx.waitTicks(10);

        // ShulkerPeek: contents read from the item, then the grid drawn over the inventory
        cmd(sp, "/give @a minecraft:purple_shulker_box[container=[{slot:0,item:{id:\"minecraft:diamond\",count:5}},{slot:13,item:{id:\"minecraft:golden_apple\",count:3}}]]");
        ctx.waitTicks(5);
        int diamonds = ctx.computeOnClient(c -> {
            for (var s : dev.novautils.modules.render.ShulkerPeek.contents(c.player.getInventory().getItem(0))) {
                if (s.is(net.minecraft.world.item.Items.DIAMOND)) return s.getCount();
            }
            return 0;
        });
        check(diamonds == 5, "ShulkerPeek reads the box contents");
        ctx.runOnClient(c -> {
            on(dev.novautils.modules.render.ShulkerPeek.class);
            c.gui.setScreen(new net.minecraft.client.gui.screens.inventory.InventoryScreen(c.player));
        });
        ctx.waitTicks(5);
        int[] slot0 = ctx.computeOnClient(c -> {
            var s = (net.minecraft.client.gui.screens.inventory.AbstractContainerScreen<?>) dev.novautils.utils.PlatformCompat.currentScreen(c);
            try {
                var lf = net.minecraft.client.gui.screens.inventory.AbstractContainerScreen.class.getDeclaredField("leftPos");
                var tf = net.minecraft.client.gui.screens.inventory.AbstractContainerScreen.class.getDeclaredField("topPos");
                lf.setAccessible(true);
                tf.setAccessible(true);
                var sl = s.getMenu().getSlot(36);
                return new int[]{lf.getInt(s) + sl.x + 8, tf.getInt(s) + sl.y + 8};
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        });
        cursor(ctx, slot0[0], slot0[1]);
        ctx.waitTicks(5);
        shot(ctx, "24_shulker_peek");
        ctx.runOnClient(c -> c.gui.setScreen(null));
        cmd(sp, "/clear @a");

        // AutoFarm: two ripe wheat on farmland get harvested and replanted from the hotbar
        cmd(sp, "/fill -3 199 2 -2 199 2 minecraft:farmland");
        cmd(sp, "/fill -3 200 2 -2 200 2 minecraft:wheat[age=7]");
        cmd(sp, "/give @a minecraft:wheat_seeds 8");
        ctx.waitTicks(5);
        ctx.runOnClient(c -> on(dev.novautils.modules.world.AutoFarm.class));
        for (int i = 0; i < 80 && !blockAt(ctx, -3, 200, 2).contains("age=0"); i++) ctx.waitTick();
        String farmed = blockAt(ctx, -3, 200, 2);
        System.out.println("[novautils-test] AutoFarm: -3 200 2 is now " + farmed);
        check(farmed.contains("wheat") && farmed.contains("age=0"), "AutoFarm harvested and replanted wheat");
        ctx.runOnClient(c -> allOff());
        cmd(sp, "/clear @a");

        // PacketMine: one click on stone, look away, it still breaks
        cmd(sp, "/setblock 2 200 -2 minecraft:stone");
        cmd(sp, "/give @a minecraft:diamond_pickaxe");
        ctx.waitTicks(5);
        ctx.runOnClient(c -> {
            on(dev.novautils.modules.player.PacketMine.class);
            c.gameMode.startDestroyBlock(new net.minecraft.core.BlockPos(2, 200, -2), net.minecraft.core.Direction.UP);
            c.player.setXRot(-60);
        });
        ctx.waitTicks(4);
        shot(ctx, "25_packet_mine");
        ctx.waitTicks(40);
        check(blockAt(ctx, 2, 200, -2).contains("air"), "PacketMine broke the block while looking away");
        ctx.runOnClient(c -> allOff());
        cmd(sp, "/clear @a");

        // AutoSmelt: opening a furnace fills it with raw iron and coal
        cmd(sp, "/setblock 1 200 1 minecraft:furnace");
        cmd(sp, "/give @a minecraft:raw_iron 8");
        cmd(sp, "/give @a minecraft:coal 4");
        cmd(sp, "/give @a minecraft:oak_log 16");
        ctx.waitTicks(5);
        ctx.runOnClient(c -> {
            on(dev.novautils.modules.world.AutoSmelt.class);
            var fp = new net.minecraft.core.BlockPos(1, 200, 1);
            c.gameMode.useItemOn(c.player, net.minecraft.world.InteractionHand.MAIN_HAND,
                new net.minecraft.world.phys.BlockHitResult(net.minecraft.world.phys.Vec3.atCenterOf(fp), net.minecraft.core.Direction.UP, fp, false));
        });
        ctx.waitTicks(30);
        String[] furnace = ctx.computeOnClient(c -> c.player.containerMenu instanceof net.minecraft.world.inventory.AbstractFurnaceMenu m
            ? new String[]{m.getSlot(0).getItem().toString(), m.getSlot(1).getItem().toString()} : new String[]{"no furnace", ""});
        System.out.println("[novautils-test] AutoSmelt: input=" + furnace[0] + " fuel=" + furnace[1]);
        check(furnace[0].contains("raw_iron") && furnace[1].contains("coal"), "AutoSmelt filled input and fuel (logs left alone)");
        ctx.runOnClient(c -> { c.player.closeContainer(); allOff(); });
        cmd(sp, "/clear @a");
        cmd(sp, "/setblock 1 200 1 minecraft:air");

        // BoatFly: in a boat, hold jump -> it climbs
        cmd(sp, "/summon minecraft:oak_boat 0 200 -3");
        ctx.waitTicks(5);
        cmd(sp, "/ride @p mount @e[type=minecraft:oak_boat,limit=1,sort=nearest]");
        ctx.waitTicks(10);
        double boatY0 = ctx.computeOnClient(c -> c.player.getVehicle() == null ? -1 : c.player.getVehicle().getY());
        check(boatY0 > 0, "riding the test boat");
        ctx.runOnClient(c -> on(dev.novautils.modules.movement.BoatFly.class));
        ctx.getInput().holdKey(o -> o.keyJump);
        ctx.waitTicks(20);
        ctx.getInput().releaseKey(o -> o.keyJump);
        double boatY1 = ctx.computeOnClient(c -> c.player.getVehicle() == null ? -1 : c.player.getVehicle().getY());
        System.out.println("[novautils-test] BoatFly: boat y " + boatY0 + " -> " + boatY1);
        check(boatY1 > boatY0 + 2, "BoatFly lifts the boat");
        ctx.runOnClient(c -> allOff());
        cmd(sp, "/ride @p dismount");
        cmd(sp, "/kill @e[type=minecraft:oak_boat]");
        cmd(sp, "/tp @a 0 200 0 -90 10");

        // Minimap + HitsToKill: a husk in front, screenshot
        cmd(sp, "/summon minecraft:husk 3 200 0 {NoAI:1b,PersistenceRequired:1b}");
        cmd(sp, "/kill @e[type=minecraft:item]");
        cmd(sp, "/item replace entity @a weapon.mainhand with minecraft:iron_sword");
        ctx.waitTicks(10);
        ctx.runOnClient(c -> {
            on(dev.novautils.modules.render.Minimap.class);
            on(dev.novautils.modules.render.HitsToKill.class);
            on(dev.novautils.modules.render.BreakIndicator.class);
            c.player.setYRot(-90);
            c.player.setXRot(5);
        });
        ctx.waitTicks(40);
        shot(ctx, "26_minimap_hits");
        double swordDmg = ctx.computeOnClient(c -> ModuleManager.get().get(dev.novautils.modules.render.HitsToKill.class).damage());
        System.out.println("[novautils-test] HitsToKill: iron sword damage " + swordDmg);
        check(Math.abs(swordDmg - 6.0) < 0.01, "HitsToKill counts the sword damage (6)");
        ctx.runOnClient(c -> allOff());
        cmd(sp, "/kill @e[type=minecraft:husk]");
        cmd(sp, "/clear @a");
        cmd(sp, "/gamemode creative @a");
        ctx.waitTicks(10);
    }

    @Override
    public void runTest(ClientGameTestContext context) {
        // hide the throwaway test window so it never gets in the way (-Dnovautils.showWindow to see it)
        context.runOnClient(c -> { if (System.getProperty("novautils.showWindow") == null) org.lwjgl.sdl.SDLVideo.SDL_HideWindow(c.getWindow().handle()); });
        // silent test runs: master volume 0 (only this throwaway test instance, not your game)
        context.runOnClient(c -> c.options.getSoundSourceOptionInstance(net.minecraft.sounds.SoundSource.MASTER).set(0.0));
        try (TestSingleplayerContext sp = context.worldBuilder().create()) {
            sp.getServer().runCommand("/fill -4 199 -6 14 199 6 minecraft:stone");
            sp.getServer().runCommand("/tp @a 0 200 0 -90 0");
            sp.getServer().runCommand("/fill 3 200 -3 5 204 3 minecraft:stone");
            sp.getServer().runCommand("/setblock 4 202 -2 minecraft:diamond_ore");
            sp.getServer().runCommand("/setblock 4 202 0 minecraft:gold_ore");
            sp.getServer().runCommand("/setblock 4 202 2 minecraft:redstone_ore");
            sp.getServer().runCommand("/setblock 4 201 -2 minecraft:copper_ore");
            sp.getServer().runCommand("/setblock 4 201 2 minecraft:iron_ore");
            sp.getServer().runCommand("/setblock 4 200 -2 minecraft:lapis_ore");
            sp.getServer().runCommand("/setblock 4 200 0 minecraft:deepslate_emerald_ore");
            sp.getServer().runCommand("/setblock 4 200 2 minecraft:coal_ore");
            sp.getServer().runCommand("/summon zombie 8 200 0 {NoAI:1b,PersistenceRequired:1b}");
            sp.getConnection().waitForChunksRender();
            context.runOnClient(client -> allOff());
            context.waitTicks(20);

            check(dev.novautils.modules.render.Xray.looksLikeOre(net.minecraft.world.level.block.Blocks.STONE.defaultBlockState(), "tin_ore")
            && dev.novautils.modules.render.Xray.looksLikeOre(net.minecraft.world.level.block.Blocks.STONE.defaultBlockState(), "ore_silver")
            && dev.novautils.modules.render.Xray.looksLikeOre(net.minecraft.world.level.block.Blocks.IRON_ORE.defaultBlockState(), "mysterious_block")
            && !dev.novautils.modules.render.Xray.looksLikeOre(net.minecraft.world.level.block.Blocks.STONE.defaultBlockState(), "reactor_core"),
            "Xray recognises any ore: modded names and ore tags, not stone or cores");

        // --- Xray: defaults (copper and coal are off by default -> 6 of the 8 ores) ---
            context.runOnClient(client -> on(Xray.class));
            context.waitTicks(60);
            shot(context, "01_xray_defaults");

            // --- Xray: switch gold and redstone off -> should vanish immediately ---
            context.runOnClient(client -> {
                ((Setting<Boolean>) setting(Xray.class, "gold")).set(false);
                ((Setting<Boolean>) setting(Xray.class, "redstone")).set(false);
            });
            context.waitTicks(5);
            shot(context, "02_xray_gold_redstone_off");

            // --- Menu with Xray's ore toggles visible ---
            context.runOnClient(client -> {
                ClickGuiScreen.setExpanded(ModuleManager.get().get(Xray.class), true);
                client.gui.setScreen(new ClickGuiScreen());
            });
            context.waitTicks(5);
            context.runOnClient(client -> {
                if (client.gui.screen() instanceof ClickGuiScreen s) s.mouseScrolled(60, 90, 0, -4);
            });
            context.waitTicks(10);
            shot(context, "03_menu_xray_toggles");

            // --- HUD elements at their default positions ---
            sp.getServer().runCommand("/item replace entity @a armor.chest with minecraft:diamond_chestplate");
            sp.getServer().runCommand("/item replace entity @a armor.head with minecraft:iron_helmet[damage=150]");
            sp.getServer().runCommand("/give @a minecraft:totem_of_undying 3");
            sp.getServer().runCommand("/give @a minecraft:golden_apple 12");
            sp.getServer().runCommand("/effect give @a minecraft:speed 120 1");
            context.runOnClient(client -> {
                client.gui.setScreen(null);
                ClickGuiScreen.setExpanded(ModuleManager.get().get(Xray.class), false);
                allOff();
                on(Esp.class);
                on(HudInfo.class);
                on(ArmorHud.class);
                on(PotionHud.class);
                on(KeyStrokes.class);
                on(ActiveModules.class);
                on(TotemCounter.class);
                on(Notifications.class);
                Toasts.push("Esp ON", Theme.accent());
            });
            context.waitTicks(20);
            shot(context, "04_hud_default");

            // --- Move two HUD elements: HudInfo to the middle, ActiveModules bottom-left ---
            context.runOnClient(client -> {
                int w = client.getWindow().getGuiScaledWidth(), h = client.getWindow().getGuiScaledHeight();
                var info = ModuleManager.get().get(HudInfo.class);
                info.moveTo(w / 2 - info.hudWidth() / 2, h / 2 - 40);
                var list = ModuleManager.get().get(ActiveModules.class);
                list.moveTo(4, h - list.hudHeight() - 60);
            });
            context.waitTicks(10);
            shot(context, "05_hud_moved");

            // --- HUD editor open on top ---
            context.runOnClient(client -> client.gui.setScreen(new HudEditorScreen(new ClickGuiScreen())));
            context.waitTicks(10);
            shot(context, "06_hud_editor");

            // --- Storage ESP: chest, ender chest, shulker, and a chest minecart ---
            sp.getServer().runCommand("/setblock 7 200 0 minecraft:chest");
            sp.getServer().runCommand("/setblock 7 201 0 minecraft:ender_chest");
            sp.getServer().runCommand("/setblock 7 202 0 minecraft:purple_shulker_box");
            sp.getServer().runCommand("/summon chest_minecart 7 200 -2");
            context.runOnClient(client -> {
                client.gui.setScreen(null);
                allOff();
                on(StorageEsp.class);
            });
            context.waitTicks(40);
            shot(context, "07_storage_esp");

            menuInteraction(context);
            featureChecks(context, sp);
            newFeatureChecks(context, sp);
            toolChecks(context, sp);
            structureFinderChecks(context, sp);
            accountChecks(context);
            criticalsRealPlayChecks(context, sp);
            silentToolGhostHandAndVisuals(context, sp);

            // --- Autosave: flip something, wait past the interval, read novautils.json back ---
            context.runOnClient(client -> on(Notifier.class));
            context.waitTicks(230);
            Path configFile = FabricLoader.getInstance().getConfigDir().resolve("novautils.json");
            try {
                String json = Files.readString(configFile);
                int at = json.indexOf("\"Notifier\"");
                if (at < 0 || !json.substring(at, Math.min(json.length(), at + 120)).contains("\"enabled\": true")) {
                    throw new AssertionError("autosave did not write Notifier as enabled");
                }
                System.out.println("[novautils-test] autosave verified");
            } catch (java.io.IOException e) {
                throw new AssertionError("autosave never created " + configFile, e);
            }

            // --- Config migration: an old config where Xray "diamond" was a colour int ---
            context.runOnClient(client -> {
                try {
                    Files.writeString(configFile, """
                        { "_configVersion": 2,
                          "Xray": { "enabled": true, "keyBind": -1,
                                    "settings": { "diamond": 1946874080, "radius": 20 } } }
                        """);
                } catch (java.io.IOException e) {
                    throw new AssertionError(e);
                }
                ((Setting<Boolean>) setting(Xray.class, "diamond")).set(true);
                Config.get().load(ModuleManager.get().getModules());
                boolean diamond = ((Setting<Boolean>) setting(Xray.class, "diamond")).get();
                int radius = ((Setting<Integer>) setting(Xray.class, "radius")).get();
                if (!diamond) throw new AssertionError("old int 'diamond' value switched the diamond toggle off");
                if (radius != 20) throw new AssertionError("valid old value (radius=20) was not loaded, got " + radius);
                System.out.println("[novautils-test] config migration verified");
            });
        }
        endCityIslandCheck(context);
    }

    /** .locate end_city: in a normal world with structures, the island check agrees with the cities the game really builds. */
    private static void endCityIslandCheck(ClientGameTestContext ctx) {
        try (TestSingleplayerContext sp = ctx.worldBuilder().setUseConsistentSettings(false).adjustSettings(st -> st.setSeed("4419")).create()) {
            // --- .locate end_city: the island check agrees with what the game really built there
            long worldSeed = sp.getServer().computeOnServer(s -> s.overworld().getSeed());
            var endCityKind = dev.novautils.utils.StructureFinder.find("end_city");
            cmd(sp, "/gamemode spectator @a");

            // --- NewChunks outside the Overworld: freshly generated Nether and End chunks show as new (biome palette)
            ctx.runOnClient(c -> on(dev.novautils.modules.render.NewChunks.class));
            String[][] dims = {{"the_nether", "3000 100 3000"}, {"the_end", "4000 80 4000"}};
            for (String[] d : dims) {
                net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level> want =
                    d[0].equals("the_nether") ? net.minecraft.world.level.Level.NETHER : net.minecraft.world.level.Level.END;
                cmd(sp, "/execute in minecraft:" + d[0] + " run tp @a " + d[1]);
                for (int i = 0; i < 300 && ctx.computeOnClient(c -> c.level.dimension() != want); i++) ctx.waitTick();
                ctx.runOnClient(c -> { allOff(); on(dev.novautils.modules.render.NewChunks.class); });
                ctx.waitTicks(40);
                for (int i = 0; i < 300 && ctx.computeOnClient(c -> ModuleManager.get().get(dev.novautils.modules.render.NewChunks.class).newCount() < 60); i++) ctx.waitTick();
                int fresh = ctx.computeOnClient(c -> ModuleManager.get().get(dev.novautils.modules.render.NewChunks.class).newCount());
                int stale = ctx.computeOnClient(c -> ModuleManager.get().get(dev.novautils.modules.render.NewChunks.class).oldCount());
                System.out.println("[novautils-test] NewChunks in " + d[0] + ": new=" + fresh + " old=" + stale);
                // MC 26.4 builds biome palettes from the biomes really there (sized for the ones
                // nearby), so only sections near a biome edge still show they are fresh; the rest
                // look just like reloaded chunks. Up to 26.3 nearly every fresh chunk was caught.
                check(fresh >= 10, "NewChunks still marks fresh chunks near biome edges in " + d[0] + " as new");
                shot(ctx, "44e_newchunks_" + d[0]);
                if (d[0].equals("the_nether")) {
                    cmd(sp, "/execute as @a at @s run tp @s ~ ~ ~ 45 20");
                    ctx.runOnClient(c -> ((Setting<Boolean>) setting(dev.novautils.modules.render.NewChunks.class, "map-rotate")).set(true));
                    ctx.waitTicks(5);
                    shot(ctx, "44f_newchunks_rotated");
                    ctx.runOnClient(c -> ((Setting<Boolean>) setting(dev.novautils.modules.render.NewChunks.class, "map-rotate")).set(false));
                }
            }
            ctx.runOnClient(c -> allOff());

            int agree = 0, disagree = 0, cities = 0;
            for (var spot : dev.novautils.utils.StructureFinder.nearest(worldSeed, endCityKind, 1600, 0, 12, 160)) {
                int sx = spot.x(), sz = spot.z();
                cmd(sp, "/execute in minecraft:the_end run tp @a " + sx + " 130 " + sz);
                for (int i = 0; i < 300 && ctx.computeOnClient(c -> c.level.dimension() != net.minecraft.world.level.Level.END); i++) ctx.waitTick();
                ctx.waitTicks(60);
                int verdict = -1;
                for (int i = 0; i < 300 && verdict == -1; i++) {
                    ctx.waitTick();
                    verdict = ctx.computeOnClient(c -> c.level.dimension() == net.minecraft.world.level.Level.END
                        ? dev.novautils.utils.StructureFinder.endCityCheck(c.level, worldSeed, sx, sz) : -1);
                }
                if (verdict == -1) continue;
                boolean city = sp.getServer().computeOnServer(s -> {
                    var end = s.getLevel(net.minecraft.world.level.Level.END);
                    int n = 0, bx = (sx >> 4) << 4, bz = (sz >> 4) << 4;
                    for (int x = bx - 16; x < bx + 32; x += 2)
                        for (int z = bz - 16; z < bz + 32; z += 2)
                            for (int y = 55; y < 160; y += 2)
                                if (end.getBlockState(new net.minecraft.core.BlockPos(x, y, z)).is(net.minecraft.world.level.block.Blocks.PURPUR_BLOCK)) n++;
                    return n > 3;
                });
                String server = sp.getServer().computeOnServer(s -> {
                    var end = s.getLevel(net.minecraft.world.level.Level.END);
                    int v = dev.novautils.utils.StructureFinder.endCityCheck(end, worldSeed, sx, sz);
                    int starts = end.getChunk(sx >> 4, sz >> 4).getAllStarts().size();
                    int top = 127;
                    while (top > 0 && !end.getBlockState(new net.minecraft.core.BlockPos(sx, top, sz)).is(net.minecraft.world.level.block.Blocks.END_STONE)) top--;
                    return "server check " + v + ", starts " + starts + ", end stone top at centre " + top;
                });
                System.out.println("[novautils-test] end city spot " + sx + " " + sz + ": client check " + verdict + ", city built " + city + ", " + server);
                if (city) cities++;
                if ((verdict == 1) == city) agree++;
                else disagree++;
            }
            check(disagree == 0 && agree >= 4 && cities >= 1, ".locate end_city island check matches the generated cities (" + agree + " agree, " + disagree + " disagree, " + cities + " cities)");
        }
    }
}
