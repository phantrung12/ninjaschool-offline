package nso.server;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Serves captured PNG/frame payloads for cmd -28 subcommands -115 (img) and -108 (mob).
 */
public final class SpriteStore {

    private final Map<Integer, byte[]> images = new ConcurrentHashMap<>();
    private final Map<Integer, byte[]> mobs = new ConcurrentHashMap<>();

    public SpriteStore(Path spritesDir) throws IOException {
        if (!Files.exists(spritesDir)) {
            return;
        }
        try (var stream = Files.list(spritesDir)) {
            for (Path p : stream.toList()) {
                String name = p.getFileName().toString();
                if (name.startsWith("img_") && name.endsWith(".bin")) {
                    int id = Integer.parseInt(name.substring(4, name.length() - 4));
                    images.put(id, Files.readAllBytes(p));
                } else if (name.startsWith("mob_") && name.endsWith(".bin")) {
                    int id = Integer.parseInt(name.substring(4, name.length() - 4));
                    mobs.put(id, Files.readAllBytes(p));
                }
            }
        }
    }

    public byte[] getImagePayload(int id) {
        return images.get(id);
    }

    public byte[] getMobPayload(int id) {
        return mobs.get(id);
    }

    public int totalCount() {
        return images.size() + mobs.size();
    }
}
