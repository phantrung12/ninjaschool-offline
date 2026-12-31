import nso.protocol.JsonUtil;
import nso.protocol.Packet;
import nso.protocol.XorCodec;
import nso.server.OfflineServer;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/**
 * Automated verification for XorCodec, JsonUtil, and OfflineServer Solo Core flow.
 */
public final class ProtocolAndServerTest {

    public static void main(String[] args) throws Exception {
        testXorCodecRoundTrip();
        testJsonRoundTrip();
        testOfflineServerTcpFlow();
        testScarecrowQuestAndStats();
        testModule2QuestMechanics();
        testRealCapturedDataIfPresent();
        System.out.println("ALL TESTS PASSED");
    }

    private static void testRealCapturedDataIfPresent() throws Exception {
        Path realData = Path.of("d:/Project/ninjaschool-offline/data");
        if (!Files.exists(realData.resolve("catalogs/updateData.bin"))) {
            return;
        }
        nso.server.CatalogStore cs = new nso.server.CatalogStore(realData);
        nso.server.SpriteStore ss = new nso.server.SpriteStore(realData.resolve("sprites"));
        if (!cs.hasAllCatalogs()) {
            throw new AssertionError("Expected all 4 real catalogs");
        }
        if (cs.loadedZoneCount() <= 0) {
            throw new AssertionError("Expected decoded zones > 0");
        }
        if (cs.skills() == null || cs.skills().count() <= 0) {
            throw new AssertionError("Expected parsed skills > 0 in real updateSkill.bin");
        }
        if (cs.quests() == null || cs.quests().count() != 43) {
            throw new AssertionError("Expected 43 main story quests from real updateData.bin, got "
                    + (cs.quests() == null ? 0 : cs.quests().count()));
        }
        for (int id : cs.availableZoneIds()) {
            nso.server.ZoneInstance z = cs.instantiateZone(id);
            byte[] pkt = z.toMapInfoPacket(z.spawnX, z.spawnY).payload();
            if (pkt.length < 20) {
                throw new AssertionError("Invalid serialized MAP_INFO for zone " + id);
            }
            if (id == 22) {
                if (z.mobs.isEmpty() || z.mobs.get(0).templateId != 0 || z.mobs.get(0).sys <= 0) {
                    throw new AssertionError("Expected map_22 scarecrow templateId=0 & sys>0, got templateId="
                            + (z.mobs.isEmpty() ? -1 : z.mobs.get(0).templateId)
                            + ", sys=" + (z.mobs.isEmpty() ? -1 : z.mobs.get(0).sys));
                }
                assertEq(23, z.portals.get(0).targetMapId, "map_22 left portal -> Vach Ichidai (23)");
                assertEq(21, z.portals.get(1).targetMapId, "map_22 right portal -> Doi Fumimen (21)");
            } else if (id == 11) {
                boolean hasChauChau = z.mobs.stream().anyMatch(m -> m.templateId == 27 && m.sys >= 1);
                if (!hasChauChau) {
                    throw new AssertionError("Expected map_11 Chau chau (27) with sys>=1");
                }
                assertEq(912, z.portals.get(0).minX, "map_11 p0 minX unobstructed gate");
            } else if (id == 43) {
                if (z.tileId != 3 || z.npcs.size() < 10) {
                    throw new AssertionError("Expected map_43 Echigo tileId=3 and village NPCs");
                }
            } else if (id == 50) {
                assertEq((byte) 3, z.tileId, "map_50 Oshin forest tileId=3");
            } else if (id == 5) {
                assertEq(0, (int) z.typeMap, "map_5 allows World Map (typeMap=0)");
                nso.server.ZoneInstance.PortalDef p7 = z.portals.stream().filter(p -> p.targetMapId == 7).findFirst().orElseThrow();
                if (p7.minX != 1824 || p7.maxX != 1872 || p7.maxY != 288) {
                    throw new AssertionError("Expected map_5 portal to map_7 at reachable ground [1824,240,1872,288]");
                }
            } else if (id == 7) {
                assertEq(0, (int) z.typeMap, "map_7 allows World Map (typeMap=0)");
                for (nso.server.ZoneInstance.PortalDef p : z.portals) {
                    if (z.spawnX >= p.minX && z.spawnX <= p.maxX && z.spawnY >= p.minY && z.spawnY <= p.maxY) {
                        throw new AssertionError("map_7 spawn must not sit inside portal " + p.targetMapId);
                    }
                }
            } else if (id == 8) {
                assertEq(0, (int) z.typeMap, "map_8 allows World Map (typeMap=0)");
                boolean hasFujiwara = z.npcs.stream().anyMatch(n -> n.templateId == 15);
                boolean hasBoar = z.mobs.stream().anyMatch(m -> m.templateId == 69);
                if (!hasFujiwara || hasBoar) throw new AssertionError("Expected Fujiwara (15) & NO Heo rung (69) in map_8");
            } else if (id == 54) {
                assertEq(0, (int) z.typeMap, "map_54 allows World Map (typeMap=0)");
                nso.server.ZoneInstance.PortalDef p53 = z.portals.stream().filter(p -> p.targetMapId == 53).findFirst().orElseThrow();
                if (p53.minX != 2352 || p53.maxX != 2376) {
                    throw new AssertionError("Expected map_54 portal to map_53 at walkable gate [2352,24,2376,72]");
                }
            } else if (id == 31) {
                boolean hasHashimoto = z.npcs.stream().anyMatch(n -> n.templateId == 14);
                if (!hasHashimoto) throw new AssertionError("Expected Hashimoto (14) in map_31");
            } else if (id == 17) {
                if (z.tileId != 1) throw new AssertionError("Expected map_17 Lang Sanzu tileId=1, got " + z.tileId);
                boolean hasGuriin = z.npcs.stream().anyMatch(n -> n.templateId == 22);
                if (!hasGuriin) throw new AssertionError("Expected Guriin (22) in map_17 Lang Sanzu");
            } else if (id == 18) {
                if (z.tileId != 1) throw new AssertionError("Expected map_18 San den Orochi tileId=1, got " + z.tileId);
                boolean has61 = z.mobs.stream().anyMatch(m -> m.templateId == 61);
                if (!has61) throw new AssertionError("Expected Buom phan (61) in map_18 San den Orochi");
            } else if (id == 19) {
                if (z.tileId != 1) throw new AssertionError("Expected map_19 Ngoi den Orochi tileId=1, got " + z.tileId);
            } else if (id == 24) {
                if (z.tileId != 2) throw new AssertionError("Expected map_24 Dinh Ichidai tileId=2, got " + z.tileId);
                boolean has65 = z.mobs.stream().anyMatch(m -> m.templateId == 65);
                if (!has65) throw new AssertionError("Expected Bo cap lua (65) in map_24 Dinh Ichidai");
            } else if (id == 74) {
                if (z.tileId != 2 || z.bgId != 5 || z.spawnY != 264) {
                    throw new AssertionError("Expected map_74 Hang Inoshishi tile=2 bg=5 spawnY=264, got "
                            + z.tileId + "/" + z.bgId + "/" + z.spawnY);
                }
                boolean hasBoar = z.mobs.stream().anyMatch(m -> m.templateId == 69);
                if (!hasBoar) throw new AssertionError("Expected Heo rung (69) in map_74 Hang Inoshishi");
            } else if (id == 44) {
                boolean has129 = z.mobs.stream().anyMatch(m -> m.templateId == 129 && m.levelBoss >= 1);
                boolean has169 = z.mobs.stream().anyMatch(m -> m.templateId == 169 && m.levelBoss >= 2);
                if (!has129 || !has169) throw new AssertionError("Expected Nhat chan toc (129) & Thuc hon thao (169) in map_44");
            } else if (id == 68) {
                boolean has61 = z.mobs.stream().anyMatch(m -> m.templateId == 61);
                if (!has61) throw new AssertionError("Expected Buom phan (61) in map_68");
            }
            if (z.tileId < 1 || z.tileId > 5) {
                throw new AssertionError("Unexpected tileId in zone " + id + ": " + z.tileId);
            }
            for (nso.server.ZoneInstance.PortalDef p : z.portals) {
                if (z.spawnX >= p.minX && z.spawnX <= p.maxX && z.spawnY >= p.minY && z.spawnY <= p.maxY) {
                    throw new AssertionError("Spawn sits inside own portal in zone " + id + " -> " + p.targetMapId);
                }
                if (p.minX >= p.maxX || p.minY >= p.maxY) {
                    throw new AssertionError("Degenerate portal box in zone " + id
                            + ": [" + p.minX + "," + p.minY + "," + p.maxX + "," + p.maxY + "]");
                }
                if (p.targetMapId <= 0 || p.targetX <= 0 || p.targetY <= 0) {
                    throw new AssertionError("Invalid portal coords in zone " + id + ": tgt=" + p.targetMapId);
                }
                if (cs.hasZone(p.targetMapId)) {
                    nso.server.ZoneInstance dst = cs.instantiateZone(p.targetMapId);
                    if (dst.findPortalNear(p.targetX, p.targetY) != null
                            && dst.portals.stream().anyMatch(tp ->
                                    p.targetX >= tp.minX && p.targetX <= tp.maxX
                                    && p.targetY >= tp.minY && p.targetY <= tp.maxY)) {
                        throw new AssertionError("Portal " + id + " -> " + p.targetMapId
                                + " lands inside destination portal at (" + p.targetX + "," + p.targetY + ")");
                    }
                    nso.server.ZoneInstance.PortalDef ret = dst.findPortalNear(p.targetX, p.targetY);
                    if (ret == null || ret.targetMapId != id) {
                        throw new AssertionError("Asymmetric portal " + id + " -> " + p.targetMapId
                                + " at (" + p.targetX + "," + p.targetY + ")");
                    }
                }
            }
        }
        for (int t = 0; t < 43; t++) {
            nso.server.QuestCatalog.QuestDef qd = cs.quests().get(t);
            if (qd == null || qd.minLevel < 1) {
                throw new AssertionError("Missing or invalid quest #" + t);
            }
            if (t >= 33 && qd.giverNpcId != 22) {
                throw new AssertionError("Expected Guriin (22) for Q" + t);
            }
            for (nso.server.QuestCatalog.QuestStep st : qd.steps) {
                if (st.mapId > 0) {
                    if (!cs.hasZone(st.mapId)) {
                        throw new AssertionError("Quest #" + t + " step points to missing map #" + st.mapId);
                    }
                    nso.server.ZoneInstance qz = cs.instantiateZone(st.mapId);
                    if (st.mobTemplateId >= 0) {
                        boolean hasMob = qz.mobs.stream().anyMatch(m -> m.templateId == st.mobTemplateId);
                        if (!hasMob) {
                            throw new AssertionError("Quest #" + t + " missing mob " + st.mobTemplateId + " in map " + st.mapId);
                        }
                    }
                    if (st.npcId >= 0) {
                        boolean hasNpc = qz.npcs.stream().anyMatch(n -> n.templateId == st.npcId);
                        if (!hasNpc) {
                            throw new AssertionError("Quest #" + t + " missing npc " + st.npcId + " in map " + st.mapId);
                        }
                    }
                }
            }
        }
        if (cs.loadedZoneCount() < 166) {
            throw new AssertionError("Expected >= 166 zones, got " + cs.loadedZoneCount());
        }
        if (ss.totalCount() < 3480) {
            throw new AssertionError("Expected >= 3480 sprites, got " + ss.totalCount());
        }
        System.out.println("Verified real data: zones=" + cs.loadedZoneCount()
                + ", skills=" + cs.skills().count()
                + ", quests=" + cs.quests().count()
                + ", sprites=" + ss.totalCount());
    }

    private static void testXorCodecRoundTrip() throws Exception {
        XorCodec serverCodec = new XorCodec();
        XorCodec clientCodec = new XorCodec();

        byte[] rawKey = serverCodec.initServerSessionKey(16);
        clientCodec.activateFromRawKey(rawKey);

        Packet c2s = Packet.builder(-29).writeByte(-127).writeUTF("ninja01").build();
        ByteArrayOutputStream buf1 = new ByteArrayOutputStream();
        clientCodec.writeToServer(new DataOutputStream(buf1), c2s);
        Packet decodedC2s = serverCodec.readFromClient(new DataInputStream(new ByteArrayInputStream(buf1.toByteArray())));
        assertEq(c2s.cmd(), decodedC2s.cmd(), "c2s cmd");
        assertBytesEq(c2s.payload(), decodedC2s.payload(), "c2s payload");

        byte[] big = new byte[70000];
        for (int i = 0; i < big.length; i++) {
            big[i] = (byte) (i * 31);
        }
        Packet s2cBig = new Packet((byte) -29, big);
        ByteArrayOutputStream buf2 = new ByteArrayOutputStream();
        serverCodec.writeToClient(new DataOutputStream(buf2), s2cBig);
        Packet decodedS2cBig = clientCodec.readFromServer(new DataInputStream(new ByteArrayInputStream(buf2.toByteArray())));
        assertEq(s2cBig.cmd(), decodedS2cBig.cmd(), "s2c big cmd");
        assertBytesEq(s2cBig.payload(), decodedS2cBig.payload(), "s2c big payload");
    }

    private static void testJsonRoundTrip() {
        Map<String, Object> src = Map.of(
                "username", "nhẫn_giả",
                "level", 15,
                "active", true,
                "tags", List.of("kiếm", "tiêu")
        );
        String json = JsonUtil.stringify(src);
        Map<String, Object> parsed = JsonUtil.parseObject(json);
        assertEq("nhẫn_giả", parsed.get("username"), "json utf8");
        assertEq(15L, parsed.get("level"), "json number");
        assertEq(Boolean.TRUE, parsed.get("active"), "json bool");
    }

    private static void testOfflineServerTcpFlow() throws Exception {
        Path tempRoot = Files.createTempDirectory("nso-offline-test-");
        Path catalogs = tempRoot.resolve("data/catalogs");
        Path zones = tempRoot.resolve("data/zones");
        Files.createDirectories(catalogs);
        Files.createDirectories(zones);
        Files.write(catalogs.resolve("updateData.bin"), new byte[]{1, 2, 3});
        Files.write(catalogs.resolve("updateMap.bin"), new byte[]{4, 5, 6});
        Files.write(catalogs.resolve("updateSkill.bin"), new byte[]{7, 8, 9});

        // Build minimal valid updateItem.bin with 200 items (id 12=Yen 19, 13=HP 16, 18=MP 17, 194=KiemGo 1)
        ByteArrayOutputStream itemBuf = new ByteArrayOutputStream();
        DataOutputStream itemDos = new DataOutputStream(itemBuf);
        itemDos.writeByte(1); // version
        itemDos.writeByte(0); // 0 options
        itemDos.writeShort(200); // 200 items (0..199)
        for (int i = 0; i < 200; i++) {
            byte type = (byte) (i == 12 ? 19 : (i == 13 ? 16 : (i == 18 ? 17 : (i == 194 ? 1 : 26))));
            itemDos.writeByte(type);
            itemDos.writeByte(2); // gender
            itemDos.writeUTF("Item" + i);
            itemDos.writeUTF("Desc" + i);
            itemDos.writeByte(1); // level
            itemDos.writeShort(0); // icon
            itemDos.writeShort(i == 194 ? 9 : -1); // part
            itemDos.writeBoolean(i != 194); // isUpToUp
        }
        itemDos.flush();
        Files.write(catalogs.resolve("updateItem.bin"), itemBuf.toByteArray());

        // Create two sample JSON zones (map 22 -> Lang Tone, map 2 -> Khu luyen tap)
        Files.writeString(zones.resolve("map_22.json"), JsonUtil.stringify(Map.ofEntries(
                Map.entry("mapId", 22),
                Map.entry("mapName", "Làng Tone"),
                Map.entry("tileId", 22),
                Map.entry("bgId", 0),
                Map.entry("typeMap", 0),
                Map.entry("zoneId", 0),
                Map.entry("spawnX", 200),
                Map.entry("spawnY", 240),
                Map.entry("portals", List.of(Map.of("minX", 0, "minY", 200, "maxX", 24, "maxY", 260,
                        "targetMapId", 2, "targetX", 150, "targetY", 240))),
                Map.entry("mobs", List.of(Map.of("mobId", 0, "templateId", 0, "hp", 30, "maxHp", 30,
                        "level", 1, "x", 300, "y", 240, "status", 5))),
                Map.entry("buoys", List.of()),
                Map.entry("npcs", List.of())
        )));
        Files.writeString(zones.resolve("map_2.json"), JsonUtil.stringify(Map.ofEntries(
                Map.entry("mapId", 2),
                Map.entry("mapName", "Khu luyện tập"),
                Map.entry("tileId", 2),
                Map.entry("bgId", 0),
                Map.entry("typeMap", 0),
                Map.entry("zoneId", 0),
                Map.entry("spawnX", 150),
                Map.entry("spawnY", 240),
                Map.entry("portals", List.of()),
                Map.entry("mobs", List.of()),
                Map.entry("buoys", List.of()),
                Map.entry("npcs", List.of())
        )));

        int port;
        try (ServerSocket ss = new ServerSocket(0)) {
            port = ss.getLocalPort();
        }

        OfflineServer server = new OfflineServer(port, tempRoot);
        Thread serverThread = Thread.ofVirtual().start(() -> {
            try {
                server.start();
            } catch (Exception ignored) {
            }
        });

        server.awaitReady();

        try (Socket sock = new Socket("127.0.0.1", port)) {
            DataOutputStream out = new DataOutputStream(new BufferedOutputStream(sock.getOutputStream()));
            DataInputStream in = new DataInputStream(new BufferedInputStream(sock.getInputStream()));
            XorCodec codec = new XorCodec();

            // 1. Handshake (-27)
            codec.writeToServer(out, Packet.builder(-27).build());
            Packet keyPkt = codec.readFromServer(in);
            assertEq((byte) -27, keyPkt.cmd(), "handshake cmd");
            DataInputStream kr = keyPkt.reader();
            int keyLen = kr.readUnsignedByte();
            codec.activateFromRawKey(kr.readNBytes(keyLen));

            // 2. Login (-29 / -127)
            codec.writeToServer(out, Packet.builder(-29)
                    .writeByte(-127).writeUTF("tester").writeUTF("pass").writeUTF("2.5.1").build());
            Packet verPkt = codec.readFromServer(in);
            assertEq((byte) -28, verPkt.cmd(), "version cmd");
            assertEq((byte) -123, verPkt.reader().readByte(), "version sub");

            for (int sub = -122; sub <= -119; sub++) {
                codec.writeToServer(out, Packet.builder(-28).writeByte(sub).build());
                assertEq((byte) -28, codec.readFromServer(in).cmd(), "catalog cmd");
            }
            codec.writeToServer(out, Packet.builder(-28).writeByte(-101).build());

            Packet charList0 = codec.readFromServer(in);
            assertEq((byte) -28, charList0.cmd(), "charList cmd");
            DataInputStream clr = charList0.reader();
            assertEq((byte) -126, clr.readByte(), "charList sub");
            assertEq((byte) 0, clr.readByte(), "initial char count");

            // 3. Create char (-28 / -125)
            codec.writeToServer(out, Packet.builder(-28)
                    .writeByte(-125).writeUTF("TanNinja").writeByte(1).writeByte(0).build());
            Packet charList1 = codec.readFromServer(in);
            DataInputStream clr1 = charList1.reader();
            assertEq((byte) -126, clr1.readByte(), "charList1 sub");
            assertEq((byte) 1, clr1.readByte(), "char count after create");

            // 4. Select char (-28 / -126) -> -16, -30/-127 (CHAR_INFO), -30/-123 (22B), -18 (MAP_INFO)
            codec.writeToServer(out, Packet.builder(-28).writeByte(-126).writeUTF("TanNinja").build());
            assertEq((byte) -16, codec.readFromServer(in).cmd(), "clear before char");
            Packet charInfo = codec.readFromServer(in);
            assertEq((byte) -30, charInfo.cmd(), "charInfo cmd");
            assertEq((byte) -127, charInfo.reader().readByte(), "charInfo sub");
            byte[] ciBytes = charInfo.payload();
            // Last 62 bytes (31 shorts) must all be -1 (0xFF) so default body/leg/head render properly
            for (int i = ciBytes.length - 62; i < ciBytes.length; i++) {
                assertEq((byte) -1, ciBytes[i], "charInfo tail -1 short byte at " + i);
            }
            Packet curr = codec.readFromServer(in);
            assertEq((byte) -30, curr.cmd(), "currency cmd");
            assertEq(22, curr.payload().length, "currency len 22 bytes");
            Packet mapInfo = codec.readFromServer(in);
            assertEq((byte) -18, mapInfo.cmd(), "mapInfo cmd");
            assertEq((byte) 22, mapInfo.reader().readByte(), "initial mapId 22");

            // 5. Attack mob 0 (hp=30 <= dmg -> dies and spawns drop)
            codec.writeToServer(out, Packet.builder(60).writeByte(0).build());
            Packet mobDie = codec.readFromServer(in);
            assertEq((byte) -4, mobDie.cmd(), "mob die cmd");
            DataInputStream mdr = mobDie.reader();
            mdr.readByte(); // mobId
            mdr.readInt(); // dmg
            mdr.readBoolean(); // crit
            short dropItemMapId = mdr.readShort();
            mdr.readShort(); // templateId

            Packet xpPkt = codec.readFromServer(in);
            assertEq((byte) 5, xpPkt.cmd(), "xp gain cmd");
            long gainedXp = xpPkt.reader().readLong();
            if (gainedXp <= 0) {
                throw new AssertionError("Expected positive XP, got " + gainedXp);
            }
            assertEq((byte) -30, codec.readFromServer(in).cmd(), "currency sync after kill");

            // 5b. Pick up drop (-14)
            codec.writeToServer(out, Packet.builder(-14).writeShort(dropItemMapId).build());
            Packet pickReply = codec.readFromServer(in);
            assertEq((byte) -14, pickReply.cmd(), "pickup cmd");
            codec.readFromServer(in); // either cmd 8 (item) or -30 (yen currency)

            // 5b-2. Open NPC menu (cmd 40) -> returns cmd 40 to clear loading spinner
            codec.writeToServer(out, Packet.builder(40).writeShort(3).build());
            Packet npcMenu = codec.readFromServer(in);
            assertEq((byte) 40, npcMenu.cmd(), "open npc menu cmd");

            // 5c. Open Kiriko potion shop (cmd 29: 0, npc=3, menu=0, opt=0) & buy 1 HP potion (cmd 13)
            codec.writeToServer(out, Packet.builder(29).writeByte(0).writeByte(3).writeByte(0).writeByte(0).build());
            Packet shopItems = codec.readFromServer(in);
            assertEq((byte) 33, shopItems.cmd(), "shop items cmd");
            Packet openShop = codec.readFromServer(in);
            assertEq((byte) 30, openShop.cmd(), "open shop ui cmd");
            assertEq((byte) 6, openShop.reader().readByte(), "kiriko yen shop typeUI 6");

            codec.writeToServer(out, Packet.builder(13).writeByte(6).writeByte(0).writeShort(1).build());
            assertEq((byte) 13, codec.readFromServer(in).cmd(), "buy item currency response");
            assertEq((byte) 8, codec.readFromServer(in).cmd(), "buy item add to bag");

            // 5d. Use starter HP potion at bag slot 0 (cmd 11)
            codec.writeToServer(out, Packet.builder(11).writeByte(0).build());
            assertEq((byte) 8, codec.readFromServer(in).cmd(), "potion qty update");
            assertEq((byte) -30, codec.readFromServer(in).cmd(), "hp sync after potion");

            // 5e. Add 1 potential point to HP (cmd -30 / -109, type=2, count=1)
            codec.writeToServer(out, Packet.builder(-30).writeByte(-109).writeByte(2).writeShort(1).build());
            Packet potUpdate = codec.readFromServer(in);
            assertEq((byte) -30, potUpdate.cmd(), "potential update cmd");
            assertEq((byte) -109, potUpdate.reader().readByte(), "potential update sub");
            assertEq((byte) -30, codec.readFromServer(in).cmd(), "charInfo sync after potential");

            // 5f. Give Kiem Go (/item 194 1) and equip via cmd 11 -> returns cmd 11 equip packet
            codec.writeToServer(out, Packet.builder(-23).writeUTF("/item 194 1").build());
            codec.readFromServer(in); // toast
            Packet addKiem = codec.readFromServer(in);
            assertEq((byte) 8, addKiem.cmd(), "add kiem go cmd 8");
            byte kiemSlot = addKiem.reader().readByte();
            assertEq((byte) -30, codec.readFromServer(in).cmd(), "currency sync after /item");

            codec.writeToServer(out, Packet.builder(11).writeByte(kiemSlot).build());
            Packet equipReply = codec.readFromServer(in);
            assertEq((byte) 11, equipReply.cmd(), "equip reply cmd 11");
            assertEq(kiemSlot, equipReply.reader().readByte(), "equip reply slot");
            assertEq((byte) -24, codec.readFromServer(in).cmd(), "equip toast");

            // 5f-2. Request detailed character stats (cmd 93) after equipping Kiem Go
            codec.writeToServer(out, Packet.builder(93).writeUTF("TanNinja").writeByte(0).build());
            Packet info93 = codec.readFromServer(in);
            assertEq((byte) 93, info93.cmd(), "char info detail cmd 93");
            DataInputStream ir = info93.reader();
            ir.readInt(); // charId
            assertEq("TanNinja", ir.readUTF(), "cmd 93 name");
            ir.readShort(); // head
            ir.readByte(); // level
            ir.readByte(); // sys
            ir.readByte(); // cPk
            ir.readInt(); // hp
            ir.readInt(); // maxHp
            ir.readInt(); // mp
            ir.readInt(); // maxMp
            byte detailSpeed = ir.readByte();
            short resFire = ir.readShort();
            short resIce = ir.readShort();
            short resWind = ir.readShort();
            int detailAtk = ir.readInt();
            int detailDef = ir.readInt();
            short detailAcc = ir.readShort();
            short detailDodge = ir.readShort();
            short detailCrit = ir.readShort();
            if (detailSpeed <= 0 || detailAtk <= 0 || detailDef <= 0 || detailAcc <= 0
                    || detailDodge <= 0 || detailCrit <= 0 || resFire <= 0 || resIce <= 0 || resWind <= 0) {
                throw new AssertionError("Expected non-zero combat stats from cmd 93, got atk=" + detailAtk
                        + ", def=" + detailDef + ", acc=" + detailAcc + ", crit=" + detailCrit);
            }
            ir.readShort(); // strikeBack
            ir.readShort(); // antiChakra
            ir.readShort(); // antiChakraBack
            ir.readUnsignedByte(); // actionPoint
            ir.readShort(); // H
            assertEq("", ir.readUTF(), "empty clanName");
            for (int k = 0; k < 11; k++) ir.readShort();
            for (int k = 0; k < 5; k++) ir.readByte();
            short foundEqWeapon = -1;
            for (int k = 0; k < 16; k++) {
                short tid = ir.readShort();
                if (tid > -1) {
                    ir.readByte();
                    ir.readByte();
                    if (k == 1) foundEqWeapon = tid;
                }
            }
            assertEq((short) 194, foundEqWeapon, "cmd 93 equipped Kiem Go in slot 1");

            // 5f-3. Request equipped Kiem Go options (cmd 42, typeUI=5, indexUI=1)
            codec.writeToServer(out, Packet.builder(42).writeByte(5).writeByte(1).build());
            Packet itemInfo42 = codec.readFromServer(in);
            assertEq((byte) 42, itemInfo42.cmd(), "item info cmd 42");
            DataInputStream i42 = itemInfo42.reader();
            assertEq((byte) 5, i42.readByte(), "cmd 42 typeUI");
            assertEq((byte) 1, (byte) i42.readUnsignedByte(), "cmd 42 indexUI");
            i42.readLong(); // expires
            i42.readInt(); // saleCoinLock
            i42.readByte(); // sys
            int firstOptId = i42.readUnsignedByte();
            int firstOptVal = i42.readInt();
            if (firstOptId != 0 || firstOptVal <= 0) {
                throw new AssertionError("Expected Kiem Go attack option (0, >0), got " + firstOptId + "=" + firstOptVal);
            }

            // 5g. Storage Box open (Kamakura 0, npc=5, menu=0, opt=0), deposit bag->box (cmd 15), withdraw box->bag (cmd 16)
            codec.writeToServer(out, Packet.builder(29).writeByte(0).writeByte(5).writeByte(0).writeByte(0).build());
            assertEq((byte) 31, codec.readFromServer(in).cmd(), "box list cmd 31");
            assertEq((byte) 30, codec.readFromServer(in).cmd(), "box open ui cmd 30");

            codec.writeToServer(out, Packet.builder(15).writeByte(0).build());
            Packet bagToBox = codec.readFromServer(in);
            assertEq((byte) 18, bagToBox.cmd(), "bag->box reply cmd 18");
            DataInputStream b2b = bagToBox.reader();
            b2b.readByte(); // bagSlot
            byte boxSlot = b2b.readByte();

            codec.writeToServer(out, Packet.builder(16).writeByte(boxSlot).build());
            assertEq((byte) 16, codec.readFromServer(in).cmd(), "box->bag reply cmd 16");

            // 5h. Goosho shop request (-30 / -103 typeUi=14)
            codec.writeToServer(out, Packet.builder(-30).writeByte(-103).writeByte(14).build());
            assertEq((byte) 33, codec.readFromServer(in).cmd(), "goosho items cmd 33");
            assertEq((byte) 30, codec.readFromServer(in).cmd(), "goosho open ui cmd 30");

            // 5i. School Admission (Toyotomi 0, npc=9, menu=1, opt=0 => Ninja Kiem)
            codec.writeToServer(out, Packet.builder(29).writeByte(0).writeByte(9).writeByte(1).writeByte(0).build());
            assertEq((byte) 8, codec.readFromServer(in).cmd(), "starter class weapon cmd 8");
            Packet skUpd = codec.readFromServer(in);
            assertEq((byte) -30, skUpd.cmd(), "skill update cmd -30");
            assertEq((byte) -125, skUpd.reader().readByte(), "skill update sub -125");
            assertEq((byte) -30, codec.readFromServer(in).cmd(), "charInfo after admission");
            assertEq((byte) -24, codec.readFromServer(in).cmd(), "admission toast");

            // 5j. Daily Quest (Rikudou 0, npc=25, menu=0, opt=0)
            codec.writeToServer(out, Packet.builder(29).writeByte(0).writeByte(25).writeByte(0).writeByte(0).build());
            assertEq((byte) -24, codec.readFromServer(in).cmd(), "daily quest toast");

            // 5k. Arena Bot Duel (/loidai) + Attack Bot (cmd 61)
            codec.writeToServer(out, Packet.builder(-23).writeUTF("/loidai").build());
            assertEq((byte) -16, codec.readFromServer(in).cmd(), "arena clear");
            assertEq((byte) -30, codec.readFromServer(in).cmd(), "arena currency");
            assertEq((byte) -18, codec.readFromServer(in).cmd(), "arena mapInfo");
            Packet botSpawn = codec.readFromServer(in);
            assertEq((byte) 3, botSpawn.cmd(), "arena bot spawn cmd 3");
            int botId = botSpawn.reader().readInt();
            assertEq((byte) -24, codec.readFromServer(in).cmd(), "arena toast");

            codec.writeToServer(out, Packet.builder(61).writeInt(botId).build());
            Packet botDmg = codec.readFromServer(in);
            assertEq((byte) -30, botDmg.cmd(), "bot hp sync cmd -30");
            assertEq((byte) -113, botDmg.reader().readByte(), "bot hp sync sub -113");

            // 5l. Solo Cave (/hangdong 35) + Mob counter-attack / Revive (-9) + Kenshinto combine (cmd 19)
            codec.writeToServer(out, Packet.builder(-23).writeUTF("/hangdong 35").build());
            assertEq((byte) -16, codec.readFromServer(in).cmd(), "cave clear");
            assertEq((byte) -30, codec.readFromServer(in).cmd(), "cave currency");
            assertEq((byte) -18, codec.readFromServer(in).cmd(), "cave mapInfo");
            assertEq((byte) -24, codec.readFromServer(in).cmd(), "cave toast");

            // Mob counter-attack on survivable cave mob -> cmd -1 (mob hp), cmd -3 (mob hit player), cmd -30 (hp sync)
            codec.writeToServer(out, Packet.builder(60).writeByte(0).build());
            assertEq((byte) -1, codec.readFromServer(in).cmd(), "cave mob hurt cmd -1");
            assertEq((byte) -3, codec.readFromServer(in).cmd(), "mob counter-attack cmd -3");
            assertEq((byte) -30, codec.readFromServer(in).cmd(), "hp sync after counter-attack");

            // Revive at spot (cmd -9) -> cmd 72, cmd -30, cmd -24
            codec.writeToServer(out, Packet.builder(-9).build());
            assertEq((byte) 72, codec.readFromServer(in).cmd(), "revive cmd 72");
            assertEq((byte) -30, codec.readFromServer(in).cmd(), "revive currency/hp sync");
            assertEq((byte) -24, codec.readFromServer(in).cmd(), "revive toast");

            // Kenshinto stone combine (cmd 19): give 2x Da cap 1 (id 0) and combine into Da cap 2 (id 1)
            codec.writeToServer(out, Packet.builder(-23).writeUTF("/item 0 2").build());
            codec.readFromServer(in); // toast
            Packet stoneAdd = codec.readFromServer(in);
            byte stoneSlot = stoneAdd.reader().readByte();
            codec.readFromServer(in); // currency
            codec.writeToServer(out, Packet.builder(19).writeByte(stoneSlot).writeByte(stoneSlot).build());
            assertEq((byte) 8, codec.readFromServer(in).cmd(), "consume stone 1");
            assertEq((byte) 10, codec.readFromServer(in).cmd(), "consume stone 2 clears empty slot");
            Packet combineOk = codec.readFromServer(in);
            assertEq((byte) 19, combineOk.cmd(), "combine result cmd 19");
            assertEq((byte) -24, codec.readFromServer(in).cmd(), "combine toast");

            // 5m. Main Story Quest flow (accept Tajima 12 -> cmd 47, talk Kiriko 3 -> cmd 48, turn in Tajima 12 -> cmd 49)
            codec.writeToServer(out, Packet.builder(40).writeShort(12).build());
            Packet tajimaMenu = codec.readFromServer(in);
            assertEq((byte) 40, tajimaMenu.cmd(), "tajima menu cmd 40");
            String questOpt = tajimaMenu.reader().readUTF();
            if (!questOpt.startsWith("[NV]")) {
                throw new AssertionError("Expected [NV] quest prefix, got: " + questOpt);
            }
            codec.writeToServer(out, Packet.builder(29).writeByte(0).writeByte(12).writeByte(0).writeByte(0).build());
            assertEq((byte) 47, codec.readFromServer(in).cmd(), "accept main quest cmd 47");
            assertEq((byte) -24, codec.readFromServer(in).cmd(), "accept quest toast");

            codec.writeToServer(out, Packet.builder(40).writeShort(3).build());
            Packet kirikoQuestMenu = codec.readFromServer(in);
            assertEq((byte) 40, kirikoQuestMenu.cmd(), "kiriko quest menu cmd 40");
            if (!kirikoQuestMenu.reader().readUTF().startsWith("[NV]")) {
                throw new AssertionError("Expected [NV] step on Kiriko");
            }
            codec.writeToServer(out, Packet.builder(29).writeByte(0).writeByte(3).writeByte(0).writeByte(0).build());
            assertEq((byte) 48, codec.readFromServer(in).cmd(), "advance main quest cmd 48");
            assertEq((byte) -24, codec.readFromServer(in).cmd(), "step toast");

            codec.writeToServer(out, Packet.builder(40).writeShort(12).build());
            codec.readFromServer(in);
            codec.writeToServer(out, Packet.builder(29).writeByte(0).writeByte(12).writeByte(0).writeByte(0).build());
            assertEq((byte) 49, codec.readFromServer(in).cmd(), "complete main quest cmd 49");
            assertEq((byte) 5, codec.readFromServer(in).cmd(), "quest xp cmd 5");
            assertEq((byte) 8, codec.readFromServer(in).cmd(), "quest reward item cmd 8");
            assertEq((byte) -24, codec.readFromServer(in).cmd(), "quest complete toast");
            assertEq((byte) -30, codec.readFromServer(in).cmd(), "quest currency sync");

            // 6. GM command (/xu 5000) + /tele 2
            codec.writeToServer(out, Packet.builder(-23).writeUTF("/xu 5000").build());
            String gmText = codec.readFromServer(in).reader().readUTF();
            if (!gmText.contains("55100")) {
                throw new AssertionError("Expected 55100 Xu, got: " + gmText);
            }
            assertEq((byte) -30, codec.readFromServer(in).cmd(), "currency sync after /xu");

            codec.writeToServer(out, Packet.builder(-23).writeUTF("/tele 2").build());
            assertEq((byte) -24, codec.readFromServer(in).cmd(), "tele toast");
            assertEq((byte) -16, codec.readFromServer(in).cmd(), "tele clear");
            assertEq((byte) -30, codec.readFromServer(in).cmd(), "tele currency");
            Packet map2 = codec.readFromServer(in);
            assertEq((byte) -18, map2.cmd(), "tele mapInfo");
            assertEq((byte) 2, map2.reader().readByte(), "teleported to mapId 2");

            // 7. Safe Portal when no linked portal nearby -> toast + stay on map 2
            codec.writeToServer(out, Packet.builder(-17).build());
            assertEq((byte) -24, codec.readFromServer(in).cmd(), "safe portal toast");
            assertEq((byte) -18, codec.readFromServer(in).cmd(), "safe portal stays in map");

            // 8. Online-only stub (cmd 37 = trade)
            codec.writeToServer(out, Packet.builder(37).build());
            Packet stubReply = codec.readFromServer(in);
            assertEq((byte) -24, stubReply.cmd(), "stub toast");
            assertEq("Tính năng chỉ dành cho bản Online", stubReply.reader().readUTF(), "stub message");
        } finally {
            server.stop();
            serverThread.join(1000);
        }

        Path saveFile = tempRoot.resolve("saves/tester.json");
        if (!Files.exists(saveFile)) {
            throw new AssertionError("Profile was not persisted to " + saveFile);
        }
    }

    private static void testScarecrowQuestAndStats() throws Exception {
        Path tempRoot = Files.createTempDirectory("nso-scarecrow-test-");
        Files.createDirectories(tempRoot.resolve("data/catalogs"));
        Files.createDirectories(tempRoot.resolve("data/zones"));
        Files.createDirectories(tempRoot.resolve("data/rules"));
        Files.createDirectories(tempRoot.resolve("saves"));

        Path realData = Path.of("d:/Project/ninjaschool-offline/data");
        if (Files.exists(realData.resolve("rules/quests.json"))) {
            Files.copy(realData.resolve("rules/quests.json"), tempRoot.resolve("data/rules/quests.json"));
        }
        Files.writeString(tempRoot.resolve("data/rules/progression.json"), "{}");
        Files.writeString(tempRoot.resolve("data/zones/map_22.json"), JsonUtil.stringify(Map.ofEntries(
                Map.entry("mapId", 22),
                Map.entry("mapName", "Làng Tone"),
                Map.entry("tileId", 2),
                Map.entry("bgId", 0),
                Map.entry("typeMap", 0),
                Map.entry("zoneId", 1),
                Map.entry("spawnX", 200),
                Map.entry("spawnY", 240),
                Map.entry("portals", List.of()),
                Map.entry("mobs", List.of(Map.of(
                        "mobId", 0, "sys", 2, "templateId", 0,
                        "hp", 500000, "maxHp", 500000, "level", 1, "x", 220, "y", 240, "status", 5))),
                Map.entry("buoys", List.of()),
                Map.entry("npcs", List.of())
        )));

        // Pre-seed save at Task 2 step 1 ("Danh Bu nhin") with Kiem Go equipped
        Files.writeString(tempRoot.resolve("saves/scarecrow_tester.json"), JsonUtil.stringify(Map.ofEntries(
                Map.entry("username", "scarecrow_tester"),
                Map.entry("password", "pass"),
                Map.entry("characters", List.of(Map.ofEntries(
                        Map.entry("charId", 1001),
                        Map.entry("name", "scarecrow_tester"),
                        Map.entry("gender", 1),
                        Map.entry("nClass", 0),
                        Map.entry("className", "Chưa nhập học"),
                        Map.entry("level", 5),
                        Map.entry("exp", 0),
                        Map.entry("potentialPoint", 5),
                        Map.entry("skillPoint", 1),
                        Map.entry("potentials", List.of(10, 10, 10, 10)),
                        Map.entry("mapId", 22),
                        Map.entry("x", 210),
                        Map.entry("y", 240),
                        Map.entry("hp", 490),
                        Map.entry("maxHp", 490),
                        Map.entry("mp", 420),
                        Map.entry("maxMp", 420),
                        Map.entry("mainTaskId", 2),
                        Map.entry("mainTaskAccepted", true),
                        Map.entry("mainTaskStep", 1),
                        Map.entry("mainTaskCount", 0),
                        Map.entry("equipped", Map.of("1", Map.of("templateId", 194, "quantity", 1, "upgrade", 0, "isLock", true)))
                )))
        )));

        int port;
        try (ServerSocket ss = new ServerSocket(0)) {
            port = ss.getLocalPort();
        }
        OfflineServer server = new OfflineServer(port, tempRoot);
        Thread serverThread = Thread.ofVirtual().start(() -> {
            try { server.start(); } catch (Exception ignored) {}
        });
        server.awaitReady();

        try (Socket sock = new Socket("127.0.0.1", port)) {
            sock.setSoTimeout(3000);
            DataInputStream in = new DataInputStream(new BufferedInputStream(sock.getInputStream()));
            DataOutputStream out = new DataOutputStream(new BufferedOutputStream(sock.getOutputStream()));
            XorCodec codec = new XorCodec();

            codec.writeToServer(out, Packet.builder(-27).build());
            Packet keyPkt = codec.readFromServer(in);
            DataInputStream kr = keyPkt.reader();
            int keyLen = kr.readUnsignedByte();
            codec.activateFromRawKey(kr.readNBytes(keyLen));

            codec.writeToServer(out, Packet.builder(-29).writeByte(-127).writeUTF("scarecrow_tester").writeUTF("pass").writeUTF("2.5.1").build());
            codec.readFromServer(in); // version (-28/-123)
            for (int sub = -122; sub <= -119; sub++) {
                codec.writeToServer(out, Packet.builder(-28).writeByte(sub).build());
                codec.readFromServer(in);
            }
            codec.writeToServer(out, Packet.builder(-28).writeByte(-101).build());
            codec.readFromServer(in); // charList

            codec.writeToServer(out, Packet.builder(-28).writeByte(-126).writeUTF("scarecrow_tester").build());
            codec.readFromServer(in); // -16
            codec.readFromServer(in); // -30 charInfo
            codec.readFromServer(in); // 47 active task (accepted=true)
            codec.readFromServer(in); // -30 currency
            codec.readFromServer(in); // -18 mapInfo

            for (int hit = 1; hit <= 5; hit++) {
                codec.writeToServer(out, Packet.builder(60).writeByte(0).build());
                Packet hpUpd = codec.readFromServer(in);
                assertEq((byte) -1, hpUpd.cmd(), "scarecrow hit " + hit + " cmd -1");
                Packet qCnt = codec.readFromServer(in);
                assertEq((byte) 50, qCnt.cmd(), "scarecrow hit " + hit + " quest count cmd 50");
                assertEq((short) hit, qCnt.reader().readShort(), "scarecrow quest count");
            }
            Packet stepAdv = codec.readFromServer(in);
            assertEq((byte) 48, stepAdv.cmd(), "scarecrow 5 hits advances step cmd 48");
        } finally {
            server.stop();
            serverThread.join(1000);
        }
    }

    private static void testModule2QuestMechanics() throws Exception {
        Path realData = Path.of("d:/Project/ninjaschool-offline/data");
        if (!Files.exists(realData.resolve("rules/quests.json"))
                || !Files.exists(realData.resolve("catalogs/catalog_summary.json"))) {
            return;
        }
        Path tempRoot = Files.createTempDirectory("nso-module2-test-");
        Files.createDirectories(tempRoot.resolve("data/catalogs"));
        Files.createDirectories(tempRoot.resolve("data/zones"));
        Files.createDirectories(tempRoot.resolve("data/rules"));
        Files.createDirectories(tempRoot.resolve("config"));
        Files.createDirectories(tempRoot.resolve("saves"));
        Files.copy(realData.resolve("rules/quests.json"), tempRoot.resolve("data/rules/quests.json"));
        for (String bin : List.of("updateData.bin", "updateItem.bin", "updateMap.bin", "updateSkill.bin", "versionDm.bin")) {
            Path srcBin = realData.resolve("catalogs/" + bin);
            if (Files.exists(srcBin)) {
                Files.copy(srcBin, tempRoot.resolve("data/catalogs/" + bin));
            }
        }
        for (int mid : List.of(8, 17, 18, 21, 22, 23, 24, 32, 63, 74)) {
            Files.copy(realData.resolve("zones/map_" + mid + ".json"), tempRoot.resolve("data/zones/map_" + mid + ".json"));
        }
        Files.writeString(tempRoot.resolve("config/progression.json"),
                "{\"enforceQuestLevel\":true,\"allowGmCommands\":true,\"xpMultiplier\":1.0,\"dropMultiplier\":1.0}");

        int port;
        try (ServerSocket ss = new ServerSocket(0)) {
            port = ss.getLocalPort();
        }
        OfflineServer server = new OfflineServer(port, tempRoot);
        Thread serverThread = Thread.ofVirtual().start(() -> {
            try { server.start(); } catch (Exception ignored) {}
        });
        server.awaitReady();

        try (Socket sock = new Socket("127.0.0.1", port)) {
            sock.setSoTimeout(3000);
            DataInputStream in = new DataInputStream(new BufferedInputStream(sock.getInputStream()));
            DataOutputStream out = new DataOutputStream(new BufferedOutputStream(sock.getOutputStream()));
            XorCodec codec = new XorCodec();

            codec.writeToServer(out, Packet.builder(-27).build());
            Packet keyPkt = codec.readFromServer(in);
            DataInputStream kr = keyPkt.reader();
            codec.activateFromRawKey(kr.readNBytes(kr.readUnsignedByte()));

            codec.writeToServer(out, Packet.builder(-29).writeByte(-127).writeUTF("q2_tester").writeUTF("pass").writeUTF("2.5.1").build());
            codec.readFromServer(in);
            for (int sub = -122; sub <= -119; sub++) {
                codec.writeToServer(out, Packet.builder(-28).writeByte(sub).build());
                codec.readFromServer(in);
            }
            codec.writeToServer(out, Packet.builder(-28).writeByte(-101).build());
            codec.readFromServer(in);
            codec.writeToServer(out, Packet.builder(-28).writeByte(-125).writeUTF("q2tester").writeByte(1).writeByte(0).build());
            codec.readFromServer(in); // charList
            codec.writeToServer(out, Packet.builder(-28).writeByte(-126).writeUTF("q2tester").build());
            readUntilCmd(in, codec, (byte) -18); // map 22

            // 1. Level gate: Q4 requires Lv.5, level 1 char clicking Tajima (12) sees [NV Lv.5] and gets dialog block
            codec.writeToServer(out, Packet.builder(-23).writeUTF("/task 4").build());
            readUntilCmd(in, codec, (byte) -24);
            codec.writeToServer(out, Packet.builder(40).writeShort(12).build());
            Packet menuLvLock = readUntilCmd(in, codec, (byte) 40);
            String lockLabel = menuLvLock.reader().readUTF();
            if (!lockLabel.startsWith("[NV Lv.5]")) {
                throw new AssertionError("Expected [NV Lv.5] label, got: " + lockLabel);
            }
            codec.writeToServer(out, Packet.builder(29).writeByte(0).writeByte(12).writeByte(0).writeByte(0).build());
            Packet blockedDlg = readUntilCmd(in, codec, (byte) -26);
            if (!blockedDlg.reader().readUTF().contains("5")) {
                throw new AssertionError("Expected level 5 requirement dialog");
            }

            // 2. Equip step on Q2: give 194 Kiem Go, accept Q2, equip 194 -> cmd 48 advances to scarecrow kill
            codec.writeToServer(out, Packet.builder(-23).writeUTF("/item 194 1").build());
            Packet addWeapon = readUntilCmd(in, codec, (byte) 8);
            byte weaponSlot = addWeapon.reader().readByte();
            codec.writeToServer(out, Packet.builder(-23).writeUTF("/task 2").build());
            readUntilCmd(in, codec, (byte) -24);
            codec.writeToServer(out, Packet.builder(40).writeShort(12).build());
            readUntilCmd(in, codec, (byte) 40);
            codec.writeToServer(out, Packet.builder(29).writeByte(0).writeByte(12).writeByte(0).writeByte(0).build());
            readUntilCmd(in, codec, (byte) 47);
            codec.writeToServer(out, Packet.builder(11).writeByte(weaponSlot).build());
            readUntilCmd(in, codec, (byte) 48); // equip advanced step 0 -> 1

            // 3. Eat step on Q3: talk Tabemono (4) -> advances s0 -> s1 (eat), eat starter Com nam (bag slot 2) -> cmd 48
            codec.writeToServer(out, Packet.builder(-23).writeUTF("/task 3").build());
            readUntilCmd(in, codec, (byte) -24);
            codec.writeToServer(out, Packet.builder(40).writeShort(12).build());
            readUntilCmd(in, codec, (byte) 40);
            codec.writeToServer(out, Packet.builder(29).writeByte(0).writeByte(12).writeByte(0).writeByte(0).build());
            readUntilCmd(in, codec, (byte) 47);
            codec.writeToServer(out, Packet.builder(40).writeShort(4).build());
            readUntilCmd(in, codec, (byte) 40);
            codec.writeToServer(out, Packet.builder(29).writeByte(0).writeByte(4).writeByte(0).writeByte(0).build());
            readUntilCmd(in, codec, (byte) 48);
            codec.writeToServer(out, Packet.builder(11).writeByte(2).build());
            readUntilCmd(in, codec, (byte) 48); // eat advanced step 1 -> 2

            // 4. Pickup step on Q4: /addxp to reach Lv.60+ -> accept Q4 -> auto-skip spacer -> tele 21 -> kill 4 Nhim da -> cmd 50 count 1..4
            codec.writeToServer(out, Packet.builder(-23).writeUTF("/addxp 500000000").build());
            readUntilCmd(in, codec, (byte) -24);
            codec.writeToServer(out, Packet.builder(-23).writeUTF("/task 4").build());
            readUntilCmd(in, codec, (byte) -24);
            codec.writeToServer(out, Packet.builder(40).writeShort(12).build());
            readUntilCmd(in, codec, (byte) 40);
            codec.writeToServer(out, Packet.builder(29).writeByte(0).writeByte(12).writeByte(0).writeByte(0).build());
            readUntilCmd(in, codec, (byte) 48); // spacer s0 skipped -> pickup step 1
            codec.writeToServer(out, Packet.builder(-23).writeUTF("/tele 21").build());
            readUntilCmd(in, codec, (byte) -18);
            nso.server.CatalogStore testCs = new nso.server.CatalogStore(tempRoot.resolve("data"));
            nso.server.ZoneInstance z21 = testCs.instantiateZone(21);
            List<Integer> hedgehogs = new java.util.ArrayList<>();
            for (nso.server.ZoneInstance.MobState m : z21.mobs) {
                if (m.templateId == 3) { hedgehogs.add(m.mobId); }
            }
            if (hedgehogs.size() < 4) throw new AssertionError("Expected >= 4 Nhim da (3) in map_21");
            for (int k = 1; k <= 4; k++) {
                int mid = hedgehogs.get(k - 1);
                codec.writeToServer(out, Packet.builder(60).writeByte(mid).build());
                Packet cnt = readUntilCmd(in, codec, (byte) 50);
                assertEq((short) k, cnt.reader().readShort(), "Q4 Long nhim count");
            }

            // 5. Full pickup completion + removal on Q20 (Fujiwara warp 8 -> 74 Hang Inoshishi, Heo rung 69 -> Riu Bac 221)
            codec.writeToServer(out, Packet.builder(-23).writeUTF("/tele 32").build());
            readUntilCmd(in, codec, (byte) -18);
            codec.writeToServer(out, Packet.builder(-23).writeUTF("/task 20").build());
            readUntilCmd(in, codec, (byte) -24);
            codec.writeToServer(out, Packet.builder(40).writeShort(18).build());
            readUntilCmd(in, codec, (byte) 40);
            codec.writeToServer(out, Packet.builder(29).writeByte(0).writeByte(18).writeByte(0).writeByte(0).build());
            readUntilCmd(in, codec, (byte) 48); // spacer s0 skipped -> pickup s1
            codec.writeToServer(out, Packet.builder(-23).writeUTF("/tele 8").build());
            readUntilCmd(in, codec, (byte) -18);
            // Talk Fujiwara (15) to warp directly to Hang Inoshishi (#74)
            codec.writeToServer(out, Packet.builder(40).writeShort(15).build());
            Packet fujMenu = readUntilCmd(in, codec, (byte) 40);
            if (!fujMenu.reader().readUTF().contains("Inoshishi")) {
                throw new AssertionError("Expected Fujiwara Hang Inoshishi option on Q20");
            }
            codec.writeToServer(out, Packet.builder(29).writeByte(0).writeByte(15).writeByte(0).writeByte(0).build());
            Packet m74 = readUntilCmd(in, codec, (byte) -18);
            assertEq((byte) 74, m74.reader().readByte(), "warped to Hang Inoshishi 74");
            nso.server.ZoneInstance z74 = testCs.instantiateZone(74);
            int boarId = -1;
            for (nso.server.ZoneInstance.MobState m : z74.mobs) {
                if (m.templateId == 69) { boarId = m.mobId; break; }
            }
            if (boarId < 0) throw new AssertionError("No Heo rung (69) in map_74");
            // Heal/attack loop until boar dies and cmd 50 fires
            boolean boarDropped = false;
            boolean sawQ20Advance = false;
            for (int swing = 0; swing < 80 && !boarDropped; swing++) {
                codec.writeToServer(out, Packet.builder(60).writeByte(boarId).build());
                codec.writeToServer(out, Packet.builder(-23).writeUTF("/heal").build());
                while (true) {
                    Packet p = codec.readFromServer(in);
                    if (p.cmd() == 50) {
                        assertEq((short) 1, p.reader().readShort(), "Q20 Riu Bac pickup");
                        boarDropped = true;
                    } else if (p.cmd() == 48) {
                        sawQ20Advance = true;
                    } else if (p.cmd() == -24 && p.reader().readUTF().contains("HP/MP")) {
                        break;
                    }
                }
            }
            if (!boarDropped) throw new AssertionError("Did not defeat Heo rung for Q20");
            if (!sawQ20Advance) {
                readUntilCmd(in, codec, (byte) 48); // pickup 1/1 -> advance step 1 -> 2
            }

            // 6. use_item step on Q19 + Guriin (22) on map 48:
            codec.writeToServer(out, Packet.builder(-23).writeUTF("/tele 32").build());
            readUntilCmd(in, codec, (byte) -18);
            codec.writeToServer(out, Packet.builder(-23).writeUTF("/task 19").build());
            readUntilCmd(in, codec, (byte) -24);
            codec.writeToServer(out, Packet.builder(40).writeShort(18).build());
            readUntilCmd(in, codec, (byte) 40);
            codec.writeToServer(out, Packet.builder(29).writeByte(0).writeByte(18).writeByte(0).writeByte(0).build());
            Packet bottleAdd = readUntilCmd(in, codec, (byte) 8); // Binh rong (219) auto-granted
            DataInputStream bReader = bottleAdd.reader();
            byte bottleSlot = bReader.readByte();
            assertEq((short) 219, bReader.readShort(), "auto-granted Binh rong 219");
            codec.writeToServer(out, Packet.builder(-23).writeUTF("/tele 63").build());
            readUntilCmd(in, codec, (byte) -18);
            codec.writeToServer(out, Packet.builder(11).writeByte(bottleSlot).build());
            Packet waterAdd = readUntilCmd(in, codec, (byte) 8); // Binh nuoc (220)
            DataInputStream wReader = waterAdd.reader();
            wReader.readByte();
            assertEq((short) 220, wReader.readShort(), "filled Binh nuoc 220");
            readUntilCmd(in, codec, (byte) 48); // Q19 step 1 -> 2

            // Guriin on native map 17 (Lang Sanzu) accepts Q33
            codec.writeToServer(out, Packet.builder(-23).writeUTF("/tele 17").build());
            readUntilCmd(in, codec, (byte) -18);
            codec.writeToServer(out, Packet.builder(-23).writeUTF("/task 33").build());
            readUntilCmd(in, codec, (byte) -24);
            codec.writeToServer(out, Packet.builder(40).writeShort(22).build());
            Packet guriinMenu = readUntilCmd(in, codec, (byte) 40);
            if (!guriinMenu.reader().readUTF().startsWith("[NV]")) {
                throw new AssertionError("Expected Guriin [NV] Q33 menu on map 17");
            }

            // /speed temporary override check
            codec.writeToServer(out, Packet.builder(-23).writeUTF("/speed 18").build());
            Packet spInfo = readUntilCmd(in, codec, (byte) -30);
            DataInputStream sr = spInfo.reader();
            assertEq((byte) -127, sr.readByte(), "speed cmd -127");
            sr.readInt(); sr.readUTF(); sr.readByte(); sr.readByte(); sr.readShort();
            assertEq((byte) 18, sr.readByte(), "temporary speed 18");
            readUntilCmd(in, codec, (byte) -24);
            codec.writeToServer(out, Packet.builder(-23).writeUTF("/speed 0").build());
            readUntilCmd(in, codec, (byte) -24);
        } finally {
            server.stop();
            serverThread.join(1000);
        }
    }

    private static Packet readUntilCmd(DataInputStream in, XorCodec codec, byte expectedCmd) throws Exception {
        List<Byte> seen = new java.util.ArrayList<>();
        try {
            for (int i = 0; i < 64; i++) {
                Packet p = codec.readFromServer(in);
                seen.add(p.cmd());
                if (p.cmd() == expectedCmd) {
                    return p;
                }
            }
        } catch (java.net.SocketTimeoutException e) {
            throw new AssertionError("Timeout waiting for cmd " + expectedCmd + "; seen=" + seen, e);
        }
        throw new AssertionError("Did not receive cmd " + expectedCmd + " within 64 packets; seen=" + seen);
    }

    private static void assertEq(Object expected, Object actual, String label) {
        if (!expected.equals(actual)) {
            throw new AssertionError(label + ": expected=" + expected + ", actual=" + actual);
        }
    }

    private static void assertBytesEq(byte[] expected, byte[] actual, String label) {
        if (expected.length != actual.length) {
            throw new AssertionError(label + " len mismatch: " + expected.length + " != " + actual.length);
        }
        for (int i = 0; i < expected.length; i++) {
            if (expected[i] != actual[i]) {
                throw new AssertionError(label + " mismatch at byte " + i);
            }
        }
    }
}
