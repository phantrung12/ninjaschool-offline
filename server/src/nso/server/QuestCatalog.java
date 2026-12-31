package nso.server;

import nso.protocol.JsonUtil;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Loads or generates the Main Story Quest chain (data/rules/quests.json) aligned with
 * updateData.bin's native task->NPC/map progression table (dg.bo / dg.bp).
 */
public final class QuestCatalog {

    public static final class QuestStep {
        public final String description;
        public final String kind;       // "talk", "kill", "pickup", "class", "equip", "eat", "skill_book", "add_skill", "add_potential", "upgrade", "use_item", "solo_activity"
        public final int npcId;         // -1 = school principal, -2 = auto/any
        public final int mobTemplateId; // -1 = any mob
        public final int mapId;         // -1/-2 = any map
        public final int targetCount;   // -1 for non-count steps, >0 for kill/pickup
        public final int itemTemplateId;// -1 if not an item pickup/use step

        public QuestStep(String description, String kind, int npcId, int mobTemplateId, int mapId, int targetCount) {
            this(description, kind, npcId, mobTemplateId, mapId, targetCount, -1);
        }

        public QuestStep(String description, String kind, int npcId, int mobTemplateId, int mapId, int targetCount, int itemTemplateId) {
            this.description = description;
            this.kind = kind;
            this.npcId = npcId;
            this.mobTemplateId = mobTemplateId;
            this.mapId = mapId;
            this.targetCount = targetCount;
            this.itemTemplateId = itemTemplateId;
        }

        public Map<String, Object> toMap() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("description", description);
            m.put("kind", kind);
            m.put("npcId", npcId);
            m.put("mobTemplateId", mobTemplateId);
            m.put("mapId", mapId);
            m.put("targetCount", targetCount);
            if (itemTemplateId >= 0) {
                m.put("itemTemplateId", itemTemplateId);
            }
            return m;
        }

        public static QuestStep fromMap(Map<String, Object> m) {
            return new QuestStep(
                    String.valueOf(m.getOrDefault("description", "")),
                    String.valueOf(m.getOrDefault("kind", "talk")),
                    num(m.get("npcId"), -2),
                    num(m.get("mobTemplateId"), -1),
                    num(m.get("mapId"), -2),
                    num(m.get("targetCount"), -1),
                    num(m.get("itemTemplateId"), -1)
            );
        }
    }

    public static final class QuestDef {
        public final int taskId;
        public final int minLevel;
        public final String title;
        public final String detail;
        public final int giverNpcId;
        public final int rewardExp;
        public final int rewardYen;
        public final int rewardXu;
        public final int rewardLuong;
        public final int rewardItemId;
        public final List<QuestStep> steps = new ArrayList<>();

        public QuestDef(
                int taskId, String title, String detail, int giverNpcId,
                int rewardExp, int rewardYen, int rewardXu, int rewardLuong, int rewardItemId
        ) {
            this(taskId, 1, title, detail, giverNpcId, rewardExp, rewardYen, rewardXu, rewardLuong, rewardItemId);
        }

        public QuestDef(
                int taskId, int minLevel, String title, String detail, int giverNpcId,
                int rewardExp, int rewardYen, int rewardXu, int rewardLuong, int rewardItemId
        ) {
            this.taskId = taskId;
            this.minLevel = Math.max(1, minLevel);
            this.title = title;
            this.detail = detail;
            this.giverNpcId = giverNpcId;
            this.rewardExp = rewardExp;
            this.rewardYen = rewardYen;
            this.rewardXu = rewardXu;
            this.rewardLuong = rewardLuong;
            this.rewardItemId = rewardItemId;
        }

        public Map<String, Object> toMap() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("taskId", taskId);
            m.put("minLevel", minLevel);
            m.put("title", title);
            m.put("detail", detail);
            m.put("giverNpcId", giverNpcId);
            m.put("rewardExp", rewardExp);
            m.put("rewardYen", rewardYen);
            m.put("rewardXu", rewardXu);
            m.put("rewardLuong", rewardLuong);
            m.put("rewardItemId", rewardItemId);
            List<Map<String, Object>> st = new ArrayList<>();
            for (QuestStep s : steps) {
                st.add(s.toMap());
            }
            m.put("steps", st);
            return m;
        }

        @SuppressWarnings("unchecked")
        public static QuestDef fromMap(Map<String, Object> m) {
            QuestDef q = new QuestDef(
                    num(m.get("taskId"), 0),
                    num(m.get("minLevel"), 1),
                    String.valueOf(m.getOrDefault("title", "Nhiệm vụ")),
                    String.valueOf(m.getOrDefault("detail", "")),
                    num(m.get("giverNpcId"), 12),
                    num(m.get("rewardExp"), 100),
                    num(m.get("rewardYen"), 500),
                    num(m.get("rewardXu"), 0),
                    num(m.get("rewardLuong"), 1),
                    num(m.get("rewardItemId"), -1)
            );
            if (m.get("steps") instanceof List<?> list) {
                for (Object item : list) {
                    if (item instanceof Map<?, ?> sm) {
                        q.steps.add(QuestStep.fromMap((Map<String, Object>) sm));
                    }
                }
            }
            return q;
        }
    }

    private final List<QuestDef> quests = new ArrayList<>();
    private long[] levelExps = new long[0];

    public QuestCatalog(byte[] updateDataBytes, Path rulesDir) throws IOException {
        loadOrBuildQuests(updateDataBytes, rulesDir.resolve("quests.json"));
    }

    @SuppressWarnings("unchecked")
    private void loadOrBuildQuests(byte[] updateDataBytes, Path questsFile) throws IOException {
        List<int[][]> rawTaskTable = parseUpdateDataTaskTableAndExps(updateDataBytes);
        if (Files.exists(questsFile)) {
            Map<String, Object> root = JsonUtil.parseObject(Files.readString(questsFile));
            if (root.get("quests") instanceof List<?> list) {
                for (Object o : list) {
                    if (o instanceof Map<?, ?> m) {
                        quests.add(QuestDef.fromMap((Map<String, Object>) m));
                    }
                }
                if (!quests.isEmpty()) {
                    return;
                }
            }
        }
        buildDefaultStoryQuests(rawTaskTable);

        if (questsFile.getParent() != null) {
            Files.createDirectories(questsFile.getParent());
        }
        Map<String, Object> root = new LinkedHashMap<>();
        List<Map<String, Object>> serialized = new ArrayList<>();
        for (QuestDef q : quests) {
            serialized.add(q.toMap());
        }
        root.put("quests", serialized);
        Files.writeString(questsFile, JsonUtil.stringify(root));
    }

    private void buildDefaultStoryQuests(List<int[][]> rawTaskTable) {
        if (rawTaskTable.isEmpty()) {
            // Minimal fallback for unit tests with tiny dummy updateData.bin
            QuestDef q0 = new QuestDef(0, "Nhiệm vụ đầu tiên", "Làm quen với trưởng làng Tajima.", 12,
                    200, 500, 100, 1, 194);
            q0.steps.add(new QuestStep("Gặp Kiriko tại Làng Tone", "talk", 3, -1, 22, -1));
            q0.steps.add(new QuestStep("Báo cáo lại Tajima", "talk", 12, -1, 22, -1));
            quests.add(q0);
            return;
        }

        for (int t = 0; t < rawTaskTable.size(); t++) {
            int[][] pairs = rawTaskTable.get(t);
            if (pairs.length < 2) {
                continue;
            }
            int giverNpc = pairs[0][0];
            QuestDef q = buildConfiguredQuest(t, giverNpc, pairs);
            quests.add(q);
        }
    }

    private static QuestDef buildConfiguredQuest(int t, int giverNpc, int[][] pairs) {
        return switch (t) {
            case 0 -> {
                QuestDef q = new QuestDef(0, "Làm quen Làng Tone",
                        "Hãy đi gặp các NPC quan trọng trong Làng Tone rồi quay lại gặp Tajima.", giverNpc,
                        300, 1000, 500, 2, 194);
                String[] names = {
                        "Nói chuyện với Kiriko (Dược phẩm)",
                        "Nói chuyện với Tabemono (Thức ăn)",
                        "Nói chuyện với Kenshinto (Thợ rèn)",
                        "Nói chuyện với Okanechan (Ngân khố)",
                        "Nói chuyện với Kamakura (Rương đồ)",
                        "Nói chuyện với Umayaki (Xe ngựa)",
                        "Quay về báo cáo trưởng làng Tajima"
                };
                for (int i = 1; i < pairs.length; i++) {
                    String label = (i - 1 < names.length) ? names[i - 1] : ("Gặp NPC #" + pairs[i][0]);
                    q.steps.add(new QuestStep(label, "talk", pairs[i][0], -1, pairs[i][1], -1));
                }
                yield q;
            }
            case 1 -> {
                QuestDef q = new QuestDef(1, "Chuẩn bị hành trang",
                        "Nói chuyện với Tabemono để nhận lương thực khởi hành, sau đó quay lại gặp Tajima.", giverNpc,
                        450, 1200, 500, 2, 23);
                for (int i = 1; i < pairs.length; i++) {
                    int npc = pairs[i][0];
                    String desc = (i == 1) ? "Gặp Tabemono nhận cơm nắm"
                            : (i == pairs.length - 1 ? "Quay về báo cáo Tajima" : "");
                    q.steps.add(new QuestStep(desc, "talk", npc, -1, pairs[i][1], -1));
                }
                yield q;
            }
            case 2 -> {
                QuestDef q = new QuestDef(2, "Bài tập đầu tiên",
                        "Trang bị Kiếm Gỗ và đánh 5 Bù nhìn trong Làng Tone.", giverNpc,
                        700, 1500, 1000, 2, 0);
                q.steps.add(new QuestStep("", "talk", -2, -1, -2, -1));
                q.steps.add(new QuestStep("Đánh Bù nhìn tại Làng Tone: ", "kill", -2, 0, 22, 5));
                q.steps.add(new QuestStep("Quay về báo cáo Tajima", "talk", giverNpc, -1, 22, -1));
                yield q;
            }
            case 3 -> {
                QuestDef q = new QuestDef(3, "Thử thách ngoài làng",
                        "Gặp Tabemono rồi ra Vách Ichidai tiêu diệt Cóc xanh và Nhím đá.", giverNpc,
                        1000, 2000, 1500, 3, 1);
                q.steps.add(new QuestStep("Hỏi thăm Tabemono", "talk", 4, -1, 22, -1));
                q.steps.add(new QuestStep("", "talk", -2, -1, -2, -1));
                q.steps.add(new QuestStep("Hạ Cóc xanh tại Vách Ichidai: ", "kill", -2, -1, 23, 8));
                q.steps.add(new QuestStep("Hạ Nhím đá tại Vách Ichidai: ", "kill", -2, -1, 23, 8));
                q.steps.add(new QuestStep("Quay về báo cáo Tajima", "talk", giverNpc, -1, 22, -1));
                yield q;
            }
            case 4 -> {
                QuestDef q = new QuestDef(4, "Dọn dẹp đường đồi",
                        "Ra Đồi Fumimen và Vách Ichidai tiêu diệt quái vật cản đường.", giverNpc,
                        1500, 2500, 2000, 3, 13);
                q.steps.add(new QuestStep("", "talk", -2, -1, -2, -1));
                q.steps.add(new QuestStep("Đánh Ốc sên tại Đồi Fumimen: ", "kill", -2, -1, 21, 10));
                q.steps.add(new QuestStep("Đánh Nhím đá tại Vách Ichidai: ", "kill", -2, -1, 23, 10));
                q.steps.add(new QuestStep("Quay về báo cáo Tajima", "talk", giverNpc, -1, 22, -1));
                yield q;
            }
            case 5 -> {
                QuestDef q = new QuestDef(5, "Thu thập dược liệu cho Kiriko",
                        "Ra Thác Kitajima thu thập nguyên liệu từ quái rừng cho Kiriko.", giverNpc,
                        2000, 3000, 2500, 3, 14);
                q.steps.add(new QuestStep("", "talk", -2, -1, -2, -1));
                q.steps.add(new QuestStep("Đánh quái tại Thác Kitajima: ", "kill", -2, -1, 6, 12));
                q.steps.add(new QuestStep("Trả nhiệm vụ cho Kiriko", "talk", 3, -1, 22, -1));
                yield q;
            }
            case 6 -> {
                QuestDef q = new QuestDef(6, "Khám phá vùng đất mới",
                        "Đi qua Khu luyện tập, Rừng già và Cánh đồng Fuki để mở đường rồi báo Umayaki.", giverNpc,
                        2800, 3500, 3000, 4, 2);
                q.steps.add(new QuestStep("", "talk", -2, -1, -2, -1));
                q.steps.add(new QuestStep("Luyện tập tại Khu luyện tập: ", "kill", -2, -1, 2, 10));
                q.steps.add(new QuestStep("Thám hiểm Rừng già: ", "kill", -2, -1, 71, 10));
                q.steps.add(new QuestStep("Đánh quái tại Cánh đồng Fuki: ", "kill", -2, -1, 26, 10));
                q.steps.add(new QuestStep("Quay về báo cáo Umayaki", "talk", 7, -1, 22, -1));
                yield q;
            }
            case 7 -> {
                QuestDef q = new QuestDef(7, "Rèn luyện tại làng",
                        "Kiểm tra lại kỹ năng sinh tồn với Tabemono, Kamakura và Kenshinto.", giverNpc,
                        3500, 4000, 3500, 4, 242);
                for (int i = 1; i < pairs.length; i++) {
                    int npc = pairs[i][0];
                    String desc;
                    if (i == 1) desc = "";
                    else if (i == 2) desc = "Nói chuyện với Tabemono";
                    else if (i == 7) desc = "Lưu tọa độ với Kamakura";
                    else if (i == 12) desc = "Gặp Kenshinto học cường hóa";
                    else if (i == pairs.length - 1) desc = "Quay về báo cáo Tajima";
                    else desc = "";
                    q.steps.add(new QuestStep(desc, "talk", npc, -1, pairs[i][1], -1));
                }
                yield q;
            }
            case 8 -> {
                QuestDef q = new QuestDef(8, "Gặp gỡ 3 Trường Ninja",
                        "Dùng Umayaki đến thăm Cô Toyotomi (Hirosaki), Thầy Ookamesama (Ookaza) và Thầy Kazeto (Haruna).", giverNpc,
                        5000, 5000, 5000, 5, 3);
                q.steps.add(new QuestStep("", "talk", -2, -1, -2, -1));
                q.steps.add(new QuestStep("Gặp Cô Toyotomi tại Trường Hirosaki", "talk", 9, -1, 1, -1));
                q.steps.add(new QuestStep("Gặp Thầy Ookamesama tại Trường Ookaza", "talk", 10, -1, 72, -1));
                q.steps.add(new QuestStep("Gặp Thầy Kazeto tại Trường Haruna", "talk", 11, -1, 27, -1));
                q.steps.add(new QuestStep("Quay về báo cáo trưởng làng Tajima", "talk", 12, -1, 22, -1));
                yield q;
            }
            case 9 -> {
                QuestDef q = new QuestDef(9, "Nhập học môn phái",
                        "Đến gặp Hiệu trưởng một trong 3 Trường (Hirosaki / Haruna / Ookaza) để chọn hệ phái Ninja.", giverNpc,
                        6000, 6000, 6000, 10, 4);
                q.steps.add(new QuestStep("Nhập học một môn phái tại Hiệu trưởng", "class", -1, -1, -1, -1));
                q.steps.add(new QuestStep("Dùng kỹ năng mới đánh 10 quái: ", "kill", -2, -1, -2, 10));
                q.steps.add(new QuestStep("Luyện tập thêm: ", "kill", -2, -1, -2, 10));
                q.steps.add(new QuestStep("Báo cáo Hiệu trưởng hoàn thành nhập học", "talk", -1, -1, -1, -1));
                yield q;
            }
            default -> buildGenericQuest(t, giverNpc, pairs);
        };
    }

    private static QuestDef buildGenericQuest(int t, int giverNpc, int[][] pairs) {
        int lastNpc = pairs[pairs.length - 1][0];
        int lastMap = pairs[pairs.length - 1][1];
        int lv = Math.min(80, 10 + (t - 9) * 2);
        String title = "Nhiệm vụ chính tuyến #" + (t + 1) + " (Lv." + lv + ")";
        String detail = "Thực hiện thử thách chiến đấu và báo cáo lại NPC phụ trách.";
        QuestDef q = new QuestDef(t, title, detail, giverNpc,
                2000 + t * 800, 3000 + t * 500, 2000 + t * 400, 5, Math.min(11, 2 + t / 5));

        for (int i = 1; i < pairs.length; i++) {
            int npc = pairs[i][0];
            int mp = pairs[i][1];
            boolean isLast = (i == pairs.length - 1);
            if (isLast) {
                q.steps.add(new QuestStep("Báo cáo hoàn thành cho NPC phụ trách", "talk", lastNpc, -1, lastMap, -1));
            } else if (npc == -2 && i == 1) {
                q.steps.add(new QuestStep("", "talk", -2, -1, -2, -1));
            } else if (npc == -2) {
                String mapHint = mp > 0 ? (" tại map #" + mp) : "";
                q.steps.add(new QuestStep("Tiêu diệt quái" + mapHint + ": ", "kill", -2, -1, mp, 12 + (t % 6) * 2));
            } else {
                q.steps.add(new QuestStep("Gặp NPC #" + npc + (mp > 0 ? " (map " + mp + ")" : ""), "talk", npc, -1, mp, -1));
            }
        }
        return q;
    }

    public QuestDef get(int taskId) {
        for (QuestDef q : quests) {
            if (q.taskId == taskId) {
                return q;
            }
        }
        return null;
    }

    public long[] levelExps() {
        return levelExps;
    }

    public int count() {
        return quests.size();
    }

    public static int resolvePrincipalNpcForClass(int nClass) {
        return switch (nClass) {
            case 1, 2 -> 9;  // Co Toyotomi (Hirosaki)
            case 3, 4 -> 10; // Thay Ookamesama (Ookaza)
            case 5, 6 -> 11; // Thay Kazeto (Haruna)
            default -> 9;
        };
    }

    public static boolean matchesNpc(int expectedNpcId, int clickedNpcId, int nClass) {
        if (expectedNpcId == -2) {
            return false;
        }
        if (expectedNpcId == -1) {
            if (nClass <= 0) {
                return clickedNpcId == 9 || clickedNpcId == 10 || clickedNpcId == 11;
            }
            return clickedNpcId == resolvePrincipalNpcForClass(nClass);
        }
        return expectedNpcId == clickedNpcId;
    }

    private List<int[][]> parseUpdateDataTaskTableAndExps(byte[] bytes) throws IOException {
        List<int[][]> table = new ArrayList<>();
        if (bytes == null || bytes.length < 25) {
            return table;
        }
        DataInputStream dis = new DataInputStream(new ByteArrayInputStream(bytes));
        try {
            dis.readByte(); // version
            for (int k = 0; k < 5; k++) {
                int len = dis.readInt();
                if (len < 0 || len > bytes.length) {
                    return table;
                }
                dis.skipBytes(len);
            }
            int taskCount = dis.readByte();
            for (int t = 0; t < taskCount; t++) {
                int stepCount = dis.readByte();
                int[][] pairs = new int[stepCount][2];
                for (int s = 0; s < stepCount; s++) {
                    pairs[s][0] = dis.readByte();
                    pairs[s][1] = dis.readByte();
                }
                table.add(pairs);
            }
            if (dis.available() >= 1) {
                int expCount = dis.readUnsignedByte();
                long[] exps = new long[expCount];
                for (int i = 0; i < expCount && dis.available() >= 8; i++) {
                    exps[i] = dis.readLong();
                }
                this.levelExps = exps;
            }
        } catch (EOFException ignored) {
        }
        return table;
    }

    private static int num(Object v, int fallback) {
        return v instanceof Number n ? n.intValue() : fallback;
    }
}
