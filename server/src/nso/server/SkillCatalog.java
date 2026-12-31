package nso.server;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Parses updateSkill.bin into NClass, SkillTemplate, and per-level SkillDef lookup tables.
 */
public final class SkillCatalog {

    public static final class SkillDef {
        public final int skillId;
        public final int nClass;
        public final int templateId;
        public final String name;
        public final int type;
        public final int maxPoint;
        public final int point;
        public final int levelRequire;
        public final int manaUse;
        public final int coolDownMs;
        public final int dx;
        public final int dy;
        public final int maxFight;

        public SkillDef(
                int skillId, int nClass, int templateId, String name, int type, int maxPoint,
                int point, int levelRequire, int manaUse, int coolDownMs, int dx, int dy, int maxFight
        ) {
            this.skillId = skillId;
            this.nClass = nClass;
            this.templateId = templateId;
            this.name = name;
            this.type = type;
            this.maxPoint = maxPoint;
            this.point = point;
            this.levelRequire = levelRequire;
            this.manaUse = manaUse;
            this.coolDownMs = coolDownMs;
            this.dx = dx;
            this.dy = dy;
            this.maxFight = maxFight;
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
            int optCount = dis.readByte();
            for (int i = 0; i < optCount; i++) {
                dis.readUTF();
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
                    dis.readUTF(); // description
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
                        for (int o = 0; o < skOptCount; o++) {
                            dis.readShort(); // param
                            dis.readByte(); // optionTemplateId
                        }
                        SkillDef def = new SkillDef(
                                skillId, c, id, name, type, maxPoint,
                                point, levelReq, manaUse, coolDown, dx, dy, maxFight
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
     * Finds the skillId for the next level of a currently known skillId, or returns -1 if capped/unknown.
     */
    public int nextUpgradeSkillId(int currentSkillId, int pointsToAdd) {
        SkillDef cur = bySkillId.get(currentSkillId);
        if (cur == null) {
            return -1;
        }
        NClassDef nc = getNClass(cur.nClass);
        if (nc == null) {
            return -1;
        }
        int targetPoint = Math.min(cur.maxPoint, cur.point + pointsToAdd);
        if (targetPoint <= cur.point) {
            return -1;
        }
        for (SkillTemplateDef tpl : nc.templates) {
            if (tpl.id == cur.templateId) {
                SkillDef next = tpl.findByPoint(targetPoint);
                return next != null ? next.skillId : -1;
            }
        }
        return -1;
    }

    /**
     * Resolves a SkillDef matching a learned Skill Book item name (e.g., "Sách võ công Hiyoko").
     */
    public SkillDef findLevel1ByBookName(int nClass, String itemName) {
        if (itemName == null) {
            return null;
        }
        String norm = itemName.toLowerCase();
        NClassDef nc = getNClass(nClass);
        if (nc != null) {
            for (SkillTemplateDef tpl : nc.templates) {
                if (tpl.name != null && norm.contains(tpl.name.toLowerCase())) {
                    return tpl.findByPoint(1);
                }
            }
        }
        for (NClassDef c : classes) {
            for (SkillTemplateDef tpl : c.templates) {
                if (tpl.name != null && norm.contains(tpl.name.toLowerCase())) {
                    return tpl.findByPoint(1);
                }
            }
        }
        return null;
    }

    public int count() {
        return bySkillId.size();
    }
}
