package nso.server;

import nso.protocol.JsonUtil;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Generates fallback map_<id>.json Zone Layouts from embedded /map/* tile terrains inside the
 * patched JAR and updateMap.bin metadata for maps not yet captured via RecordingProxy.
 */
public final class MapGenerator {

    private static final int TILE_PX = 24;

    private static final class MobTpl {
        final int id;
        final int hp;

        MobTpl(int id, int hp) {
            this.id = id;
            this.hp = Math.max(100, hp);
        }
    }

    // Exact NSO world portal rects and landing coordinates: [minX, minY, maxX, maxY, targetMapId, targetX, targetY]
    private static final Map<Integer, List<int[]>> WORLD_PORTALS = new LinkedHashMap<>();

    static {
        WORLD_PORTALS.put(3, List.of(new int[]{0, 240, 24, 288, 1, 1875, 360}, new int[]{1416, 216, 1440, 264, 4, 45, 216}));
        WORLD_PORTALS.put(4, List.of(new int[]{0, 168, 24, 216, 3, 1395, 264}, new int[]{2856, 168, 2880, 216, 5, 45, 144}));
        WORLD_PORTALS.put(5, List.of(new int[]{0, 96, 24, 144, 4, 2835, 216}, new int[]{635, 24, 683, 72, 7, 1731, 288}));
        WORLD_PORTALS.put(7, List.of(new int[]{0, 144, 24, 192, 6, 445, 1694}, new int[]{1707, 240, 1755, 288, 5, 659, 72}, new int[]{5976, 240, 6000, 288, 8, 45, 168}));
        WORLD_PORTALS.put(8, List.of(new int[]{0, 120, 24, 168, 7, 5955, 288}, new int[]{1896, 216, 1920, 264, 9, 45, 288}));
        WORLD_PORTALS.put(9, List.of(new int[]{0, 240, 24, 288, 8, 1872, 264}, new int[]{1896, 216, 1920, 264, 10, 57, 264}));
        WORLD_PORTALS.put(11, List.of(new int[]{912, 24, 936, 72, 10, 1602, 264}, new int[]{936, 672, 960, 720, 12, 45, 264}));
        WORLD_PORTALS.put(12, List.of(new int[]{0, 216, 24, 264, 11, 915, 720}, new int[]{2136, 240, 2160, 288, 57, 45, 192}));
        WORLD_PORTALS.put(13, List.of(new int[]{0, 144, 24, 192, 57, 565, 264}, new int[]{936, 408, 960, 456, 14, 45, 216}));
        WORLD_PORTALS.put(14, List.of(new int[]{0, 168, 24, 216, 13, 915, 456}, new int[]{1896, 216, 1920, 264, 15, 45, 168}));
        WORLD_PORTALS.put(15, List.of(new int[]{0, 120, 24, 168, 14, 1875, 264}, new int[]{1416, 96, 1440, 144, 16, 45, 288}));
        WORLD_PORTALS.put(16, List.of(new int[]{0, 240, 24, 288, 15, 1395, 144}, new int[]{936, 120, 960, 168, 17, 45, 264}));
        WORLD_PORTALS.put(20, List.of(new int[]{170, 0, 218, 48, 6, 263, 1862}));
        WORLD_PORTALS.put(25, List.of(new int[]{0, 168, 24, 216, 23, 675, 120}, new int[]{2376, 216, 2400, 264, 26, 45, 240}));
        WORLD_PORTALS.put(26, List.of(new int[]{0, 192, 24, 240, 25, 2355, 264}, new int[]{3576, 192, 3600, 240, 27, 45, 408}));
        WORLD_PORTALS.put(28, List.of(new int[]{0, 240, 24, 288, 27, 2835, 384}, new int[]{1176, 24, 1200, 72, 60, 45, 120}));
        WORLD_PORTALS.put(29, List.of(new int[]{0, 864, 24, 912, 60, 445, 264}, new int[]{1512, 840, 1536, 888, 30, 45, 240}));
        WORLD_PORTALS.put(30, List.of(new int[]{0, 192, 24, 240, 29, 1491, 888}, new int[]{2856, 240, 2880, 288, 31, 45, 264}));
        WORLD_PORTALS.put(31, List.of(new int[]{0, 216, 24, 264, 30, 2835, 288}, new int[]{2376, 216, 2400, 264, 32, 45, 384}));
        WORLD_PORTALS.put(43, List.of(new int[]{0, 408, 24, 456, 41, 1995, 528}, new int[]{2640, 192, 2664, 240, 44, 45, 672}));
        WORLD_PORTALS.put(44, List.of(new int[]{0, 624, 24, 672, 43, 2619, 240}, new int[]{1584, 432, 1608, 480, 45, 59, 96}));
        WORLD_PORTALS.put(49, List.of(new int[]{0, 288, 24, 336, 50, 2211, 432}, new int[]{2376, 408, 2400, 456, 51, 45, 240}));
        WORLD_PORTALS.put(50, List.of(new int[]{0, 432, 24, 480, 48, 2859, 336}, new int[]{2232, 384, 2256, 432, 49, 45, 336}));
        WORLD_PORTALS.put(51, List.of(new int[]{0, 192, 24, 240, 49, 2355, 456}, new int[]{1656, 240, 1680, 288, 52, 45, 384}));
        WORLD_PORTALS.put(52, List.of(new int[]{0, 336, 24, 384, 51, 1635, 288}, new int[]{2880, 240, 2904, 288, 64, 45, 816}));
        WORLD_PORTALS.put(57, List.of(new int[]{0, 144, 24, 192, 12, 2115, 288}, new int[]{576, 216, 600, 264, 13, 45, 192}));
        WORLD_PORTALS.put(60, List.of(new int[]{0, 72, 24, 120, 28, 1155, 72}, new int[]{456, 216, 480, 264, 29, 45, 912}));
        WORLD_PORTALS.put(63, List.of(new int[]{0, 0, 24, 48, 46, 1419, 672}));
        WORLD_PORTALS.put(64, List.of(new int[]{0, 768, 24, 816, 52, 2859, 288}));
        WORLD_PORTALS.put(68, List.of(new int[]{0, 624, 24, 672, 38, 1875, 288}, new int[]{1296, 360, 1320, 408, 59, 45, 168}));
        WORLD_PORTALS.put(133, List.of(new int[]{0, 192, 24, 240, 22, 45, 168}, new int[]{264, 192, 288, 240, 1, 45, 384}));
    }

    private MapGenerator() {}

    /**
     * Generates missing map_<id>.json files inside zonesDir without overwriting real proxy captures.
     */
    public static int generateMissingZones(Path jarPath, byte[] updateMapBytes, Path zonesDir) throws IOException {
        if (jarPath == null || !Files.exists(jarPath) || updateMapBytes == null || updateMapBytes.length == 0) {
            return 0;
        }
        Files.createDirectories(zonesDir);

        List<String> mapNames = new ArrayList<>();
        List<MobTpl> mobTemplates = new ArrayList<>();
        parseMapAndMobMeta(updateMapBytes, mapNames, mobTemplates);

        int created = 0;
        try (ZipFile zip = new ZipFile(jarPath.toFile())) {
            Enumeration<? extends ZipEntry> entries = zip.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                String name = entry.getName();
                if (!name.startsWith("map/") || entry.isDirectory()) {
                    continue;
                }
                String idPart = name.substring(4);
                int mapId;
                try {
                    mapId = Integer.parseInt(idPart);
                } catch (NumberFormatException ignored) {
                    continue;
                }
                Path out = zonesDir.resolve("map_" + mapId + ".json");
                if (Files.exists(out)) {
                    continue;
                }
                byte[] mapBytes;
                try (InputStream is = zip.getInputStream(entry)) {
                    mapBytes = is.readAllBytes();
                }
                Map<String, Object> zone = buildZoneFromTerrain(mapId, mapNames, mobTemplates, mapBytes);
                if (zone != null) {
                    Files.writeString(out, JsonUtil.stringify(zone));
                    created++;
                }
            }
        }
        return created;
    }

    private static Map<String, Object> buildZoneFromTerrain(
            int mapId, List<String> mapNames, List<MobTpl> mobTemplates, byte[] mapBytes
    ) {
        if (mapBytes.length < 4) {
            return null;
        }
        int width = mapBytes[0] & 0xFF;
        int height = mapBytes[1] & 0xFF;
        if (width <= 0 || height <= 0 || mapBytes.length < 2 + width * height) {
            return null;
        }

        List<int[]> surfaces = new ArrayList<>();
        for (int y = 2; y < height; y++) {
            for (int x = 2; x < width - 2; x++) {
                int cur = mapBytes[2 + y * width + x] & 0xFF;
                int above = mapBytes[2 + (y - 1) * width + x] & 0xFF;
                if (cur > 0 && above == 0) {
                    surfaces.add(new int[]{x * TILE_PX + 12, y * TILE_PX});
                }
            }
        }
        if (surfaces.isEmpty()) {
            surfaces.add(new int[]{Math.max(48, width * TILE_PX / 2), Math.max(48, (height - 2) * TILE_PX)});
        }

        int[] spawn = pickPointNearFraction(surfaces, width * TILE_PX, 0.15);
        int worldW = width * TILE_PX;

        List<Map<String, Object>> portals = new ArrayList<>();
        List<int[]> specPortals = WORLD_PORTALS.get(mapId);
        if (specPortals != null) {
            for (int i = 0; i < specPortals.size(); i++) {
                int[] sp = specPortals.get(i);
                portals.add(portalMap(i, sp[0], sp[1], sp[2], sp[3], sp[4], sp[5], sp[6]));
            }
        } else {
            int leftTarget = Math.max(1, mapId - 1);
            int rightTarget = Math.min(72, mapId + 1);
            int[] leftSpot = surfaces.get(0);
            int[] rightSpot = surfaces.get(surfaces.size() - 1);
            portals.add(portalMap(0, 0, Math.max(0, leftSpot[1] - 48), 24, leftSpot[1] + 24, leftTarget, -1, -1));
            portals.add(portalMap(1, Math.max(24, worldW - 24), Math.max(0, rightSpot[1] - 48), worldW, rightSpot[1] + 24, rightTarget, -1, -1));
        }

        boolean isVillage = mapId == 43;
        List<Map<String, Object>> mobs = new ArrayList<>();
        List<Map<String, Object>> npcs = new ArrayList<>();

        if (isVillage) {
            int[][] villageNpcs = {
                {26, 2388, 408}, {5, 1596, 240}, {6, 1596, 144}, {13, 2172, 312}, {13, 396, 408},
                {3, 636, 384}, {31, 180, 240}, {31, 804, 192}, {31, 1380, 456}, {31, 1980, 336},
                {31, 2508, 384}, {24, 1596, 408}, {21, 1140, 336}, {4, 636, 288}, {7, 180, 432},
                {7, 2580, 240}
            };
            for (int[] vn : villageNpcs) {
                Map<String, Object> npc = new LinkedHashMap<>();
                npc.put("status", 1);
                npc.put("x", vn[1]);
                npc.put("y", vn[2]);
                npc.put("templateId", vn[0]);
                npcs.add(npc);
            }
            spawn = new int[]{180, 432};
        } else {
            if (mapId == 8) {
                npcs.add(npcMap(15, 1596, 96)); // Fujiwara
            } else if (mapId == 31) {
                npcs.add(npcMap(14, 2028, 96)); // Hashimoto
            }
            int mobCount = 8;
            int levelEstimate = Math.max(1, Math.min(80, mapId));
            int tplId = pickMobTemplateId(mapId, mobTemplates);
            int mobHp = tplId < mobTemplates.size() ? mobTemplates.get(tplId).hp : levelEstimate * 250;
            for (int i = 0; i < mobCount; i++) {
                int[] pos = pickPointNearFraction(surfaces, worldW, 0.22 + i * 0.08);
                Map<String, Object> mob = new LinkedHashMap<>();
                mob.put("mobId", i);
                mob.put("isDisable", false);
                mob.put("isDontMove", false);
                mob.put("isFire", false);
                mob.put("isIce", false);
                mob.put("isWind", false);
                mob.put("sys", (i % 3) + 1);
                mob.put("templateId", tplId);
                mob.put("hp", mobHp);
                mob.put("level", levelEstimate);
                mob.put("maxHp", mobHp);
                mob.put("x", pos[0]);
                mob.put("y", pos[1]);
                mob.put("status", 5);
                mob.put("levelBoss", i == mobCount - 1 ? 1 : 0);
                mob.put("isBoss", false);
                mobs.add(mob);
            }
        }

        String mapName = (mapId >= 0 && mapId < mapNames.size()) ? mapNames.get(mapId) : ("Map " + mapId);
        Map<String, Object> z = new LinkedHashMap<>();
        z.put("mapId", mapId);
        z.put("mapName", mapName);
        z.put("tileId", guessTileId(mapId));
        z.put("bgId", guessBgId(mapId));
        boolean blockWorldMap = (mapId == 0 || mapId == 56 || mapId >= 73);
        z.put("typeMap", blockWorldMap ? 1 : 0);
        z.put("zoneId", 0);
        z.put("spawnX", spawn[0]);
        z.put("spawnY", spawn[1]);
        z.put("portals", portals);
        z.put("mobs", mobs);
        z.put("buoys", List.of());
        z.put("npcs", npcs);
        z.put("bgItemName", mapName);
        z.put("stands", List.of());
        return z;
    }

    private static Map<String, Object> npcMap(int templateId, int x, int y) {
        Map<String, Object> npc = new LinkedHashMap<>();
        npc.put("status", 1);
        npc.put("x", x);
        npc.put("y", y);
        npc.put("templateId", templateId);
        return npc;
    }

    private static int guessTileId(int mapId) {
        if ((mapId >= 3 && mapId <= 16) || mapId == 57) {
            return 1;
        }
        if ((mapId >= 20 && mapId <= 31) || mapId == 60 || mapId == 68) {
            return 2;
        }
        return 3;
    }

    private static int guessBgId(int mapId) {
        if ((mapId >= 3 && mapId <= 16) || mapId == 57 || mapId == 20) {
            return 0;
        }
        if (mapId == 25 || mapId == 26 || mapId == 28) {
            return 4;
        }
        if (mapId == 29 || mapId == 60) {
            return 5;
        }
        if (mapId == 30 || mapId == 31) {
            return 6;
        }
        if (mapId == 68) {
            return 8;
        }
        if (mapId == 43 || mapId == 44) {
            return 11;
        }
        return 12;
    }

    private static int pickMobTemplateId(int mapId, List<MobTpl> mobTemplates) {
        if (mobTemplates.isEmpty()) {
            return 1;
        }
        int idx = Math.max(1, Math.min(mobTemplates.size() - 1, mapId / 2 + 1));
        return mobTemplates.get(idx).id;
    }

    private static int[] pickPointNearFraction(List<int[]> surfaces, int worldW, double frac) {
        int targetX = (int) Math.round(worldW * Math.max(0.05, Math.min(0.95, frac)));
        int[] best = surfaces.get(0);
        int bestDist = Integer.MAX_VALUE;
        for (int[] p : surfaces) {
            int d = Math.abs(p[0] - targetX);
            if (d < bestDist) {
                bestDist = d;
                best = p;
            }
        }
        return best;
    }

    private static Map<String, Object> portalMap(
            int idx, int minX, int minY, int maxX, int maxY, int targetMapId, int targetX, int targetY
    ) {
        Map<String, Object> p = new LinkedHashMap<>();
        p.put("index", idx);
        p.put("minX", minX);
        p.put("minY", minY);
        p.put("maxX", maxX);
        p.put("maxY", maxY);
        p.put("targetMapId", targetMapId);
        p.put("targetX", targetX);
        p.put("targetY", targetY);
        return p;
    }

    private static void parseMapAndMobMeta(
            byte[] bytes, List<String> mapNames, List<MobTpl> mobTemplates
    ) throws IOException {
        DataInputStream dis = new DataInputStream(new ByteArrayInputStream(bytes));
        try {
            dis.readByte(); // mapVersion
            int mapCount = dis.readUnsignedByte();
            for (int i = 0; i < mapCount; i++) {
                mapNames.add(dis.readUTF());
            }
            int npcCount = dis.readByte();
            for (int i = 0; i < npcCount; i++) {
                dis.readUTF();
                dis.readShort();
                dis.readShort();
                dis.readShort();
                int menuCount = dis.readByte();
                for (int m = 0; m < menuCount; m++) {
                    int optCount = dis.readByte();
                    for (int o = 0; o < optCount; o++) {
                        dis.readUTF();
                    }
                }
            }
            int mobCount = dis.readShort();
            for (int i = 0; i < mobCount; i++) {
                dis.readByte(); // type
                dis.readUTF(); // name
                int hp = dis.readInt();
                dis.readByte(); // rangeMove
                dis.readByte(); // speed
                mobTemplates.add(new MobTpl(i, hp));
            }
        } catch (EOFException ignored) {
        }
    }
}
