package nso.server;

import nso.protocol.Packet;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Live per-session instance of a game zone with mob HP, respawn timers, and portal lookup.
 */
public final class ZoneInstance {

    public final int mapId;
    public final String mapName;
    public final byte tileId;
    public final byte bgId;
    public final byte typeMap;
    public final byte zoneId;
    public final int spawnX;
    public final int spawnY;
    public final List<PortalDef> portals = new ArrayList<>();
    public final List<MobState> mobs = new ArrayList<>();
    public final List<BuoyDef> buoys = new ArrayList<>();
    public final List<NpcDef> npcs = new ArrayList<>();
    public final Map<Integer, DropItem> drops = new java.util.LinkedHashMap<>();
    private int nextItemMapId = 1;
    public final String bgItemName;
    public final List<int[]> stands = new ArrayList<>();
    public boolean isCaveMode = false;
    public int caveLevel = 0;
    public boolean caveCleared = false;
    public BotState arenaBot = null;

    public static final class BotState {
        public int charId = 9001;
        public String name = "Bóng Ma Ninja";
        public int level = 20;
        public byte nClass = 1;
        public int hp = 1500;
        public int maxHp = 1500;
        public short head = 27;
        public short body = -1;
        public short leg = -1;
        public short weapon = 9;
        public int x = 350;
        public int y = 240;
        public long lastActionMs = 0L;
        public boolean alive = true;
    }

    public static final class DropItem {
        public final int itemMapId;
        public final int templateId;
        public final int x;
        public final int y;
        public final int yenAmount;
        public final byte upgrade;
        public final long droppedAtMs;

        public DropItem(int itemMapId, int templateId, int x, int y, int yenAmount) {
            this(itemMapId, templateId, x, y, yenAmount, (byte) 0, System.currentTimeMillis());
        }

        public DropItem(
                int itemMapId, int templateId, int x, int y, int yenAmount,
                byte upgrade, long droppedAtMs
        ) {
            this.itemMapId = itemMapId;
            this.templateId = templateId;
            this.x = x;
            this.y = y;
            this.yenAmount = yenAmount;
            this.upgrade = upgrade;
            this.droppedAtMs = droppedAtMs;
        }
    }

    public static final class PortalDef {
        public int minX, minY, maxX, maxY;
        public int targetMapId, targetX, targetY;
    }

    public static final class MobState {
        public int mobId;
        public boolean isDisable, isDontMove, isFire, isIce, isWind;
        public byte sys;
        public short templateId;
        public int hp;
        public int level;
        public int maxHp;
        public int baseMaxHp;
        public int x, y;
        public byte status;
        public byte levelBoss;
        public byte baseLevelBoss;
        public boolean isBoss;
        public long respawnAtMs;
        public long lastCounterAttackMs;
        public long statusUntilMs;
        public long burnUntilMs;
        public int burnDmgPerSec;
        public long lastBurnTickMs;

        public int getRankExpMultiplier() {
            if (isBoss || levelBoss >= 2) {
                return 10;
            }
            if (levelBoss == 1) {
                return 4;
            }
            return 1;
        }

        public double getRankDamageMultiplier() {
            if (isBoss || levelBoss >= 3) {
                return 2.5;
            }
            if (levelBoss == 2) {
                return 2.0;
            }
            if (levelBoss == 1) {
                return 1.5;
            }
            return 1.0;
        }

        public int getRankDodgeBonus() {
            if (isBoss || levelBoss >= 3) {
                return 18;
            }
            if (levelBoss == 2) {
                return 12;
            }
            if (levelBoss == 1) {
                return 6;
            }
            return 0;
        }

        public double getRankCcDurationFactor() {
            if (isBoss || levelBoss >= 3) {
                return 0.40;
            }
            if (levelBoss == 2) {
                return 0.55;
            }
            if (levelBoss == 1) {
                return 0.75;
            }
            return 1.0;
        }

        public void clearStatusEffects() {
            isDisable = false;
            isDontMove = false;
            isFire = false;
            isIce = false;
            isWind = false;
            statusUntilMs = 0L;
            burnUntilMs = 0L;
            burnDmgPerSec = 0;
            lastBurnTickMs = 0L;
        }
    }

    public static final class BuoyDef {
        public String name;
        public int x, y;
    }

    public static final class NpcDef {
        public byte status;
        public int x, y;
        public byte templateId;
    }

    @SuppressWarnings("unchecked")
    public static ZoneInstance fromMap(Map<String, Object> m) {
        int mapId = num(m.get("mapId"), 1);
        String mapName = String.valueOf(m.getOrDefault("mapName", "Map " + mapId));
        byte tileId = (byte) num(m.get("tileId"), mapId);
        byte bgId = (byte) num(m.get("bgId"), 0);
        byte typeMap = (byte) num(m.get("typeMap"), 0);
        byte zoneId = (byte) num(m.get("zoneId"), 0);
        int spawnX = num(m.get("spawnX"), 200);
        int spawnY = num(m.get("spawnY"), 240);
        String bgItem = String.valueOf(m.getOrDefault("bgItemName", ""));

        ZoneInstance z = new ZoneInstance(mapId, mapName, tileId, bgId, typeMap, zoneId, spawnX, spawnY, bgItem);

        for (Map<String, Object> wp : listOfMaps(m.get("portals"))) {
            PortalDef p = new PortalDef();
            p.minX = num(wp.get("minX"), 0);
            p.minY = num(wp.get("minY"), 0);
            p.maxX = num(wp.get("maxX"), 0);
            p.maxY = num(wp.get("maxY"), 0);
            p.targetMapId = num(wp.get("targetMapId"), -1);
            p.targetX = num(wp.get("targetX"), -1);
            p.targetY = num(wp.get("targetY"), -1);
            z.portals.add(p);
        }

        for (Map<String, Object> mb : listOfMaps(m.get("mobs"))) {
            MobState ms = new MobState();
            ms.mobId = num(mb.get("mobId"), z.mobs.size());
            ms.isDisable = bool(mb.get("isDisable"));
            ms.isDontMove = bool(mb.get("isDontMove"));
            ms.isFire = bool(mb.get("isFire"));
            ms.isIce = bool(mb.get("isIce"));
            ms.isWind = bool(mb.get("isWind"));
            ms.sys = (byte) num(mb.get("sys"), 0);
            ms.templateId = (short) num(mb.get("templateId"), 0);
            ms.maxHp = Math.max(1, num(mb.get("maxHp"), 100));
            ms.baseMaxHp = ms.maxHp;
            ms.hp = ms.templateId == 0 ? ms.maxHp : Math.max(1, num(mb.get("hp"), ms.maxHp));
            ms.level = Math.max(1, num(mb.get("level"), 1));
            ms.x = num(mb.get("x"), 200);
            ms.y = num(mb.get("y"), 240);
            ms.status = (byte) num(mb.get("status"), 5);
            ms.levelBoss = (byte) num(mb.get("levelBoss"), 0);
            ms.baseLevelBoss = ms.levelBoss;
            ms.isBoss = bool(mb.get("isBoss"));
            z.mobs.add(ms);
        }

        for (Map<String, Object> b : listOfMaps(m.get("buoys"))) {
            BuoyDef bd = new BuoyDef();
            bd.name = String.valueOf(b.getOrDefault("name", ""));
            bd.x = num(b.get("x"), 0);
            bd.y = num(b.get("y"), 0);
            z.buoys.add(bd);
        }

        for (Map<String, Object> n : listOfMaps(m.get("npcs"))) {
            NpcDef nd = new NpcDef();
            nd.status = (byte) num(n.get("status"), 1);
            nd.x = num(n.get("x"), 0);
            nd.y = num(n.get("y"), 0);
            nd.templateId = (byte) num(n.get("templateId"), 0);
            z.npcs.add(nd);
        }

        for (Map<String, Object> st : listOfMaps(m.get("stands"))) {
            z.stands.add(new int[]{num(st.get("x"), 0), num(st.get("y"), 0)});
        }

        return z;
    }

    private ZoneInstance(
            int mapId, String mapName, byte tileId, byte bgId, byte typeMap, byte zoneId,
            int spawnX, int spawnY, String bgItemName
    ) {
        this.mapId = mapId;
        this.mapName = mapName;
        this.tileId = tileId;
        this.bgId = bgId;
        this.typeMap = typeMap;
        this.zoneId = zoneId;
        this.spawnX = spawnX;
        this.spawnY = spawnY;
        this.bgItemName = bgItemName;
    }

    public Packet toMapInfoPacket(int playerX, int playerY) throws IOException {
        Packet.Builder b = Packet.builder(-18)
                .writeByte(mapId)
                .writeByte(tileId)
                .writeByte(bgId)
                .writeByte(typeMap)
                .writeUTF(mapName)
                .writeByte(zoneId)
                .writeShort(playerX)
                .writeShort(playerY);

        b.writeByte(portals.size());
        for (PortalDef p : portals) {
            b.writeShort(p.minX).writeShort(p.minY).writeShort(p.maxX).writeShort(p.maxY);
        }

        b.writeByte(mobs.size());
        for (MobState mob : mobs) {
            b.writeBoolean(mob.isDisable)
             .writeBoolean(mob.isDontMove)
             .writeBoolean(mob.isFire)
             .writeBoolean(mob.isIce)
             .writeBoolean(mob.isWind)
             .writeShort(mob.templateId)
             .writeByte(mob.sys)
             .writeInt(mob.hp)
             .writeByte(mob.level)
             .writeInt(mob.maxHp)
             .writeShort(mob.x)
             .writeShort(mob.y)
             .writeByte(mob.status)
             .writeByte(mob.levelBoss)
             .writeBoolean(mob.isBoss);
        }

        b.writeByte(buoys.size());
        for (BuoyDef bd : buoys) {
            b.writeUTF(bd.name).writeShort(bd.x).writeShort(bd.y);
        }

        b.writeByte(npcs.size());
        for (NpcDef n : npcs) {
            b.writeByte(n.status).writeShort(n.x).writeShort(n.y).writeByte(n.templateId);
        }

        b.writeByte(drops.size());
        for (DropItem d : drops.values()) {
            b.writeShort(d.itemMapId).writeShort(d.templateId).writeShort(d.x).writeShort(d.y);
        }

        if (!bgItemName.isEmpty() || !stands.isEmpty()) {
            b.writeUTF(bgItemName);
            b.writeByte(stands.size());
            for (int[] st : stands) {
                b.writeByte(st[0]).writeByte(st[1]);
            }
        }
        return b.build();
    }

    public PortalDef findPortalNear(int px, int py) {
        PortalDef best = null;
        int bestDist = Integer.MAX_VALUE;
        for (PortalDef p : portals) {
            int cx = (p.minX + p.maxX) / 2;
            int cy = (p.minY + p.maxY) / 2;
            int dist = Math.abs(px - cx) + Math.abs(py - cy);
            if (px >= p.minX - 96 && px <= p.maxX + 96 && py >= p.minY - 96 && py <= p.maxY + 96) {
                if (dist < bestDist) {
                    bestDist = dist;
                    best = p;
                }
            }
        }
        return best;
    }

    public MobState findMob(int mobId) {
        for (MobState m : mobs) {
            if (m.mobId == mobId) {
                return m;
            }
        }
        return null;
    }

    public DropItem spawnDropOnKill(MobState mob, double dropMultiplier) {
        return spawnDropsOnKill(mob, dropMultiplier, null, null, System.currentTimeMillis()).get(0);
    }

    public List<DropItem> spawnDropsOnKill(
            MobState mob, double dropMultiplier,
            DropCatalog dropCatalog, ItemCatalog itemCatalog, long nowMs
    ) {
        List<DropCatalog.DropCandidate> candidates = dropCatalog != null
                ? dropCatalog.rollDrops(mob, dropMultiplier, itemCatalog)
                : List.of(fallbackDrop(mob, dropMultiplier));
        List<DropItem> spawned = new ArrayList<>(candidates.size());
        int count = candidates.size();
        for (int i = 0; i < count; i++) {
            DropCatalog.DropCandidate c = candidates.get(i);
            int id = allocateItemMapId();
            int offsetX = count <= 1 ? 0 : (i - count / 2) * 18;
            DropItem drop = new DropItem(
                    id, c.templateId, Math.max(24, mob.x + offsetX), mob.y,
                    c.yenAmount, c.upgrade, nowMs
            );
            drops.put(id, drop);
            spawned.add(drop);
        }
        return spawned;
    }

    private DropCatalog.DropCandidate fallbackDrop(MobState mob, double dropMultiplier) {
        int roll = java.util.concurrent.ThreadLocalRandom.current().nextInt(100);
        if (roll < 45) {
            int yen = (int) Math.max(10L, Math.round((15 + mob.level * 12) * dropMultiplier));
            return new DropCatalog.DropCandidate(12, (byte) 0, yen);
        } else if (roll < 70) {
            return new DropCatalog.DropCandidate(mob.level >= 15 ? 14 : 13, (byte) 0, 0);
        } else if (roll < 85) {
            return new DropCatalog.DropCandidate(mob.level >= 15 ? 19 : 18, (byte) 0, 0);
        }
        int stoneId = mob.level >= 30 ? 2 : (mob.level >= 15 ? 1 : 0);
        return new DropCatalog.DropCandidate(stoneId, (byte) 0, 0);
    }

    private int allocateItemMapId() {
        int id = nextItemMapId++;
        if (nextItemMapId > 30000) {
            nextItemMapId = 1;
        }
        return id;
    }

    public List<Integer> collectExpiredDrops(long nowMs, long ttlMs) {
        List<Integer> expired = new ArrayList<>();
        var it = drops.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<Integer, DropItem> e = it.next();
            if (nowMs - e.getValue().droppedAtMs >= ttlMs) {
                expired.add(e.getKey());
                it.remove();
            }
        }
        return expired;
    }

    public DropItem pickUpDrop(int itemMapId) {
        return drops.remove(itemMapId);
    }

    public List<Packet> collectRespawns(long nowMs) throws IOException {
        return collectRespawns(nowMs, true);
    }

    public List<Packet> collectRespawns(long nowMs, boolean rollEliteRank) throws IOException {
        List<Packet> packets = new ArrayList<>();
        if (isCaveMode) {
            return packets;
        }
        for (MobState m : mobs) {
            if (m.hp <= 0 && m.respawnAtMs > 0 && nowMs >= m.respawnAtMs) {
                m.clearStatusEffects();
                if (m.baseMaxHp <= 0) {
                    m.baseMaxHp = m.maxHp;
                }
                if (rollEliteRank && m.templateId != 0 && m.baseLevelBoss == 0 && !m.isBoss && m.level >= 5) {
                    double roll = java.util.concurrent.ThreadLocalRandom.current().nextDouble(100.0);
                    if (roll < 1.5) {
                        m.levelBoss = 2;
                        m.maxHp = Math.max(m.baseMaxHp, m.baseMaxHp * 15);
                    } else if (roll < 6.5) {
                        m.levelBoss = 1;
                        m.maxHp = Math.max(m.baseMaxHp, m.baseMaxHp * 5);
                    } else {
                        m.levelBoss = m.baseLevelBoss;
                        m.maxHp = m.baseMaxHp;
                    }
                } else {
                    m.levelBoss = m.baseLevelBoss;
                    m.maxHp = m.baseMaxHp;
                }
                m.hp = m.maxHp;
                m.status = 5;
                m.respawnAtMs = 0;
                packets.add(Packet.builder(-5)
                        .writeByte(m.mobId)
                        .writeByte(m.sys)
                        .writeByte(m.levelBoss)
                        .writeInt(m.hp)
                        .build());
            }
        }
        return packets;
    }

    public boolean allMobsDefeated() {
        for (MobState m : mobs) {
            if (m.hp > 0) {
                return false;
            }
        }
        return !mobs.isEmpty();
    }

    public void configureSoloCave(int caveLevel) {
        this.isCaveMode = true;
        this.caveLevel = caveLevel;
        this.caveCleared = false;
        if (mobs.isEmpty()) {
            MobState guard = new MobState();
            guard.mobId = 0;
            guard.sys = 1;
            guard.templateId = (short) Math.min(25, Math.max(5, caveLevel / 3));
            guard.level = caveLevel;
            guard.maxHp = Math.max(800, caveLevel * 120);
            guard.hp = guard.maxHp;
            guard.x = Math.max(120, spawnX + 80);
            guard.y = spawnY;
            guard.status = 5;
            guard.levelBoss = 3;
            guard.isBoss = true;
            mobs.add(guard);
            return;
        }
        for (int i = 0; i < mobs.size(); i++) {
            MobState m = mobs.get(i);
            boolean boss = (i == mobs.size() - 1);
            m.level = boss ? caveLevel + 3 : caveLevel;
            m.maxHp = boss ? Math.max(1500, caveLevel * 180) : Math.max(400, caveLevel * 70);
            m.hp = m.maxHp;
            m.status = 5;
            m.levelBoss = (byte) (boss ? 3 : 1);
            m.isBoss = boss;
        }
    }

    public MobState spawnWorldBoss(int targetLevel, int px, int py) {
        int nextId = 0;
        for (MobState m : mobs) {
            nextId = Math.max(nextId, m.mobId + 1);
        }
        MobState boss = new MobState();
        boss.mobId = Math.min(250, nextId);
        boss.sys = 2;
        boss.templateId = (short) Math.min(35, Math.max(8, targetLevel / 2 + 5));
        boss.level = Math.max(10, targetLevel + 5);
        boss.maxHp = Math.max(3000, boss.level * 300);
        boss.hp = boss.maxHp;
        boss.x = px + 48;
        boss.y = py;
        boss.status = 5;
        boss.levelBoss = 3;
        boss.isBoss = true;
        mobs.add(boss);
        return boss;
    }

    public BotState spawnArenaBot(int playerLevel, int px, int py) {
        BotState bot = new BotState();
        bot.level = Math.max(10, playerLevel);
        bot.nClass = (byte) (1 + (playerLevel % 6));
        bot.name = switch (bot.nClass) {
            case 1 -> "Bot Kiếm Sư";
            case 2 -> "Bot Phi Tiêu";
            case 3 -> "Bot Ám Sát";
            case 4 -> "Bot Thần Tiễn";
            case 5 -> "Bot Cuồng Đao";
            default -> "Bot Phong Phiến";
        };
        bot.maxHp = 800 + bot.level * 90;
        bot.hp = bot.maxHp;
        bot.head = (short) (bot.nClass % 2 == 0 ? 2 : 27);
        bot.weapon = (short) switch (bot.nClass) {
            case 1 -> 9;
            case 2 -> 10;
            case 3 -> 11;
            case 4 -> 12;
            case 5 -> 13;
            default -> 14;
        };
        bot.x = px + 96;
        bot.y = py;
        bot.alive = true;
        bot.lastActionMs = System.currentTimeMillis();
        this.arenaBot = bot;
        return bot;
    }

    public Packet buildSpawnBotPacket() throws IOException {
        if (arenaBot == null) {
            return null;
        }
        // Matches an.a(bp, ce) for cmd = 3 (CHAR_IN_MAP)
        return Packet.builder(3)
                .writeInt(arenaBot.charId)
                .writeUTF("")          // clanName
                .writeBoolean(false)   // isInvisible
                .writeByte(3)          // typePk = 3 (attackable PvP bot)
                .writeByte(arenaBot.nClass)
                .writeByte(6)          // speed
                .writeShort(arenaBot.head)
                .writeUTF(arenaBot.name)
                .writeInt(arenaBot.hp)
                .writeInt(arenaBot.maxHp)
                .writeByte(arenaBot.level)
                .writeShort(arenaBot.weapon)
                .writeShort(arenaBot.body)
                .writeShort(arenaBot.leg)
                .writeByte(-1)         // no pet
                .writeShort(arenaBot.x)
                .writeShort(arenaBot.y)
                .writeShort(-1)        // C
                .writeShort(-1)        // D
                .writeByte(0)          // effCount = 0
                .build();
    }

    private static int num(Object v, int fallback) {
        return v instanceof Number n ? n.intValue() : fallback;
    }

    private static boolean bool(Object v) {
        return v instanceof Boolean b && b;
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> listOfMaps(Object o) {
        if (o instanceof List<?> list) {
            List<Map<String, Object>> res = new ArrayList<>(list.size());
            for (Object item : list) {
                if (item instanceof Map<?, ?> m) {
                    res.add((Map<String, Object>) m);
                }
            }
            return res;
        }
        return List.of();
    }
}
