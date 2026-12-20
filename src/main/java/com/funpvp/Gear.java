package com.funpvp;

/** Secret gear. Only obtainable with /godcomplex gear <id>. Skills are bound to the "Gear Skill" keys while held. */
public enum Gear {
    GAUNTLET("gauntlet", "Infinity Gauntlet", "minecraft:nether_star", false,
            "Power Stone", "Space Stone", "Reality Stone", "Time Stone", "Mind Stone", "Soul Stone", "SNAP"),
    MJOLNIR("mjolnir", "Mjolnir", "minecraft:mace", true,
            "Lightning Strike", "Hammer Throw", "Thunder Slam", "Storm Flight"),
    SHIELD("shield", "Vibranium Shield", "minecraft:shield", true,
            "Shield Throw", "Shield Charge", "Shield Slam"),
    SUNBLADE("sunblade", "Nichirin Blade: Hinokami Kagura", "minecraft:netherite_sword", true,
            "Dance", "Clear Blue Sky", "Raging Sun", "Sun Halo Dragon Head Dance", "Thirteenth Form"),
    ZANGETSU("zangetsu", "Zangetsu", "minecraft:netherite_axe", true,
            "Getsuga Tensho", "Bankai", "Mugetsu"),
    WADO("wado", "Santoryu Blades", "minecraft:iron_sword", true,
            "Oni Giri", "Dragon Twister", "Ashura"),
    DEATHNOTE("deathnote", "Death Note", "minecraft:book", false,
            "Write Name", "Shinigami Eyes"),
    SCORPION("scorpion", "Scorpion's Kunai", "minecraft:lead", false,
            "Get Over Here", "Hellfire", "Teleport Punch");

    public final String id;
    public final String title;
    public final String item;
    public final boolean durable;
    public final String[] skills;

    Gear(String id, String title, String item, boolean durable, String... skills) {
        this.id = id;
        this.title = title;
        this.item = item;
        this.durable = durable;
        this.skills = skills;
    }

    public static Gear byId(String id) {
        for (Gear g : values()) {
            if (g.id.equals(id)) return g;
        }
        return null;
    }
}
