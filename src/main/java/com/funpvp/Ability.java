package com.funpvp;

/** Every power in the mod. Players can hold at most 5 at once (see PowerManager.MAX_POWERS). */
public enum Ability {
    // ---------------- core (original set) ----------------
    LASER("laser", "Laser Eyes (hold)", Cat.CORE, true, false),
    FLIGHT("flight", "Flight", Cat.CORE),
    DASH("dash", "Sonic Dash", Cat.CORE),
    CLAP("clap", "Thunderclap", Cat.CORE),
    SMITE("smite", "Lightning Smite", Cat.CORE),
    SENSES("senses", "Super Senses", Cat.CORE),
    BODY("body", "Super Body (passive)", Cat.CORE, false, true),
    // ---------------- superheroes: The Boys / Marvel / DC / Invincible ----------------
    SPEED("speed", "Speed Force (toggle)", Cat.HERO),
    CLOAK("cloak", "Shadow Cloak (toggle)", Cat.HERO),
    THROW("throw", "Super Throw", Cat.HERO),
    NOVA("nova", "Nova Blast", Cat.HERO),
    RAGE("rage", "Berserk", Cat.HERO),
    SURGE("surge", "Storm Surge", Cat.HERO),
    FLASH("flash", "Photon Flash", Cat.HERO),
    SIZE("size", "Size Shift", Cat.HERO),
    REPULSOR("repulsor", "Repulsor Blast", Cat.HERO),
    STORM("storm", "Thunder Storm", Cat.HERO),
    LEAP("leap", "Hulk Leap", Cat.HERO),
    POUND("pound", "Ground Pound", Cat.HERO),
    BLINK("blink", "Blink Teleport", Cat.HERO),
    PUSH("push", "Force Push", Cat.HERO),
    PULL("pull", "Force Pull", Cat.HERO),
    LEVITATE("levitate", "Levitate", Cat.HERO),
    DISINTEGRATE("disintegrate", "Disintegrate", Cat.HERO),
    WEB("web", "Web Shot", Cat.HERO),
    FLAME("flame", "Flame Aura (toggle)", Cat.HERO),
    PHOENIX("phoenix", "Phoenix Rebirth (passive)", Cat.HERO, false, true),
    FREEZE("freeze", "Freeze Breath", Cat.HERO),
    LANTERN("lantern", "Power Ring Blast", Cat.HERO),
    LASSO("lasso", "Lasso Pull", Cat.HERO),
    AQUA("aqua", "Aqua Lord (toggle)", Cat.HERO),
    GRAPPLE("grapple", "Grapple Hook", Cat.HERO),
    SMOKE("smoke", "Smoke Bomb", Cat.HERO),
    TIMESLOW("timeslow", "Time Slow", Cat.HERO),
    BEATDOWN("beatdown", "Viltrumite Beatdown", Cat.HERO),
    HEAL("heal", "Heal", Cat.HERO),
    BARRIER("barrier", "Force Field", Cat.HERO),
    ORBITAL("orbital", "Orbital Strike", Cat.HERO),
    DRAIN("drain", "Life Drain", Cat.HERO),
    NIGHTMARE("nightmare", "Nightmare", Cat.HERO),
    // ---------------- anime + games ----------------
    PURPLE("purple", "Hollow Purple", Cat.ANIME),
    BLUE("blue", "Cursed Technique: Blue", Cat.ANIME),
    RED("red", "Cursed Technique: Red", Cat.ANIME),
    INFINITY("infinity", "Limitless: Infinity", Cat.ANIME),
    DOMAIN("domain", "Domain Expansion: Malevolent Shrine", Cat.ANIME),
    DISMANTLE("dismantle", "Dismantle", Cat.ANIME),
    KAMEHAMEHA("kamehameha", "Kamehameha", Cat.ANIME),
    SSJ("ssj", "Super Saiyan", Cat.ANIME),
    KAIOKEN("kaioken", "Kaioken", Cat.ANIME),
    RASENGAN("rasengan", "Rasengan", Cat.ANIME),
    CHIDORI("chidori", "Chidori", Cat.ANIME),
    AMATERASU("amaterasu", "Amaterasu", Cat.ANIME),
    SHINRA("shinra", "Shinra Tensei", Cat.ANIME),
    PISTOL("pistol", "Gomu Gomu Pistol", Cat.ANIME),
    GATLING("gatling", "Gum-Gum Gatling", Cat.ANIME),
    FIREFIST("firefist", "Fire Fist", Cat.ANIME),
    SMASH("smash", "Detroit Smash", Cat.ANIME),
    BAKUGO("bakugo", "Howitzer Impact", Cat.ANIME),
    GODSPEED("godspeed", "Thunderclap and Flash", Cat.ANIME),
    TITAN("titan", "Titan Shift", Cat.ANIME),
    HADOUKEN("hadouken", "Hadouken", Cat.ANIME),
    SHORYUKEN("shoryuken", "Shoryuken", Cat.ANIME),
    RAGINGDEMON("ragingdemon", "Raging Demon", Cat.ANIME),
    FATALITY("fatality", "Fatality", Cat.ANIME);

    public enum Cat { CORE, HERO, ANIME }

    public final String id;
    public final String label;
    public final Cat cat;
    public final boolean hold;
    public final boolean passive;

    Ability(String id, String label, Cat cat) {
        this(id, label, cat, false, false);
    }

    Ability(String id, String label, Cat cat, boolean hold, boolean passive) {
        this.id = id;
        this.label = label;
        this.cat = cat;
        this.hold = hold;
        this.passive = passive;
    }

    public static Ability byId(String id) {
        for (Ability a : values()) {
            if (a.id.equals(id)) return a;
        }
        return null;
    }
}
