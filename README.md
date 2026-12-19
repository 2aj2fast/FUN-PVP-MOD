# Fun PvP Mod (Fabric, Minecraft 1.21.1)

## Building with GitHub
1. Make a new GitHub repo and push everything in this folder to it (the `.github/workflows/build.yml` file must be included).
2. Open the repo's **Actions** tab -> the **build** run -> **Artifacts** -> download `fun-pvp-mod`.
3. Unzip it, drop the jar (`fun-pvp-mod-1.0.0.jar`) into `.minecraft/mods` together with **Fabric API for 1.21.1**.

## Using it
Open a world, type the secret command in chat: `/godcomplex`
(it isn't a real server command, so it never shows in the command list/tab-complete).

- `/godcomplex` - all powers, until you die
- `/godcomplex <laser|flight|dash|clap|senses|smite|body>` - just one power
- `/godcomplex off` - give them up
- `/godcomplex clean` - delete all blood splatter and scorch marks

Default keys (rebind in Controls -> "Fun PvP Mod"): R laser (hold), G flight, V dash, Z thunderclap, B lightning, H super senses.

Your friend does NOT need the mod: everything visual is vanilla particles + display entities.
Change the command word in `Powers.java` (`SECRET_COMMAND`).
