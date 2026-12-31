package nso.server;

/**
 * Handles local chat slash-commands for testing and solo tuning when enabled in ProgressionConfig.
 */
public final class GmCommandHandler {

    private GmCommandHandler() {}

    public static final class GmResult {
        public final String message;
        public final int updatedBagSlot;

        public GmResult(String message, int updatedBagSlot) {
            this.message = message;
            this.updatedBagSlot = updatedBagSlot;
        }
    }

    public static GmResult handle(
            String rawCommand,
            OfflineProfile.CharacterData character,
            ProgressionConfig config,
            CatalogStore catalogs
    ) {
        if (!config.allowGmCommands) {
            return new GmResult("Lệnh GM đang tắt trong config/progression.json", -1);
        }
        if (character == null) {
            return new GmResult("Chưa chọn nhân vật.", -1);
        }

        String[] parts = rawCommand.trim().split("\\s+");
        String cmd = parts[0].toLowerCase();

        return switch (cmd) {
            case "/help" -> new GmResult(
                    "GM: /addxp, /xu, /yen, /luong, /item <id> [sl], /tele <map>, /maps, /heal, /boss, /hangdong [lv], /loidai, /quest, /task <id>, /resettask",
                    -1);
            case "/maps" -> new GmResult("Maps (" + catalogs.availableZoneIds().size() + "): " + catalogs.availableZoneIds(), -1);
            case "/addxp" -> {
                if (catalogs.quests() != null) {
                    character.bindLevelExps(catalogs.quests().levelExps());
                }
                long amount = parts.length >= 2 ? parseLong(parts[1], 1000L) : 1000L;
                boolean leveled = character.addExpAndCheckLevelUp(amount);
                yield new GmResult("Đã cộng " + amount + " XP (Lv." + character.level + (leveled ? " - LÊN CẤP!" : "") + ")", -1);
            }
            case "/xu" -> {
                int amount = parts.length >= 2 ? parseInt(parts[1], 10000) : 10000;
                character.xu = Math.max(0, character.xu + amount);
                yield new GmResult("Xu hiện tại: " + character.xu, -1);
            }
            case "/yen" -> {
                int amount = parts.length >= 2 ? parseInt(parts[1], 10000) : 10000;
                character.yen = Math.max(0, character.yen + amount);
                yield new GmResult("Yên hiện tại: " + character.yen, -1);
            }
            case "/luong" -> {
                int amount = parts.length >= 2 ? parseInt(parts[1], 100) : 100;
                character.luong = Math.max(0, character.luong + amount);
                yield new GmResult("Lượng hiện tại: " + character.luong, -1);
            }
            case "/item" -> {
                if (parts.length < 2) {
                    yield new GmResult("Cú pháp: /item <templateId> [soLuong]", -1);
                }
                int id = parseInt(parts[1], -1);
                int qty = parts.length >= 3 ? Math.max(1, parseInt(parts[2], 1)) : 1;
                if (id < 0) {
                    yield new GmResult("ID vật phẩm không hợp lệ.", -1);
                }
                int slot = character.addBagItem(id, qty, false, catalogs.items());
                if (slot < 0) {
                    yield new GmResult("Hành trang đã đầy.", -1);
                }
                ItemCatalog.ItemTemplate tpl = catalogs.items().get(id);
                String name = tpl != null ? tpl.name : ("Item #" + id);
                yield new GmResult("Đã nhận " + qty + "x " + name, slot);
            }
            case "/heal" -> {
                character.hp = character.maxHp;
                character.mp = character.maxMp;
                yield new GmResult("Đã hồi đầy HP/MP.", -1);
            }
            case "/tele" -> {
                if (parts.length < 2) {
                    yield new GmResult("Cú pháp: /tele <mapId>", -1);
                }
                int mapId = parseInt(parts[1], -1);
                if (mapId < 0 || !catalogs.hasZone(mapId)) {
                    yield new GmResult("Map " + mapId + " chưa có Zone Layout trong data/zones/.", -1);
                }
                character.mapId = mapId;
                yield new GmResult("Đã dịch chuyển tới map " + mapId, -1);
            }
            default -> new GmResult("Lệnh không hợp lệ. Gõ /help để xem danh sách lệnh GM.", -1);
        };
    }

    private static int parseInt(String s, int fallback) {
        try {
            return Integer.parseInt(s);
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private static long parseLong(String s, long fallback) {
        try {
            return Long.parseLong(s);
        } catch (NumberFormatException e) {
            return fallback;
        }
    }
}
