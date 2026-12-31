package nso.server;

import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.file.Path;

/**
 * Entry point for the local headless Ninja School Offline Server.
 */
public final class OfflineServer {

    private final int port;
    private final Path baseDir;
    private volatile boolean running;
    private ServerSocket serverSocket;
    private final java.util.concurrent.CountDownLatch readyLatch = new java.util.concurrent.CountDownLatch(1);

    public OfflineServer(int port, Path baseDir) {
        this.port = port;
        this.baseDir = baseDir;
    }

    public void awaitReady() throws InterruptedException {
        readyLatch.await();
    }

    public static void main(String[] args) throws IOException {
        int port = args.length >= 1 ? Integer.parseInt(args[0]) : 14444;
        Path baseDir = args.length >= 2 ? Path.of(args[1]) : Path.of(".");
        new OfflineServer(port, baseDir).start();
    }

    public void start() throws IOException {
        ProgressionConfig config = ProgressionConfig.loadOrCreate(baseDir.resolve("config/progression.json"));
        ProfileRepository profiles = new ProfileRepository(baseDir.resolve("saves"));
        CatalogStore catalogs = new CatalogStore(baseDir.resolve("data"));
        SpriteStore sprites = new SpriteStore(baseDir.resolve("data/sprites"));

        running = true;
        try (ServerSocket server = new ServerSocket(port, 32, InetAddress.getByName("127.0.0.1"))) {
            this.serverSocket = server;
            readyLatch.countDown();
            System.out.println("OfflineServer started on 127.0.0.1:" + port);
            System.out.println("Catalogs ready: " + catalogs.hasAllCatalogs()
                    + " | Loaded zones: " + catalogs.loadedZoneCount()
                    + " | Cached sprites: " + sprites.totalCount()
                    + " | GM commands: " + config.allowGmCommands);

            while (running) {
                Socket socket = server.accept();
                Thread.ofVirtual().start(new ClientSession(socket, config, profiles, catalogs, sprites));
            }
        }
    }

    public void stop() throws IOException {
        running = false;
        if (serverSocket != null && !serverSocket.isClosed()) {
            serverSocket.close();
        }
    }
}
