package nso.server;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Parses updateSkill.bin into NClass, SkillTemplate, and per-level SkillDef lookup tables.
 */
public final class SkillCatalog {

    public static final class SkillOption {
        public final int optionTemplateId;
        public final int param;

        public SkillOption(int optionTemplateId, int param) {
            this.optionTemplateId = optionTemplateId;
            this.param = param;
        }
    }

    public static final class SkillDef {
        public final int skillId;
        public final int nClass;
        public final int templateId;
        public final String name;
        public final String description;
        public final int type;
        public final int maxPoint;
        public final int point;
        public final int levelRequire;
        public final int manaUse;
        public final int coolDownMs;
        public final int dx;
        public final int dy;
        public final int maxFight;
        public final List<SkillOption> options;

        public SkillDef(
                int skillId, int nClass, int templateId, String name, int type, int maxPoint,
                int point, int levelRequire, int manaUse, int coolDownMs, int dx, int dy, int maxFight
        ) {
            this(skillId, nClass, templateId, name, "", type, maxPoint,
                    point, levelRequire, manaUse, coolDownMs, dx, dy, maxFight, List.of());
        }

        public SkillDef(
                int skillId, int nClass, int templateId, String name, String description,
                int type, int maxPoint, int point, int levelRequire, int manaUse, int coolDownMs,
                int dx, int dy, int maxFight, List<SkillOption> options
        ) {
            this.skillId = skillId;
            this.nClass = nClass;
            this.templateId = templateId;
            this.name = name;
            this.description = description != null ? description : "";
            this.type = type;
            this.maxPoint = maxPoint;
            this.point = point;
            this.levelRequire = levelRequire;
            this.manaUse = manaUse;
            this.coolDownMs = coolDownMs;
            this.dx = dx;
            this.dy = dy;
            this.maxFight = maxFight;
            this.options = options != null ? Collections.unmodifiableList(new ArrayList<>(options)) : List.of();
        }

        public int getOptionParam(int optionTemplateId) {
            int total = 0;
            for (SkillOption opt : options) {
                if (opt.optionTemplateId == optionTemplateId) {
                    total += opt.param;
                }
            }
            return total;
        }

        public boolean hasOption(int optionTemplateId) {
            for (SkillOption opt : options) {
                if (opt.optionTemplateId == optionTemplateId) {
                    return true;
                }
            }
            return false;
        }

        public boolean isPassiveSkill() {
            return type == 0;
        }

        public boolean isCombatSkill() {
            return type == 1;
        }

        public boolean isSupportSkill() {
            return type >= 2;
        }
    }

    public static final class SkillTemplateDef {
        public final int nClass;
        public final int id;
        public final String name;
        public final int maxPoint;
        public final int type;
        public final List<SkillDef> levels = new ArrayList<>();

        public SkillTemplateDef(int nClass, int id, String name, int maxPoint, int type) {
            this.nClass = nClass;
            this.id = id;
            this.name = name;
            this.maxPoint = maxPoint;
            this.type = type;
        }

        public SkillDef findByPoint(int point) {
            for (SkillDef s : levels) {
                if (s.point == point) {
                    return s;
                }
            }
            for (SkillDef s : levels) {
                if (s.point > 0) {
                    return s;
                }
            }
            return levels.isEmpty() ? null : levels.get(0);
        }
    }

    public static final class NClassDef {
        public final int id;
        public final String name;
        public final List<SkillTemplateDef> templates = new ArrayList<>();

        public NClassDef(int id, String name) {
            this.id = id;
            this.name = name;
        }
    }

    private final List<String> optionTemplateNames = new ArrayList<>();
    private final List<NClassDef> classes = new ArrayList<>();
    private final Map<Integer, SkillDef> bySkillId = new LinkedHashMap<>();

    public SkillCatalog(byte[] updateSkillBytes) throws IOException {
        if (updateSkillBytes != null && updateSkillBytes.length > 0) {
            parseUpdateSkill(updateSkillBytes);
        }
    }

    private void parseUpdateSkill(byte[] bytes) throws IOException {
        DataInputStream dis = new DataInputStream(new ByteArrayInputStream(bytes));
        try {
            dis.readByte(); // skillVersion
            int optCount = dis.readUnsignedByte();
            for (int i = 0; i < optCount; i++) {
                optionTemplateNames.add(dis.readUTF());
            }
            int nClassCount = dis.readUnsignedByte();
            for (int c = 0; c < nClassCount; c++) {
                String className = dis.readUTF();
                NClassDef nc = new NClassDef(c, className);
                int tplCount = dis.readByte();
                for (int t = 0; t < tplCount; t++) {
                    int id = dis.readByte();
                    String name = dis.readUTF();
                    int maxPoint = dis.readByte();
                    int type = dis.readByte();
                    dis.readShort(); // iconId
                    String description = dis.readUTF();
                    SkillTemplateDef tpl = new SkillTemplateDef(c, id, name, maxPoint, type);

                    int levelCount = dis.readByte();
                    for (int k = 0; k < levelCount; k++) {
                        int skillId = dis.readShort();
                        int point = dis.readByte();
                        int levelReq = dis.readByte();
                        int manaUse = dis.readShort();
                        int coolDown = dis.readInt();
                        int dx = dis.readShort();
                        int dy = dis.readShort();
                        int maxFight = dis.readByte();
                        int skOptCount = dis.readByte();
                        List<SkillOption> opts = new ArrayList<>(Math.max(0, skOptCount));
                        for (int o = 0; o < skOptCount; o++) {
                            int param = dis.readShort();
                            int optionTemplateId = dis.readUnsignedByte();
                            opts.add(new SkillOption(optionTemplateId, param));
                        }
                        SkillDef def = new SkillDef(
                                skillId, c, id, name, description, type, maxPoint,
                                point, levelReq, manaUse, coolDown, dx, dy, maxFight, opts
                        );
                        tpl.levels.add(def);
                        bySkillId.put(skillId, def);
                    }
                    nc.templates.add(tpl);
                }
                classes.add(nc);
            }
        } catch (EOFException ignored) {
        }
    }

    public NClassDef getNClass(int nClass) {
        if (nClass >= 0 && nClass < classes.size()) {
            return classes.get(nClass);
        }
        return null;
    }

    public SkillDef getSkill(int skillId) {
        return bySkillId.get(skillId);
    }

    /**
     * Returns all point-1 starter skillIds for a given class (usually the lv1 attack + lv10 class skill).
     */
    public List<Integer> getStarterSkillsForClass(int nClass, int charLevel) {
        List<Integer> result = new ArrayList<>();
        NClassDef nc = getNClass(nClass);
        if (nc == null) {
            result.add(0);
            return result;
        }
        for (SkillTemplateDef tpl : nc.templates) {
            SkillDef lv1 = tpl.findByPoint(1);
            if (lv1 != null && lv1.levelRequire <= Math.max(10, charLevel)) {
                result.add(lv1.skillId);
            }
        }
        if (result.isEmpty()) {
            result.add(0);
        }
        return result;
    }

    /**
     * Validates whether adding points to currentSkillId is permitted for charLevel.
     * Returns null when valid, or a localized error message otherwise.
     */
    public String upgradeCheckError(int currentSkillId, int pointsToAdd, int charLevel) {
        SkillDef cur = bySkillId.get(currentSkillId);
        if (cur == null) {
            return null;
        }
        if (cur.point >= cur.maxPoint || cur.point + pointsToAdd > cur.maxPoint) {
            return "Kỹ năng " + cur.name + " đã đạt cấp tối đa (" + cur.maxPoint + ").";
        }
        int nextId = nextUpgradeSkillId(currentSkillId, pointsToAdd);
        if (nextId < 0) {
            return "Không thể nâng cấp kỹ năng " + cur.name + ".";
        }
        SkillDef next = bySkillId.get(nextId);
        if (next != null && next.levelRequire > charLevel) {
            return "Cần đạt cấp " + next.levelRequire + " để nâng " + next.name + "!";
        }
        return null;
    }

    /**
     * Finds the skillId for the next level of a currently known skillId, or returns -1 if capped/unknown.
     */
    public int nextUpgradeSkillId(int currentSkillId, int pointsToAdd) {
        SkillDef cur = bySkillId.get(currentSkillId);
        if (cur == null || pointsToAdd <= 0) {
            return -1;
        }
        NClassDef nc = getNClass(cur.nClass);
        if (nc == null) {
            return -1;
        }
        int targetPoint = cur.point + pointsToAdd;
        if (targetPoint <= cur.point || targetPoint > cur.maxPoint) {
            return -1;
        }
        for (SkillTemplateDef tpl : nc.templates) {
            if (tpl.id == cur.templateId) {
                SkillDef next = tpl.findByPoint(targetPoint);
                return (next != null && next.point == targetPoint) ? next.skillId : -1;
            }
        }
        return -1;
    }

    /**
     * Sums all SkillOption parameters from learned passive skills (type == 0, point > 0).
     */
    public Map<Integer, Integer> collectPassiveOptions(Map<Integer, Integer> learnedSkills) {
        Map<Integer, Integer> totals = new LinkedHashMap<>();
        if (learnedSkills == null || learnedSkills.isEmpty()) {
            return totals;
        }
        for (Integer skillId : learnedSkills.keySet()) {
            SkillDef def = bySkillId.get(skillId);
            if (def != null && def.type == 0 && def.point > 0) {
                for (SkillOption opt : def.options) {
                    totals.merge(opt.optionTemplateId, opt.param, Integer::sum);
                }
            }
        }
        return totals;
    }

    /**
     * Returns cyclic element ID for a ninja class: 1=Hoa (Fire), 2=Bang (Ice), 3=Phong (Wind).
     */
    public static int getElementForNClass(int nClass) {
        return switch (nClass) {
            case 1, 2 -> 1; // Hoa
            case 3, 4 -> 2; // Bang
            case 5, 6 -> 3; // Phong
            default -> 0;
        };
    }

    /**
     * Resolves a SkillDef matching a learned Skill Book item name (e.g., "Sách võ công Hiyoko").
     */
    public SkillDef findLevel1ByBookName(int nClass, String itemName) {
        if (itemName == null) {
            return null;
        }
        String norm = itemName.toLowerCase().trim();
        String stripped = norm
                .replace("sách võ công", "")
                .replace("bí kíp", "")
                .replace("nhẫn thuật", "")
                .trim();
        NClassDef nc = getNClass(nClass);
        if (nc != null) {
            SkillDef match = matchTemplateInClass(nc, norm, stripped);
            if (match != null) {
                return match;
            }
        }
        for (NClassDef c : classes) {
            SkillDef match = matchTemplateInClass(c, norm, stripped);
            if (match != null) {
                return match;
            }
        }
        return null;
    }

    private static SkillDef matchTemplateInClass(NClassDef nc, String normBook, String strippedBook) {
        for (SkillTemplateDef tpl : nc.templates) {
            if (tpl.name == null) {
                continue;
            }
            String tLower = tpl.name.toLowerCase().trim();
            if (normBook.contains(tLower) || (!strippedBook.isEmpty() && tLower.contains(strippedBook))) {
                return tpl.findByPoint(1);
            }
        }
        return null;
    }

    public List<String> optionTemplateNames() {
        return Collections.unmodifiableList(optionTemplateNames);
    }

    public int count() {
        return bySkillId.size();
    }
}
