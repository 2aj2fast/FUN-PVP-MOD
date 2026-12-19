package com.funpvp;

import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.codec.PacketCodecs;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.Identifier;

/** Server -> client: which powers this player currently has (bitmask). */
public record StatePayload(int mask) implements CustomPayload {
    public static final CustomPayload.Id<StatePayload> ID =
            new CustomPayload.Id<>(Identifier.of(FunPvpMod.MOD_ID, "state"));
    public static final PacketCodec<RegistryByteBuf, StatePayload> CODEC =
            PacketCodec.tuple(PacketCodecs.VAR_INT, StatePayload::mask, StatePayload::new);

    @Override
    public CustomPayload.Id<? extends CustomPayload> getId() {
        return ID;
    }
}
