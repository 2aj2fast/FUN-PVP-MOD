package com.funpvp;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.message.v1.ClientSendMessageEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.util.InputUtil;
import net.minecraft.util.math.Vec3d;
import org.lwjgl.glfw.GLFW;

import java.util.Locale;

public class FunPvpClient implements ClientModInitializer {
    /** Which powers the server says we have. */
    public static volatile int mask = 0;
    private static boolean laserHeld = false;

    private static KeyBinding KEY_LASER, KEY_FLIGHT, KEY_DASH, KEY_CLAP, KEY_SMITE, KEY_SENSES;

    private record HudEntry(int bit, String label, KeyBinding key) {}

    private static KeyBinding reg(String id, int key) {
        return KeyBindingHelper.registerKeyBinding(new KeyBinding(id, InputUtil.Type.KEYSYM, key, "category.funpvp"));
    }

    private static void send(String action) {
        if (ClientPlayNetworking.canSend(AbilityPayload.ID)) {
            ClientPlayNetworking.send(new AbilityPayload(action));
        }
    }

    @Override
    public void onInitializeClient() {
        // None of these are used by vanilla Minecraft. Rebind in Options > Controls > "Fun PvP Mod".
        KEY_LASER = reg("key.funpvp.laser", GLFW.GLFW_KEY_R);
        KEY_FLIGHT = reg("key.funpvp.flight", GLFW.GLFW_KEY_G);
        KEY_DASH = reg("key.funpvp.dash", GLFW.GLFW_KEY_V);
        KEY_CLAP = reg("key.funpvp.clap", GLFW.GLFW_KEY_Z);
        KEY_SMITE = reg("key.funpvp.smite", GLFW.GLFW_KEY_B);
        KEY_SENSES = reg("key.funpvp.senses", GLFW.GLFW_KEY_H);

        ClientPlayNetworking.registerGlobalReceiver(StatePayload.ID, (payload, context) -> mask = payload.mask());
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            mask = 0;
            laserHeld = false;
        });

        // The secret command never exists on the server, so it can't show up in the command list or tab-complete.
        // The client catches it before it is sent and turns it into a private packet instead.
        ClientSendMessageEvents.ALLOW_COMMAND.register(command -> {
            String[] parts = command.trim().split("\\s+");
            if (parts.length == 0 || !parts[0].equalsIgnoreCase(Powers.SECRET_COMMAND)) return true;
            if (!ClientPlayNetworking.canSend(AbilityPayload.ID)) return true; // server doesn't have the mod -> normal "unknown command"
            String arg = parts.length > 1 ? parts[1].toLowerCase(Locale.ROOT) : "all";
            send("grant:" + arg);
            return false;
        });

        ClientTickEvents.END_CLIENT_TICK.register(FunPvpClient::tick);
        HudRenderCallback.EVENT.register((ctx, tickCounter) -> {
            MinecraftClient mc = MinecraftClient.getInstance();
            if (mc.player == null || mask == 0 || mc.options.hudHidden) return;
            if (laserHeld) {
                ctx.fill(0, 0, ctx.getScaledWindowWidth(), ctx.getScaledWindowHeight(), 0x22FF0000);
            }
            HudEntry[] entries = {
                    new HudEntry(Powers.LASER, "Laser Eyes (hold)", KEY_LASER),
                    new HudEntry(Powers.FLIGHT, "Flight", KEY_FLIGHT),
                    new HudEntry(Powers.DASH, "Sonic Dash", KEY_DASH),
                    new HudEntry(Powers.CLAP, "Thunderclap", KEY_CLAP),
                    new HudEntry(Powers.SMITE, "Lightning Smite", KEY_SMITE),
                    new HudEntry(Powers.SENSES, "Super Senses", KEY_SENSES),
            };
            int y = 6;
            for (HudEntry en : entries) {
                if ((mask & en.bit()) == 0) continue;
                String line = "[" + en.key().getBoundKeyLocalizedText().getString() + "] " + en.label();
                ctx.drawTextWithShadow(mc.textRenderer, line, 6, y, 0xFFFF5555);
                y += 10;
            }
        });
    }

    private static void tick(MinecraftClient client) {
        ClientPlayerEntity p = client.player;
        if (p == null) {
            laserHeld = false;
            return;
        }

        while (KEY_FLIGHT.wasPressed()) if (mask != 0) send("flight");
        while (KEY_DASH.wasPressed()) if (mask != 0) send("dash");
        while (KEY_CLAP.wasPressed()) if (mask != 0) send("clap");
        while (KEY_SMITE.wasPressed()) if (mask != 0) send("smite");
        while (KEY_SENSES.wasPressed()) if (mask != 0) send("senses");

        boolean want = KEY_LASER.isPressed() && client.currentScreen == null && (mask & Powers.LASER) != 0;
        if (want != laserHeld) {
            laserHeld = want;
            send(want ? "laser_start" : "laser_stop");
        }

        // Superman-style flight: while flying and holding W, you travel the way you're looking.
        if ((mask & Powers.FLIGHT) != 0 && p.getAbilities().flying && client.currentScreen == null
                && client.options.forwardKey.isPressed()) {
            Vec3d look = p.getRotationVec(1.0F);
            double speed = client.options.sprintKey.isPressed() ? 2.4 : 1.0;
            p.setVelocity(look.x * speed, look.y * speed / 0.6, look.z * speed);
        }
    }
}
