package nso.server;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Persistent player account profile containing up to 3 local characters.
 */
public final class OfflineProfile {

    public static final int BAG_SIZE = 30;
    public static final int EQUIP_SLOTS = 16;

    public String username;
    public List<CharacterData> characters = new ArrayList<>();

    public static final class BagItem {
        public int templateId;
        public int quantity;
        public byte upgrade;
        public boolean isLock;
        public boolean isExpires;

        public BagItem() {}

        public BagItem(int templateId, int quantity, byte upgrade, boolean isLock) {
            this.templateId = templateId;
            this.quantity = quantity;
            this.upgrade = upgrade;
            this.isLock = isLock;
        }

        public Map<String, Object> toMap() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("templateId", templateId);
            m.put("quantity", quantity);
            m.put("upgrade", (int) upgrade);
            m.put("isLock", isLock);
            m.put("isExpires", isExpires);
            return m;
        }

        public static BagItem fromMap(Map<String, Object> m) {
            BagItem b = new BagItem();
            b.templateId = ((Number) m.getOrDefault("templateId", -1)).intValue();
            b.quantity = ((Number) m.getOrDefault("quantity", 1)).intValue();
            b.upgrade = ((Number) m.getOrDefault("upgrade", 0)).byteValue();
            b.isLock = Boolean.TRUE.equals(m.get("isLock"));
            b.isExpires = Boolean.TRUE.equals(m.get("isExpires"));
            return b;
        }
    }

    public static final class ActiveBuff {
        public final int skillId;
        public final int templateId;
        public final String name;
        public final long expiresAtMs;
        public final Map<Integer, Integer> options;
        public final int effectId;

        public ActiveBuff(int skillId, int templateId, String name, long expiresAtMs, Map<Integer, Integer> options) {
            this(skillId, templateId, name, expiresAtMs, options, -1);
        }

        public ActiveBuff(
                int skillId, int templateId, String name, long expiresAtMs,
                Map<Integer, Integer> options, int effectId
        ) {
            this.skillId = skillId;
            this.templateId = templateId;
            this.name = name;
            this.expiresAtMs = expiresAtMs;
            this.options = options != null ? new LinkedHashMap<>(options) : Map.of();
            this.effectId = effectId;
        }
    }

    public static final class CharacterData {
        public int charId = 1001;
        public String name;
        public byte gender;
        public byte nClass = 0;
        public String className = "Chưa nhập học";
        public int level = 1;
        public long exp = 0;
        public int potentialPoint = 5;
        public int skillPoint = 1;
        public int[] potentials = {10, 10, 10, 10}; // 0:SucManh, 1:ThanPhap, 2:TheLuc, 3:Chakra
        public int head = 0;
        public int body = -1;
        public int leg = -1;
        public int weapon = -1;
        public int mapId = 22; // Lang Tone default
        public int x = 540;
        public int y = 216;
        public int saveMapId = 22;
        public int saveX = 540;
        public int saveY = 216;
        public int xu;
        public int yen;
        public int luong;
        public int boxXu = 0;
        public int hp = 250;
        public int maxHp = 250;
        public int mp = 250;
        public int maxMp = 250;
        public int speed = 6;
        public int gmSpeedOverride = 0;
        public int attackStat = 0;
        public int defenseStat = 0;
        public int accuracyStat = 0;
        public int dodgeStat = 0;
        public int critStat = 0;
        public int resistFire = 0;
        public int resistIce = 0;
        public int resistWind = 0;
        public int strikeBackStat = 0;
        public int antiChakraStat = 0;
        public int antiChakraBackStat = 0;
        public int actionPoint = 10;
        public int activeSkillId = 0;
        public BagItem[] bag = new BagItem[BAG_SIZE];
        public BagItem[] box = new BagItem[BAG_SIZE];
        public BagItem[] equipped = new BagItem[EQUIP_SLOTS];
        public Map<Integer, Integer> skills = new LinkedHashMap<>(Map.of(0, 1));
        public List<Integer> claimedLevelRewards = new ArrayList<>();
        public int questMobTemplateId = -1;
        public String questMobName = "";
        public int questTarget = 0;
        public int questProgress = 0;
        public int dailyQuestsDone = 0;
        public int mainTaskId = 0;
        public boolean mainTaskAccepted = false;
        public int mainTaskStep = 0;
        public int mainTaskCount = 0;

        public transient SkillCatalog lastSkillCatalog = null;
        public transient ItemCatalog lastItemCatalog = null;
        public transient long[] levelExps = null;
        public transient Map<Integer, ActiveBuff> activeBuffs = new LinkedHashMap<>();
        public transient Map<Integer, Long> skillCooldowns = new LinkedHashMap<>();
        public transient int passiveExpBonusPct = 0;
        public transient int passiveCritBonus = 0;
        public transient int passiveFullDodgePct = 0;
        public transient int passiveAtkPct = 0;
        public transient int buffAttackPct = 0;
        public transient int buffDamageReducePct = 0;
        public transient int buffMpShieldPct = 0;
        public transient int buffHpRegenPerSec = 0;
        public transient int buffMpRegenPerSec = 0;
        public transient int buffStealthPct = 0;
        public transient long buffLastRegenMs = 0L;
        public transient long hpPotionReadyAtMs = 0L;
        public transient long mpPotionReadyAtMs = 0L;
        public int foodTemplateId = -1;
        public int foodEffectId = -1;
        public String foodName = "";
        public int foodHpPerTick = 0;
        public int foodMpPerTick = 0;
        public long foodRemainingMs = 0L;
        public transient long foodExpiresAtMs = 0L;
        public transient long foodLastTickMs = 0L;
        public transient long aggroGraceUntilMs = 0L;

        public void activateFoodTiming(long nowMs) {
            if (foodTemplateId >= 0 && foodRemainingMs > 0L) {
                foodExpiresAtMs = nowMs + foodRemainingMs;
                foodLastTickMs = nowMs;
            } else {
                clearFoodBuff();
            }
        }

        public void pauseFoodTiming(long nowMs) {
            if (foodTemplateId >= 0 && foodExpiresAtMs > 0L) {
                foodRemainingMs = Math.max(0L, foodExpiresAtMs - nowMs);
                foodExpiresAtMs = 0L;
                if (foodRemainingMs <= 0L) {
                    clearFoodBuff();
                }
            }
        }

        public void clearFoodBuff() {
            foodTemplateId = -1;
            foodEffectId = -1;
            foodName = "";
            foodHpPerTick = 0;
            foodMpPerTick = 0;
            foodRemainingMs = 0L;
            foodExpiresAtMs = 0L;
            foodLastTickMs = 0L;
        }

        public void initStarterItems() {
            bag[0] = new BagItem(13, 3, (byte) 0, true); // Binh HP cuc tieu x3
            bag[1] = new BagItem(18, 3, (byte) 0, true); // Binh MP cuc tieu x3
            bag[2] = new BagItem(23, 2, (byte) 0, true); // Com nam x2
            recalculateStats();
            hp = maxHp;
            mp = maxMp;
        }

        /**
         * Derives deterministic equipment option pairs [optionTemplateId, param] matching data/catalogs option IDs.
         */
        public static List<int[]> computeItemOptions(int itemType, int itemLevel, byte upgrade) {
            return computeItemOptions(itemType, itemLevel, upgrade, false, 1);
        }

        public static List<int[]> computeItemOptions(
                ItemCatalog.ItemTemplate tpl, byte upgrade
        ) {
            if (tpl == null) {
                return List.of();
            }
            return computeItemOptions(tpl.type, tpl.level, upgrade, tpl.isMagicWeapon(), tpl.inferSys());
        }

        public static List<int[]> computeItemOptions(
                int itemType, int itemLevel, byte upgrade, boolean isMagicWeapon, int sys
        ) {
            List<int[]> opts = new ArrayList<>();
            int lvlBonus = Math.max(0, itemLevel - 1);
            int resistOptId = switch (sys) {
                case 2 -> 21; // Khang Bang
                case 3 -> 22; // Khang Phong
                default -> 20; // Khang Hoa
            };
            int elemAtkOptId = switch (sys) {
                case 2 -> 3; // Bang sat
                case 3 -> 4; // Phong loi
                default -> 2; // Hoa cong
            };
            switch (itemType) {
                case 1 -> { // Vu khi
                    int mainAtk = 20 + itemLevel * 12 + upgrade * (18 + itemLevel / 2);
                    int elemAtk = 8 + lvlBonus * 4 + upgrade * 8;
                    opts.add(new int[]{isMagicWeapon ? 1 : 0, mainAtk});
                    opts.add(new int[]{elemAtkOptId, elemAtk});
                    opts.add(new int[]{10, 15 + lvlBonus * 2 + upgrade * 5});
                    opts.add(new int[]{14, 5 + itemLevel / 5 + upgrade * 2});
                }
                case 0, 2, 4 -> { // Non, Ao, Quan
                    opts.add(new int[]{6, 30 + itemLevel * 8 + upgrade * (20 + itemLevel / 2)});
                    opts.add(new int[]{47, 4 + itemLevel / 2 + upgrade * 3});
                    opts.add(new int[]{resistOptId, 2 + itemLevel / 4 + upgrade * 2});
                    if (itemType == 4) {
                        opts.add(new int[]{5, 5 + itemLevel + upgrade * 3});
                    }
                }
                case 3, 5, 7, 8, 9 -> { // Trang suc & Gang tay
                    opts.add(new int[]{7, 20 + itemLevel * 6 + upgrade * (15 + itemLevel / 3)});
                    int accAtk = 8 + itemLevel * 3 + upgrade * 8;
                    opts.add(new int[]{0, accAtk});
                    opts.add(new int[]{1, accAtk});
                    if (itemType == 5) {
                        opts.add(new int[]{15, 3 + itemLevel / 5 + upgrade * 2});
                    } else if (itemType == 7) {
                        opts.add(new int[]{resistOptId, 4 + itemLevel / 4 + upgrade * 3});
                    } else {
                        opts.add(new int[]{10, 8 + itemLevel * 2 + upgrade * 3});
                    }
                }
                case 6 -> { // Giay
                    opts.add(new int[]{16, 1 + upgrade / 4});
                    opts.add(new int[]{5, 10 + itemLevel * 2 + upgrade * 4});
                    opts.add(new int[]{6, 20 + itemLevel * 4 + upgrade * 15});
                }
                default -> { // Mat na, Ao choang, Thu cuoi, v.v.
                    opts.add(new int[]{6, 30 + itemLevel * 5 + upgrade * 25});
                    opts.add(new int[]{7, 20 + itemLevel * 4 + upgrade * 15});
                    opts.add(new int[]{resistOptId, 2 + upgrade * 2});
                }
            }
            return opts;
        }

        public void recalculateStats() {
            recalculateStats(lastSkillCatalog, lastItemCatalog);
        }

        public void recalculateStats(SkillCatalog skillCatalog) {
            recalculateStats(skillCatalog, lastItemCatalog);
        }

        public void recalculateStats(SkillCatalog skillCatalog, ItemCatalog itemCatalog) {
            if (skillCatalog != null) {
                this.lastSkillCatalog = skillCatalog;
            }
            if (itemCatalog != null) {
                this.lastItemCatalog = itemCatalog;
            }
            boolean isMagicClass = (nClass == 2 || nClass == 4 || nClass == 6);
            int equipHpBonus = 0;
            int equipMpBonus = 0;
            int equipPhysAttackBonus = 0;
            int equipMagicAttackBonus = 0;
            int equipDefenseBonus = 0;
            int equipAccuracyBonus = 0;
            int equipDodgeBonus = 0;
            int equipCritBonus = 0;
            int equipResistFire = 0;
            int equipResistIce = 0;
            int equipResistWind = 0;
            int equipStrikeBack = 0;
            int equipSpeedBonus = 0;

            for (int slot = 0; slot < equipped.length; slot++) {
                BagItem eq = equipped[slot];
                if (eq == null) {
                    continue;
                }
                ItemCatalog.ItemTemplate tpl = this.lastItemCatalog != null
                        ? this.lastItemCatalog.get(eq.templateId)
                        : null;
                int itemType = tpl != null ? tpl.type : slot;
                int itemLevel = tpl != null ? Math.max(1, tpl.level) : 1;
                boolean isMagicWeapon = tpl != null && tpl.isMagicWeapon();
                int sys = tpl != null ? tpl.inferSys() : ((eq.templateId % 3) + 1);

                for (int[] opt : computeItemOptions(itemType, itemLevel, eq.upgrade, isMagicWeapon, sys)) {
                    switch (opt[0]) {
                        case 0 -> equipPhysAttackBonus += opt[1];
                        case 1 -> equipMagicAttackBonus += opt[1];
                        case 2, 3, 4 -> {
                            if (itemType == 1) {
                                if (isMagicWeapon) {
                                    equipMagicAttackBonus += opt[1];
                                } else {
                                    equipPhysAttackBonus += opt[1];
                                }
                            } else {
                                equipPhysAttackBonus += opt[1];
                                equipMagicAttackBonus += opt[1];
                            }
                        }
                        case 5 -> equipDodgeBonus += opt[1];
                        case 6 -> equipHpBonus += opt[1];
                        case 7 -> equipMpBonus += opt[1];
                        case 10 -> equipAccuracyBonus += opt[1];
                        case 14 -> equipCritBonus += opt[1];
                        case 15 -> equipStrikeBack += opt[1];
                        case 16 -> equipSpeedBonus += opt[1];
                        case 20 -> equipResistFire += opt[1];
                        case 21 -> equipResistIce += opt[1];
                        case 22 -> equipResistWind += opt[1];
                        case 47 -> equipDefenseBonus += opt[1];
                        default -> {}
                    }
                }
                if (slot == 10 || slot == 12) {
                    equipSpeedBonus += 1;
                }
            }
            int equipAttackBonus = isMagicClass ? equipMagicAttackBonus : equipPhysAttackBonus;

            maxHp = 150 + level * 40 + potentials[2] * 10 + equipHpBonus;
            maxMp = 150 + level * 30 + potentials[3] * 10 + equipMpBonus;

            int chakraOrStr = isMagicClass ? potentials[3] : potentials[0];
            int mainStat = Math.max(potentials[0], chakraOrStr);
            int baseSkillLvl = Math.max(1, skills.getOrDefault(activeSkillId, skills.getOrDefault(0, 1)));
            attackStat = 20 + level * 12 + mainStat * 3 + baseSkillLvl * 14 + equipAttackBonus;
            defenseStat = potentials[2] / 2 + level * 2 + equipDefenseBonus;
            accuracyStat = 10 + level * 3 + potentials[1] * 2 + equipAccuracyBonus;
            dodgeStat = 5 + level * 2 + potentials[1] * 2 + equipDodgeBonus;
            critStat = 5 + potentials[1] / 2 + equipCritBonus;
            int baseResist = level + potentials[3] / 2;
            resistFire = baseResist + equipResistFire;
            resistIce = baseResist + equipResistIce;
            resistWind = baseResist + equipResistWind;
            strikeBackStat = level / 2 + equipStrikeBack;
            antiChakraStat = potentials[3] / 5;
            antiChakraBackStat = 0;

            passiveExpBonusPct = 0;
            passiveCritBonus = 0;
            passiveFullDodgePct = 0;
            passiveAtkPct = 0;
            int passiveHpPct = 0;
            int passiveMpPct = 0;
            int passiveSpeedBonus = 0;

            if (lastSkillCatalog != null) {
                Map<Integer, Integer> pOpts = lastSkillCatalog.collectPassiveOptions(skills);
                for (Map.Entry<Integer, Integer> e : pOpts.entrySet()) {
                    int optId = e.getKey();
                    int val = e.getValue();
                    switch (optId) {
                        case 0 -> {
                            if (!isMagicClass) passiveAtkPct += val;
                        }
                        case 1 -> {
                            if (isMagicClass) passiveAtkPct += val;
                        }
                        case 11 -> passiveAtkPct += val;
                        case 12 -> accuracyStat += val;
                        case 13 -> dodgeStat += val;
                        case 14 -> {
                            passiveCritBonus += val;
                            critStat += val;
                        }
                        case 16 -> passiveSpeedBonus += val;
                        case 17 -> passiveHpPct += val;
                        case 18 -> passiveMpPct += val;
                        case 19 -> {
                            resistFire += val;
                            resistIce += val;
                            resistWind += val;
                        }
                        case 20 -> resistFire += val;
                        case 21 -> resistIce += val;
                        case 22 -> resistWind += val;
                        case 29 -> passiveExpBonusPct += val;
                        case 31 -> passiveFullDodgePct += val;
                        default -> {}
                    }
                }
            }

            buffAttackPct = 0;
            buffDamageReducePct = 0;
            buffMpShieldPct = 0;
            buffHpRegenPerSec = 0;
            buffMpRegenPerSec = 0;
            buffStealthPct = 0;
            long nowMs = System.currentTimeMillis();
            if (!activeBuffs.isEmpty()) {
                activeBuffs.entrySet().removeIf(entry -> entry.getValue().expiresAtMs <= nowMs);
                for (ActiveBuff buff : activeBuffs.values()) {
                    for (Map.Entry<Integer, Integer> e : buff.options.entrySet()) {
                        int optId = e.getKey();
                        int val = e.getValue();
                        switch (optId) {
                            case 0 -> {
                                if (!isMagicClass) buffAttackPct += val;
                            }
                            case 1 -> {
                                if (isMagicClass) buffAttackPct += val;
                            }
                            case 11, 45 -> buffAttackPct += val;
                            case 13, 43 -> dodgeStat += val;
                            case 27 -> buffHpRegenPerSec += val;
                            case 28 -> buffMpRegenPerSec += val;
                            case 30 -> buffMpShieldPct = Math.max(buffMpShieldPct, val);
                            case 40, 46 -> {
                                resistFire += val;
                                resistIce += val;
                                resistWind += val;
                            }
                            case 52 -> buffHpRegenPerSec += Math.max(15, val);
                            case 53 -> buffStealthPct = Math.max(buffStealthPct, Math.max(25, val));
                            case 56 -> buffAttackPct += Math.max(15, val);
                            case 64 -> buffDamageReducePct = Math.max(buffDamageReducePct, Math.min(75, val));
                            case 68, 71 -> buffAttackPct += Math.max(30, val);
                            default -> {}
                        }
                    }
                }
            }

            if (passiveHpPct > 0) {
                maxHp += Math.round(maxHp * (passiveHpPct / 100.0f));
            }
            if (passiveMpPct > 0) {
                maxMp += Math.round(maxMp * (passiveMpPct / 100.0f));
            }
            if (passiveAtkPct + buffAttackPct > 0) {
                attackStat = Math.max(1, Math.round(attackStat * (1.0f + (passiveAtkPct + buffAttackPct) / 100.0f)));
            }
            hp = Math.min(hp, maxHp);
            mp = Math.min(mp, maxMp);

            speed = gmSpeedOverride > 0 ? gmSpeedOverride : Math.min(12, 6 + equipSpeedBonus + passiveSpeedBonus);
            actionPoint = Math.min(255, Math.max(10, 10 + level));
        }

        public int computeAttackDamage() {
            return computeAttackDamage(null);
        }

        public int computeAttackDamage(SkillCatalog.SkillDef skill) {
            recalculateStats();
            int baseSkillLvl = Math.max(1, skills.getOrDefault(activeSkillId, skills.getOrDefault(0, 1)));
            int targetSkillLvl = skill != null ? Math.max(1, skill.point) : baseSkillLvl;
            int base = attackStat + (targetSkillLvl - baseSkillLvl) * 14;
            if (skill != null) {
                if (skill.levelRequire >= 10) {
                    base = Math.round(base * (1.0f + skill.levelRequire * 0.015f));
                }
                if (skill.point > 0 && !skill.options.isEmpty()) {
                    boolean isMagic = (nClass == 2 || nClass == 4 || nClass == 6);
                    int skillAtkPct = skill.getOptionParam(11)
                            + skill.getOptionParam(isMagic ? 1 : 0);
                    int flatElem = skill.getOptionParam(2)
                            + skill.getOptionParam(3)
                            + skill.getOptionParam(4)
                            + skill.getOptionParam(isMagic ? 6 : 5)
                            + skill.getOptionParam(isMagic ? 8 : 7)
                            + skill.getOptionParam(isMagic ? 10 : 9);
                    if (lastSkillCatalog != null) {
                        Map<Integer, Integer> pOpts = lastSkillCatalog.collectPassiveOptions(skills);
                        if (skill.levelRequire >= 50) {
                            skillAtkPct += pOpts.getOrDefault(60, 0);
                        } else if (skill.levelRequire >= 40) {
                            skillAtkPct += pOpts.getOrDefault(59, 0);
                        } else if (skill.levelRequire >= 30) {
                            skillAtkPct += pOpts.getOrDefault(58, 0);
                        }
                    }
                    if (skillAtkPct > 0) {
                        base = Math.round(base * (1.0f + skillAtkPct / 100.0f));
                    }
                    base += Math.max(0, flatElem);
                }
            }
            return Math.max(1, base);
        }

        public void resetPotentials() {
            int refunded = 0;
            for (int i = 0; i < potentials.length; i++) {
                if (potentials[i] > 10) {
                    refunded += (potentials[i] - 10);
                    potentials[i] = 10;
                }
            }
            potentialPoint += refunded;
            recalculateStats();
            hp = maxHp;
            mp = maxMp;
        }

        public void resetSkills(SkillCatalog skillCatalog) {
            int refunded = 0;
            Map<Integer, Integer> resetMap = new LinkedHashMap<>();
            if (nClass == 0 || skillCatalog == null) {
                for (Integer pt : skills.values()) {
                    refunded += Math.max(0, pt - 1);
                }
                resetMap.put(0, 1);
            } else {
                for (Map.Entry<Integer, Integer> e : skills.entrySet()) {
                    SkillCatalog.SkillDef def = skillCatalog.getSkill(e.getKey());
                    int pts = def != null ? def.point : e.getValue();
                    if (pts > 1) {
                        refunded += (pts - 1);
                    }
                    SkillCatalog.NClassDef nc = skillCatalog.getNClass(nClass);
                    if (def != null && nc != null && def.templateId < nc.templates.size()) {
                        SkillCatalog.SkillDef lv1 = nc.templates.get(def.templateId).findByPoint(1);
                        if (lv1 != null) {
                            resetMap.put(lv1.skillId, 1);
                            continue;
                        }
                    }
                    resetMap.put(e.getKey(), 1);
                }
            }
            if (resetMap.isEmpty()) {
                resetMap.put(0, 1);
            }
            skills.clear();
            skills.putAll(resetMap);
            activeSkillId = skills.keySet().iterator().next();
            skillPoint += refunded;
        }

        public int findFreeBoxSlot() {
            for (int i = 0; i < box.length; i++) {
                if (box[i] == null) {
                    return i;
                }
            }
            return -1;
        }

        public int findFreeBagSlot() {
            for (int i = 0; i < bag.length; i++) {
                if (bag[i] == null) {
                    return i;
                }
            }
            return -1;
        }

        public void bindLevelExps(long[] exps) {
            if (exps != null && exps.length > 1) {
                this.levelExps = exps;
            }
        }

        public static long expIncrementForLevel(int lvl, long[] exps) {
            if (lvl < 1) {
                return 0L;
            }
            if (exps != null && lvl < exps.length && exps[lvl] > 0) {
                return exps[lvl];
            }
            return Math.max(100L, (long) lvl * lvl * 100L);
        }

        public static long cumulativeExpForLevel(int targetLevel, long[] exps) {
            long sum = 0L;
            for (int lv = 1; lv < targetLevel; lv++) {
                sum += expIncrementForLevel(lv, exps);
            }
            return sum;
        }

        public void normalizeLegacyExp(long[] exps) {
            bindLevelExps(exps);
            if (level > 1) {
                long minExpForLevel = cumulativeExpForLevel(level, levelExps);
                if (exp < minExpForLevel) {
                    exp = minExpForLevel + Math.max(0L, exp);
                }
            }
            addExpAndCheckLevelUp(0L);
        }

        public long expForNextLevel() {
            return expIncrementForLevel(level, levelExps);
        }

        public boolean addExpAndCheckLevelUp(long gain) {
            exp += Math.max(0L, gain);
            boolean leveled = false;
            while (level < 130 && exp >= cumulativeExpForLevel(level + 1, levelExps)) {
                level++;
                potentialPoint += 5;
                skillPoint += 1;
                recalculateStats();
                hp = maxHp;
                mp = maxMp;
                leveled = true;
            }
            return leveled;
        }

        /**
         * Adds item into bag, stacking if stackable. Returns the modified bag slot index, or -1 if full.
         */
        public int addBagItem(int templateId, int qty, boolean isLock, ItemCatalog items) {
            return addBagItem(templateId, qty, (byte) 0, isLock, items);
        }

        /**
         * Adds item into bag with explicit upgrade level, stacking if stackable and upgrade == 0.
         * Returns the modified bag slot index, or -1 if full.
         */
        public int addBagItem(int templateId, int qty, byte upgrade, boolean isLock, ItemCatalog items) {
            ItemCatalog.ItemTemplate tpl = items != null ? items.get(templateId) : null;
            boolean stackable = tpl != null && tpl.isUpToUp && upgrade == 0;
            if (stackable) {
                for (int i = 0; i < bag.length; i++) {
                    if (bag[i] != null && bag[i].templateId == templateId) {
                        bag[i].quantity += qty;
                        return i;
                    }
                }
            }
            for (int i = 0; i < bag.length; i++) {
                if (bag[i] == null) {
                    bag[i] = new BagItem(templateId, qty, upgrade, isLock);
                    return i;
                }
            }
            return -1;
        }

        public Map<String, Object> toMap() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("charId", charId);
            m.put("name", name);
            m.put("gender", (int) gender);
            m.put("nClass", (int) nClass);
            m.put("className", className);
            m.put("level", level);
            m.put("exp", exp);
            m.put("potentialPoint", potentialPoint);
            m.put("skillPoint", skillPoint);
            List<Integer> potList = new ArrayList<>();
            for (int p : potentials) potList.add(p);
            m.put("potentials", potList);
            m.put("head", head);
            m.put("body", body);
            m.put("leg", leg);
            m.put("weapon", weapon);
            m.put("mapId", mapId);
            m.put("x", x);
            m.put("y", y);
            m.put("saveMapId", saveMapId);
            m.put("saveX", saveX);
            m.put("saveY", saveY);
            m.put("xu", xu);
            m.put("yen", yen);
            m.put("luong", luong);
            m.put("boxXu", boxXu);
            m.put("hp", hp);
            m.put("maxHp", maxHp);
            m.put("mp", mp);
            m.put("maxMp", maxMp);
            m.put("activeSkillId", activeSkillId);

            Map<String, Object> bagMap = new LinkedHashMap<>();
            for (int i = 0; i < bag.length; i++) {
                if (bag[i] != null) bagMap.put(String.valueOf(i), bag[i].toMap());
            }
            m.put("bag", bagMap);

            Map<String, Object> boxMap = new LinkedHashMap<>();
            for (int i = 0; i < box.length; i++) {
                if (box[i] != null) boxMap.put(String.valueOf(i), box[i].toMap());
            }
            m.put("box", boxMap);

            Map<String, Object> eqMap = new LinkedHashMap<>();
            for (int i = 0; i < equipped.length; i++) {
                if (equipped[i] != null) eqMap.put(String.valueOf(i), equipped[i].toMap());
            }
            m.put("equipped", eqMap);

            Map<String, Object> skillMap = new LinkedHashMap<>();
            for (Map.Entry<Integer, Integer> se : skills.entrySet()) {
                skillMap.put(String.valueOf(se.getKey()), se.getValue());
            }
            m.put("skills", skillMap);
            m.put("claimedLevelRewards", claimedLevelRewards);
            m.put("questMobTemplateId", questMobTemplateId);
            m.put("questMobName", questMobName);
            m.put("questTarget", questTarget);
            m.put("questProgress", questProgress);
            m.put("dailyQuestsDone", dailyQuestsDone);
            m.put("mainTaskId", mainTaskId);
            m.put("mainTaskAccepted", mainTaskAccepted);
            m.put("mainTaskStep", mainTaskStep);
            m.put("mainTaskCount", mainTaskCount);
            long remFoodMs = foodTemplateId >= 0
                    ? (foodExpiresAtMs > 0L
                        ? Math.max(0L, foodExpiresAtMs - System.currentTimeMillis())
                        : Math.max(0L, foodRemainingMs))
                    : 0L;
            if (foodTemplateId >= 0 && remFoodMs > 0L) {
                m.put("foodTemplateId", foodTemplateId);
                m.put("foodEffectId", foodEffectId);
                m.put("foodName", foodName);
                m.put("foodHpPerTick", foodHpPerTick);
                m.put("foodMpPerTick", foodMpPerTick);
                m.put("foodRemainingMs", remFoodMs);
            } else {
                m.put("foodTemplateId", -1);
                m.put("foodEffectId", -1);
                m.put("foodName", "");
                m.put("foodHpPerTick", 0);
                m.put("foodMpPerTick", 0);
                m.put("foodRemainingMs", 0L);
            }
            return m;
        }

        @SuppressWarnings("unchecked")
        public static CharacterData fromMap(Map<String, Object> m) {
            CharacterData c = new CharacterData();
            c.charId = ((Number) m.getOrDefault("charId", 1001)).intValue();
            c.name = String.valueOf(m.getOrDefault("name", "Ninja"));
            c.gender = ((Number) m.getOrDefault("gender", 1)).byteValue();
            c.nClass = ((Number) m.getOrDefault("nClass", 0)).byteValue();
            c.className = String.valueOf(m.getOrDefault("className", "Chưa nhập học"));
            c.level = ((Number) m.getOrDefault("level", 1)).intValue();
            c.exp = ((Number) m.getOrDefault("exp", 0L)).longValue();
            c.potentialPoint = ((Number) m.getOrDefault("potentialPoint", 5)).intValue();
            c.skillPoint = ((Number) m.getOrDefault("skillPoint", 1)).intValue();
            if (m.get("potentials") instanceof List<?> pl && pl.size() >= 4) {
                for (int i = 0; i < 4; i++) {
                    c.potentials[i] = ((Number) pl.get(i)).intValue();
                }
            }
            c.head = ((Number) m.getOrDefault("head", 0)).intValue();
            c.body = ((Number) m.getOrDefault("body", -1)).intValue();
            c.leg = ((Number) m.getOrDefault("leg", -1)).intValue();
            c.weapon = ((Number) m.getOrDefault("weapon", -1)).intValue();
            c.mapId = ((Number) m.getOrDefault("mapId", 22)).intValue();
            c.x = ((Number) m.getOrDefault("x", 540)).intValue();
            c.y = ((Number) m.getOrDefault("y", 216)).intValue();
            c.saveMapId = ((Number) m.getOrDefault("saveMapId", c.mapId)).intValue();
            c.saveX = ((Number) m.getOrDefault("saveX", c.x)).intValue();
            c.saveY = ((Number) m.getOrDefault("saveY", c.y)).intValue();
            if (c.mapId == 22 && c.x == 200 && c.y == 240) {
                c.x = 540;
                c.y = 216;
            }
            if (c.saveMapId == 22 && c.saveX == 200 && c.saveY == 240) {
                c.saveX = 540;
                c.saveY = 216;
            }
            c.xu = ((Number) m.getOrDefault("xu", 0)).intValue();
            c.yen = ((Number) m.getOrDefault("yen", 0)).intValue();
            c.luong = ((Number) m.getOrDefault("luong", 0)).intValue();
            c.boxXu = ((Number) m.getOrDefault("boxXu", 0)).intValue();
            c.hp = ((Number) m.getOrDefault("hp", 250)).intValue();
            c.maxHp = ((Number) m.getOrDefault("maxHp", 250)).intValue();
            c.mp = ((Number) m.getOrDefault("mp", 250)).intValue();
            c.maxMp = ((Number) m.getOrDefault("maxMp", 250)).intValue();
            c.activeSkillId = ((Number) m.getOrDefault("activeSkillId", 0)).intValue();
            c.questMobTemplateId = ((Number) m.getOrDefault("questMobTemplateId", -1)).intValue();
            c.questMobName = String.valueOf(m.getOrDefault("questMobName", ""));
            c.questTarget = ((Number) m.getOrDefault("questTarget", 0)).intValue();
            c.questProgress = ((Number) m.getOrDefault("questProgress", 0)).intValue();
            c.dailyQuestsDone = ((Number) m.getOrDefault("dailyQuestsDone", 0)).intValue();
            c.mainTaskId = ((Number) m.getOrDefault("mainTaskId", 0)).intValue();
            c.mainTaskAccepted = Boolean.TRUE.equals(m.get("mainTaskAccepted"));
            c.mainTaskStep = ((Number) m.getOrDefault("mainTaskStep", 0)).intValue();
            c.mainTaskCount = ((Number) m.getOrDefault("mainTaskCount", 0)).intValue();
            c.foodTemplateId = ((Number) m.getOrDefault("foodTemplateId", -1)).intValue();
            c.foodEffectId = ((Number) m.getOrDefault("foodEffectId", -1)).intValue();
            c.foodName = String.valueOf(m.getOrDefault("foodName", ""));
            c.foodHpPerTick = ((Number) m.getOrDefault("foodHpPerTick", 0)).intValue();
            c.foodMpPerTick = ((Number) m.getOrDefault("foodMpPerTick", 0)).intValue();
            c.foodRemainingMs = ((Number) m.getOrDefault("foodRemainingMs", 0L)).longValue();
            if (c.foodTemplateId < 0 || c.foodRemainingMs <= 0L) {
                c.clearFoodBuff();
            }

            if (m.get("claimedLevelRewards") instanceof List<?> cr) {
                for (Object item : cr) {
                    if (item instanceof Number n) {
                        c.claimedLevelRewards.add(n.intValue());
                    }
                }
            }

            if (m.get("bag") instanceof Map<?, ?> bm) {
                for (Map.Entry<?, ?> e : bm.entrySet()) {
                    int idx = Integer.parseInt(String.valueOf(e.getKey()));
                    if (idx >= 0 && idx < BAG_SIZE && e.getValue() instanceof Map<?, ?> im) {
                        c.bag[idx] = BagItem.fromMap((Map<String, Object>) im);
                    }
                }
            }
            if (m.get("box") instanceof Map<?, ?> bxm) {
                for (Map.Entry<?, ?> e : bxm.entrySet()) {
                    int idx = Integer.parseInt(String.valueOf(e.getKey()));
                    if (idx >= 0 && idx < BAG_SIZE && e.getValue() instanceof Map<?, ?> im) {
                        c.box[idx] = BagItem.fromMap((Map<String, Object>) im);
                    }
                }
            }
            if (m.get("equipped") instanceof Map<?, ?> em) {
                for (Map.Entry<?, ?> e : em.entrySet()) {
                    int idx = Integer.parseInt(String.valueOf(e.getKey()));
                    if (idx >= 0 && idx < EQUIP_SLOTS && e.getValue() instanceof Map<?, ?> im) {
                        c.equipped[idx] = BagItem.fromMap((Map<String, Object>) im);
                    }
                }
            }
            if (m.get("skills") instanceof Map<?, ?> sm) {
                c.skills.clear();
                for (Map.Entry<?, ?> e : sm.entrySet()) {
                    c.skills.put(Integer.parseInt(String.valueOf(e.getKey())), ((Number) e.getValue()).intValue());
                }
            }
            if (c.skills.isEmpty()) {
                c.skills.put(0, 1);
            }
            return c;
        }
    }

    public Map<String, Object> toMap() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("username", username);
        List<Map<String, Object>> chars = new ArrayList<>();
        for (CharacterData c : characters) {
            chars.add(c.toMap());
        }
        m.put("characters", chars);
        return m;
    }

    @SuppressWarnings("unchecked")
    public static OfflineProfile fromMap(Map<String, Object> m) {
        OfflineProfile p = new OfflineProfile();
        p.username = String.valueOf(m.getOrDefault("username", "player"));
        Object rawChars = m.get("characters");
        if (rawChars instanceof List<?> list) {
            for (Object item : list) {
                if (item instanceof Map<?, ?> cm) {
                    p.characters.add(CharacterData.fromMap((Map<String, Object>) cm));
                }
            }
        }
        return p;
    }
}
