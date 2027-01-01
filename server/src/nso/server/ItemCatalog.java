package nso.server;

import nso.protocol.JsonUtil;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Parses updateItem.bin templates and builds Solo Core NPC shops (data/rules/shops.json).
 */
public final class ItemCatalog {

    public static final class ItemTemplate {
        public final int id;
        public final byte type;
        public final byte gender;
        public final String name;
        public final int level;
        public final int part;
        public final boolean isUpToUp;

        public ItemTemplate(int id, byte type, byte gender, String name, int level, boolean isUpToUp) {
            this(id, type, gender, name, level, -1, isUpToUp);
        }

        public ItemTemplate(int id, byte type, byte gender, String name, int level, int part, boolean isUpToUp) {
            this.id = id;
            this.type = type;
            this.gender = gender;
            this.name = name;
            this.level = level;
            this.part = part;
            this.isUpToUp = isUpToUp;
        }

        public boolean isMagicWeapon() {
            if (type != 1 || name == null) {
                return false;
            }
            String lower = name.toLowerCase();
            return lower.contains("tiêu") || lower.contains("cung") || lower.contains("quạt");
        }

        public int inferSys() {
            if (type == 1 && name != null) {
                String lower = name.toLowerCase();
                if (lower.contains("kiếm") || lower.contains("tiêu")) {
                    return 1; // Hoa
                }
                if (lower.contains("dao") || lower.contains("kunai") || lower.contains("cung")) {
                    return 2; // Bang
                }
                if (lower.contains("đao") || lower.contains("quạt")) {
                    return 3; // Phong
                }
            }
            return (Math.abs(id) % 3) + 1;
        }

        /**
         * Matches J2ME by.b() || by.c() || by.d() for whether upgrade byte is serialized.
         */
        public boolean hasUpgradeByte() {
            return (type >= 0 && type <= 15) || (type >= 29 && type <= 34);
        }

        public boolean isEquipment() {
            return type >= 0 && type <= 9;
        }

        public boolean isStandardDropEquipment() {
            return isEquipment() && id >= 94 && id < 700;
        }
    }

    public static final class ShopEntry {
        public final int templateId;
        public final int priceYen;
        public final int priceXu;
        public final int priceLuong;

        public ShopEntry(int templateId, int priceYen, int priceXu, int priceLuong) {
            this.templateId = templateId;
            this.priceYen = priceYen;
            this.priceXu = priceXu;
            this.priceLuong = priceLuong;
        }
    }

    private final List<ItemTemplate> templates = new ArrayList<>();
    private final Map<Integer, List<ShopEntry>> shops = new LinkedHashMap<>();

    public ItemCatalog(byte[] updateItemBytes, Path rulesDir) throws IOException {
        if (updateItemBytes != null && updateItemBytes.length > 0) {
            parseUpdateItem(updateItemBytes);
        }
        loadOrBuildShops(rulesDir.resolve("shops.json"));
    }

    private void parseUpdateItem(byte[] bytes) throws IOException {
        DataInputStream dis = new DataInputStream(new ByteArrayInputStream(bytes));
        try {
            dis.readByte(); // itemVersion
            int optCount = dis.readUnsignedByte();
            for (int i = 0; i < optCount; i++) {
                dis.readUTF();
                dis.readByte();
            }
            int itemCount = dis.readShort();
            for (int i = 0; i < itemCount; i++) {
                byte type = dis.readByte();
                byte gender = dis.readByte();
                String name = dis.readUTF();
                dis.readUTF(); // description
                int level = dis.readUnsignedByte();
                dis.readShort(); // iconId
                int part = dis.readShort(); // part
                boolean isUpToUp = dis.readBoolean();
                templates.add(new ItemTemplate(i, type, gender, name, level, part, isUpToUp));
            }
        } catch (java.io.EOFException ignored) {
        }
    }

    @SuppressWarnings("unchecked")
    private void loadOrBuildShops(Path shopsFile) throws IOException {
        boolean changed = false;
        if (Files.exists(shopsFile)) {
            Map<String, Object> root = JsonUtil.parseObject(Files.readString(shopsFile));
            for (Map.Entry<String, Object> e : root.entrySet()) {
                int typeUi = Integer.parseInt(e.getKey());
                List<ShopEntry> entries = new ArrayList<>();
                if (e.getValue() instanceof List<?> list) {
                    for (Object o : list) {
                        if (o instanceof Map<?, ?> m) {
                            int tid = ((Number) m.get("templateId")).intValue();
                            int yen = ((Number) ((Map<String, Object>) m).getOrDefault("yen", 0)).intValue();
                            int xu = ((Number) ((Map<String, Object>) m).getOrDefault("xu", 0)).intValue();
                            int luong = ((Number) ((Map<String, Object>) m).getOrDefault("luong", 0)).intValue();
                            entries.add(new ShopEntry(tid, yen, xu, luong));
                        }
                    }
                }
                shops.put(typeUi, entries);
            }
        } else {
            changed = true;
        }

        Map<Integer, List<ShopEntry>> defaults = defaultShops();
        for (Map.Entry<Integer, List<ShopEntry>> def : defaults.entrySet()) {
            if (!shops.containsKey(def.getKey())) {
                shops.put(def.getKey(), def.getValue());
                changed = true;
            }
        }
        if (!changed) {
            return;
        }

        if (shopsFile.getParent() != null) {
            Files.createDirectories(shopsFile.getParent());
        }
        Map<String, Object> serialized = new LinkedHashMap<>();
        for (Map.Entry<Integer, List<ShopEntry>> e : shops.entrySet()) {
            List<Map<String, Object>> itemsJson = new ArrayList<>();
            for (ShopEntry se : e.getValue()) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("templateId", se.templateId);
                row.put("yen", se.priceYen);
                row.put("xu", se.priceXu);
                row.put("luong", se.priceLuong);
                itemsJson.add(row);
            }
            serialized.put(String.valueOf(e.getKey()), itemsJson);
        }
        Files.writeString(shopsFile, JsonUtil.stringify(serialized));
    }

    private static Map<Integer, List<ShopEntry>> defaultShops() {
        Map<Integer, List<ShopEntry>> m = new LinkedHashMap<>();
        m.put(6, List.of( // Duoc pham (Yen)
                new ShopEntry(13, 50, 0, 0),
                new ShopEntry(14, 200, 0, 0),
                new ShopEntry(15, 600, 0, 0),
                new ShopEntry(18, 50, 0, 0),
                new ShopEntry(19, 200, 0, 0),
                new ShopEntry(20, 600, 0, 0)
        ));
        m.put(7, List.of( // Duoc pham (Xu)
                new ShopEntry(16, 0, 1500, 0),
                new ShopEntry(17, 0, 3500, 0),
                new ShopEntry(21, 0, 1500, 0),
                new ShopEntry(22, 0, 3500, 0)
        ));
        m.put(8, List.of( // Thuc an (Yen)
                new ShopEntry(23, 80, 0, 0),
                new ShopEntry(24, 300, 0, 0),
                new ShopEntry(25, 800, 0, 0)
        ));
        m.put(9, List.of( // Thuc an (Xu)
                new ShopEntry(26, 0, 1200, 0),
                new ShopEntry(27, 0, 2500, 0),
                new ShopEntry(29, 0, 5000, 0)
        ));
        m.put(14, List.of( // Goosho Cua hang
                new ShopEntry(242, 0, 0, 5),   // Bao hiem so cap
                new ShopEntry(240, 0, 5000, 0), // Giay phep tay tiem nang
                new ShopEntry(241, 0, 5000, 0), // Giay phep tay ky nang
                new ShopEntry(215, 0, 2000, 0), // Tui vai cap 1
                new ShopEntry(34, 0, 3000, 0),  // Bach bien lenh
                new ShopEntry(35, 0, 1000, 0),  // Kha di lenh
                new ShopEntry(247, 0, 10000, 0),// Thoi bac
                new ShopEntry(280, 0, 5000, 0), // Lenh bai hang dong
                new ShopEntry(268, 0, 5000, 0)  // Ta thu lenh
        ));
        List<ShopEntry> books = new ArrayList<>();
        for (int id = 40; id <= 93; id++) {
            books.add(new ShopEntry(id, 500, 0, 0));
        }
        m.put(15, books); // Goosho Quay sach
        m.put(32, List.of( // Goosho Thoi trang
                new ShopEntry(258, 0, 0, 10), // Mat na Sasuke
                new ShopEntry(259, 0, 0, 10), // Mat na Muramasa
                new ShopEntry(246, 0, 0, 15)  // Doi den
        ));
        m.put(34, List.of( // Goosho Dac biet / Da cuong hoa & Bao hiem
                new ShopEntry(3, 500, 0, 0),
                new ShopEntry(4, 1500, 0, 0),
                new ShopEntry(5, 4000, 0, 0),
                new ShopEntry(242, 0, 0, 2),   // Bao hiem so cap
                new ShopEntry(284, 0, 0, 5),   // Bao hiem trung cap
                new ShopEntry(285, 0, 0, 10),  // Bao hiem cao cap
                new ShopEntry(263, 0, 2500, 0)
        ));
        m.put(20, List.of( // Binh khi (Vu khi)
                new ShopEntry(194, 100, 0, 0),
                new ShopEntry(94, 0, 5000, 0),
                new ShopEntry(99, 0, 5000, 0),
                new ShopEntry(104, 0, 5000, 0),
                new ShopEntry(109, 0, 5000, 0),
                new ShopEntry(114, 0, 5000, 0),
                new ShopEntry(119, 0, 5000, 0)
        ));
        m.put(21, List.of(new ShopEntry(203, 500, 0, 0), new ShopEntry(204, 500, 0, 0))); // Non
        m.put(22, List.of(new ShopEntry(201, 500, 0, 0), new ShopEntry(202, 500, 0, 0))); // Ao
        m.put(23, List.of(new ShopEntry(199, 400, 0, 0), new ShopEntry(200, 400, 0, 0),
                new ShopEntry(144, 0, 3000, 0), new ShopEntry(145, 0, 3000, 0))); // Gang
        m.put(24, List.of(new ShopEntry(197, 400, 0, 0), new ShopEntry(198, 400, 0, 0),
                new ShopEntry(134, 0, 3000, 0), new ShopEntry(135, 0, 3000, 0))); // Quan
        m.put(25, List.of(new ShopEntry(195, 300, 0, 0), new ShopEntry(196, 300, 0, 0),
                new ShopEntry(124, 0, 2500, 0), new ShopEntry(125, 0, 2500, 0))); // Giay
        m.put(26, List.of(new ShopEntry(208, 600, 0, 0))); // Lien
        m.put(27, List.of(new ShopEntry(207, 600, 0, 0))); // Nhan
        m.put(28, List.of(new ShopEntry(206, 600, 0, 0), new ShopEntry(179, 0, 3500, 0))); // Ngoc boi
        m.put(29, List.of(new ShopEntry(205, 600, 0, 0), new ShopEntry(174, 0, 3500, 0))); // Phu
        return m;
    }

    public ItemTemplate get(int templateId) {
        if (templateId >= 0 && templateId < templates.size()) {
            return templates.get(templateId);
        }
        return null;
    }

    public List<ShopEntry> getShop(int typeUi) {
        return shops.getOrDefault(typeUi, Collections.emptyList());
    }

    public List<ItemTemplate> allTemplates() {
        return Collections.unmodifiableList(templates);
    }

    public int count() {
        return templates.size();
    }
}
