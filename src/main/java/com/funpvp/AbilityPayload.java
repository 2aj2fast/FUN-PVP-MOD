package com.funpvp;

import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.codec.PacketCodecs;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.Identifier;

/** Client -> server: "laser_start", "laser_stop", "flight", "dash", "clap", "smite", "senses", "grant:<x>". */
public record AbilityPayload(String action) implements CustomPayload {
    public static final CustomPayload.Id<AbilityPayload> ID =
            new CustomPayload.Id<>(Identifier.of(FunPvpMod.MOD_ID, "ability"));
    public static final PacketCodec<RegistryByteBuf, AbilityPayload> CODEC =
            PacketCodec.tuple(PacketCodecs.STRING, AbilityPayload::action, AbilityPayload::new);

    @Override
    public CustomPayload.Id<? extends CustomPayload> getId() {
        return ID;
    }
}
