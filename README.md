# Fun PvP Mod (Fabric, Minecraft 1.21.1)

## Build with GitHub
Push this whole folder (including `.github/workflows/build.yml`) to a repo. Actions -> latest run -> Artifacts -> `fun-pvp-mod`.
Put the jar + Fabric API 1.21.1 in `mods`. Only the host needs the mod; friends can join with a vanilla client.

## Secret command (never appears in the command list)
- `/godcomplex <power>`        give yourself ONE power (max 5; a 6th silently does nothing; all reset on death)
- `/godcomplex gear <gear>`    give yourself a secret gear item (cannot be obtained any other way)
- `/godcomplex list`           list power ids   (`/godcomplex list gear` lists gear ids)
- `/godcomplex off`            clear powers     `/godcomplex clean`  remove all blood/gore
- `/godcomplex hud`            show/hide the on-screen list

## Keys
Options > Controls: every power key starts UNBOUND ("Fun PvP: Abilities"). Gear skills use "Gear Skill 1-8"
(default R G V Z B H J K) and override power keys only while a gear item is in your main hand.

Change the command word in `Powers.java`. Set `ERASE_BLOCKS` to false in `Combat.java` if Hollow Purple shouldn't delete terrain.
