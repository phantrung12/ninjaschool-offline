# Ninja School Offline

A single-player offline adaptation of the J2ME Ninja School Online client (`NinjaSchool_251.jar`), preserving solo RPG gameplay while disabling or adapting multiplayer dependencies.

## Language

**J2ME Client**:
The original MIDP-2.0 `.jar` game executable running inside an emulator, minimally altered only to redirect network connections locally and isolate external hosts.
_Avoid_: Emulator, binary mod, frontend

**Offline Server**:
The local headless game engine that replaces the remote publisher backend, serves world state, resolves combat and progression, and persists **Offline Profiles**.
_Avoid_: Mock API, backend, emulator

**Offline Profile**:
A local character save tied to a player login name, storing progression, inventory, stats, and quest state without remote authentication.
_Avoid_: Account, user, save slot

**Static Catalog**:
The four versioned reference datasets (**Data**, **Map**, **Skill**, **Item**) defining sprites, zone names, NPC templates, monster templates, skills, and item templates across the game world.
_Avoid_: Metadata, asset dump, cache

**Zone Layout**:
The per-map placement of NPCs, monster spawn points, and **Portals** within a single playable zone.
_Avoid_: Map file, tilemap, scene

**Portal**:
A transition point inside a **Zone Layout** that moves a character from one zone to another.
_Avoid_: Waypoint, warp, VGo

**Safe Portal**:
A **Portal** safeguard where the **Offline Server** keeps the character in place and shows an unlock notice when the target zone has no **Zone Layout** yet.
_Avoid_: Dead warp, crash guard

**Recording Proxy**:
A passive local intermediary used during legitimate gameplay sessions to capture **Static Catalogs**, **Zone Layouts**, and NPC shop inventories for offline reuse.
_Avoid_: Scraper, bot, packet injector

**Server-Only Rule**:
Game mechanics never transmitted to the **J2ME Client**—such as damage formulas, drop tables, upgrade odds, and quest transition logic—that must be authored for the **Offline Server**.
_Avoid_: Hidden config, server secret

**Progression Config**:
A local tuning configuration controlling solo economy, **GM Command** availability, and pacing multipliers (experience, drop rates, upgrade odds, and offline gold/gem sources).
_Avoid_: Cheat table, balance hack

**GM Command**:
A local chat command handled by the **Offline Server** (such as granting XP, currency, items, or teleporting) to aid testing and solo tuning when enabled in **Progression Config**.
_Avoid_: Admin hack, debug backdoor

**Solo Core**:
The baseline offline gameplay scope covering single-player progression, monster combat, quests, NPC shops, and equipment upgrades.
_Avoid_: Phase 1, MVP

**Solo-ized Feature**:
A traditionally multiplayer activity—such as team dungeons, arena duels, or player-traded rare gear—adapted to work with solo rules or AI bots.
_Avoid_: Converted feature, Phase 2

**Online-Only Stub**:
A multiplayer action retained in the **J2ME Client** interface (such as trading, PvP, guilds, world chat, or leaderboards) that the **Offline Server** rejects cleanly with a local notice.
_Avoid_: Dead button, removed UI

**Skill Option**:
A per-level modifier inside the **Skill** **Static Catalog** defining a technique's scaling attack percentages, elemental damage, passive bonuses, support buffs, or crowd-control probabilities.
_Avoid_: Skill modifier, skill stat entry

**Elemental Affinity**:
The cyclic Fire, Ice, and Wind elemental classification shared by ninja schools and monsters that governs elemental advantage and resistance during **Solo Core** combat.
_Avoid_: Element, sys type

**Status Effect**:
A timed combat condition—such as Burn, Freeze, or Stun—or self-buff applied to a character or monster that alters damage over time, counterattack ability, or defensive stats.
_Avoid_: Debuff, effect tick

**Monster Rank**:
The tier of a monster instance within a **Zone Layout**—Normal, Elite (`Tinh Anh`), Chief (`Thủ Lĩnh`), or World Boss—that scales its vitality, counterattack damage, evasion, crowd-control resistance, experience yield, and loot table.
_Avoid_: LevelBoss, mob tier

**Drop Table**:
A **Server-Only Rule** defining overall drop probability, tiered item, currency, standard ninja equipment, and skill-book drop pools—with stone tiers capped by monster level—by **Monster Rank** and level range alongside ground item expiration.
_Avoid_: Loot script, drop list

**Quest Drop**:
A probabilistic task-item award granted when defeating a monster matching an active collection quest step.
_Avoid_: Auto quest credit

**Item Option**:
A stat modifier pair on equipment or items (such as physical attack, magic attack, vitality, resistance, or upgrade bonuses) computed by item category, level tier, and enhancement level and displayed in item tooltips.
_Avoid_: Item stat, bonus line

**Enhancement Protection**:
A safeguard mechanic for equipment upgrading where matching protection charms—or a fallback gem fee configured by **Progression Config**—prevent an item from losing enhancement levels on a failed upgrade attempt.
_Avoid_: Guard scroll, safe stone

**Food Buff**:
A long-duration periodic regeneration effect granted by consuming food items that periodically restores vitality and chakra while the character is alive, distinct from instant-recovery potions.
_Avoid_: Meal timer, heal over time

**Monster Aggro**:
Proactive combat initiation by all non-dummy monsters across every **Monster Rank** and level against nearby non-stealthed characters during world ticks.
_Avoid_: Mob pull, auto-hit
