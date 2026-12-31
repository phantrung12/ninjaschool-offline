package nso.server;

import nso.protocol.JsonUtil;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Loads and persists Offline Profiles under saves/<username>.json.
 */
public final class ProfileRepository {

    private final Path savesDir;
    private final Map<String, OfflineProfile> cache = new ConcurrentHashMap<>();

    public ProfileRepository(Path savesDir) throws IOException {
        this.savesDir = savesDir;
        Files.createDirectories(savesDir);
    }

    public synchronized OfflineProfile loadOrCreate(String username) throws IOException {
        String safeName = sanitize(username);
        OfflineProfile existing = cache.get(safeName);
        if (existing != null) {
            return existing;
        }
        Path file = savesDir.resolve(safeName + ".json");
        OfflineProfile profile;
        if (Files.exists(file)) {
            profile = OfflineProfile.fromMap(JsonUtil.parseObject(Files.readString(file)));
        } else {
            profile = new OfflineProfile();
            profile.username = safeName;
            save(profile);
        }
        cache.put(safeName, profile);
        return profile;
    }

    public synchronized void save(OfflineProfile profile) throws IOException {
        String safeName = sanitize(profile.username);
        Path file = savesDir.resolve(safeName + ".json");
        Files.writeString(file, JsonUtil.stringify(profile.toMap()));
    }

    private static String sanitize(String username) {
        String cleaned = (username == null ? "player" : username.trim())
                .replaceAll("[^a-zA-Z0-9_.-]", "_");
        return cleaned.isEmpty() ? "player" : cleaned.toLowerCase();
    }
}
