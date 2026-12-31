package nso.server;

import nso.protocol.JsonUtil;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Manages captured Static Catalog binary payloads and JSON Zone Layouts.
 */
public final class CatalogStore {

    private final Path catalogsDir;
    private final Path zonesDir;

    private byte[] versionDm;
    private byte[] updateData;
    private byte[] updateMap;
    private byte[] updateSkill;
    private byte[] updateItem;
    private ItemCatalog itemCatalog;
    private SkillCatalog skillCatalog;
    private QuestCatalog questCatalog;
    private DropCatalog dropCatalog;
    private final Path rulesDir;
    private final Path jarPath;
    private final Map<Integer, Map<String, Object>> zones = new LinkedHashMap<>();

    public CatalogStore(Path dataDir) throws IOException {
        this.catalogsDir = dataDir.resolve("catalogs");
        this.zonesDir = dataDir.resolve("zones");
        this.rulesDir = dataDir.resolve("rules");
        Path parent = dataDir.toAbsolutePath().getParent();
        this.jarPath = parent != null ? parent.resolve("dist").resolve("NinjaSchool_251_Offline.jar") : null;
        Files.createDirectories(catalogsDir);
        Files.createDirectories(zonesDir);
        Files.createDirectories(rulesDir);
        reload();
    }

    public synchronized void reload() throws IOException {
        versionDm = readIfExists(catalogsDir.resolve("versionDm.bin"));
        updateData = readIfExists(catalogsDir.resolve("updateData.bin"));
        updateMap = readIfExists(catalogsDir.resolve("updateMap.bin"));
        updateSkill = readIfExists(catalogsDir.resolve("updateSkill.bin"));
        updateItem = readIfExists(catalogsDir.resolve("updateItem.bin"));
        itemCatalog = new ItemCatalog(updateItem, rulesDir);
        skillCatalog = new SkillCatalog(updateSkill);
        questCatalog = new QuestCatalog(updateData, rulesDir);
        dropCatalog = new DropCatalog(rulesDir);

        if (updateMap != null && jarPath != null && Files.exists(jarPath)) {
            int generated = MapGenerator.generateMissingZones(jarPath, updateMap, zonesDir);
            if (generated > 0) {
                System.out.println("[CatalogStore] Generated " + generated + " fallback map layouts from /map/*.json");
            }
        }

        zones.clear();
        try (var stream = Files.list(zonesDir)) {
            for (Path p : stream.toList()) {
                String name = p.getFileName().toString();
                if (name.startsWith("map_") && name.endsWith(".json")) {
                    String idStr = name.substring(4, name.length() - 5);
                    try {
                        int mapId = Integer.parseInt(idStr);
                        zones.put(mapId, JsonUtil.parseObject(Files.readString(p)));
                    } catch (NumberFormatException ignored) {
                    }
                }
            }
        }
    }

    private static byte[] readIfExists(Path p) throws IOException {
        return Files.exists(p) ? Files.readAllBytes(p) : null;
    }

    public boolean hasAllCatalogs() {
        return updateData != null && updateMap != null && updateSkill != null && updateItem != null;
    }

    public byte[] versionDm() { return versionDm; }
    public byte[] updateData() { return updateData; }
    public byte[] updateMap() { return updateMap; }
    public byte[] updateSkill() { return updateSkill; }
    public byte[] updateItem() { return updateItem; }
    public ItemCatalog items() { return itemCatalog; }
    public SkillCatalog skills() { return skillCatalog; }
    public QuestCatalog quests() { return questCatalog; }
    public DropCatalog drops() { return dropCatalog; }

    public boolean hasZone(int mapId) {
        return zones.containsKey(mapId);
    }

    public Map<String, Object> zone(int mapId) {
        return zones.getOrDefault(mapId, Collections.emptyMap());
    }

    public int loadedZoneCount() {
        return zones.size();
    }

    public ZoneInstance instantiateZone(int mapId) {
        if (zones.containsKey(mapId)) {
            return ZoneInstance.fromMap(zones.get(mapId));
        }
        if (!zones.isEmpty()) {
            int firstId = zones.keySet().iterator().next();
            return ZoneInstance.fromMap(zones.get(firstId));
        }
        return null;
    }

    public java.util.List<Integer> availableZoneIds() {
        return new java.util.ArrayList<>(zones.keySet());
    }
}
