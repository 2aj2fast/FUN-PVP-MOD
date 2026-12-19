package com.funpvp;

/** Ability bit flags + the secret command word. Change SECRET_COMMAND to whatever you like. */
public final class Powers {
    private Powers() {}

    public static final String SECRET_COMMAND = "godcomplex";

    public static final int LASER = 1;
    public static final int FLIGHT = 2;
    public static final int DASH = 4;
    public static final int CLAP = 8;
    public static final int SENSES = 16;
    public static final int SMITE = 32;
    public static final int BODY = 64; // strength, near-invulnerability, regen, projectile immunity, slam landing
    public static final int ALL = 127;

    public static final String NAMES = "laser, flight, dash, clap, senses, smite, body";

    public static int byName(String n) {
        return switch (n) {
            case "laser" -> LASER;
            case "flight" -> FLIGHT;
            case "dash" -> DASH;
            case "clap" -> CLAP;
            case "senses" -> SENSES;
            case "smite" -> SMITE;
            case "body" -> BODY;
            default -> 0;
        };
    }
}
