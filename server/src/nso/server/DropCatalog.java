package nso.server;

import nso.protocol.JsonUtil;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Loads configurable monster drop tables from data/rules/drops.json and resolves tiered drop rolls.
 */
public final class DropCatalog {

    public static final long DEFAULT_DROP_TTL_MS = 60_000L;

    public static final class DropTier {
        public final int dropChancePct;
        public final int minDrops;
        public final int maxDrops;
        public final int yenChancePct;
        public final int potionChancePct;
        public final int stoneChancePct;
        public final int equipChancePct;
        public final int bookChancePct;
        public final int minStoneTier;
        public final int maxStoneTier;
        public final int maxPreUpgrade;

        public DropTier(
                int minDrops, int maxDrops, int yenChancePct, int potionChancePct,
                int stoneChancePct, int equipChancePct, int bookChancePct,
                int minStoneTier, int maxStoneTier, int maxPreUpgrade
        ) {
            this(100, minDrops, maxDrops, yenChancePct, potionChancePct,
                    stoneChancePct, equipChancePct, bookChancePct,
                    minStoneTier, maxStoneTier, maxPreUpgrade);
        }

        public DropTier(
                int dropChancePct, int minDrops, int maxDrops, int yenChancePct, int potionChancePct,
                int stoneChancePct, int equipChancePct, int bookChancePct,
                int minStoneTier, int maxStoneTier, int maxPreUpgrade
        ) {
            this.dropChancePct = Math.max(0, Math.min(100, dropChancePct));
            this.minDrops = Math.max(1, minDrops);
            this.maxDrops = Math.max(this.minDrops, maxDrops);
            this.yenChancePct = Math.max(0, yenChancePct);
            this.potionChancePct = Math.max(0, potionChancePct);
            this.stoneChancePct = Math.max(0, stoneChancePct);
            this.equipChancePct = Math.max(0, equipChancePct);
            this.bookChancePct = Math.max(0, bookChancePct);
            this.minStoneTier = Math.max(0, Math.min(11, minStoneTier));
            this.maxStoneTier = Math.max(this.minStoneTier, Math.min(11, maxStoneTier));
            this.maxPreUpgrade = Math.max(0, Math.min(16, maxPreUpgrade));
        }

        public Map<String, Object> toMap() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("dropChancePct", dropChancePct);
            m.put("minDrops", minDrops);
            m.put("maxDrops", maxDrops);
            m.put("yenChancePct", yenChancePct);
            m.put("potionChancePct", potionChancePct);
            m.put("stoneChancePct", stoneChancePct);
            m.put("equipChancePct", equipChancePct);
            m.put("bookChancePct", bookChancePct);
            m.put("minStoneTier", minStoneTier);
            m.put("maxStoneTier", maxStoneTier);
            m.put("maxPreUpgrade", maxPreUpgrade);
            return m;
        }

        public static DropTier fromMap(Map<String, Object> m, DropTier fallback) {
            if (m == null) {
                return fallback;
            }
            return new DropTier(
                    num(m.get("dropChancePct"), fallback.dropChancePct),
                    num(m.get("minDrops"), fallback.minDrops),
                    num(m.get("maxDrops"), fallback.maxDrops),
                    num(m.get("yenChancePct"), fallback.yenChancePct),
                    num(m.get("potionChancePct"), fallback.potionChancePct),
                    num(m.get("stoneChancePct"), fallback.stoneChancePct),
                    num(m.get("equipChancePct"), fallback.equipChancePct),
                    num(m.get("bookChancePct"), fallback.bookChancePct),
                    num(m.get("minStoneTier"), fallback.minStoneTier),
                    num(m.get("maxStoneTier"), fallback.maxStoneTier),
                    num(m.get("maxPreUpgrade"), fallback.maxPreUpgrade)
            );
        }

        private static int num(Object v, int def) {
            return v instanceof Number n ? n.intValue() : def;
        }
    }

    public static final class DropCandidate {
        public final int templateId;
        public final byte upgrade;
        public final int yenAmount;

        public DropCandidate(int templateId, byte upgrade, int yenAmount) {
            this.templateId = templateId;
            this.upgrade = upgrade;
            this.yenAmount = yenAmount;
        }
    }

    private long dropTtlMs = DEFAULT_DROP_TTL_MS;
    private final Map<String, DropTier> tiers = new LinkedHashMap<>();

    public DropCatalog(Path rulesDir) throws IOException {
        initDefaultTiers();
        if (rulesDir != null) {
            loadOrBuild(rulesDir.resolve("drops.json"));
        }
    }

    private void initDefaultTiers() {
        tiers.put("normal", new DropTier(25, 1, 1, 40, 37, 18, 5, 0, 0, 4, 0));
        tiers.put("elite", new DropTier(100, 2, 3, 22, 18, 25, 28, 7, 2, 6, 1));
        tiers.put("chief", new DropTier(100, 2, 4, 13, 12, 25, 35, 15, 3, 7, 3));
        tiers.put("boss", new DropTier(100, 3, 4, 8, 8, 20, 45, 19, 4, 8, 3));
    }

    @SuppressWarnings("unchecked")
    private void loadOrBuild(Path dropsFile) throws IOException {
        if (!Files.exists(dropsFile)) {
            Map<String, Object> root = new LinkedHashMap<>();
            root.put("dropTtlMs", dropTtlMs);
            for (Map.Entry<String, DropTier> e : tiers.entrySet()) {
                root.put(e.getKey(), e.getValue().toMap());
            }
            Files.writeString(dropsFile, JsonUtil.stringify(root));
            return;
        }
        Map<String, Object> root = JsonUtil.parseObject(Files.readString(dropsFile));
        if (root.get("dropTtlMs") instanceof Number n) {
            dropTtlMs = Math.max(5_000L, n.longValue());
        }
        for (String key : List.of("normal", "elite", "chief", "boss")) {
            if (root.get(key) instanceof Map<?, ?> sub) {
                tiers.put(key, DropTier.fromMap((Map<String, Object>) sub, tiers.get(key)));
            }
        }
    }

    public long dropTtlMs() {
        return dropTtlMs;
    }

    public DropTier tierForMob(ZoneInstance.MobState mob) {
        if (mob == null) {
            return tiers.get("normal");
        }
        if (mob.isBoss || mob.levelBoss >= 3) {
            return tiers.get("boss");
        }
        if (mob.levelBoss == 2) {
            return tiers.get("chief");
        }
        if (mob.levelBoss == 1) {
            return tiers.get("elite");
        }
        return tiers.get("normal");
    }

    /**
     * Rolls 1..4 ground drops for a defeated mob scaled by dropMultiplier and Monster Rank.
     */
    public List<DropCandidate> rollDrops(ZoneInstance.MobState mob, double dropMultiplier, ItemCatalog items) {
        DropTier tier = tierForMob(mob);
        ThreadLocalRandom rng = ThreadLocalRandom.current();
        if (tier.dropChancePct < 100) {
            double effectiveChance = Math.min(1.0, (tier.dropChancePct / 100.0) * Math.max(0.1, dropMultiplier));
            if (rng.nextDouble() > effectiveChance) {
                return List.of();
            }
        }
        int count = tier.minDrops == tier.maxDrops
                ? tier.minDrops
                : rng.nextInt(tier.minDrops, tier.maxDrops + 1);
        List<DropCandidate> result = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            result.add(rollSingleDrop(mob, tier, dropMultiplier, items, rng));
        }
        return result;
    }

    private DropCandidate rollSingleDrop(
            ZoneInstance.MobState mob, DropTier tier, double dropMultiplier,
            ItemCatalog items, ThreadLocalRandom rng
    ) {
        int totalWeight = tier.yenChancePct + tier.potionChancePct + tier.stoneChancePct
                + tier.equipChancePct + tier.bookChancePct;
        if (totalWeight <= 0) {
            totalWeight = 100;
        }
        int roll = rng.nextInt(totalWeight);
        int cursor = tier.yenChancePct;
        if (roll < cursor) {
            long baseYen = (15L + mob.level * 12L) * Math.max(1, mob.getRankExpMultiplier() / 2);
            int yen = (int) Math.max(10L, Math.round(baseYen * Math.max(0.1, dropMultiplier)));
            return new DropCandidate(12, (byte) 0, yen);
        }
        cursor += tier.potionChancePct;
        if (roll < cursor) {
            return new DropCandidate(pickPotionId(mob.level, rng.nextBoolean()), (byte) 0, 0);
        }
        cursor += tier.stoneChancePct;
        if (roll < cursor) {
            return new DropCandidate(pickStoneId(mob.level, tier, rng), (byte) 0, 0);
        }
        cursor += tier.equipChancePct;
        if (roll < cursor) {
            DropCandidate eq = pickEquipment(mob.level, tier, items, rng);
            if (eq != null) {
                return eq;
            }
            return new DropCandidate(pickStoneId(mob.level, tier, rng), (byte) 0, 0);
        }
        DropCandidate book = pickHighSkillBook(mob.level, items, rng);
        if (book != null) {
            return book;
        }
        DropCandidate eq = pickEquipment(mob.level, tier, items, rng);
        return eq != null ? eq : new DropCandidate(pickStoneId(mob.level, tier, rng), (byte) 0, 0);
    }

    private static int pickPotionId(int mobLevel, boolean hp) {
        int tier;
        if (mobLevel < 15) {
            tier = 0;
        } else if (mobLevel < 30) {
            tier = 1;
        } else if (mobLevel < 50) {
            tier = 2;
        } else if (mobLevel < 70) {
            tier = 3;
        } else {
            tier = 4;
        }
        return (hp ? 13 : 18) + tier;
    }

    private static int pickStoneId(int mobLevel, DropTier tier, ThreadLocalRandom rng) {
        int levelCap;
        if (mobLevel < 10) {
            levelCap = 1; // Da 1..2
        } else if (mobLevel < 20) {
            levelCap = 2; // Da 1..3
        } else if (mobLevel < 40) {
            levelCap = 3; // Da 2..4
        } else {
            levelCap = Math.min(tier.maxStoneTier, 4 + (mobLevel - 40) / 15);
        }
        int minTier = Math.min(levelCap, Math.max(tier.minStoneTier, mobLevel / 20));
        int maxTier = Math.max(minTier, Math.min(tier.maxStoneTier, levelCap));
        return minTier == maxTier ? minTier : rng.nextInt(minTier, maxTier + 1);
    }

    private static DropCandidate pickEquipment(
            int mobLevel, DropTier tier, ItemCatalog items, ThreadLocalRandom rng
    ) {
        if (items == null) {
            return null;
        }
        int minLvl = Math.max(1, mobLevel - 10);
        int maxLvl = Math.max(10, mobLevel + 5);
        List<ItemCatalog.ItemTemplate> pool = new ArrayList<>();
        for (ItemCatalog.ItemTemplate tpl : items.allTemplates()) {
            if (tpl.isStandardDropEquipment() && tpl.level >= minLvl && tpl.level <= maxLvl) {
                pool.add(tpl);
            }
        }
        if (pool.isEmpty()) {
            for (ItemCatalog.ItemTemplate tpl : items.allTemplates()) {
                if (tpl.isStandardDropEquipment() && tpl.level <= mobLevel + 10) {
                    pool.add(tpl);
                }
            }
        }
        if (pool.isEmpty()) {
            return null;
        }
        ItemCatalog.ItemTemplate picked = pool.get(rng.nextInt(pool.size()));
        byte upgrade = 0;
        if (tier.maxPreUpgrade > 0) {
            upgrade = (byte) (tier.maxPreUpgrade == 1
                    ? (rng.nextInt(100) < 60 ? 1 : 0)
                    : rng.nextInt(1, tier.maxPreUpgrade + 1));
        }
        return new DropCandidate(picked.id, upgrade, 0);
    }

    private static DropCandidate pickHighSkillBook(int mobLevel, ItemCatalog items, ThreadLocalRandom rng) {
        if (items == null || mobLevel < 35) {
            return null;
        }
        int maxBookLvl = Math.min(100, mobLevel + 25);
        List<ItemCatalog.ItemTemplate> pool = new ArrayList<>();
        for (ItemCatalog.ItemTemplate tpl : items.allTemplates()) {
            if (tpl.type == 27 && tpl.level >= 60 && tpl.level <= maxBookLvl
                    && tpl.name != null && tpl.name.toLowerCase().contains("sách võ công")) {
                pool.add(tpl);
            }
        }
        if (pool.isEmpty()) {
            return null;
        }
        ItemCatalog.ItemTemplate picked = pool.get(rng.nextInt(pool.size()));
        return new DropCandidate(picked.id, (byte) 0, 0);
    }
}
