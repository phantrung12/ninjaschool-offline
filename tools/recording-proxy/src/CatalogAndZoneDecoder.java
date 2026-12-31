package nso.proxy;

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
import java.util.TreeMap;

/**
 * Decodes captured Static Catalogs (updateMap/Skill/Item.bin) and MAP_INFO binary dumps
 * into readable JSON reference files and data/zones/map_<id>.json layouts.
 */
public final class CatalogAndZoneDecoder {

    public static void main(String[] args) throws IOException {
        Path baseDir = args.length >= 1 ? Path.of(args[0]) : Path.of(".");
        decodeAll(baseDir);
    }

    public static void decodeAll(Path baseDir) throws IOException {
        Path dataDir = baseDir.resolve("data");
        Path catalogsDir = dataDir.resolve("catalogs");
        Path zonesDir = dataDir.resolve("zones");
        Files.createDirectories(catalogsDir);
        Files.createDirectories(zonesDir);

        Map<String, Object> summary = new LinkedHashMap<>();

        Path updateDataPath = catalogsDir.resolve("updateData.bin");
        if (Files.exists(updateDataPath)) {
            summary.putAll(decodeUpdateData(Files.readAllBytes(updateDataPath)));
        }

        Path updateMapPath = catalogsDir.resolve("updateMap.bin");
        if (Files.exists(updateMapPath)) {
            summary.putAll(decodeUpdateMap(Files.readAllBytes(updateMapPath)));
        }

        Path updateItemPath = catalogsDir.resolve("updateItem.bin");
        if (Files.exists(updateItemPath)) {
            summary.putAll(decodeUpdateItem(Files.readAllBytes(updateItemPath)));
        }

        Files.writeString(catalogsDir.resolve("catalog_summary.json"), JsonUtil.stringify(summary));

        Map<Integer, Map<String, Object>> zones = new TreeMap<>();
        try (var stream = Files.list(zonesDir)) {
            List<Path> bins = stream
                    .filter(p -> p.getFileName().toString().startsWith("captured_") && p.getFileName().toString().endsWith(".bin"))
                    .sorted()
                    .toList();
            for (Path bin : bins) {
                Map<String, Object> zone = decodeZone(Files.readAllBytes(bin));
                int mapId = ((Number) zone.get("mapId")).intValue();
                zones.put(mapId, zone);
            }
        }

        linkPortalsFromSessionLogs(baseDir.resolve("captures"), zones);
        extractSprites(baseDir.resolve("captures/packets"), dataDir.resolve("sprites"));

        for (Map.Entry<Integer, Map<String, Object>> entry : zones.entrySet()) {
            Path out = zonesDir.resolve("map_" + entry.getKey() + ".json");
            Files.writeString(out, JsonUtil.stringify(entry.getValue()));
        }

        System.out.println("Decoded catalog_summary.json and " + zones.size() + " map_<id>.json zone layouts.");
    }

    private static Map<String, Object> decodeUpdateData(byte[] bytes) throws IOException {
        Map<String, Object> out = new LinkedHashMap<>();
        DataInputStream dis = new DataInputStream(new ByteArrayInputStream(bytes));
        try {
            byte dataVersion = dis.readByte();
            out.put("dataVersion", (int) dataVersion);
            for (int k = 0; k < 5; k++) {
                int len = dis.readInt();
                if (len > 0) {
                    dis.skipBytes(len);
                }
            }
            int taskCount = dis.readByte();
            List<Map<String, Object>> tasks = new ArrayList<>();
            for (int t = 0; t < Math.max(0, taskCount); t++) {
                int stepCount = dis.readByte();
                List<Map<String, Object>> steps = new ArrayList<>();
                for (int s = 0; s < Math.max(0, stepCount); s++) {
                    byte npcId = dis.readByte();
                    byte mapId = dis.readByte();
                    Map<String, Object> st = new LinkedHashMap<>();
                    st.put("npcId", (int) npcId);
                    st.put("mapId", (int) mapId);
                    steps.add(st);
                }
                Map<String, Object> task = new LinkedHashMap<>();
                task.put("taskId", t);
                task.put("steps", steps);
                tasks.add(task);
            }
            out.put("tasks", tasks);
        } catch (EOFException ignored) {
        }
        return out;
    }

    private static Map<String, Object> decodeUpdateMap(byte[] bytes) throws IOException {
        DataInputStream dis = new DataInputStream(new ByteArrayInputStream(bytes));
        byte mapVersion = dis.readByte();
        int mapCount = dis.readUnsignedByte();
        List<Map<String, Object>> mapNames = new ArrayList<>(mapCount);
        for (int i = 0; i < mapCount; i++) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", i);
            m.put("name", dis.readUTF());
            mapNames.add(m);
        }

        int npcCount = dis.readByte();
        List<Map<String, Object>> npcs = new ArrayList<>(Math.max(0, npcCount));
        for (int i = 0; i < npcCount; i++) {
            Map<String, Object> npc = new LinkedHashMap<>();
            npc.put("id", i);
            npc.put("name", dis.readUTF());
            npc.put("headId", (int) dis.readShort());
            npc.put("bodyId", (int) dis.readShort());
            npc.put("legId", (int) dis.readShort());
            int menuCount = dis.readByte();
            List<List<String>> menus = new ArrayList<>();
            for (int m = 0; m < menuCount; m++) {
                int optCount = dis.readByte();
                List<String> opts = new ArrayList<>();
                for (int o = 0; o < optCount; o++) {
                    opts.add(dis.readUTF());
                }
                menus.add(opts);
            }
            npc.put("menus", menus);
            npcs.add(npc);
        }

        int mobCount = dis.readShort();
        List<Map<String, Object>> mobs = new ArrayList<>(Math.max(0, mobCount));
        for (int i = 0; i < mobCount; i++) {
            Map<String, Object> mob = new LinkedHashMap<>();
            mob.put("id", i);
            mob.put("type", (int) dis.readByte());
            mob.put("name", dis.readUTF());
            mob.put("hp", dis.readInt());
            mob.put("rangeMove", (int) dis.readByte());
            mob.put("speed", (int) dis.readByte());
            mobs.add(mob);
        }

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("mapVersion", (int) mapVersion);
        out.put("maps", mapNames);
        out.put("npcTemplates", npcs);
        out.put("mobTemplates", mobs);
        return out;
    }

    private static Map<String, Object> decodeUpdateItem(byte[] bytes) throws IOException {
        DataInputStream dis = new DataInputStream(new ByteArrayInputStream(bytes));
        byte itemVersion = dis.readByte();
        int optCount = dis.readUnsignedByte();
        List<Map<String, Object>> options = new ArrayList<>(optCount);
        for (int i = 0; i < optCount; i++) {
            Map<String, Object> opt = new LinkedHashMap<>();
            opt.put("id", i);
            opt.put("name", dis.readUTF());
            opt.put("type", (int) dis.readByte());
            options.add(opt);
        }

        int itemCount = dis.readShort();
        List<Map<String, Object>> items = new ArrayList<>(Math.max(0, itemCount));
        for (int i = 0; i < itemCount; i++) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", i);
            item.put("type", (int) dis.readByte());
            item.put("gender", (int) dis.readByte());
            item.put("name", dis.readUTF());
            item.put("description", dis.readUTF());
            item.put("level", dis.readUnsignedByte());
            item.put("iconId", (int) dis.readShort());
            item.put("part", (int) dis.readShort());
            item.put("isUpToUp", dis.readBoolean());
            items.add(item);
        }

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("itemVersion", (int) itemVersion);
        out.put("itemOptions", options);
        out.put("items", items);
        return out;
    }

    static Map<String, Object> decodeZone(byte[] raw) throws IOException {
        DataInputStream dis = new DataInputStream(new ByteArrayInputStream(raw));
        int mapId = dis.readUnsignedByte();
        byte tileId = dis.readByte();
        byte bgId = dis.readByte();
        byte typeMap = dis.readByte();
        String mapName = dis.readUTF();
        byte zoneId = dis.readByte();

        short spawnX = dis.readShort();
        short spawnY = dis.readShort();

        int wpCount = dis.readByte();
        List<Map<String, Object>> portals = new ArrayList<>();
        for (int i = 0; i < wpCount; i++) {
            Map<String, Object> wp = new LinkedHashMap<>();
            wp.put("index", i);
            wp.put("minX", (int) dis.readShort());
            wp.put("minY", (int) dis.readShort());
            wp.put("maxX", (int) dis.readShort());
            wp.put("maxY", (int) dis.readShort());
            wp.put("targetMapId", -1);
            wp.put("targetX", -1);
            wp.put("targetY", -1);
            portals.add(wp);
        }

        int mobCount = dis.readByte();
        List<Map<String, Object>> mobs = new ArrayList<>();
        for (int i = 0; i < mobCount; i++) {
            Map<String, Object> mob = new LinkedHashMap<>();
            mob.put("mobId", i);
            mob.put("isDisable", dis.readBoolean());
            mob.put("isDontMove", dis.readBoolean());
            mob.put("isFire", dis.readBoolean());
            mob.put("isIce", dis.readBoolean());
            mob.put("isWind", dis.readBoolean());
            mob.put("templateId", (int) dis.readShort());
            mob.put("sys", (int) dis.readByte());
            mob.put("hp", dis.readInt());
            mob.put("level", dis.readUnsignedByte());
            mob.put("maxHp", dis.readInt());
            mob.put("x", (int) dis.readShort());
            mob.put("y", (int) dis.readShort());
            mob.put("status", (int) dis.readByte());
            mob.put("levelBoss", (int) dis.readByte());
            mob.put("isBoss", dis.readBoolean());
            mobs.add(mob);
        }

        int buoyCount = dis.readByte();
        List<Map<String, Object>> buoys = new ArrayList<>();
        for (int i = 0; i < buoyCount; i++) {
            Map<String, Object> b = new LinkedHashMap<>();
            b.put("name", dis.readUTF());
            b.put("x", (int) dis.readShort());
            b.put("y", (int) dis.readShort());
            buoys.add(b);
        }

        int npcCount = dis.readByte();
        List<Map<String, Object>> npcs = new ArrayList<>();
        for (int i = 0; i < npcCount; i++) {
            Map<String, Object> npc = new LinkedHashMap<>();
            npc.put("status", (int) dis.readByte());
            npc.put("x", (int) dis.readShort());
            npc.put("y", (int) dis.readShort());
            npc.put("templateId", (int) dis.readByte());
            npcs.add(npc);
        }

        int itemCount = dis.readByte();
        for (int i = 0; i < itemCount; i++) {
            dis.readShort();
            dis.readShort();
            dis.readShort();
            dis.readShort();
        }

        String bgItemName = "";
        List<Map<String, Object>> stands = new ArrayList<>();
        try {
            bgItemName = dis.readUTF();
            int standCount = dis.readUnsignedByte();
            for (int i = 0; i < standCount; i++) {
                Map<String, Object> st = new LinkedHashMap<>();
                st.put("x", dis.readUnsignedByte());
                st.put("y", dis.readUnsignedByte());
                stands.add(st);
            }
        } catch (EOFException ignored) {
        }

        Map<String, Object> zone = new LinkedHashMap<>();
        zone.put("mapId", mapId);
        zone.put("mapName", mapName);
        zone.put("tileId", (int) tileId);
        zone.put("bgId", (int) bgId);
        zone.put("typeMap", (int) typeMap);
        zone.put("zoneId", (int) zoneId);
        zone.put("spawnX", (int) spawnX);
        zone.put("spawnY", (int) spawnY);
        zone.put("portals", portals);
        zone.put("mobs", mobs);
        zone.put("buoys", buoys);
        zone.put("npcs", npcs);
        zone.put("bgItemName", bgItemName);
        zone.put("stands", stands);
        return zone;
    }

    /**
     * Infers portal links when two captured sessions walked consecutively from map A to map B:
     * matches the closest edge portal of map A to player arrival/departure patterns if logs show transitions.
     */
    @SuppressWarnings("unchecked")
    private static void linkPortalsFromSessionLogs(Path capturesDir, Map<Integer, Map<String, Object>> zones)
            throws IOException {
        if (!Files.exists(capturesDir)) {
            return;
        }
        java.util.regex.Pattern subPattern = java.util.regex.Pattern.compile("sub=\\s*(-?\\d+)");
        try (var logs = Files.list(capturesDir)) {
            for (Path log : logs.filter(p -> p.getFileName().toString().endsWith(".log")).sorted().toList()) {
                List<Integer> visitedMaps = new ArrayList<>();
                boolean sawPortalCmd = false;
                for (String line : Files.readAllLines(log)) {
                    if (line.contains("C->S") && line.contains("cmd= -17")) {
                        sawPortalCmd = true;
                    } else if (line.contains("S->C") && line.contains("cmd= -18")) {
                        var m = subPattern.matcher(line);
                        if (m.find()) {
                            int mapId = Integer.parseInt(m.group(1));
                            if (sawPortalCmd && !visitedMaps.isEmpty()) {
                                int prevMap = visitedMaps.get(visitedMaps.size() - 1);
                                if (prevMap != mapId) {
                                    linkFirstAvailablePortal(zones.get(prevMap), zones.get(mapId));
                                    linkFirstAvailablePortal(zones.get(mapId), zones.get(prevMap));
                                }
                            }
                            visitedMaps.add(mapId);
                            sawPortalCmd = false;
                        }
                    }
                }
            }
        }
    }

    private static void extractSprites(Path packetsDir, Path spritesDir) throws IOException {
        if (!Files.exists(packetsDir)) {
            return;
        }
        Files.createDirectories(spritesDir);
        int count = 0;
        try (var stream = Files.list(packetsDir)) {
            for (Path p : stream.filter(f -> f.getFileName().toString().endsWith("cmd-28.bin")).toList()) {
                byte[] data = Files.readAllBytes(p);
                if (data.length < 6) {
                    continue;
                }
                byte sub = data[0];
                DataInputStream dis = new DataInputStream(new ByteArrayInputStream(data, 1, data.length - 1));
                if (sub == -115 && data.length >= 9) {
                    int id = dis.readInt();
                    byte[] body = java.util.Arrays.copyOfRange(data, 1, data.length);
                    Files.write(spritesDir.resolve("img_" + id + ".bin"), body);
                    count++;
                } else if (sub == -108 && data.length >= 9) {
                    int mobId = dis.readUnsignedShort();
                    byte[] body = java.util.Arrays.copyOfRange(data, 1, data.length);
                    Files.write(spritesDir.resolve("mob_" + mobId + ".bin"), body);
                    count++;
                }
            }
        }
        System.out.println("Extracted " + count + " sprite payloads to " + spritesDir.toAbsolutePath());
    }

    @SuppressWarnings("unchecked")
    private static void linkFirstAvailablePortal(Map<String, Object> fromZone, Map<String, Object> toZone) {
        if (fromZone == null || toZone == null) {
            return;
        }
        int targetId = ((Number) toZone.get("mapId")).intValue();
        List<Map<String, Object>> portals = (List<Map<String, Object>>) fromZone.get("portals");
        for (Map<String, Object> wp : portals) {
            if (((Number) wp.get("targetMapId")).intValue() == targetId) {
                return; // already linked
            }
        }
        for (Map<String, Object> wp : portals) {
            if (((Number) wp.get("targetMapId")).intValue() < 0) {
                wp.put("targetMapId", targetId);
                wp.put("targetX", toZone.get("spawnX"));
                wp.put("targetY", toZone.get("spawnY"));
                return;
            }
        }
    }
}
