package nso.server;

import nso.protocol.JsonUtil;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Loads and persists Progression Config (config/progression.json).
 */
public final class ProgressionConfig {

    public double xpMultiplier = 2.0;
    public double dropMultiplier = 2.0;
    public double upgradeRateMultiplier = 1.5;
    public boolean allowGmCommands = true;
    public boolean enforceQuestLevel = true;
    public int offlineLuongPerBoss = 5;
    public int starterXu = 50000;
    public int starterYen = 100000;
    public int starterLuong = 100;

    public static ProgressionConfig loadOrCreate(Path file) throws IOException {
        ProgressionConfig cfg = new ProgressionConfig();
        if (Files.exists(file)) {
            Map<String, Object> m = JsonUtil.parseObject(Files.readString(file));
            cfg.xpMultiplier = asDouble(m.get("xpMultiplier"), cfg.xpMultiplier);
            cfg.dropMultiplier = asDouble(m.get("dropMultiplier"), cfg.dropMultiplier);
            cfg.upgradeRateMultiplier = asDouble(m.get("upgradeRateMultiplier"), cfg.upgradeRateMultiplier);
            cfg.allowGmCommands = asBool(m.get("allowGmCommands"), cfg.allowGmCommands);
            cfg.enforceQuestLevel = asBool(m.get("enforceQuestLevel"), cfg.enforceQuestLevel);
            cfg.offlineLuongPerBoss = asInt(m.get("offlineLuongPerBoss"), cfg.offlineLuongPerBoss);
            cfg.starterXu = asInt(m.get("starterXu"), cfg.starterXu);
            cfg.starterYen = asInt(m.get("starterYen"), cfg.starterYen);
            cfg.starterLuong = asInt(m.get("starterLuong"), cfg.starterLuong);
            return cfg;
        }
        if (file.getParent() != null) {
            Files.createDirectories(file.getParent());
        }
        Files.writeString(file, JsonUtil.stringify(cfg.toMap()));
        return cfg;
    }

    public Map<String, Object> toMap() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("xpMultiplier", xpMultiplier);
        m.put("dropMultiplier", dropMultiplier);
        m.put("upgradeRateMultiplier", upgradeRateMultiplier);
        m.put("allowGmCommands", allowGmCommands);
        m.put("enforceQuestLevel", enforceQuestLevel);
        m.put("offlineLuongPerBoss", offlineLuongPerBoss);
        m.put("starterXu", starterXu);
        m.put("starterYen", starterYen);
        m.put("starterLuong", starterLuong);
        return m;
    }

    private static double asDouble(Object v, double fallback) {
        return v instanceof Number n ? n.doubleValue() : fallback;
    }

    private static int asInt(Object v, int fallback) {
        return v instanceof Number n ? n.intValue() : fallback;
    }

    private static boolean asBool(Object v, boolean fallback) {
        return v instanceof Boolean b ? b : fallback;
    }
}
