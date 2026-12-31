package nso.proxy;

import nso.protocol.Packet;
import nso.protocol.XorCodec;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.PrintWriter;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Passive TCP recording proxy between the patched J2ME client (127.0.0.1:14444)
 * and a legitimate upstream NSO server during user-driven gameplay sessions.
 *
 * Captures:
 * - cmd -29 subcommands -122..-119 (updateData, updateMap, updateSkill, updateItem)
 * - cmd -18 (MAP_INFO Zone Layout payloads)
 * - Raw packet trace log for offline protocol verification
 */
public final class RecordingProxy {

    private static final DateTimeFormatter TS_FMT = DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss");

    private final int listenPort;
    private final String upstreamHost;
    private final int upstreamPort;
    private final Path dataDir;
    private final Path capturesDir;
    private final AtomicInteger packetSeq = new AtomicInteger(0);

    public RecordingProxy(int listenPort, String upstreamHost, int upstreamPort, Path baseDir) {
        this.listenPort = listenPort;
        this.upstreamHost = upstreamHost;
        this.upstreamPort = upstreamPort;
        this.dataDir = baseDir.resolve("data");
        this.capturesDir = baseDir.resolve("captures");
    }

    public static void main(String[] args) throws IOException {
        if (args.length < 2) {
            System.err.println("Usage: RecordingProxy <upstreamHost> <upstreamPort> [listenPort] [baseDir]");
            System.exit(1);
        }
        String upstreamHost = args[0];
        int upstreamPort = Integer.parseInt(args[1]);
        int listenPort = args.length >= 3 ? Integer.parseInt(args[2]) : 14444;
        Path baseDir = args.length >= 4 ? Path.of(args[3]) : Path.of(".");

        new RecordingProxy(listenPort, upstreamHost, upstreamPort, baseDir).start();
    }

    public void start() throws IOException {
        Files.createDirectories(dataDir.resolve("catalogs"));
        Files.createDirectories(dataDir.resolve("zones"));
        Files.createDirectories(capturesDir.resolve("packets"));

        try (ServerSocket server = new ServerSocket(listenPort, 16, InetAddress.getByName("127.0.0.1"))) {
            System.out.printf("RecordingProxy listening on 127.0.0.1:%d -> %s:%d%n",
                    listenPort, upstreamHost, upstreamPort);
            System.out.println("Output base directory: " + dataDir.getParent().toAbsolutePath());

            while (true) {
                Socket clientSocket = server.accept();
                Thread.ofVirtual().start(() -> handleSession(clientSocket));
            }
        }
    }

    private void handleSession(Socket clientSocket) {
        String sessionTag = TS_FMT.format(LocalDateTime.now());
        Path logFile = capturesDir.resolve("session_" + sessionTag + ".log");

        try (clientSocket;
             Socket upstreamSocket = new Socket(upstreamHost, upstreamPort);
             PrintWriter log = new PrintWriter(Files.newBufferedWriter(logFile))) {

            clientSocket.setTcpNoDelay(true);
            upstreamSocket.setTcpNoDelay(true);

            DataInputStream clientIn = new DataInputStream(new BufferedInputStream(clientSocket.getInputStream()));
            DataOutputStream clientOut = new DataOutputStream(new BufferedOutputStream(clientSocket.getOutputStream()));
            DataInputStream upIn = new DataInputStream(new BufferedInputStream(upstreamSocket.getInputStream()));
            DataOutputStream upOut = new DataOutputStream(new BufferedOutputStream(upstreamSocket.getOutputStream()));

            XorCodec clientCodec = new XorCodec();
            XorCodec upstreamCodec = new XorCodec();

            log.printf("# Session %s -> %s:%d%n", sessionTag, upstreamHost, upstreamPort);
            log.flush();

            Thread c2s = Thread.ofVirtual().start(() -> {
                try {
                    while (true) {
                        Packet pkt = clientCodec.readFromClient(clientIn);
                        logPacket(log, "C->S", pkt);
                        upstreamCodec.writeToServer(upOut, pkt);
                    }
                } catch (EOFException ignored) {
                } catch (IOException e) {
                    synchronized (log) {
                        log.println("# C->S closed: " + e.getMessage());
                        log.flush();
                    }
                }
            });

            try {
                while (true) {
                    Packet pkt = upstreamCodec.readFromServer(upIn);
                    logPacket(log, "S->C", pkt);
                    captureServerPacket(pkt, sessionTag);

                    if (pkt.cmd() == XorCodec.CMD_HANDSHAKE_KEY && !clientCodec.isEncrypted()) {
                        DataInputStream r = pkt.reader();
                        int keyLen = r.readUnsignedByte();
                        byte[] rawKey = r.readNBytes(keyLen);
                        clientCodec.writeUnencryptedNoFlush(clientOut, pkt);
                        upstreamCodec.activateFromRawKey(rawKey);
                        clientCodec.activateFromRawKey(rawKey);
                        clientOut.flush();
                        synchronized (log) {
                            log.println("# Session XOR key activated (" + keyLen + " bytes)");
                            log.flush();
                        }
                    } else {
                        clientCodec.writeToClient(clientOut, pkt);
                    }
                }
            } catch (EOFException ignored) {
            } finally {
                clientSocket.close();
                upstreamSocket.close();
                c2s.join(1000);
            }
        } catch (Exception e) {
            System.err.println("Proxy session error: " + e.getMessage());
        }
    }

    private void logPacket(PrintWriter log, String dir, Packet pkt) {
        byte[] payload = pkt.payload();
        String sub = payload.length > 0 ? String.valueOf(payload[0]) : "-";
        synchronized (log) {
            log.printf("%s cmd=%4d sub=%4s len=%d%n", dir, pkt.cmd(), sub, payload.length);
            log.flush();
        }
    }

    private void captureServerPacket(Packet pkt, String sessionTag) throws IOException {
        byte cmd = pkt.cmd();
        byte[] payload = pkt.payload();

        // cmd -28 (NOT_MAP) subcommands -123..-119 carry version/dm and the 4 Static Catalogs.
        if (cmd == -28 && payload.length > 1) {
            byte sub = payload[0];
            byte[] body = Arrays.copyOfRange(payload, 1, payload.length);
            switch (sub) {
                case -123 -> writeCatalog("versionDm.bin", body);
                case -122 -> writeCatalog("updateData.bin", body);
                case -121 -> writeCatalog("updateMap.bin", body);
                case -120 -> writeCatalog("updateSkill.bin", body);
                case -119 -> writeCatalog("updateItem.bin", body);
                default -> {
                    int seq = packetSeq.incrementAndGet();
                    Path pktDump = capturesDir.resolve("packets")
                            .resolve(String.format("%s_%04d_cmd%d.bin", sessionTag, seq, cmd));
                    Files.write(pktDump, payload);
                }
            }
        } else if (cmd == -18) {
            int seq = packetSeq.incrementAndGet();
            Path zoneDump = dataDir.resolve("zones").resolve(String.format("captured_%s_%04d.bin", sessionTag, seq));
            Files.write(zoneDump, payload);
        } else if (cmd == -30 || cmd == 33 || cmd == 14) {
            int seq = packetSeq.incrementAndGet();
            Path pktDump = capturesDir.resolve("packets")
                    .resolve(String.format("%s_%04d_cmd%d.bin", sessionTag, seq, cmd));
            Files.write(pktDump, payload);
        }
    }

    private void writeCatalog(String filename, byte[] body) throws IOException {
        Path out = dataDir.resolve("catalogs").resolve(filename);
        Files.write(out, body);
        System.out.println("Captured Static Catalog: " + out.toAbsolutePath() + " (" + body.length + " bytes)");
    }
}
