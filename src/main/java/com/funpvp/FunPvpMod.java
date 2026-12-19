package com.funpvp;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;

public class FunPvpMod implements ModInitializer {
    public static final String MOD_ID = "funpvp";

    @Override
    public void onInitialize() {
        PayloadTypeRegistry.playC2S().register(AbilityPayload.ID, AbilityPayload.CODEC);
        PayloadTypeRegistry.playS2C().register(StatePayload.ID, StatePayload.CODEC);

        ServerPlayNetworking.registerGlobalReceiver(AbilityPayload.ID,
                (payload, context) -> PowerManager.handle(context.player(), payload.action()));

        ServerTickEvents.END_SERVER_TICK.register(PowerManager::tick);
        ServerLivingEntityEvents.ALLOW_DAMAGE.register(PowerManager::allowDamage);
        ServerLivingEntityEvents.AFTER_DAMAGE.register(PowerManager::afterDamage);
        ServerLivingEntityEvents.AFTER_DEATH.register(PowerManager::afterDeath);

        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> PowerManager.sync(handler.player));
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> PowerManager.stopHeld(handler.player.getUuid()));
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
            PowerManager.reset();
            Blood.reset();
        });
    }
}
