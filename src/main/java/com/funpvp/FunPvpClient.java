package com.funpvp;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.message.v1.ClientSendMessageEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.NbtComponent;
import net.minecraft.item.ItemStack;
import net.minecraft.text.Text;
import net.minecraft.util.math.Vec3d;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

public class FunPvpClient implements ClientModInitializer {
    /** Ability ids the server says we hold (max 5). */
    public static volatile Set<String> owned = new HashSet<>();

    private static boolean laserHeld = false;
    private static boolean showHud = true;

    private static final Map<Ability, KeyBinding> KEYS = new EnumMap<>(Ability.class);
    private static final KeyBinding[] GEAR_KEYS = new KeyBinding[8];
    private static final Map<KeyBinding, Boolean> PREV = new HashMap<>();

    /** Gear skill keys: not used by vanilla. They only do anything while a gear item is held. */
    private static final int[] GEAR_DEFAULTS = {
            GLFW.GLFW_KEY_R, GLFW.GLFW_KEY_G, GLFW.GLFW_KEY_V, GLFW.GLFW_KEY_Z,
            GLFW.GLFW_KEY_B, GLFW.GLFW_KEY_H, GLFW.GLFW_KEY_J, GLFW.GLFW_KEY_K
    };

    private static KeyBinding reg(String id, int key, String category) {
        return KeyBindingHelper.registerKeyBinding(new KeyBinding(id, InputUtil.Type.KEYSYM, key, category));
    }

    private static void send(String action) {
        if (ClientPlayNetworking.canSend(AbilityPayload.ID)) {
            ClientPlayNetworking.send(new AbilityPayload(action));
        }
    }

    @Override
    public void onInitializeClient() {
        // Every ability key starts UNBOUND. Bind the ones you want in Options > Controls > "Fun PvP: Abilities".
        for (Ability a : Ability.values()) {
            if (a.passive) continue;
            KEYS.put(a, reg("key.funpvp." + a.id, GLFW.GLFW_KEY_UNKNOWN, "category.funpvp.abilities"));
        }
        for (int i = 0; i < GEAR_KEYS.length; i++) {
            GEAR_KEYS[i] = reg("key.funpvp.gear" + (i + 1), GEAR_DEFAULTS[i], "category.funpvp.gear");
        }

        ClientPlayNetworking.registerGlobalReceiver(StatePayload.ID, (payload, context) -> {
            Set<String> s = new HashSet<>();
            for (String id : payload.ids().split(",")) {
                if (!id.isEmpty()) s.add(id);
            }
            owned = s;
        });
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            owned = new HashSet<>();
            laserHeld = false;
        });

        // The secret command never exists on the server, so it can't appear in the command list or tab-complete.
        // The client catches it before it is sent and turns it into a private packet instead.
        ClientSendMessageEvents.ALLOW_COMMAND.register(command -> {
            String[] parts = command.trim().split("\\s+");
            if (parts.length == 0 || !parts[0].equalsIgnoreCase(Powers.SECRET_COMMAND)) return true;
            if (!ClientPlayNetworking.canSend(AbilityPayload.ID)) return true; // server has no mod -> normal "unknown command"
            String arg = parts.length > 1 ? parts[1].toLowerCase(Locale.ROOT) : "";
            String rest = parts.length > 2 ? parts[2].toLowerCase(Locale.ROOT) : "";
            MinecraftClient mc = MinecraftClient.getInstance();
            if (arg.equals("hud")) {
                showHud = !showHud;
            } else if (arg.equals("list")) {
                if (mc.player != null) {
                    if (rest.equals("gear")) {
                        List<String> ids = new ArrayList<>();
                        for (Gear g : Gear.values()) ids.add(g.id);
                        mc.player.sendMessage(Text.literal("gear: " + String.join(", ", ids)), false);
                    } else {
                        List<String> ids = new ArrayList<>();
                        for (Ability a : Ability.values()) ids.add(a.id);
                        mc.player.sendMessage(Text.literal("powers: " + String.join(", ", ids)), false);
                    }
                }
            } else if (arg.equals("gear")) {
                send("grant:gear " + rest);
            } else if (!arg.isEmpty()) {
                send("grant:" + arg);
            }
            return false;
        });

        ClientTickEvents.END_CLIENT_TICK.register(FunPvpClient::tick);
        HudRenderCallback.EVENT.register((ctx, tickCounter) -> drawHud(ctx));
    }

    // ------------------------------------------------------------------ helpers

    static Gear heldGear(ClientPlayerEntity p) {
        ItemStack st = p.getMainHandStack();
        NbtComponent nc = st.get(DataComponentTypes.CUSTOM_DATA);
        if (nc == null) return null;
        return Gear.byId(nc.copyNbt().getString("funpvp_gear"));
    }

    private static boolean down(MinecraftClient c, KeyBinding kb) {
        InputUtil.Key key = InputUtil.fromTranslationKey(kb.getBoundKeyTranslationKey());
        int code = key.getCode();
        if (code == GLFW.GLFW_KEY_UNKNOWN) return false;
        long h = c.getWindow().getHandle();
        if (key.getCategory() == InputUtil.Type.MOUSE) return GLFW.glfwGetMouseButton(h, code) == GLFW.GLFW_PRESS;
        if (key.getCategory() == InputUtil.Type.KEYSYM) return InputUtil.isKeyPressed(h, code);
        return false;
    }

    private static boolean edge(KeyBinding kb, boolean downNow) {
        boolean was = PREV.getOrDefault(kb, false);
        PREV.put(kb, downNow);
        return downNow && !was;
    }

    private static String keyName(KeyBinding kb) {
        InputUtil.Key key = InputUtil.fromTranslationKey(kb.getBoundKeyTranslationKey());
        return key.getCode() == GLFW.GLFW_KEY_UNKNOWN ? "--" : kb.getBoundKeyLocalizedText().getString();
    }

    // ------------------------------------------------------------------ tick

    private static void tick(MinecraftClient client) {
        ClientPlayerEntity p = client.player;
        if (p == null) {
            laserHeld = false;
            return;
        }
        boolean blocked = client.currentScreen != null;
        Gear g = heldGear(p);

        // Keys used by the held gear's skills override ability keys while it is held.
        Set<String> gearKeys = new HashSet<>();
        if (g != null) {
            for (int i = 0; i < g.skills.length && i < GEAR_KEYS.length; i++) {
                gearKeys.add(GEAR_KEYS[i].getBoundKeyTranslationKey());
            }
        }

        for (int i = 0; i < GEAR_KEYS.length; i++) {
            boolean d = !blocked && down(client, GEAR_KEYS[i]);
            if (edge(GEAR_KEYS[i], d) && g != null && i < g.skills.length) send("gear:" + (i + 1));
        }

        boolean laserWanted = false;
        for (Map.Entry<Ability, KeyBinding> en : KEYS.entrySet()) {
            Ability a = en.getKey();
            KeyBinding kb = en.getValue();
            boolean d = !blocked && down(client, kb);
            boolean pressed = edge(kb, d);
            boolean overridden = g != null && gearKeys.contains(kb.getBoundKeyTranslationKey());
            boolean has = owned.contains(a.id);
            if (!has || overridden) continue;
            if (a.hold) {
                if (d) laserWanted = true;
            } else if (pressed) {
                send("use:" + a.id);
            }
        }
        if (laserWanted != laserHeld) {
            laserHeld = laserWanted;
            send(laserWanted ? "laser_start" : "laser_stop");
        }

        // Superman-style flight: while flying and holding forward, travel where you look.
        if (owned.contains(Ability.FLIGHT.id) && p.getAbilities().flying && !blocked
                && client.options.forwardKey.isPressed()) {
            Vec3d look = p.getRotationVec(1.0F);
            double speed = client.options.sprintKey.isPressed() ? 2.4 : 1.0;
            p.setVelocity(look.x * speed, look.y * speed / 0.6, look.z * speed);
        }
    }

    // ------------------------------------------------------------------ HUD

    private static void drawHud(net.minecraft.client.gui.DrawContext ctx) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.player == null || !showHud || mc.options.hudHidden) return;
        if (laserHeld) ctx.fill(0, 0, ctx.getScaledWindowWidth(), ctx.getScaledWindowHeight(), 0x22FF0000);

        int y = 6;
        for (Ability a : Ability.values()) {
            if (!owned.contains(a.id)) continue;
            KeyBinding kb = KEYS.get(a);
            String line = (kb == null ? "   " : "[" + keyName(kb) + "] ") + a.label;
            ctx.drawTextWithShadow(mc.textRenderer, line, 6, y, 0xFFFF5555);
            y += 10;
        }
        Gear g = heldGear(mc.player);
        if (g != null) {
            int x = ctx.getScaledWindowWidth() - 150;
            int gy = 6;
            ctx.drawTextWithShadow(mc.textRenderer, g.title, x, gy, 0xFFFFD755);
            gy += 11;
            for (int i = 0; i < g.skills.length && i < GEAR_KEYS.length; i++) {
                ctx.drawTextWithShadow(mc.textRenderer, "[" + keyName(GEAR_KEYS[i]) + "] " + g.skills[i], x, gy, 0xFFFFFFFF);
                gy += 10;
            }
        }
    }
}
