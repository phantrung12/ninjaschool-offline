package nso.server;

import nso.protocol.Packet;
import nso.protocol.XorCodec;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.net.Socket;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Handles one connected J2ME Client TCP session on the Offline Server.
 */
public final class ClientSession implements Runnable {

    private static final long MOB_RESPAWN_DELAY_MS = 5000L;
    private static final long MOB_COUNTER_COOLDOWN_MS = 1800L;
    private static final long BOT_ACT_COOLDOWN_MS = 2000L;
    private static final long POTION_COOLDOWN_MS = 1500L;
    private static final long FOOD_DURATION_MS = 30L * 60L * 1000L;
    private static final long FOOD_TICK_MS = 2000L;
    private static final long AGGRO_GRACE_MS = 3000L;
    private static final int AGGRO_RANGE_X = 32;
    private static final int AGGRO_RANGE_Y = 12;
    private static final int MAX_AGGRO_MOBS_PER_TICK = 2;

    // Online-only client commands rejected softly with an offline notice.
    private static final Set<Integer> ONLINE_ONLY_CMDS = Set.of(
            -21, -20, -19,
            37, 45, 46,
            65, 66, 68,
            79, 80, 81, 83,
            99, 106, 107,
            118, 119, 121, 123, 124, 125
    );

    private final Socket socket;
    private final ProgressionConfig config;
    private final ProfileRepository profiles;
    private final CatalogStore catalogs;
    private final SpriteStore sprites;
    private final XorCodec codec = new XorCodec();

    private DataInputStream in;
    private DataOutputStream out;
    private OfflineProfile currentProfile;
    private OfflineProfile.CharacterData activeChar;
    private ZoneInstance currentZone;
    private int lastNpcMenuId = -1;
    private boolean lastNpcHasQuest = false;

    public ClientSession(
            Socket socket,
            ProgressionConfig config,
            ProfileRepository profiles,
            CatalogStore catalogs,
            SpriteStore sprites
    ) {
        this.socket = socket;
        this.config = config;
        this.profiles = profiles;
        this.catalogs = catalogs;
        this.sprites = sprites;
    }

    @Override
    public void run() {
        try (socket) {
            socket.setTcpNoDelay(true);
            in = new DataInputStream(new BufferedInputStream(socket.getInputStream()));
            out = new DataOutputStream(new BufferedOutputStream(socket.getOutputStream()));

            while (true) {
                Packet pkt = codec.readFromClient(in);
                tickWorldLoops();
                dispatch(pkt);
            }
        } catch (EOFException ignored) {
        } catch (Exception e) {
            System.err.println("[Session] Closed: " + e.getMessage());
        } finally {
            if (activeChar != null) {
                activeChar.pauseFoodTiming(System.currentTimeMillis());
            }
            autoSave();
        }
    }

    private void dispatch(Packet pkt) throws IOException {
        int cmd = pkt.cmd();
        if (cmd == XorCodec.CMD_HANDSHAKE_KEY && !codec.isEncrypted()) {
            sendHandshakeKey();
            return;
        }

        if (ONLINE_ONLY_CMDS.contains(cmd)) {
            sendToast("Tính năng chỉ dành cho bản Online");
            return;
        }

        switch (cmd) {
            case -29 -> handleNotLogin(pkt);
            case -28 -> handleNotMap(pkt);
            case -30 -> handleSubCommand(pkt);
            case -23 -> handleChat(pkt);
            case 1 -> handleMove(pkt);
            case -17 -> handlePortalRequest();
            case -14 -> handlePickUp(pkt);
            case -12 -> handleDropBagItem(pkt);
            case -9 -> handleReturnToTown();
            case -10 -> handleReviveAtSpot();
            case 11 -> handleUseOrEquipItem(pkt);
            case 13 -> handleBuyItem(pkt);
            case 14 -> handleSellItem(pkt);
            case 15 -> handleUnequipItem(pkt);
            case 16 -> handleBoxToBag(pkt);
            case 17 -> handleBagToBox(pkt);
            case 19 -> handleCombineStones(pkt);
            case 20 -> handleSplitItem(pkt);
            case 21 -> handleUpgradeUi(pkt);
            case 29 -> handleNpcMenuOption(pkt);
            case 40 -> handleOpenNpcMenu(pkt);
            case 41 -> handleSelectSkill(pkt);
            case 42 -> handleRequestItemInfo(pkt);
            case 60 -> handleAttackMob(pkt);
            case 61 -> handleAttackBot(pkt);
            case 73 -> handleHybridAttack(pkt);
            case 93 -> handleCharInfoDetail(pkt);
            default -> {
                // Keep unhandled commands non-fatal.
            }
        }
    }

    private void sendHandshakeKey() throws IOException {
        byte[] rawKey = codec.initServerSessionKey(16);
        Packet keyPkt = Packet.builder(XorCodec.CMD_HANDSHAKE_KEY)
                .writeByte(rawKey.length)
                .writeBytes(rawKey)
                .build();
        XorCodec rawWriter = new XorCodec();
        rawWriter.writeUnencryptedNoFlush(out, keyPkt);
        out.flush();
    }

    private void handleNotLogin(Packet pkt) throws IOException {
        DataInputStream r = pkt.reader();
        if (r.available() < 1) {
            return;
        }
        byte sub = r.readByte();
        if (sub == -127) {
            String username = r.readUTF();
            r.readUTF();
            r.readUTF();
            currentProfile = profiles.loadOrCreate(username);
            activeChar = null;

            if (!catalogs.hasAllCatalogs()) {
                sendDialog("Chưa đủ 4 file Static Catalog (data/catalogs/updateData/Map/Skill/Item.bin). "
                        + "Hãy xóa cache RMS trong giả lập rồi chạy RecordingProxy 1 lần để ghi đủ.");
                return;
            }

            sendVersionCheck();
        }
    }

    private void handleNotMap(Packet pkt) throws IOException {
        DataInputStream r = pkt.reader();
        if (r.available() < 1) {
            return;
        }
        byte sub = r.readByte();
        switch (sub) {
            case -122 -> sendRawSub(-28, -122, catalogs.updateData());
            case -121 -> sendRawSub(-28, -121, catalogs.updateMap());
            case -120 -> sendRawSub(-28, -120, catalogs.updateSkill());
            case -119 -> sendRawSub(-28, -119, catalogs.updateItem());
            case -115 -> {
                if (r.available() >= 4) {
                    byte[] body = sprites.getImagePayload(r.readInt());
                    if (body != null) {
                        sendRawSub(-28, -115, body);
                    }
                }
            }
            case -108 -> {
                if (r.available() >= 2) {
                    byte[] body = sprites.getMobPayload(r.readUnsignedShort());
                    if (body != null) {
                        sendRawSub(-28, -108, body);
                    }
                }
            }
            case -101 -> {
                if (currentProfile != null) {
                    sendCharacterList();
                }
            }
            case -125 -> {
                if (currentProfile == null) {
                    return;
                }
                String name = r.readUTF();
                byte gender = r.readByte();
                byte head = r.readByte();
                if (currentProfile.characters.size() >= 3) {
                    sendDialog("Mỗi tài khoản tối đa 3 nhân vật.");
                    return;
                }
                OfflineProfile.CharacterData ch = new OfflineProfile.CharacterData();
                ch.charId = 1000 + currentProfile.characters.size() + 1;
                ch.name = name;
                ch.gender = gender;
                ch.head = head;
                ch.xu = config.starterXu;
                ch.yen = config.starterYen;
                ch.luong = config.starterLuong;
                ch.initStarterItems();
                currentProfile.characters.add(ch);
                autoSave();
                sendCharacterList();
            }
            case -126 -> {
                if (currentProfile == null) {
                    return;
                }
                String name = r.readUTF();
                activeChar = currentProfile.characters.stream()
                        .filter(c -> c.name.equals(name))
                        .findFirst()
                        .orElse(currentProfile.characters.isEmpty() ? null : currentProfile.characters.get(0));
                if (activeChar == null) {
                    sendDialog("Không tìm thấy nhân vật: " + name);
                    return;
                }
                activeChar.recalculateStats();
                enterGameWithActiveChar();
            }
            case -59 -> {}
            default -> {}
        }
    }

    private void handleSubCommand(Packet pkt) throws IOException {
        if (activeChar == null) {
            return;
        }
        DataInputStream r = pkt.reader();
        if (r.available() < 1) {
            return;
        }
        byte sub = r.readByte();
        switch (sub) {
            case -109 -> { // Add potential point (byte type 0..3, short count)
                if (r.available() < 3) {
                    return;
                }
                int type = r.readByte();
                int count = Math.max(1, r.readShort());
                if (type < 0 || type > 3 || activeChar.potentialPoint < count) {
                    sendToast("Không đủ điểm tiềm năng.");
                    return;
                }
                activeChar.potentialPoint -= count;
                activeChar.potentials[type] += count;
                activeChar.recalculateStats();
                codec.writeToClient(out, Packet.builder(-30)
                        .writeByte(-109)
                        .writeByte(6)
                        .writeInt(activeChar.maxHp)
                        .writeInt(activeChar.maxMp)
                        .build());
                sendCharInfo();
                onQuestAction("add_potential", type);
                autoSave();
            }
            case -108 -> { // Add skill point (short skillId, byte count)
                if (r.available() < 3) {
                    return;
                }
                int skillId = r.readShort();
                int count = Math.max(1, r.readByte());
                if (activeChar.skillPoint < count) {
                    sendToast("Không đủ điểm kỹ năng.");
                    return;
                }
                if (catalogs.skills() != null) {
                    String err = catalogs.skills().upgradeCheckError(skillId, count, activeChar.level);
                    if (err != null) {
                        sendToast(err);
                        return;
                    }
                }
                int upgradedId = catalogs.skills() != null
                        ? catalogs.skills().nextUpgradeSkillId(skillId, count)
                        : -1;
                if (upgradedId >= 0) {
                    int newPoint = catalogs.skills().getSkill(upgradedId).point;
                    activeChar.skills.remove(skillId);
                    activeChar.skills.put(upgradedId, newPoint);
                    if (activeChar.activeSkillId == skillId) {
                        activeChar.activeSkillId = upgradedId;
                    }
                } else {
                    activeChar.skills.put(skillId, activeChar.skills.getOrDefault(skillId, 1) + count);
                }
                activeChar.skillPoint -= count;
                activeChar.recalculateStats(catalogs.skills());
                sendSkillUpdatePacket();
                sendCharInfo();
                sendToast("Đã nâng cấp kỹ năng!");
                onQuestAction("add_skill", skillId);
                autoSave();
            }
            case -107 -> handleSortBag();
            case -106 -> handleSortBox();
            case -105 -> handleBoxXuTransfer(r, true);
            case -104 -> handleBoxXuTransfer(r, false);
            case -77 -> handleCastSupportSkill(activeChar.activeSkillId, List.of()); // Client self/buff cast (dq.d)
            case -65 -> handleRmsLoad(r); // Client KSkill/OSkill/CSkill shortcut query on login
            case -103 -> { // Client requests UI content (box = 4, or shop typeUi = 6..34)
                if (r.available() < 1) {
                    return;
                }
                int typeUi = r.readUnsignedByte();
                if (typeUi == 4) {
                    sendBoxItems();
                } else {
                    openShopUi(typeUi);
                }
            }
            default -> {}
        }
    }

    private void enterGameWithActiveChar() throws IOException {
        activeChar.normalizeLegacyExp(catalogs.quests() != null ? catalogs.quests().levelExps() : null);
        activeChar.recalculateStats(catalogs.skills(), catalogs.items());
        syncAppearanceFromEquipment();
        codec.writeToClient(out, Packet.builder(-16).build());
        sendCharInfo();
        enterZone(activeChar.mapId, activeChar.x, activeChar.y, false);
        if (activeChar.mainTaskAccepted) {
            sendMainTaskPacket();
        }
        activeChar.activateFoodTiming(System.currentTimeMillis());
        sendActiveEffectsToClient();
    }

    private void enterZone(int targetMapId, int targetX, int targetY, boolean sendClear) throws IOException {
        ZoneInstance next = catalogs.instantiateZone(targetMapId);
        if (next == null) {
            sendToast("Chưa có dữ liệu map trong data/zones/. Hãy chạy decode-captures.bat.");
            return;
        }
        currentZone = next;
        activeChar.mapId = next.mapId;
        activeChar.x = targetX > 0 ? targetX : next.spawnX;
        activeChar.y = targetY > 0 ? targetY : next.spawnY;
        activeChar.aggroGraceUntilMs = System.currentTimeMillis() + AGGRO_GRACE_MS;

        if (sendClear) {
            codec.writeToClient(out, Packet.builder(-16).build());
        }
        sendCurrencyAndHpMp();
        codec.writeToClient(out, currentZone.toMapInfoPacket(activeChar.x, activeChar.y));
        onQuestAction("visit", targetMapId);
        autoSave();
    }

    private void handleChat(Packet pkt) throws IOException {
        String text = pkt.reader().readUTF();
        if (!text.startsWith("/") || activeChar == null) {
            return;
        }
        String lower = text.trim().toLowerCase();
        if (config.allowGmCommands) {
            if (lower.startsWith("/hangdong")) {
                String[] p = text.trim().split("\\s+");
                int lv = p.length >= 2 ? parseIntSafe(p[1], Math.max(35, activeChar.level)) : Math.max(35, activeChar.level);
                enterSoloCave(lv);
                return;
            }
            if (lower.equals("/loidai")) {
                enterArenaDuel();
                return;
            }
            if (lower.equals("/boss")) {
                spawnWorldBossInZone();
                return;
            }
            if (lower.equals("/quest")) {
                sendToast(buildDailyQuestStatusText());
                return;
            }
            if (lower.equals("/resettask")) {
                activeChar.mainTaskId = 0;
                activeChar.mainTaskAccepted = false;
                activeChar.mainTaskStep = 0;
                activeChar.mainTaskCount = 0;
                sendCharInfo();
                autoSave();
                sendToast("Đã đặt lại nhiệm vụ chính về Task #0 (gặp Tajima ở Làng Tone).");
                return;
            }
            if (lower.startsWith("/speed")) {
                String[] sp = text.trim().split("\\s+");
                int req = sp.length >= 2 ? parseIntSafe(sp[1], 0) : 0;
                activeChar.gmSpeedOverride = req <= 0 ? 0 : Math.min(30, req);
                activeChar.recalculateStats();
                sendCharInfo();
                sendToast(activeChar.gmSpeedOverride > 0
                        ? ("Tốc độ tạm thời: " + activeChar.speed + " (gõ /speed 0 để về mặc định)")
                        : ("Đã đặt lại tốc độ mặc định: " + activeChar.speed));
                return;
            }
            if (lower.startsWith("/task ")) {
                int tid = parseIntSafe(text.trim().split("\\s+")[1], 0);
                if (catalogs.quests() != null && catalogs.quests().get(tid) != null) {
                    activeChar.mainTaskId = tid;
                    activeChar.mainTaskAccepted = false;
                    activeChar.mainTaskStep = 0;
                    activeChar.mainTaskCount = 0;
                    codec.writeToClient(out, Packet.builder(49).build());
                    sendCharInfo();
                    autoSave();
                    sendToast("Đã đặt nhiệm vụ chính sang #" + tid + ": " + catalogs.quests().get(tid).title);
                } else {
                    sendToast("Không tìm thấy nhiệm vụ chính #" + tid);
                }
                return;
            }
        }

        int prevMap = activeChar.mapId;
        GmCommandHandler.GmResult res = GmCommandHandler.handle(text, activeChar, config, catalogs);
        sendToast(res.message);
        if (res.updatedBagSlot >= 0) {
            sendAddItem(res.updatedBagSlot, activeChar.bag[res.updatedBagSlot]);
        }
        if (lower.startsWith("/tele ") && res.message.startsWith("Đã dịch chuyển")) {
            enterZone(activeChar.mapId, 0, 0, true);
        } else if (lower.startsWith("/addxp")) {
            sendCharInfo();
            autoSave();
        } else {
            sendCurrencyAndHpMp();
            autoSave();
        }
    }

    private void handleMove(Packet pkt) throws IOException {
        if (activeChar == null) {
            return;
        }
        DataInputStream r = pkt.reader();
        if (r.available() >= 4) {
            activeChar.x = r.readShort();
            activeChar.y = r.readShort();
        }
    }

    private void handlePortalRequest() throws IOException {
        if (activeChar == null || currentZone == null) {
            return;
        }
        ZoneInstance.PortalDef portal = currentZone.findPortalNear(activeChar.x, activeChar.y);
        if (portal == null || portal.targetMapId < 0 || !catalogs.hasZone(portal.targetMapId)) {
            if (portal != null) {
                activeChar.x = portal.minX <= 64 ? portal.maxX + 36 : Math.max(48, portal.minX - 36);
            }
            sendToast("Khu vực chưa mở khóa ở bản Offline (dùng /maps và /tele <id>)");
            codec.writeToClient(out, currentZone.toMapInfoPacket(activeChar.x, activeChar.y));
            return;
        }
        enterZone(portal.targetMapId, portal.targetX, portal.targetY, true);
    }

    private void handlePickUp(Packet pkt) throws IOException {
        if (activeChar == null || currentZone == null) {
            return;
        }
        DataInputStream r = pkt.reader();
        if (r.available() < 2) {
            return;
        }
        int itemMapId = r.readShort();
        ZoneInstance.DropItem drop = currentZone.pickUpDrop(itemMapId);
        if (drop == null) {
            return;
        }
        if (drop.templateId == 12) { // Yen
            activeChar.yen += drop.yenAmount;
            codec.writeToClient(out, Packet.builder(-14)
                    .writeShort(itemMapId)
                    .writeShort(Math.min(65535, drop.yenAmount))
                    .build());
            sendCurrencyAndHpMp();
            autoSave();
            return;
        }
        int slot = activeChar.addBagItem(drop.templateId, 1, drop.upgrade, false, catalogs.items());
        if (slot < 0) {
            sendToast("Hành trang đã đầy!");
            return;
        }
        codec.writeToClient(out, Packet.builder(-14).writeShort(itemMapId).build());
        sendAddItem(slot, activeChar.bag[slot]);
        ItemCatalog.ItemTemplate tpl = catalogs.items() != null ? catalogs.items().get(drop.templateId) : null;
        if (tpl != null && (drop.upgrade > 0 || (tpl.type == 27 && tpl.level >= 60))) {
            sendToast("Nhặt được " + tpl.name + (drop.upgrade > 0 ? " (+" + drop.upgrade + ")" : "") + "!");
        }
        autoSave();
    }

    private void handleDropBagItem(Packet pkt) throws IOException {
        if (activeChar == null) {
            return;
        }
        DataInputStream r = pkt.reader();
        if (r.available() < 1) {
            return;
        }
        int slot = r.readUnsignedByte();
        if (slot < 0 || slot >= OfflineProfile.BAG_SIZE || activeChar.bag[slot] == null) {
            return;
        }
        activeChar.bag[slot] = null;
        codec.writeToClient(out, Packet.builder(10).writeByte(slot).build());
        autoSave();
    }

    private void handleReviveAtSpot() throws IOException {
        if (activeChar == null) {
            return;
        }
        if (activeChar.luong > 0) {
            activeChar.luong--;
        }
        activeChar.hp = activeChar.maxHp;
        activeChar.mp = activeChar.maxMp;
        activeChar.aggroGraceUntilMs = System.currentTimeMillis() + AGGRO_GRACE_MS;
        codec.writeToClient(out, Packet.builder(72)
                .writeByte(0)
                .writeShort(activeChar.x)
                .writeShort(activeChar.y)
                .writeLong(activeChar.exp)
                .build());
        sendCurrencyAndHpMp();
        sendToast("Đã hồi sinh tại chỗ!");
        autoSave();
    }

    private void handleReturnToTown() throws IOException {
        if (activeChar == null) {
            return;
        }
        activeChar.hp = activeChar.maxHp;
        activeChar.mp = activeChar.maxMp;
        activeChar.aggroGraceUntilMs = System.currentTimeMillis() + AGGRO_GRACE_MS;
        int destMap = catalogs.hasZone(activeChar.saveMapId) ? activeChar.saveMapId : 22;
        enterZone(destMap, activeChar.saveX, activeChar.saveY, true);
        codec.writeToClient(out, Packet.builder(-10).build());
        sendCurrencyAndHpMp();
    }

    private void handleUseOrEquipItem(Packet pkt) throws IOException {
        if (activeChar == null) {
            return;
        }
        DataInputStream r = pkt.reader();
        if (r.available() < 1) {
            return;
        }
        int slot = r.readUnsignedByte();
        if (slot < 0 || slot >= OfflineProfile.BAG_SIZE || activeChar.bag[slot] == null) {
            return;
        }
        OfflineProfile.BagItem item = activeChar.bag[slot];
        ItemCatalog.ItemTemplate tpl = catalogs.items().get(item.templateId);
        if (tpl == null) {
            return;
        }

        if (tpl.type == 16 || tpl.type == 17) { // Instant HP / MP potion with per-pool cooldown
            long now = System.currentTimeMillis();
            if (tpl.type == 16) {
                if (now < activeChar.hpPotionReadyAtMs) {
                    return;
                }
                activeChar.hpPotionReadyAtMs = now + POTION_COOLDOWN_MS;
                int restore = computePotionRestore(tpl, activeChar.maxHp);
                activeChar.hp = Math.min(activeChar.maxHp, activeChar.hp + restore);
            } else {
                if (now < activeChar.mpPotionReadyAtMs) {
                    return;
                }
                activeChar.mpPotionReadyAtMs = now + POTION_COOLDOWN_MS;
                int restore = computePotionRestore(tpl, activeChar.maxMp);
                activeChar.mp = Math.min(activeChar.maxMp, activeChar.mp + restore);
            }
            consumeBagSlot(slot, 1);
            sendCurrencyAndHpMp();
            onQuestAction("eat", tpl.id);
            autoSave();
            return;
        }

        if (tpl.type == 18) { // Food -> 30-min periodic HP/MP regeneration buff
            long now = System.currentTimeMillis();
            int tickAmt = computeFoodTickRestore(tpl);
            int instantAmt = tickAmt * 2;
            int prevFoodEffId = activeChar.foodEffectId;
            int newFoodEffId = resolveFoodEffectTemplateId(tpl.id);
            activeChar.hp = Math.min(activeChar.maxHp, activeChar.hp + instantAmt);
            activeChar.mp = Math.min(activeChar.maxMp, activeChar.mp + instantAmt);
            activeChar.foodTemplateId = tpl.id;
            activeChar.foodEffectId = newFoodEffId;
            activeChar.foodName = tpl.name;
            activeChar.foodHpPerTick = tickAmt;
            activeChar.foodMpPerTick = tickAmt;
            activeChar.foodRemainingMs = FOOD_DURATION_MS;
            activeChar.foodExpiresAtMs = now + FOOD_DURATION_MS;
            activeChar.foodLastTickMs = now;
            consumeBagSlot(slot, 1);
            sendCurrencyAndHpMp();
            if (prevFoodEffId >= 0) {
                sendEditEffect(newFoodEffId, 0, (int) FOOD_DURATION_MS, tickAmt);
            } else {
                sendAddEffect(newFoodEffId, 0, (int) FOOD_DURATION_MS, tickAmt);
            }
            sendToast("Dùng " + tpl.name + ": Hồi +" + tickAmt + " HP/MP mỗi 2s (30 phút).");
            onQuestAction("eat", tpl.id);
            autoSave();
            return;
        }

        if (tpl.isEquipment()) {
            if (tpl.level > activeChar.level) {
                sendToast("Yêu cầu cấp " + tpl.level + " để mặc " + tpl.name);
                return;
            }
            int eqSlot = tpl.type;
            OfflineProfile.BagItem previous = activeChar.equipped[eqSlot];
            activeChar.equipped[eqSlot] = item;
            activeChar.bag[slot] = previous;
            activeChar.recalculateStats(catalogs.skills(), catalogs.items());
            syncAppearanceFromEquipment();

            codec.writeToClient(out, Packet.builder(11)
                    .writeByte(slot)
                    .writeByte(activeChar.speed)
                    .writeInt(activeChar.maxHp)
                    .writeInt(activeChar.maxMp)
                    .writeShort(activeChar.level)
                    .writeShort(activeChar.potentialPoint)
                    .build());
            sendToast("Đã trang bị " + tpl.name);
            onQuestAction("equip", item.templateId);
            autoSave();
            return;
        }

        if (item.templateId == 240) { // Giay phep tay tiem nang
            activeChar.resetPotentials();
            consumeBagSlot(slot, 1);
            sendSkillUpdatePacket();
            sendCharInfo();
            sendToast("Đã tẩy toàn bộ điểm Tiềm năng!");
            autoSave();
            return;
        }
        if (item.templateId == 241) { // Giay phep tay ky nang
            activeChar.resetSkills(catalogs.skills());
            consumeBagSlot(slot, 1);
            sendSkillUpdatePacket();
            sendCharInfo();
            sendToast("Đã tẩy toàn bộ điểm Kỹ năng!");
            autoSave();
            return;
        }
        if (item.templateId == 34 || item.templateId == 35) { // Bach bien / Kha di lenh
            enterZone(activeChar.saveMapId, activeChar.saveX, activeChar.saveY, true);
            consumeBagSlot(slot, 1);
            return;
        }

        // Skill books (Sách võ công ...)
        if (tpl.type == 27 && tpl.name != null && tpl.name.toLowerCase().contains("sách võ công")) {
            if (tpl.level > activeChar.level) {
                sendToast("Cần đạt cấp " + tpl.level + " để học " + tpl.name);
                return;
            }
            SkillCatalog.SkillDef sk = catalogs.skills() != null
                    ? catalogs.skills().findLevel1ByBookName(activeChar.nClass, tpl.name)
                    : null;
            if (sk == null) {
                sendToast("Không tìm thấy bí kíp phù hợp cho " + tpl.name);
                return;
            }
            if (activeChar.nClass != 0 && sk.nClass != 0 && sk.nClass != activeChar.nClass) {
                sendToast("Bí kíp này dành cho hệ phái khác.");
                return;
            }
            activeChar.skills.put(sk.skillId, 1);
            activeChar.activeSkillId = sk.skillId;
            consumeBagSlot(slot, 1);
            activeChar.recalculateStats(catalogs.skills());
            sendSkillUpdatePacket();
            sendCharInfo();
            sendToast("Đã lĩnh hội võ công: " + sk.name + "!");
            onQuestAction("skill_book", tpl.id);
            autoSave();
            return;
        }

        if (tryUseQuestTool(slot, tpl)) {
            return;
        }

        sendToast("Chưa hỗ trợ dùng trực tiếp vật phẩm: " + tpl.name);
    }

    private void consumeBagSlot(int slot, int count) throws IOException {
        OfflineProfile.BagItem item = activeChar.bag[slot];
        if (item == null) {
            return;
        }
        item.quantity -= count;
        if (item.quantity <= 0) {
            activeChar.bag[slot] = null;
            codec.writeToClient(out, Packet.builder(10).writeByte(slot).build());
        } else {
            sendAddItem(slot, item);
        }
    }

    private void handleBagToBox(Packet pkt) throws IOException {
        if (activeChar == null) {
            return;
        }
        DataInputStream r = pkt.reader();
        if (r.available() < 1) {
            return;
        }
        int bagSlot = r.readUnsignedByte();
        if (bagSlot < 0 || bagSlot >= OfflineProfile.BAG_SIZE || activeChar.bag[bagSlot] == null) {
            return;
        }
        int boxSlot = activeChar.findFreeBoxSlot();
        if (boxSlot < 0) {
            sendToast("Rương đồ đã đầy!");
            return;
        }
        activeChar.box[boxSlot] = activeChar.bag[bagSlot];
        activeChar.bag[bagSlot] = null;
        codec.writeToClient(out, Packet.builder(17)
                .writeByte(bagSlot)
                .writeByte(boxSlot)
                .build());
        autoSave();
    }

    private void handleUnequipItem(Packet pkt) throws IOException {
        if (activeChar == null) {
            return;
        }
        DataInputStream r = pkt.reader();
        if (r.available() < 1) {
            return;
        }
        int eqSlot = r.readUnsignedByte();
        if (eqSlot < 0 || eqSlot >= OfflineProfile.EQUIP_SLOTS || activeChar.equipped[eqSlot] == null) {
            return;
        }
        int bagSlot = activeChar.findFreeBagSlot();
        if (bagSlot < 0) {
            sendToast("Hành trang đã đầy!");
            return;
        }
        OfflineProfile.BagItem removed = activeChar.equipped[eqSlot];
        activeChar.bag[bagSlot] = removed;
        activeChar.equipped[eqSlot] = null;
        activeChar.recalculateStats(catalogs.skills(), catalogs.items());
        syncAppearanceFromEquipment();

        int safeHead = activeChar.head > 0 ? activeChar.head : (activeChar.gender == 0 ? 27 : 2);
        codec.writeToClient(out, Packet.builder(15)
                .writeByte(activeChar.speed)
                .writeInt(activeChar.maxHp)
                .writeInt(activeChar.maxMp)
                .writeShort(activeChar.level)
                .writeShort(activeChar.potentialPoint)
                .writeByte(eqSlot)
                .writeByte(bagSlot)
                .writeShort(safeHead)
                .build());
        autoSave();
    }

    private void handleSortBag() throws IOException {
        if (activeChar == null) {
            return;
        }
        sortItemArray(activeChar.bag);
        for (int i = 0; i < OfflineProfile.BAG_SIZE; i++) {
            sendAddItem(i, activeChar.bag[i]);
        }
        sendToast("Đã sắp xếp hành trang!");
        autoSave();
    }

    private void handleSortBox() throws IOException {
        if (activeChar == null) {
            return;
        }
        sortItemArray(activeChar.box);
        sendBoxItems();
        sendToast("Đã sắp xếp rương đồ!");
        autoSave();
    }

    private void sortItemArray(OfflineProfile.BagItem[] slots) {
        List<OfflineProfile.BagItem> items = new ArrayList<>();
        for (OfflineProfile.BagItem b : slots) {
            if (b != null) {
                items.add(b);
            }
        }
        items.sort((a, b) -> {
            ItemCatalog.ItemTemplate ta = catalogs.items() != null ? catalogs.items().get(a.templateId) : null;
            ItemCatalog.ItemTemplate tb = catalogs.items() != null ? catalogs.items().get(b.templateId) : null;
            int typeCmp = Integer.compare(ta != null ? ta.type : 99, tb != null ? tb.type : 99);
            if (typeCmp != 0) {
                return typeCmp;
            }
            int lvlCmp = Integer.compare(ta != null ? ta.level : 0, tb != null ? tb.level : 0);
            if (lvlCmp != 0) {
                return lvlCmp;
            }
            int tidCmp = Integer.compare(a.templateId, b.templateId);
            return tidCmp != 0 ? tidCmp : Byte.compare(b.upgrade, a.upgrade);
        });
        for (int i = 0; i < slots.length; i++) {
            slots[i] = i < items.size() ? items.get(i) : null;
        }
    }

    private void handleBoxXuTransfer(DataInputStream r, boolean deposit) throws IOException {
        if (activeChar == null || r.available() < 4) {
            return;
        }
        int amount = r.readInt();
        if (amount <= 0) {
            return;
        }
        String msg;
        if (deposit) {
            if (activeChar.xu < amount) {
                sendToast("Không đủ Xu để gửi vào rương.");
                return;
            }
            activeChar.xu -= amount;
            activeChar.boxXu += amount;
            msg = "Đã cất " + amount + " Xu vào rương.";
        } else {
            if (activeChar.boxXu < amount) {
                sendToast("Rương không đủ Xu để rút.");
                return;
            }
            activeChar.boxXu -= amount;
            activeChar.xu += amount;
            msg = "Đã rút " + amount + " Xu từ rương.";
        }
        sendBoxItems();
        sendCurrencyAndHpMp();
        sendToast(msg);
        autoSave();
    }

    private void syncAppearanceFromEquipment() {
        if (activeChar == null) {
            return;
        }
        activeChar.weapon = resolveEquipPart(1, -1);
        activeChar.body = resolveEquipPart(2, -1);
        activeChar.leg = resolveEquipPart(6, -1);
        int headPart = resolveEquipPart(11, resolveEquipPart(0, -1));
        activeChar.head = headPart >= 0 ? headPart : (activeChar.gender == 0 ? 27 : 2);
    }

    private int resolveEquipPart(int equipSlot, int fallback) {
        if (activeChar.equipped[equipSlot] == null || catalogs.items() == null) {
            return fallback;
        }
        ItemCatalog.ItemTemplate tpl = catalogs.items().get(activeChar.equipped[equipSlot].templateId);
        return (tpl != null && tpl.part >= 0) ? tpl.part : fallback;
    }

    private void handleBoxToBag(Packet pkt) throws IOException {
        if (activeChar == null) {
            return;
        }
        DataInputStream r = pkt.reader();
        if (r.available() < 1) {
            return;
        }
        int boxSlot = r.readUnsignedByte();
        if (boxSlot < 0 || boxSlot >= OfflineProfile.BAG_SIZE || activeChar.box[boxSlot] == null) {
            return;
        }
        int bagSlot = activeChar.findFreeBagSlot();
        if (bagSlot < 0) {
            sendToast("Hành trang đã đầy!");
            return;
        }
        activeChar.bag[bagSlot] = activeChar.box[boxSlot];
        activeChar.box[boxSlot] = null;
        codec.writeToClient(out, Packet.builder(16)
                .writeByte(boxSlot)
                .writeByte(bagSlot)
                .build());
        autoSave();
    }

    private void sendBoxItems() throws IOException {
        Packet.Builder b = Packet.builder(31)
                .writeInt(activeChar.boxXu)
                .writeByte(OfflineProfile.BAG_SIZE);
        for (int i = 0; i < OfflineProfile.BAG_SIZE; i++) {
            OfflineProfile.BagItem item = activeChar.box[i];
            if (item == null) {
                b.writeShort(-1);
            } else {
                writeBagItemBody(b, item);
            }
        }
        codec.writeToClient(out, b.build());
    }

    private void handleBuyItem(Packet pkt) throws IOException {
        if (activeChar == null) {
            return;
        }
        DataInputStream r = pkt.reader();
        if (r.available() < 2) {
            return;
        }
        int typeUi = r.readUnsignedByte();
        int shopIndex = r.readUnsignedByte();
        int qty = r.available() >= 2 ? Math.max(1, r.readShort()) : 1;

        List<ItemCatalog.ShopEntry> entries = catalogs.items().getShop(typeUi);
        if (shopIndex < 0 || shopIndex >= entries.size()) {
            sendToast("Vật phẩm không tồn tại trong cửa hàng.");
            return;
        }
        ItemCatalog.ShopEntry entry = entries.get(shopIndex);
        long costYen = (long) entry.priceYen * qty;
        long costXu = (long) entry.priceXu * qty;
        long costLuong = (long) entry.priceLuong * qty;

        if (activeChar.yen < costYen || activeChar.xu < costXu || activeChar.luong < costLuong) {
            sendToast("Không đủ tiền để mua vật phẩm.");
            return;
        }
        int slot = activeChar.addBagItem(entry.templateId, qty, false, catalogs.items());
        if (slot < 0) {
            sendToast("Hành trang đã đầy.");
            return;
        }

        activeChar.yen -= (int) costYen;
        activeChar.xu -= (int) costXu;
        activeChar.luong -= (int) costLuong;

        codec.writeToClient(out, Packet.builder(13)
                .writeInt(activeChar.xu)
                .writeInt(activeChar.yen)
                .writeInt(activeChar.luong)
                .build());
        sendAddItem(slot, activeChar.bag[slot]);
        autoSave();
    }

    private void handleSellItem(Packet pkt) throws IOException {
        if (activeChar == null) {
            return;
        }
        DataInputStream r = pkt.reader();
        if (r.available() < 1) {
            return;
        }
        int slot = r.readUnsignedByte();
        int qty = r.available() >= 2 ? Math.max(1, r.readShort()) : 1;
        if (slot < 0 || slot >= OfflineProfile.BAG_SIZE || activeChar.bag[slot] == null) {
            return;
        }
        OfflineProfile.BagItem item = activeChar.bag[slot];
        int sellCount = Math.min(item.quantity, qty);
        item.quantity -= sellCount;
        activeChar.yen += sellCount * 25;
        if (item.quantity <= 0) {
            activeChar.bag[slot] = null;
            codec.writeToClient(out, Packet.builder(10).writeByte(slot).build());
        } else {
            sendAddItem(slot, item);
        }
        sendCurrencyAndHpMp();
        autoSave();
    }

    private void handleCombineStones(Packet pkt) throws IOException {
        if (activeChar == null) {
            return;
        }
        DataInputStream r = pkt.reader();
        List<Integer> slots = new ArrayList<>();
        while (r.available() > 0) {
            slots.add(r.readUnsignedByte());
        }
        if (slots.size() < 2) {
            sendToast("Hãy đặt ít nhất 2 viên Đá cùng cấp để luyện.");
            return;
        }
        int firstId = -1;
        Map<Integer, Integer> neededPerSlot = new LinkedHashMap<>();
        for (int s : slots) {
            if (s < 0 || s >= OfflineProfile.BAG_SIZE || activeChar.bag[s] == null) {
                return;
            }
            int tid = activeChar.bag[s].templateId;
            if (tid < 0 || tid >= 11) {
                sendToast("Chỉ luyện được Đá cấp 1 đến cấp 11.");
                return;
            }
            if (firstId < 0) {
                firstId = tid;
            } else if (firstId != tid) {
                sendToast("Các viên Đá phải cùng cấp độ.");
                return;
            }
            neededPerSlot.merge(s, 1, Integer::sum);
        }
        for (Map.Entry<Integer, Integer> e : neededPerSlot.entrySet()) {
            if (activeChar.bag[e.getKey()].quantity < e.getValue()) {
                sendToast("Số lượng Đá không đủ.");
                return;
            }
        }
        int cost = (firstId + 1) * 150;
        if (activeChar.yen < cost) {
            sendToast("Cần " + cost + " Yên để luyện đá.");
            return;
        }
        int baseChancePct = switch (slots.size()) {
            case 2 -> 60;
            case 3 -> 85;
            default -> 100;
        };
        double chance = Math.min(1.0, (baseChancePct / 100.0) * config.upgradeRateMultiplier);
        boolean success = ThreadLocalRandom.current().nextDouble() <= chance;

        activeChar.yen -= cost;
        for (int s : slots) {
            consumeBagSlot(s, 1);
        }
        int resultId = success ? (firstId + 1) : firstId;
        int outSlot = activeChar.addBagItem(resultId, 1, false, catalogs.items());
        if (outSlot < 0) {
            sendToast("Hành trang đầy!");
            return;
        }
        codec.writeToClient(out, Packet.builder(19)
                .writeByte(0)
                .writeByte(outSlot)
                .writeShort(resultId)
                .writeBoolean(false)
                .writeBoolean(false)
                .writeInt(activeChar.yen)
                .build());
        sendToast(success
                ? ("Luyện thành công Đá cấp " + (resultId + 1) + "!")
                : ("Luyện đá thất bại, thu hồi 1 viên Đá cấp " + (resultId + 1) + "."));
        autoSave();
    }

    private void handleSplitItem(Packet pkt) throws IOException {
        if (activeChar == null) {
            return;
        }
        DataInputStream r = pkt.reader();
        if (r.available() < 1) {
            return;
        }
        int slot = r.readUnsignedByte();
        if (slot < 0 || slot >= OfflineProfile.BAG_SIZE || activeChar.bag[slot] == null) {
            return;
        }
        OfflineProfile.BagItem item = activeChar.bag[slot];
        if (item.upgrade <= 0) {
            sendToast("Trang bị chưa được cường hóa.");
            return;
        }
        int oldUpgrade = item.upgrade;
        List<Integer> recoveredStones = new ArrayList<>();
        recoveredStones.add(Math.min(11, Math.max(0, oldUpgrade - 1)));
        if (oldUpgrade >= 5) {
            recoveredStones.add(Math.min(11, Math.max(0, oldUpgrade - 3)));
        }
        if (oldUpgrade >= 9) {
            recoveredStones.add(Math.min(11, Math.max(0, oldUpgrade - 5)));
        }
        int freeSlots = 0;
        for (int i = 0; i < OfflineProfile.BAG_SIZE; i++) {
            if (activeChar.bag[i] == null) {
                freeSlots++;
            }
        }
        if (freeSlots < recoveredStones.size()) {
            sendToast("Cần ít nhất " + recoveredStones.size() + " ô trống trong hành trang để tách đồ.");
            return;
        }

        item.upgrade = 0;
        sendAddItem(slot, item);
        int firstOutSlot = -1;
        for (int stoneId : recoveredStones) {
            int outSlot = activeChar.addBagItem(stoneId, 1, false, catalogs.items());
            if (outSlot >= 0) {
                if (firstOutSlot < 0) {
                    firstOutSlot = outSlot;
                }
                sendAddItem(outSlot, activeChar.bag[outSlot]);
            }
        }
        int primaryStoneId = recoveredStones.get(0);
        codec.writeToClient(out, Packet.builder(20)
                .writeByte(3)
                .writeByte(firstOutSlot >= 0 ? firstOutSlot : slot)
                .writeShort(primaryStoneId)
                .writeBoolean(false)
                .writeBoolean(false)
                .writeInt(activeChar.yen)
                .writeInt(activeChar.xu)
                .build());
        sendToast("Đã tách +" + oldUpgrade + " và thu hồi " + recoveredStones.size() + " viên Đá!");
        autoSave();
    }

    private void handleUpgradeUi(Packet pkt) throws IOException {
        if (activeChar == null) {
            return;
        }
        DataInputStream r = pkt.reader();
        if (r.available() < 2) {
            return;
        }
        boolean useInsurance = r.readBoolean();
        int equipSlot = r.readUnsignedByte();
        if (equipSlot < 0 || equipSlot >= OfflineProfile.BAG_SIZE || activeChar.bag[equipSlot] == null) {
            return;
        }
        OfflineProfile.BagItem target = activeChar.bag[equipSlot];
        if (target.upgrade >= 16) {
            sendToast("Trang bị đã đạt cấp cường hóa tối đa +16.");
            return;
        }
        List<Integer> stoneSlots = new ArrayList<>();
        int stonePower = 0;
        while (r.available() > 0) {
            int s = r.readUnsignedByte();
            if (s >= 0 && s < OfflineProfile.BAG_SIZE && activeChar.bag[s] != null) {
                int tid = activeChar.bag[s].templateId;
                if (tid >= 0 && tid <= 11) {
                    stoneSlots.add(s);
                    stonePower += (tid + 1) * 12;
                }
            }
        }
        if (stoneSlots.isEmpty()) {
            sendToast("Hãy bỏ Đá cường hóa vào ô.");
            return;
        }
        int yenCost = (target.upgrade + 1) * 400;
        if (activeChar.yen < yenCost) {
            sendToast("Cần " + yenCost + " Yên để cường hóa.");
            return;
        }

        boolean protectedAttempt = false;
        int insuranceSlot = -1;
        int fallbackLuong = 0;
        if (useInsurance && target.upgrade > 0) {
            int neededCharmId = target.upgrade < 7 ? 242 : (target.upgrade < 11 ? 284 : 285);
            fallbackLuong = target.upgrade < 7 ? 2 : (target.upgrade < 11 ? 5 : 10);
            for (int i = 0; i < OfflineProfile.BAG_SIZE; i++) {
                if (activeChar.bag[i] != null && activeChar.bag[i].templateId == neededCharmId) {
                    insuranceSlot = i;
                    break;
                }
            }
            if (insuranceSlot < 0 && activeChar.luong < fallbackLuong) {
                ItemCatalog.ItemTemplate charmTpl = catalogs.items() != null ? catalogs.items().get(neededCharmId) : null;
                String charmName = charmTpl != null ? charmTpl.name : ("Bảo hiểm #" + neededCharmId);
                sendToast("Cần " + charmName + " hoặc " + fallbackLuong + " Lượng để bảo vệ cấp.");
                return;
            }
            protectedAttempt = true;
        }

        activeChar.yen -= yenCost;
        if (protectedAttempt) {
            if (insuranceSlot >= 0) {
                consumeBagSlot(insuranceSlot, 1);
            } else {
                activeChar.luong -= fallbackLuong;
            }
        }
        for (int s : stoneSlots) {
            consumeBagSlot(s, 1);
        }
        double chance = Math.min(0.95, (0.35 + stonePower * 0.01 - target.upgrade * 0.04) * config.upgradeRateMultiplier);
        boolean success = target.upgrade < 16 && ThreadLocalRandom.current().nextDouble() <= chance;
        if (success) {
            target.upgrade++;
        } else if (!protectedAttempt && target.upgrade > 0) {
            target.upgrade--;
        }
        activeChar.recalculateStats(catalogs.skills(), catalogs.items());
        codec.writeToClient(out, Packet.builder(21)
                .writeByte(success ? 1 : 0)
                .writeInt(activeChar.luong)
                .writeInt(activeChar.yen)
                .writeInt(activeChar.xu)
                .writeByte(target.upgrade)
                .build());
        sendAddItem(equipSlot, target);
        sendCharInfo();
        sendToast(success
                ? ("Nâng cấp thành công +" + target.upgrade + "!")
                : ("Nâng cấp thất bại" + (protectedAttempt ? " (Bảo hiểm giữ +" + target.upgrade + ")" : " (hiện +" + target.upgrade + ")") + "."));
        if (success) {
            ItemCatalog.ItemTemplate targetTpl = catalogs.items().get(target.templateId);
            onQuestAction("upgrade", targetTpl != null ? targetTpl.type : -1);
        }
        autoSave();
    }

    private void handleOpenNpcMenu(Packet pkt) throws IOException {
        if (activeChar == null) {
            return;
        }
        DataInputStream r = pkt.reader();
        int npcId = r.available() >= 2 ? r.readShort() : -1;
        String questLabel = findMainQuestMenuLabel(npcId);
        lastNpcMenuId = npcId;
        lastNpcHasQuest = questLabel != null;

        Packet.Builder b = Packet.builder(40);
        if (questLabel != null) {
            b.writeUTF(questLabel);
        }
        codec.writeToClient(out, b.build());
    }

    private void handleNpcMenuOption(Packet pkt) throws IOException {
        if (activeChar == null) {
            return;
        }
        DataInputStream r = pkt.reader();
        if (r.available() < 2) {
            return;
        }
        if (r.available() >= 4) {
            r.readUnsignedByte(); // dq.a(0, npcId, menuId, optId) leading 0-byte
        }
        int npcId = r.readUnsignedByte();
        int menuId = r.readUnsignedByte();
        int optId = r.available() >= 1 ? r.readUnsignedByte() : 0;

        boolean hadQuestPrefix = lastNpcHasQuest && npcId == lastNpcMenuId;
        lastNpcHasQuest = false;
        if (hadQuestPrefix) {
            if (menuId == 0) {
                handleMainQuestNpcClick(npcId);
                return;
            }
            menuId -= 1;
        }

        int typeUi = resolveShopTypeUi(npcId, menuId, optId);
        if (typeUi > 0) {
            openShopUi(typeUi);
            return;
        }

        // Kanata (0): Solo Cave (menuId 2), Arena Bot (menuId 3), Quick upgrade (menuId 6)
        if (npcId == 0) {
            if (menuId == 2) {
                if (optId == 0) {
                    if (currentZone != null && currentZone.isCaveMode && currentZone.caveCleared) {
                        claimCaveReward(currentZone.caveLevel);
                    } else {
                        sendToast("Hãy hoàn thành Hang động trước khi nhận thưởng!");
                    }
                    return;
                }
                int[] caveLevels = {35, 35, 45, 55, 65, 75, 95};
                int lv = optId < caveLevels.length ? caveLevels[optId] : 35;
                enterSoloCave(lv);
                return;
            }
            if (menuId == 3) {
                enterArenaDuel();
                return;
            }
            if (menuId == 6) {
                upgradeEquippedWeapon();
                return;
            }
        }

        // Kamakura (5): Open Box (0), Save Position (1), Heal/Restore (otherwise)
        if (npcId == 5) {
            if (menuId == 0) {
                sendBoxItems();
                codec.writeToClient(out, Packet.builder(30).writeByte(4).build());
                return;
            }
            if (menuId == 1) {
                activeChar.saveMapId = activeChar.mapId;
                activeChar.saveX = activeChar.x;
                activeChar.saveY = activeChar.y;
                activeChar.hp = activeChar.maxHp;
                activeChar.mp = activeChar.maxMp;
                sendCurrencyAndHpMp();
                autoSave();
                sendToast("Kamakura: Đã lưu tọa độ hồi sinh và hồi đầy HP/MP!");
                return;
            }
            activeChar.hp = activeChar.maxHp;
            activeChar.mp = activeChar.maxMp;
            sendCurrencyAndHpMp();
            sendToast("Kamakura: Đã hồi phục thể lực!");
            autoSave();
            return;
        }

        // Kenshinto (6): 0 Upgrade UI (10), 1 Combine Stone UI (11), 2 Split UI (12)
        if (npcId == 6) {
            int ui = switch (menuId) {
                case 0 -> 10;
                case 1 -> 11;
                case 2 -> 12;
                default -> 10;
            };
            codec.writeToClient(out, Packet.builder(30).writeByte(ui).build());
            return;
        }

        // Umayaki Villages (7) & Schools (8)
        if (npcId == 7) {
            int dest = switch (menuId) {
                case 1 -> 10; // Lang Kojin
                case 2 -> 16; // Gan Lang Sanzu
                case 3 -> 22; // Lang Tone
                case 4 -> 32; // Lang Chai
                case 5 -> 38; // Lang Chakumi
                case 6 -> 43; // Lang Echigo
                case 7 -> 48; // Lang Oshin
                default -> -1;
            };
            if (dest > 0 && catalogs.hasZone(dest)) {
                enterZone(dest, 0, 0, true);
            } else {
                sendToast("Umayaki: Chuyến xe sẵn sàng tới các làng!");
            }
            return;
        }
        if (npcId == 8) {
            int dest = switch (menuId) {
                case 0 -> 1;  // Truong Hirosaki
                case 1 -> 27; // Truong Haruna
                case 2 -> 72; // Truong Ookaza
                default -> -1;
            };
            if (dest > 0 && catalogs.hasZone(dest)) {
                enterZone(dest, 0, 0, true);
            }
            return;
        }

        // School Principals: Toyotomi (9), Ookamesama (10), Kazeto (11)
        if (npcId == 9 || npcId == 10 || npcId == 11) {
            handlePrincipalMenu(npcId, menuId, optId);
            return;
        }

        // Okanechan (24): Currency exchange & Level Milestone Rewards
        if (npcId == 24) {
            handleOkanechanMenu(menuId, optId);
            return;
        }

        // Rikudou (25): Daily Quests
        if (npcId == 25) {
            handleRikudouMenu(menuId, optId);
            return;
        }

        // Kagai (37): Return to Lang Tone
        if (npcId == 37) {
            enterZone(22, 0, 0, true);
            return;
        }

        sendToast("NPC #" + npcId + " đang sẵn sàng ở bản Offline.");
    }

    private void handlePrincipalMenu(int npcId, int menuId, int optId) throws IOException {
        if (menuId == 1) { // Nhap hoc
            if (activeChar.level < 10 && config.allowGmCommands) {
                // Allow early enrollment in offline mode, or warn if < 10
            }
            byte newClass = switch (npcId) {
                case 9 -> (byte) (optId == 0 ? 1 : 2);  // Kiem / Tieu
                case 10 -> (byte) (optId == 0 ? 3 : 4); // Kunai / Cung
                default -> (byte) (optId == 0 ? 5 : 6); // Dao / Quat
            };
            String classLabel = switch (newClass) {
                case 1 -> "Ninja Kiếm";
                case 2 -> "Ninja Phi Tiêu";
                case 3 -> "Ninja Kunai";
                case 4 -> "Ninja Cung";
                case 5 -> "Ninja Đao";
                default -> "Ninja Quạt";
            };
            int starterWeaponId = switch (newClass) {
                case 1 -> 194; // Kiem go
                case 2 -> 99;  // Phi tieu
                case 3 -> 104; // Kunai
                case 4 -> 109; // Cung
                case 5 -> 114; // Dao
                default -> 119;// Quat
            };
            activeChar.nClass = newClass;
            activeChar.className = classLabel;
            if (catalogs.skills() != null) {
                List<Integer> starters = catalogs.skills().getStarterSkillsForClass(newClass, activeChar.level);
                for (int sid : starters) {
                    activeChar.skills.putIfAbsent(sid, 1);
                }
                if (!starters.isEmpty()) {
                    activeChar.activeSkillId = starters.get(starters.size() - 1);
                }
            }
            int wSlot = activeChar.addBagItem(starterWeaponId, 1, true, catalogs.items());
            if (wSlot >= 0) {
                sendAddItem(wSlot, activeChar.bag[wSlot]);
            }
            activeChar.recalculateStats();
            sendSkillUpdatePacket();
            sendCharInfo();
            sendToast("Chào mừng gia nhập môn phái " + classLabel + "!");
            onQuestClassJoined();
            autoSave();
            return;
        }
        if (menuId == 2) { // Tay diem
            if (optId == 0) {
                activeChar.resetPotentials();
                sendToast("Đã tẩy điểm Tiềm năng!");
            } else {
                activeChar.resetSkills(catalogs.skills());
                sendToast("Đã tẩy điểm Kỹ năng!");
            }
            sendSkillUpdatePacket();
            sendCharInfo();
            autoSave();
            return;
        }
        sendToast("Học viện Ninja: hãy chăm chỉ rèn luyện!");
    }

    private void handleOkanechanMenu(int menuId, int optId) throws IOException {
        if (menuId == 0) { // Doi Luong
            if (optId == 0) {
                if (activeChar.luong < 10) {
                    sendToast("Cần 10 Lượng để đổi 50.000 Xu.");
                    return;
                }
                activeChar.luong -= 10;
                activeChar.xu += 50000;
                sendToast("Đã đổi 10 Lượng -> 50.000 Xu!");
            } else {
                if (activeChar.luong < 50) {
                    sendToast("Cần 50 Lượng để đổi 550.000 Yên.");
                    return;
                }
                activeChar.luong -= 50;
                activeChar.yen += 550000;
                sendToast("Đã đổi 50 Lượng -> 550.000 Yên!");
            }
            sendCurrencyAndHpMp();
            autoSave();
            return;
        }
        if (menuId == 1) { // Doi Yen qua Xu
            if (activeChar.yen < 50000) {
                sendToast("Cần 50.000 Yên để đổi 5.000 Xu.");
                return;
            }
            activeChar.yen -= 50000;
            activeChar.xu += 5000;
            sendCurrencyAndHpMp();
            sendToast("Đã đổi 50.000 Yên -> 5.000 Xu!");
            autoSave();
            return;
        }
        if (menuId == 3) { // Nhan thuong thang cap (opt 0..4 => Lv 10..50)
            int milestone = (optId + 1) * 10;
            if (activeChar.level < milestone) {
                sendToast("Bạn chưa đạt cấp " + milestone + ".");
                return;
            }
            if (activeChar.claimedLevelRewards.contains(milestone)) {
                sendToast("Bạn đã nhận thưởng mốc cấp " + milestone + " rồi.");
                return;
            }
            activeChar.claimedLevelRewards.add(milestone);
            int xuBonus = milestone * 1000;
            int luongBonus = milestone * 2;
            activeChar.xu += xuBonus;
            activeChar.luong += luongBonus;
            int stoneSlot = activeChar.addBagItem(Math.min(11, optId + 2), 1, true, catalogs.items());
            if (stoneSlot >= 0) {
                sendAddItem(stoneSlot, activeChar.bag[stoneSlot]);
            }
            sendCurrencyAndHpMp();
            sendToast("Nhận thưởng cấp " + milestone + ": +" + xuBonus + " Xu, +" + luongBonus + " Lượng!");
            autoSave();
            return;
        }
        sendToast("Okanechan: Chúc bạn chơi Ninja School Offline vui vẻ!");
    }

    private void handleRikudouMenu(int menuId, int optId) throws IOException {
        if (menuId == 0) {
            if (optId == 0) { // Nhan NV moi ngay
                if (activeChar.questMobTemplateId >= 0) {
                    sendToast(buildDailyQuestStatusText());
                    return;
                }
                int tplId = 1 + Math.min(18, Math.max(0, activeChar.level / 2));
                activeChar.questMobTemplateId = tplId;
                activeChar.questMobName = "Quái #" + tplId;
                activeChar.questTarget = 10;
                activeChar.questProgress = 0;
                sendToast("Nhiệm vụ mới: Hạ " + activeChar.questTarget + " " + activeChar.questMobName + " (hoặc bất kỳ quái cùng vùng)!");
                autoSave();
                return;
            }
            if (optId == 1) { // Huy NV
                activeChar.questMobTemplateId = -1;
                activeChar.questProgress = 0;
                sendToast("Đã hủy nhiệm vụ hiện tại.");
                autoSave();
                return;
            }
            if (optId == 2) { // Hoan thanh
                if (activeChar.questMobTemplateId < 0 || activeChar.questProgress < activeChar.questTarget) {
                    sendToast("Chưa đủ tiến độ: " + buildDailyQuestStatusText());
                    return;
                }
                activeChar.questMobTemplateId = -1;
                activeChar.questProgress = 0;
                activeChar.dailyQuestsDone++;
                int xuReward = 5000 + activeChar.level * 200;
                activeChar.xu += xuReward;
                activeChar.luong += 5;
                boolean leveled = activeChar.addExpAndCheckLevelUp(500L + activeChar.level * 120L);
                sendToast("Hoàn thành NV ngày! +" + xuReward + " Xu, +5 Lượng!");
                if (leveled) {
                    sendCharInfo();
                } else {
                    sendCurrencyAndHpMp();
                }
                autoSave();
                return;
            }
            sendToast(buildDailyQuestStatusText());
            return;
        }
        if (menuId == 1) { // Ta thu
            spawnWorldBossInZone();
            return;
        }
        sendToast("Rikudou: Hoàn thành nhiệm vụ để nhận Lượng & Xu mỗi ngày!");
    }

    private String buildDailyQuestStatusText() {
        if (activeChar.questMobTemplateId < 0) {
            return "Chưa nhận NV ngày (gặp Rikudou hoặc /quest sau khi nhận). Đã xong: " + activeChar.dailyQuestsDone;
        }
        return "NV ngày: " + activeChar.questProgress + "/" + activeChar.questTarget + " quái. Đã xong: " + activeChar.dailyQuestsDone;
    }

    private void enterSoloCave(int caveLevel) throws IOException {
        int[] caveCandidates = {29, 35, 62, 63, 64};
        int chosen = -1;
        for (int id : caveCandidates) {
            if (catalogs.hasZone(id)) {
                chosen = id;
                break;
            }
        }
        if (chosen < 0) {
            chosen = catalogs.availableZoneIds().get(0);
        }
        ZoneInstance cave = catalogs.instantiateZone(chosen);
        cave.configureSoloCave(caveLevel);
        currentZone = cave;
        activeChar.mapId = cave.mapId;
        activeChar.x = cave.spawnX;
        activeChar.y = cave.spawnY;
        codec.writeToClient(out, Packet.builder(-16).build());
        sendCurrencyAndHpMp();
        codec.writeToClient(out, currentZone.toMapInfoPacket(activeChar.x, activeChar.y));
        sendToast("Đã vào Hang động Solo cấp " + caveLevel + "! Tiêu diệt toàn bộ quái & Boss để nhận thưởng.");
        autoSave();
    }

    private void claimCaveReward(int caveLevel) throws IOException {
        currentZone.caveCleared = false;
        int yenR = caveLevel * 500;
        int xuR = caveLevel * 50;
        activeChar.yen += yenR;
        activeChar.xu += xuR;
        activeChar.luong += 10;
        int stoneSlot = activeChar.addBagItem(Math.min(11, Math.max(2, caveLevel / 15)), 1, false, catalogs.items());
        if (stoneSlot >= 0) {
            sendAddItem(stoneSlot, activeChar.bag[stoneSlot]);
        }
        sendCurrencyAndHpMp();
        sendToast("Thưởng Hang động Lv." + caveLevel + ": +" + yenR + " Yên, +" + xuR + " Xu, +10 Lượng!");
        autoSave();
    }

    private void enterArenaDuel() throws IOException {
        int arenaMap = catalogs.hasZone(133) ? 133 : (catalogs.hasZone(57) ? 57 : activeChar.mapId);
        enterZone(arenaMap, 0, 0, true);
        ZoneInstance.BotState bot = currentZone.spawnArenaBot(activeChar.level, activeChar.x, activeChar.y);
        Packet spawnPkt = currentZone.buildSpawnBotPacket();
        if (spawnPkt != null) {
            codec.writeToClient(out, spawnPkt);
        }
        sendToast("Lôi đài Solo: Đối thủ " + bot.name + " (Lv." + bot.level + ") đã xuất hiện!");
    }

    private void spawnWorldBossInZone() throws IOException {
        if (currentZone == null) {
            return;
        }
        ZoneInstance.MobState boss = currentZone.spawnWorldBoss(activeChar.level, activeChar.x, activeChar.y);
        codec.writeToClient(out, currentZone.toMapInfoPacket(activeChar.x, activeChar.y));
        sendToast("Tà Thú Boss Lv." + boss.level + " đã xuất hiện ngay trước mặt bạn!");
    }

    private int resolveShopTypeUi(int npcId, int menuId, int optId) {
        return switch (npcId) {
            case 0 -> menuId == 0 ? 20 : -1; // Kanata -> Binh khi (20)
            case 1 -> menuId == 0 ? (21 + Math.min(4, optId)) : -1; // Furoya -> Non..Giay (21..25)
            case 2 -> menuId == 0 ? (26 + Math.min(3, optId)) : -1; // Ameji -> Lien..Phu (26..29)
            case 3 -> menuId == 0 ? 6 : (menuId == 1 ? 7 : -1); // Kiriko -> Duoc pham Yen/Xu
            case 4 -> menuId == 0 ? 8 : (menuId == 1 ? 9 : -1); // Tabemono -> Thuc an Yen/Xu
            case 26 -> switch (menuId) { // Goosho -> Cua hang / Quay sach / Thoi trang / Dac biet
                case 0 -> 14;
                case 1 -> 15;
                case 2 -> 32;
                case 3 -> 34;
                default -> -1;
            };
            default -> -1;
        };
    }

    private void openShopUi(int typeUi) throws IOException {
        List<ItemCatalog.ShopEntry> entries = catalogs.items().getShop(typeUi);
        Packet.Builder b = Packet.builder(33)
                .writeByte(typeUi)
                .writeByte(entries.size());
        for (int i = 0; i < entries.size(); i++) {
            b.writeByte(i).writeShort(entries.get(i).templateId);
        }
        codec.writeToClient(out, b.build());
        codec.writeToClient(out, Packet.builder(30).writeByte(typeUi).build());
    }

    private void upgradeEquippedWeapon() throws IOException {
        OfflineProfile.BagItem weapon = activeChar.equipped[1];
        if (weapon == null) {
            sendToast("Hãy trang bị vũ khí trước khi nâng cấp.");
            return;
        }
        int stoneSlot = -1;
        for (int i = 0; i < activeChar.bag.length; i++) {
            if (activeChar.bag[i] != null && activeChar.bag[i].templateId >= 0 && activeChar.bag[i].templateId <= 11) {
                stoneSlot = i;
                break;
            }
        }
        if (stoneSlot < 0) {
            sendToast("Cần ít nhất 1 viên Đá cấp 1..12 trong túi để cường hóa.");
            return;
        }
        int cost = (weapon.upgrade + 1) * 500;
        if (activeChar.yen < cost) {
            sendToast("Cần " + cost + " Yên để cường hóa.");
            return;
        }
        activeChar.yen -= cost;
        consumeBagSlot(stoneSlot, 1);
        double chance = Math.min(0.95, (0.85 - weapon.upgrade * 0.05) * config.upgradeRateMultiplier);
        if (ThreadLocalRandom.current().nextDouble() <= chance && weapon.upgrade < 16) {
            weapon.upgrade++;
            activeChar.recalculateStats();
            sendCharInfo();
            sendToast("Cường hóa thành công lên +" + weapon.upgrade + "!");
            onQuestAction("upgrade", 1);
        } else {
            sendCurrencyAndHpMp();
            sendToast("Cường hóa thất bại, giữ nguyên +" + weapon.upgrade + ".");
        }
        autoSave();
    }

    private void handleSelectSkill(Packet pkt) throws IOException {
        if (activeChar == null) {
            return;
        }
        DataInputStream r = pkt.reader();
        if (r.available() >= 2) {
            int sid = r.readShort();
            if (activeChar.skills.containsKey(sid)) {
                activeChar.activeSkillId = sid;
            }
        }
    }

    private void handleAttackMob(Packet pkt) throws IOException {
        if (activeChar == null || currentZone == null) {
            return;
        }
        DataInputStream r = pkt.reader();
        List<Integer> targetIds = new ArrayList<>();
        while (r.available() > 0) {
            targetIds.add(r.readUnsignedByte());
        }
        processMobHits(targetIds);
    }

    private void processMobHits(List<Integer> targetIds) throws IOException {
        if (activeChar.hp <= 0) {
            return;
        }
        SkillCatalog.SkillDef skill = catalogs.skills() != null
                ? catalogs.skills().getSkill(activeChar.activeSkillId)
                : null;
        if (skill != null && skill.isSupportSkill()) {
            handleCastSupportSkill(skill.skillId, targetIds);
            return;
        }
        if (targetIds.isEmpty()) {
            return;
        }
        long now = System.currentTimeMillis();
        boolean enforceSkillTimingAndRange = skill != null && skill.skillId > 0 && skill.point > 0;
        if (enforceSkillTimingAndRange && skill.coolDownMs > 0) {
            long readyAt = activeChar.skillCooldowns.getOrDefault(skill.templateId, 0L);
            if (now < readyAt) {
                return;
            }
        }

        int maxTargets = skill != null && skill.maxFight > 0 ? skill.maxFight : targetIds.size();
        int rangeX = (enforceSkillTimingAndRange && skill.dx > 0) ? (skill.dx + 80) : Integer.MAX_VALUE;
        int rangeY = (enforceSkillTimingAndRange && skill.dx > 0) ? Math.max(80, skill.dy + 60) : Integer.MAX_VALUE;
        List<ZoneInstance.MobState> validTargets = new ArrayList<>();
        for (int mobId : targetIds) {
            if (validTargets.size() >= maxTargets) {
                break;
            }
            ZoneInstance.MobState mob = currentZone.findMob(mobId);
            if (mob == null || mob.hp <= 0) {
                continue;
            }
            if (Math.abs(mob.x - activeChar.x) > rangeX || Math.abs(mob.y - activeChar.y) > rangeY) {
                continue;
            }
            validTargets.add(mob);
        }
        if (validTargets.isEmpty()) {
            return;
        }

        if (skill != null && skill.manaUse > 0) {
            if (activeChar.mp < skill.manaUse) {
                sendToast("Không đủ MP để thi triển " + skill.name + "!");
                return;
            }
            activeChar.mp -= skill.manaUse;
        }
        if (enforceSkillTimingAndRange && skill.coolDownMs > 0) {
            long effectiveCd = Math.max(150L, Math.round(skill.coolDownMs * 0.85) - 100L);
            activeChar.skillCooldowns.put(skill.templateId, now + effectiveCd);
        }

        for (ZoneInstance.MobState mob : validTargets) {
            if (mob.templateId != 0) {
                int mobDodge = 5 + mob.level * 2 + mob.levelBoss * 10 + mob.getRankDodgeBonus();
                int hitChance = Math.max(60, Math.min(100, 75 + (activeChar.accuracyStat - mobDodge) / 4));
                if (ThreadLocalRandom.current().nextInt(100) >= hitChance) {
                    codec.writeToClient(out, Packet.builder(-1)
                            .writeByte(mob.mobId)
                            .writeInt(mob.hp)
                            .writeInt(0)
                            .writeBoolean(false)
                            .writeByte(mob.levelBoss)
                            .writeInt(mob.maxHp)
                            .build());
                    maybeMobCounterAttack(mob, now);
                    continue;
                }
            }

            int baseDmg = activeChar.computeAttackDamage(skill);
            baseDmg = applyElementalMultiplier(baseDmg, skill, mob);
            int skillCrit = skill != null ? skill.getOptionParam(14) : 0;
            int critChance = Math.max(5, Math.min(65, activeChar.critStat + skillCrit));
            boolean crit = ThreadLocalRandom.current().nextInt(100) < critChance;
            int critBonusPct = skill != null ? skill.getOptionParam(65) : 0;
            int dmg = crit ? Math.round(baseDmg * (2.0f + critBonusPct / 100.0f)) : baseDmg;
            mob.hp = Math.max(0, mob.hp - dmg);

            if (mob.hp == 0) {
                handleMobDefeated(mob, dmg, crit, now);
            } else {
                codec.writeToClient(out, Packet.builder(-1)
                        .writeByte(mob.mobId)
                        .writeInt(mob.hp)
                        .writeInt(dmg)
                        .writeBoolean(crit)
                        .writeByte(mob.levelBoss)
                        .writeInt(mob.maxHp)
                        .build());
                if (mob.templateId == 0) {
                    onQuestMobHit(mob);
                } else {
                    tryApplySkillStatusEffects(mob, skill, dmg, now);
                }
                maybeMobCounterAttack(mob, now);
            }
        }
    }

    private int applyElementalMultiplier(int baseDmg, SkillCatalog.SkillDef skill, ZoneInstance.MobState mob) {
        int playerElem = SkillCatalog.getElementForNClass(activeChar.nClass);
        int mobElem = mob.sys;
        if (playerElem == 0 || mobElem < 1 || mobElem > 3) {
            return baseDmg;
        }
        boolean strong = (playerElem == 1 && mobElem == 3)
                || (playerElem == 3 && mobElem == 2)
                || (playerElem == 2 && mobElem == 1);
        if (strong) {
            int affinityOpt = skill != null ? skill.getOptionParam(33) : 0;
            return Math.max(1, Math.round(baseDmg * (1.25f + affinityOpt / 100.0f)));
        }
        boolean weak = (mobElem == 1 && playerElem == 3)
                || (mobElem == 3 && playerElem == 2)
                || (mobElem == 2 && playerElem == 1);
        if (weak) {
            return Math.max(1, Math.round(baseDmg * 0.80f));
        }
        return baseDmg;
    }

    private void tryApplySkillStatusEffects(
            ZoneInstance.MobState mob, SkillCatalog.SkillDef skill, int hitDmg, long now
    ) throws IOException {
        if (skill == null || skill.options.isEmpty()) {
            return;
        }
        ThreadLocalRandom rng = ThreadLocalRandom.current();
        int burnChance = skill.getOptionParam(24) + skill.getOptionParam(34);
        if (burnChance > 0 && rng.nextInt(100) < Math.min(85, burnChance)) {
            long dur = skill.hasOption(34) ? 4000L : 2000L;
            mob.isFire = true;
            mob.burnUntilMs = Math.max(mob.burnUntilMs, now + dur);
            mob.burnDmgPerSec = Math.max(10, hitDmg / 4);
            mob.lastBurnTickMs = now;
            codec.writeToClient(out, Packet.builder(89).writeByte(mob.mobId).writeBoolean(true).build());
        }
        int freezeChance = skill.getOptionParam(25) + skill.getOptionParam(35) + skill.getOptionParam(70);
        if (freezeChance > 0 && rng.nextInt(100) < Math.min(85, freezeChance)) {
            long baseDur = skill.hasOption(35) ? 3000L : 1800L;
            long dur = Math.max(400L, Math.round(baseDur * mob.getRankCcDurationFactor()));
            mob.isIce = true;
            mob.statusUntilMs = Math.max(mob.statusUntilMs, now + dur);
            codec.writeToClient(out, Packet.builder(90).writeByte(mob.mobId).writeBoolean(true).build());
        }
        int stunChance = skill.getOptionParam(26) + skill.getOptionParam(36) + skill.getOptionParam(55);
        if (stunChance > 0 && rng.nextInt(100) < Math.min(85, stunChance)) {
            long baseDur = skill.hasOption(36) ? 2500L : 1500L;
            long dur = Math.max(400L, Math.round(baseDur * mob.getRankCcDurationFactor()));
            mob.isWind = true;
            mob.statusUntilMs = Math.max(mob.statusUntilMs, now + dur);
            codec.writeToClient(out, Packet.builder(91).writeByte(mob.mobId).writeBoolean(true).build());
        }
        int disableSec = skill.getOptionParam(48);
        if (disableSec > 0) {
            mob.isDisable = true;
            mob.statusUntilMs = Math.max(mob.statusUntilMs, now + Math.max(2000L, disableSec * 1000L));
            codec.writeToClient(out, Packet.builder(85).writeByte(mob.mobId).writeBoolean(true).build());
        }
    }

    private void handleMobDefeated(ZoneInstance.MobState mob, int lastDmg, boolean crit, long now) throws IOException {
        mob.status = 0;
        mob.respawnAtMs = now + MOB_RESPAWN_DELAY_MS;
        mob.clearStatusEffects();

        List<ZoneInstance.DropItem> spawned = currentZone.spawnDropsOnKill(
                mob, config.dropMultiplier, catalogs.drops(), catalogs.items(), now
        );
        if (spawned.isEmpty()) {
            codec.writeToClient(out, Packet.builder(-4)
                    .writeByte(mob.mobId)
                    .writeInt(lastDmg)
                    .writeBoolean(crit)
                    .writeShort(-1)
                    .build());
        } else {
            ZoneInstance.DropItem primary = spawned.get(0);
            codec.writeToClient(out, Packet.builder(-4)
                    .writeByte(mob.mobId)
                    .writeInt(lastDmg)
                    .writeBoolean(crit)
                    .writeShort(primary.itemMapId)
                    .writeShort(primary.templateId)
                    .writeShort(primary.x)
                    .writeShort(primary.y)
                    .build());
            for (int i = 1; i < spawned.size(); i++) {
                ZoneInstance.DropItem extra = spawned.get(i);
                codec.writeToClient(out, Packet.builder(6)
                        .writeShort(extra.itemMapId)
                        .writeShort(extra.templateId)
                        .writeShort(extra.x)
                        .writeShort(extra.y)
                        .writeInt(0)
                        .build());
            }
        }

        double xpMult = config.xpMultiplier * mob.getRankExpMultiplier()
                * (1.0 + activeChar.passiveExpBonusPct / 100.0);
        long expGain = Math.max(10L, Math.round((20L + mob.level * 15L) * xpMult));
        int yenGain = (int) Math.max(5L, Math.round((10 + mob.level * 5)
                * Math.max(1, mob.getRankExpMultiplier() / 2) * config.dropMultiplier));
        activeChar.yen += yenGain;
        boolean leveled = activeChar.addExpAndCheckLevelUp(expGain);

        codec.writeToClient(out, Packet.builder(5).writeLong(expGain).build());
        if (mob.isBoss || mob.levelBoss >= 2) {
            activeChar.luong += config.offlineLuongPerBoss;
            sendToast("Hạ " + (mob.isBoss ? "Boss" : "Thủ Lĩnh") + "! +" + config.offlineLuongPerBoss + " Lượng!");
        } else if (mob.levelBoss == 1) {
            int bonusLuong = Math.max(1, config.offlineLuongPerBoss / 2);
            activeChar.luong += bonusLuong;
            sendToast("Hạ Tinh Anh! +" + bonusLuong + " Lượng!");
        }
        if (activeChar.questMobTemplateId >= 0 && activeChar.questProgress < activeChar.questTarget) {
            activeChar.questProgress++;
            if (activeChar.questProgress == activeChar.questTarget) {
                sendToast("Hoàn thành NV ngày! Hãy gặp NPC Rikudou để trả nhiệm vụ.");
            }
        }
        onQuestMobKilled(mob);
        onQuestPickupKilled(mob);
        if (mob.templateId == 0) {
            onQuestMobHit(mob);
        }
        if (currentZone.isCaveMode && !currentZone.caveCleared && currentZone.allMobsDefeated()) {
            currentZone.caveCleared = true;
            claimCaveReward(currentZone.caveLevel);
        }
        if (leveled) {
            activeChar.recalculateStats(catalogs.skills());
            sendCharInfo();
            sendToast("Chúc mừng! Bạn đã đạt cấp " + activeChar.level);
        } else {
            sendCurrencyAndHpMp();
        }
        autoSave();
    }

    private void handleCastSupportSkill(int skillId, List<Integer> targetMobIds) throws IOException {
        if (activeChar == null || activeChar.hp <= 0) {
            return;
        }
        SkillCatalog.SkillDef skill = catalogs.skills() != null ? catalogs.skills().getSkill(skillId) : null;
        if (skill == null || skill.point <= 0) {
            return;
        }
        long now = System.currentTimeMillis();
        long readyAt = activeChar.skillCooldowns.getOrDefault(skill.templateId, 0L);
        if (now < readyAt) {
            long remSec = Math.max(1L, (readyAt - now + 999L) / 1000L);
            if (readyAt - now >= 1000L) {
                sendToast(skill.name + " đang hồi chiêu (" + remSec + "s).");
            }
            return;
        }
        if (skill.manaUse > 0) {
            if (activeChar.mp < skill.manaUse) {
                sendToast("Không đủ MP để thi triển " + skill.name + "!");
                return;
            }
            activeChar.mp -= skill.manaUse;
        }
        long effectiveCd = Math.max(500L, Math.round(skill.coolDownMs * 0.85));
        activeChar.skillCooldowns.put(skill.templateId, now + effectiveCd);

        Map<Integer, Integer> optMap = new LinkedHashMap<>();
        for (SkillCatalog.SkillOption o : skill.options) {
            optMap.merge(o.optionTemplateId, o.param, Integer::sum);
        }

        // Instant AoE / utility effects on nearby mobs
        if (currentZone != null) {
            int disableSec = optMap.getOrDefault(48, 0);
            int foodHeal = optMap.getOrDefault(50, 0);
            int dotPct = optMap.getOrDefault(51, 0);
            int affected = 0;
            int maxAffect = skill.maxFight > 0 ? skill.maxFight : 5;
            for (ZoneInstance.MobState mob : currentZone.mobs) {
                if (affected >= maxAffect) {
                    break;
                }
                if (mob.hp <= 0 || mob.templateId == 0) {
                    continue;
                }
                boolean targeted = targetMobIds.contains(mob.mobId)
                        || (Math.abs(mob.x - activeChar.x) <= 220 && Math.abs(mob.y - activeChar.y) <= 160);
                if (!targeted) {
                    continue;
                }
                affected++;
                if (disableSec > 0) {
                    mob.isDisable = true;
                    mob.statusUntilMs = Math.max(mob.statusUntilMs, now + Math.max(2000L, disableSec * 1000L));
                    codec.writeToClient(out, Packet.builder(85).writeByte(mob.mobId).writeBoolean(true).build());
                }
                if (foodHeal > 0) {
                    int healAmt = Math.max(100, foodHeal * 20);
                    activeChar.hp = Math.min(activeChar.maxHp, activeChar.hp + healAmt);
                    int dmg = Math.min(mob.hp, Math.max(50, mob.maxHp / 2));
                    mob.hp = Math.max(0, mob.hp - dmg);
                    if (mob.hp == 0) {
                        handleMobDefeated(mob, dmg, false, now);
                    } else {
                        codec.writeToClient(out, Packet.builder(-1)
                                .writeByte(mob.mobId).writeInt(mob.hp).writeInt(dmg)
                                .writeBoolean(false).writeByte(mob.levelBoss).writeInt(mob.maxHp).build());
                    }
                }
                if (dotPct > 0 && mob.hp > 0) {
                    mob.isFire = true;
                    mob.burnUntilMs = now + 10_000L;
                    mob.burnDmgPerSec = Math.max(20, mob.maxHp * Math.min(15, dotPct) / 100);
                    mob.lastBurnTickMs = now;
                    codec.writeToClient(out, Packet.builder(89).writeByte(mob.mobId).writeBoolean(true).build());
                }
            }
        }

        long durMs = determineBuffDurationMs(optMap);
        if (durMs > 0) {
            int effId = resolveSkillBuffEffectTemplateId(optMap);
            int effType = resolveSkillBuffEffectType(effId);
            boolean replaceExistingType = false;
            var buffIt = activeChar.activeBuffs.entrySet().iterator();
            while (buffIt.hasNext()) {
                OfflineProfile.ActiveBuff existing = buffIt.next().getValue();
                if (existing.effectId >= 0 && resolveSkillBuffEffectType(existing.effectId) == effType) {
                    replaceExistingType = true;
                    if (existing.templateId != skill.templateId) {
                        buffIt.remove();
                    }
                }
            }
            int param = Math.min(Short.MAX_VALUE, Math.max(0, effId == 11 ? optMap.getOrDefault(28, 0) : 0));
            activeChar.activeBuffs.put(skill.templateId, new OfflineProfile.ActiveBuff(
                    skill.skillId, skill.templateId, skill.name, now + durMs, optMap, effId
            ));
            int immediateHeal = optMap.getOrDefault(27, 0) + optMap.getOrDefault(52, 0);
            if (immediateHeal > 0) {
                activeChar.hp = Math.min(activeChar.maxHp, activeChar.hp + immediateHeal);
            }
            activeChar.recalculateStats(catalogs.skills());
            sendCharInfo();
            if (replaceExistingType) {
                sendEditEffect(effId, 0, (int) Math.min(Integer.MAX_VALUE, durMs), param);
            } else {
                sendAddEffect(effId, 0, (int) Math.min(Integer.MAX_VALUE, durMs), param);
            }
            sendToast("Kích hoạt " + skill.name + " (" + (durMs / 1000L) + "s)!");
        } else {
            sendCurrencyAndHpMp();
            sendToast("Thi triển " + skill.name + "!");
        }
    }

    private static long determineBuffDurationMs(Map<Integer, Integer> opts) {
        if (opts.containsKey(30) || opts.containsKey(40) || opts.containsKey(45)
                || opts.containsKey(46) || opts.containsKey(47)) {
            return 90_000L;
        }
        if (opts.containsKey(68) || opts.containsKey(71) || opts.containsKey(64)) {
            return 25_000L;
        }
        if (opts.containsKey(52) || opts.containsKey(53)) {
            return 15_000L;
        }
        if (opts.containsKey(27) || opts.containsKey(28) || opts.containsKey(43) || opts.containsKey(56)) {
            return 5_000L;
        }
        if (opts.containsKey(0) || opts.containsKey(1) || opts.containsKey(11)) {
            return 30_000L;
        }
        return 0L;
    }

    private void maybeMobCounterAttack(ZoneInstance.MobState mob, long now) throws IOException {
        if (mob.templateId == 0 || activeChar.hp <= 0 || mob.hp <= 0
                || now - mob.lastCounterAttackMs < MOB_COUNTER_COOLDOWN_MS) {
            return;
        }
        if ((mob.isDisable || mob.isIce || mob.isWind) && now < mob.statusUntilMs) {
            return;
        }
        mob.lastCounterAttackMs = now;

        int dodgeChance = Math.max(3, Math.min(60,
                (activeChar.dodgeStat / 10) + activeChar.passiveFullDodgePct
                        + activeChar.buffStealthPct - mob.level));
        if (ThreadLocalRandom.current().nextInt(100) < dodgeChance) {
            codec.writeToClient(out, Packet.builder(-3)
                    .writeByte(mob.mobId)
                    .writeInt(0)
                    .writeInt(0)
                    .writeShort(-1)
                    .writeByte(0)
                    .writeByte(0)
                    .build());
            return;
        }

        double rawDmg = (mob.level * 5.5 + mob.level * mob.level * 0.12) * mob.getRankDamageMultiplier();
        int resist = switch (mob.sys) {
            case 1 -> activeChar.resistFire;
            case 2 -> activeChar.resistIce;
            case 3 -> activeChar.resistWind;
            default -> (activeChar.resistFire + activeChar.resistIce + activeChar.resistWind) / 3;
        };
        int minFloor = Math.max(1, (int) Math.round(mob.level * 0.8 * mob.getRankDamageMultiplier()));
        int mitigated = (int) Math.max(minFloor, Math.round(rawDmg) - (activeChar.defenseStat / 2) - (resist / 4));
        if (activeChar.buffDamageReducePct > 0) {
            mitigated = Math.max(minFloor, mitigated * (100 - Math.min(75, activeChar.buffDamageReducePct)) / 100);
        }
        if (activeChar.buffMpShieldPct > 0 && activeChar.mp > 0) {
            int mpAbsorb = Math.min(activeChar.mp, mitigated * Math.min(80, activeChar.buffMpShieldPct) / 100);
            activeChar.mp -= mpAbsorb;
            mitigated = Math.max(0, mitigated - mpAbsorb);
        }
        int dmg = activeChar.buffMpShieldPct > 0 ? Math.max(0, mitigated) : Math.max(minFloor, mitigated);
        activeChar.hp = Math.max(0, activeChar.hp - dmg);
        codec.writeToClient(out, Packet.builder(-3)
                .writeByte(mob.mobId)
                .writeInt(dmg)
                .writeInt(0)
                .writeShort(-1)
                .writeByte(0)
                .writeByte(0)
                .build());

        if (activeChar.strikeBackStat > 0 && mob.hp > 1 && dmg > 0) {
            int reflect = Math.min(mob.hp - 1, Math.max(1, activeChar.strikeBackStat * 2));
            mob.hp -= reflect;
            codec.writeToClient(out, Packet.builder(-1)
                    .writeByte(mob.mobId)
                    .writeInt(mob.hp)
                    .writeInt(reflect)
                    .writeBoolean(false)
                    .writeByte(mob.levelBoss)
                    .writeInt(mob.maxHp)
                    .build());
        }

        sendCurrencyAndHpMp();
        if (activeChar.hp <= 0) {
            codec.writeToClient(out, Packet.builder(-11)
                    .writeByte(0)
                    .writeShort(activeChar.x)
                    .writeShort(activeChar.y)
                    .writeLong(activeChar.exp)
                    .build());
            sendToast("Bạn đã gục ngã! Chọn Hồi sinh tại chỗ hoặc Về làng.");
        }
    }

    private void handleAttackBot(Packet pkt) throws IOException {
        if (activeChar == null || currentZone == null || currentZone.arenaBot == null) {
            return;
        }
        DataInputStream r = pkt.reader();
        List<Integer> charIds = new ArrayList<>();
        while (r.available() >= 4) {
            charIds.add(r.readInt());
        }
        processBotHits(charIds);
    }

    private void handleHybridAttack(Packet pkt) throws IOException {
        if (activeChar == null || currentZone == null) {
            return;
        }
        DataInputStream r = pkt.reader();
        if (r.available() < 1) {
            return;
        }
        int mobCount = r.readUnsignedByte();
        List<Integer> mobIds = new ArrayList<>();
        for (int i = 0; i < mobCount && r.available() > 0; i++) {
            mobIds.add(r.readUnsignedByte());
        }
        processMobHits(mobIds);

        List<Integer> charIds = new ArrayList<>();
        while (r.available() >= 4) {
            charIds.add(r.readInt());
        }
        if (!charIds.isEmpty()) {
            processBotHits(charIds);
        }
    }

    private void processBotHits(List<Integer> charIds) throws IOException {
        ZoneInstance.BotState bot = currentZone.arenaBot;
        if (bot == null || !bot.alive || !charIds.contains(bot.charId)) {
            return;
        }
        SkillCatalog.SkillDef skill = catalogs.skills() != null
                ? catalogs.skills().getSkill(activeChar.activeSkillId)
                : null;
        int baseDmg = activeChar.computeAttackDamage(skill);
        boolean crit = ThreadLocalRandom.current().nextInt(100) < 20;
        int dmg = crit ? baseDmg * 2 : baseDmg;
        bot.hp = Math.max(0, bot.hp - dmg);

        codec.writeToClient(out, Packet.builder(-30)
                .writeByte(-113)
                .writeInt(bot.charId)
                .writeInt(bot.hp)
                .writeInt(bot.maxHp)
                .writeShort(-1)
                .writeShort(-1)
                .writeShort(bot.weapon)
                .build());

        if (bot.hp == 0) {
            bot.alive = false;
            int xuR = bot.level * 150;
            activeChar.xu += xuR;
            activeChar.luong += 5;
            codec.writeToClient(out, Packet.builder(2).writeInt(bot.charId).build());
            sendCurrencyAndHpMp();
            sendToast("Chiến thắng Lôi đài! +" + xuR + " Xu, +5 Lượng!");
            autoSave();
        }
    }

    private void tickWorldLoops() throws IOException {
        if (currentZone == null) {
            return;
        }
        long now = System.currentTimeMillis();
        for (Packet p : currentZone.collectRespawns(now)) {
            codec.writeToClient(out, p);
        }

        if (activeChar != null) {
            // Tick active player buff expirations & periodic HP/MP regeneration
            if (!activeChar.activeBuffs.isEmpty()) {
                List<OfflineProfile.ActiveBuff> expiredBuffs = new ArrayList<>();
                List<String> expiredNames = new ArrayList<>();
                var it = activeChar.activeBuffs.entrySet().iterator();
                while (it.hasNext()) {
                    OfflineProfile.ActiveBuff b = it.next().getValue();
                    if (now >= b.expiresAtMs) {
                        expiredBuffs.add(b);
                        expiredNames.add(b.name);
                        it.remove();
                    }
                }
                if (!expiredBuffs.isEmpty()) {
                    activeChar.recalculateStats(catalogs.skills());
                    sendCharInfo();
                    for (OfflineProfile.ActiveBuff eb : expiredBuffs) {
                        if (eb.effectId >= 0) {
                            sendRemoveEffect(eb.effectId);
                        }
                    }
                    sendToast("Hết hiệu lực " + String.join(", ", expiredNames) + ".");
                } else if ((activeChar.buffHpRegenPerSec > 0 || activeChar.buffMpRegenPerSec > 0)
                        && activeChar.hp > 0
                        && now - activeChar.buffLastRegenMs >= 1000L) {
                    activeChar.buffLastRegenMs = now;
                    int prevHp = activeChar.hp;
                    int prevMp = activeChar.mp;
                    if (activeChar.buffHpRegenPerSec > 0) {
                        activeChar.hp = Math.min(activeChar.maxHp, activeChar.hp + activeChar.buffHpRegenPerSec);
                    }
                    if (activeChar.buffMpRegenPerSec > 0) {
                        activeChar.mp = Math.min(activeChar.maxMp, activeChar.mp + activeChar.buffMpRegenPerSec);
                    }
                    if (activeChar.hp != prevHp || activeChar.mp != prevMp) {
                        sendCurrencyAndHpMp();
                    }
                }
            }

            // Tick food regeneration buff (30-min timer, paused while dead)
            tickFoodBuff(now);

            // Tick mob freeze/stun/disable expiry & Burn DOT damage
            for (ZoneInstance.MobState mob : currentZone.mobs) {
                if (mob.hp <= 0) {
                    continue;
                }
                if (mob.statusUntilMs > 0 && now >= mob.statusUntilMs) {
                    mob.statusUntilMs = 0L;
                    if (mob.isDisable) {
                        mob.isDisable = false;
                        codec.writeToClient(out, Packet.builder(85).writeByte(mob.mobId).writeBoolean(false).build());
                    }
                    if (mob.isIce) {
                        mob.isIce = false;
                        codec.writeToClient(out, Packet.builder(90).writeByte(mob.mobId).writeBoolean(false).build());
                    }
                    if (mob.isWind) {
                        mob.isWind = false;
                        codec.writeToClient(out, Packet.builder(91).writeByte(mob.mobId).writeBoolean(false).build());
                    }
                }
                if (mob.isFire) {
                    if (now >= mob.burnUntilMs) {
                        mob.isFire = false;
                        mob.burnUntilMs = 0L;
                        mob.burnDmgPerSec = 0;
                        codec.writeToClient(out, Packet.builder(89).writeByte(mob.mobId).writeBoolean(false).build());
                    } else if (mob.burnDmgPerSec > 0 && now - mob.lastBurnTickMs >= 1000L) {
                        mob.lastBurnTickMs = now;
                        int burnDmg = mob.burnDmgPerSec;
                        mob.hp = Math.max(0, mob.hp - burnDmg);
                        if (mob.hp == 0) {
                            handleMobDefeated(mob, burnDmg, false, now);
                        } else {
                            codec.writeToClient(out, Packet.builder(-1)
                                    .writeByte(mob.mobId)
                                    .writeInt(mob.hp)
                                    .writeInt(burnDmg)
                                    .writeBoolean(false)
                                    .writeByte(mob.levelBoss)
                                    .writeInt(mob.maxHp)
                                    .build());
                        }
                    }
                }
            }

            // Proactive Monster Aggro AI for Elite/Chief/Boss and lv >= 10 mobs
            tickMobAggroAi(now);
        }

        long dropTtl = catalogs.drops() != null ? catalogs.drops().dropTtlMs() : DropCatalog.DEFAULT_DROP_TTL_MS;
        for (Integer expiredItemMapId : currentZone.collectExpiredDrops(now, dropTtl)) {
            codec.writeToClient(out, Packet.builder(-15).writeShort(expiredItemMapId).build());
        }

        ZoneInstance.BotState bot = currentZone.arenaBot;
        if (bot != null && bot.alive && activeChar != null && activeChar.hp > 0
                && now - bot.lastActionMs >= BOT_ACT_COOLDOWN_MS) {
            bot.lastActionMs = now;
            if (Math.abs(bot.x - activeChar.x) > 48) {
                bot.x += (activeChar.x > bot.x ? 36 : -36);
                codec.writeToClient(out, Packet.builder(1)
                        .writeInt(bot.charId)
                        .writeShort(bot.x)
                        .writeShort(bot.y)
                        .build());
            } else {
                int dmg = Math.max(10, bot.level * 8 - activeChar.level * 2);
                activeChar.hp = Math.max(0, activeChar.hp - dmg);
                codec.writeToClient(out, Packet.builder(-8).writeInt(-dmg).build());
                sendCurrencyAndHpMp();
                if (activeChar.hp <= 0) {
                    codec.writeToClient(out, Packet.builder(-11)
                            .writeByte(0)
                            .writeShort(activeChar.x)
                            .writeShort(activeChar.y)
                            .writeLong(activeChar.exp)
                            .build());
                    sendToast("Bạn đã thua trước " + bot.name + " trên Lôi đài!");
                }
            }
        }
    }

    private static int computePotionRestore(ItemCatalog.ItemTemplate tpl, int maxStat) {
        if (tpl.id == 1009 || tpl.id == 1010) {
            return Math.max(500, maxStat / 2);
        }
        if (tpl.level >= 90) {
            return 6000;
        }
        if (tpl.level >= 70) {
            return 3500;
        }
        if (tpl.level >= 50) {
            return 2000;
        }
        if (tpl.level >= 30) {
            return 1000;
        }
        if (tpl.level >= 10) {
            return 450;
        }
        return 150;
    }

    private static int computeFoodTickRestore(ItemCatalog.ItemTemplate tpl) {
        int base = 35 + Math.max(1, tpl.level) * 12;
        boolean deluxe = tpl.id == 30 || tpl.id == 249 || tpl.id == 250
                || (tpl.name != null && tpl.name.toLowerCase().contains("cao cấp"));
        return deluxe ? Math.round(base * 1.3f) : base;
    }

    private void tickFoodBuff(long now) throws IOException {
        if (activeChar.foodTemplateId < 0) {
            return;
        }
        if (now >= activeChar.foodExpiresAtMs) {
            String expiredName = activeChar.foodName;
            int expiredEffId = activeChar.foodEffectId;
            activeChar.clearFoodBuff();
            if (expiredEffId >= 0) {
                sendRemoveEffect(expiredEffId);
            }
            sendToast("Hết hiệu lực thức ăn " + expiredName + ".");
            return;
        }
        if (activeChar.hp > 0 && now - activeChar.foodLastTickMs >= FOOD_TICK_MS) {
            activeChar.foodLastTickMs = now;
            if (activeChar.hp < activeChar.maxHp || activeChar.mp < activeChar.maxMp) {
                int prevHp = activeChar.hp;
                int prevMp = activeChar.mp;
                activeChar.hp = Math.min(activeChar.maxHp, activeChar.hp + activeChar.foodHpPerTick);
                activeChar.mp = Math.min(activeChar.maxMp, activeChar.mp + activeChar.foodMpPerTick);
                if (activeChar.hp != prevHp || activeChar.mp != prevMp) {
                    sendCurrencyAndHpMp();
                }
            }
        }
    }

    private void tickMobAggroAi(long now) throws IOException {
        if (activeChar.hp <= 0
                || now < activeChar.aggroGraceUntilMs
                || activeChar.buffStealthPct > 0) {
            return;
        }
        int attackers = 0;
        for (ZoneInstance.MobState mob : currentZone.mobs) {
            if (attackers >= MAX_AGGRO_MOBS_PER_TICK || activeChar.hp <= 0) {
                break;
            }
            if (mob.hp <= 0 || mob.templateId == 0) {
                continue;
            }
            boolean aggressive = mob.templateId != 0;
            if (!aggressive) {
                continue;
            }
            if ((mob.isDisable || mob.isIce || mob.isWind) && now < mob.statusUntilMs) {
                continue;
            }
            if (now - mob.lastCounterAttackMs < MOB_COUNTER_COOLDOWN_MS) {
                continue;
            }
            if (Math.abs(mob.x - activeChar.x) <= AGGRO_RANGE_X
                    && Math.abs(mob.y - activeChar.y) <= AGGRO_RANGE_Y) {
                attackers++;
                maybeMobCounterAttack(mob, now);
            }
        }
    }

    private void sendVersionCheck() throws IOException {
        if (catalogs.versionDm() != null) {
            sendRawSub(-28, -123, catalogs.versionDm());
            return;
        }
        Packet pkt = Packet.builder(-28)
                .writeByte(-123)
                .writeByte(catalogs.updateData()[0])
                .writeByte(catalogs.updateMap()[0])
                .writeByte(catalogs.updateSkill()[0])
                .writeByte(catalogs.updateItem()[0])
                .build();
        codec.writeToClient(out, pkt);
    }

    private void sendRawSub(int cmd, int sub, byte[] body) throws IOException {
        Packet pkt = Packet.builder(cmd)
                .writeByte(sub)
                .writeBytes(body)
                .build();
        codec.writeToClient(out, pkt);
    }

    private void sendCharacterList() throws IOException {
        Packet.Builder b = Packet.builder(-28)
                .writeByte(-126)
                .writeByte(currentProfile.characters.size());
        for (OfflineProfile.CharacterData c : currentProfile.characters) {
            b.writeByte(c.gender)
             .writeUTF(c.name)
             .writeUTF(c.className)
             .writeByte(c.level)
             .writeShort(c.head)
             .writeShort(c.leg)
             .writeShort(c.body)
             .writeShort(c.weapon);
        }
        codec.writeToClient(out, b.build());
    }

    private void sendAddItem(int slot, OfflineProfile.BagItem item) throws IOException {
        if (item == null) {
            codec.writeToClient(out, Packet.builder(10).writeByte(slot).build());
            return;
        }
        Packet.Builder b = Packet.builder(8).writeByte(slot);
        writeBagItemBody(b, item);
        codec.writeToClient(out, b.build());
    }

    private void writeBagItemBody(Packet.Builder b, OfflineProfile.BagItem item) throws IOException {
        b.writeShort(item.templateId);
        b.writeBoolean(item.isLock);
        ItemCatalog.ItemTemplate tpl = catalogs.items().get(item.templateId);
        if (tpl != null && tpl.hasUpgradeByte()) {
            b.writeByte(item.upgrade);
        }
        b.writeBoolean(item.isExpires);
        b.writeShort(item.quantity);
    }

    private void sendSkillUpdatePacket() throws IOException {
        // Matches an.g(ce) sub = -125: bp.a(ce) + potentialPoint + skillCount + skillId[]
        Packet.Builder b = Packet.builder(-30)
                .writeByte(-125)
                .writeByte(6)
                .writeInt(activeChar.maxHp)
                .writeInt(activeChar.maxMp)
                .writeShort(activeChar.potentialPoint)
                .writeByte(activeChar.skills.size());
        for (Integer skillId : activeChar.skills.keySet()) {
            b.writeShort(skillId);
        }
        codec.writeToClient(out, b.build());
    }

    private void handleRequestItemInfo(Packet pkt) throws IOException {
        if (activeChar == null) {
            return;
        }
        DataInputStream r = pkt.reader();
        if (r.available() < 2) {
            return;
        }
        int typeUi = r.readByte();
        int indexUi = r.readUnsignedByte();

        OfflineProfile.BagItem item = null;
        ItemCatalog.ShopEntry shopEntry = null;
        if (typeUi == 3 && indexUi < OfflineProfile.BAG_SIZE) {
            item = activeChar.bag[indexUi];
        } else if (typeUi == 4 && indexUi < OfflineProfile.BAG_SIZE) {
            item = activeChar.box[indexUi];
        } else if (typeUi == 5 && indexUi < OfflineProfile.EQUIP_SLOTS) {
            item = activeChar.equipped[indexUi];
        } else if (catalogs.items() != null) {
            List<ItemCatalog.ShopEntry> entries = catalogs.items().getShop(typeUi);
            if (indexUi < entries.size()) {
                shopEntry = entries.get(indexUi);
            }
        }
        if (item == null && shopEntry == null) {
            return;
        }
        int tid = item != null ? item.templateId : shopEntry.templateId;
        byte upg = item != null ? item.upgrade : 0;
        ItemCatalog.ItemTemplate tpl = catalogs.items() != null ? catalogs.items().get(tid) : null;
        if (tpl == null) {
            return;
        }

        Packet.Builder b = Packet.builder(42)
                .writeByte(typeUi)
                .writeByte(indexUi)
                .writeLong(0L);
        if (typeUi == 3 || typeUi == 4 || typeUi == 5) {
            b.writeInt(Math.max(1, tpl.level * 5));
        } else if ((typeUi >= 20 && typeUi <= 29) || typeUi == 7 || typeUi == 9
                || typeUi == 14 || typeUi == 15 || typeUi == 32 || typeUi == 34) {
            b.writeInt(shopEntry.priceXu)
             .writeInt(shopEntry.priceYen)
             .writeInt(shopEntry.priceLuong);
        }
        if (tpl.hasUpgradeByte()) {
            b.writeByte(tpl.inferSys());
            for (int[] opt : OfflineProfile.CharacterData.computeItemOptions(tpl, upg)) {
                b.writeByte(opt[0]).writeInt(opt[1]);
            }
        }
        codec.writeToClient(out, b.build());
    }

    private void handleCharInfoDetail(Packet pkt) throws IOException {
        if (activeChar == null) {
            return;
        }
        DataInputStream r = pkt.reader();
        if (r.available() > 0) {
            r.readUTF(); // targetName
        }
        activeChar.recalculateStats(catalogs.skills(), catalogs.items());
        syncAppearanceFromEquipment();
        int safeHead = activeChar.head > 0 ? activeChar.head : (activeChar.gender == 0 ? 27 : 2);
        int safeSys = Math.max(0, Math.min(6, activeChar.nClass));

        Packet.Builder b = Packet.builder(93)
                .writeInt(activeChar.charId)
                .writeUTF(activeChar.name)
                .writeShort(safeHead)
                .writeByte(activeChar.level)
                .writeByte(safeSys)
                .writeByte(0) // cPk
                .writeInt(activeChar.hp)
                .writeInt(activeChar.maxHp)
                .writeInt(activeChar.mp)
                .writeInt(activeChar.maxMp)
                .writeByte(activeChar.speed)
                .writeShort(activeChar.resistFire)
                .writeShort(activeChar.resistIce)
                .writeShort(activeChar.resistWind)
                .writeInt(activeChar.attackStat)
                .writeInt(activeChar.defenseStat)
                .writeShort(activeChar.accuracyStat)
                .writeShort(activeChar.dodgeStat)
                .writeShort(activeChar.critStat)
                .writeShort(activeChar.strikeBackStat)
                .writeShort(activeChar.antiChakraStat)
                .writeShort(activeChar.antiChakraBackStat)
                .writeByte(activeChar.actionPoint)
                .writeShort(activeChar.level * 10)
                .writeUTF(""); // clanName (empty -> no clanType byte)

        for (int i = 0; i < 11; i++) {
            b.writeShort(0);
        }
        for (int i = 0; i < 5; i++) {
            b.writeByte(0);
        }
        for (int i = 0; i < OfflineProfile.EQUIP_SLOTS; i++) {
            OfflineProfile.BagItem eq = activeChar.equipped[i];
            if (eq == null) {
                b.writeShort(-1);
            } else {
                ItemCatalog.ItemTemplate eqTpl = catalogs.items() != null ? catalogs.items().get(eq.templateId) : null;
                b.writeShort(eq.templateId)
                 .writeByte(eq.upgrade)
                 .writeByte(eqTpl != null ? eqTpl.inferSys() : 1);
            }
        }
        for (int i = 0; i < OfflineProfile.EQUIP_SLOTS; i++) {
            b.writeShort(-1);
        }
        codec.writeToClient(out, b.build());
    }

    private void sendCharInfo() throws IOException {
        activeChar.recalculateStats(catalogs.skills(), catalogs.items());
        syncAppearanceFromEquipment();
        int safeHead = activeChar.head > 0 ? activeChar.head : (activeChar.gender == 0 ? 27 : 2);
        Packet.Builder b = Packet.builder(-30)
                .writeByte(-127)
                .writeInt(activeChar.charId)
                .writeUTF("")
                .writeByte(activeChar.mainTaskId)
                .writeByte(activeChar.gender)
                .writeShort(safeHead)
                .writeByte(activeChar.speed)
                .writeUTF(activeChar.name)
                .writeByte(0)
                .writeByte(0)
                .writeInt(activeChar.maxHp)
                .writeInt(activeChar.hp)
                .writeInt(activeChar.maxMp)
                .writeInt(activeChar.mp)
                .writeLong(activeChar.exp)
                .writeLong(0)
                .writeShort(activeChar.level)
                .writeShort(activeChar.potentialPoint)
                .writeByte(activeChar.nClass)
                .writeShort(activeChar.skillPoint)
                .writeShort(activeChar.potentials[0])
                .writeShort(activeChar.potentials[1])
                .writeInt(activeChar.potentials[2])
                .writeInt(activeChar.potentials[3])
                .writeShort(1);

        b.writeByte(activeChar.skills.size());
        for (Integer skillId : activeChar.skills.keySet()) {
            b.writeShort(skillId);
        }

        b.writeInt(activeChar.xu)
         .writeInt(activeChar.luong)
         .writeInt(activeChar.yen);

        b.writeByte(OfflineProfile.BAG_SIZE);
        for (int i = 0; i < OfflineProfile.BAG_SIZE; i++) {
            OfflineProfile.BagItem item = activeChar.bag[i];
            if (item == null) {
                b.writeShort(-1);
            } else {
                writeBagItemBody(b, item);
            }
        }
        // First 16 slots = primary equipped gear (bp.aD[0..15])
        for (int i = 0; i < OfflineProfile.EQUIP_SLOTS; i++) {
            OfflineProfile.BagItem eq = activeChar.equipped[i];
            if (eq == null) {
                b.writeShort(-1);
            } else {
                ItemCatalog.ItemTemplate eqTpl = catalogs.items() != null ? catalogs.items().get(eq.templateId) : null;
                b.writeShort(eq.templateId)
                 .writeByte(eq.upgrade)
                 .writeByte(eqTpl != null ? eqTpl.inferSys() : 1); // sys
            }
        }
        // isHuman = true so client renders top-left Quest HUD (bp.aA / dg.E) & loads KSkill/OSkill/CSkill
        b.writeBoolean(true).writeBoolean(false);
        b.writeShort(-1).writeShort(-1).writeShort(-1).writeShort(-1);
        for (int i = 0; i < 10; i++) {
            b.writeShort(-1);
        }
        // Second 16 slots = secondary/fashion gear (bp.aD[16..31])
        for (int i = 0; i < OfflineProfile.EQUIP_SLOTS; i++) {
            b.writeShort(-1);
        }
        b.writeShort(-1);
        codec.writeToClient(out, b.build());
    }

    private String findMainQuestMenuLabel(int npcId) {
        if (catalogs.quests() == null || npcId < 0) {
            return null;
        }
        QuestCatalog.QuestDef q = catalogs.quests().get(activeChar.mainTaskId);
        if (q == null) {
            return null;
        }
        if (!activeChar.mainTaskAccepted) {
            if (QuestCatalog.matchesNpc(q.giverNpcId, npcId, activeChar.nClass)) {
                if (config.enforceQuestLevel && activeChar.level < q.minLevel) {
                    return "[NV Lv." + q.minLevel + "] " + q.title;
                }
                return "[NV] " + q.title;
            }
            return null;
        }
        if (activeChar.mainTaskStep >= 0 && activeChar.mainTaskStep < q.steps.size()) {
            QuestCatalog.QuestStep step = q.steps.get(activeChar.mainTaskStep);
            if (("talk".equals(step.kind) || ("class".equals(step.kind) && activeChar.nClass > 0))
                    && QuestCatalog.matchesNpc(step.npcId, npcId, activeChar.nClass)) {
                return step.description.isEmpty() ? ("[NV] " + q.title) : ("[NV] " + step.description);
            }
            if ("use_item".equals(step.kind) && step.itemTemplateId >= 0
                    && countBagItem(step.itemTemplateId) == 0
                    && QuestCatalog.matchesNpc(q.giverNpcId, npcId, activeChar.nClass)) {
                return "[NV] Nhận lại đạo cụ: " + q.title;
            }
            if (q.taskId == 20 && activeChar.mainTaskStep == 1 && npcId == 15) {
                return "[NV] Vào Hang Inoshishi (#74)";
            }
        }
        return null;
    }

    private void handleMainQuestNpcClick(int npcId) throws IOException {
        if (catalogs.quests() == null) {
            return;
        }
        QuestCatalog.QuestDef q = catalogs.quests().get(activeChar.mainTaskId);
        if (q == null) {
            return;
        }
        if (!activeChar.mainTaskAccepted) {
            if (!QuestCatalog.matchesNpc(q.giverNpcId, npcId, activeChar.nClass)) {
                return;
            }
            if (config.enforceQuestLevel && activeChar.level < q.minLevel) {
                sendDialog("Cần đạt cấp " + q.minLevel + " mới nhận được nhiệm vụ: " + q.title + ".");
                return;
            }
            activeChar.mainTaskAccepted = true;
            activeChar.mainTaskStep = 0;
            activeChar.mainTaskCount = 0;
            sendMainTaskPacket();
            sendToast("Nhận nhiệm vụ: " + q.title);
            advancePastSpacerSteps(q, npcId);
            autoSave();
            return;
        }
        if (activeChar.mainTaskStep >= 0 && activeChar.mainTaskStep < q.steps.size()) {
            QuestCatalog.QuestStep step = q.steps.get(activeChar.mainTaskStep);
            if (QuestCatalog.matchesNpc(step.npcId, npcId, activeChar.nClass)
                    && ("talk".equals(step.kind) || ("class".equals(step.kind) && activeChar.nClass > 0))) {
                if (q.taskId == 3 && activeChar.mainTaskStep == 0 && npcId == 4 && countFoodInBag() == 0) {
                    grantBagItemAndNotify(23, 2, true);
                    sendToast("Tabemono tặng thêm 2 Cơm nắm!");
                }
                advanceSingleQuestStep(q);
                advancePastSpacerSteps(q, npcId);
                autoSave();
                return;
            }
            if ("use_item".equals(step.kind) && QuestCatalog.matchesNpc(q.giverNpcId, npcId, activeChar.nClass)) {
                grantMissingQuestTool(q);
                autoSave();
            } else if (q.taskId == 20 && activeChar.mainTaskStep == 1 && npcId == 15 && catalogs.hasZone(74)) {
                enterZone(74, 80, 312, true);
                sendToast("Đã vào Hang Inoshishi! Hãy hạ Heo rừng lấy lại Rìu Bạc.");
            }
        }
    }

    private int countFoodInBag() {
        int total = 0;
        for (OfflineProfile.BagItem item : activeChar.bag) {
            if (item != null) {
                ItemCatalog.ItemTemplate tpl = catalogs.items().get(item.templateId);
                if (tpl != null && (tpl.type == 16 || tpl.type == 17 || tpl.type == 18)) {
                    total += Math.max(1, item.quantity);
                }
            }
        }
        return total;
    }

    private void advancePastSpacerSteps(QuestCatalog.QuestDef q, int clickedNpcId) throws IOException {
        while (activeChar.mainTaskAccepted && activeChar.mainTaskStep < q.steps.size() - 1) {
            QuestCatalog.QuestStep cur = q.steps.get(activeChar.mainTaskStep);
            boolean isSpacer = "talk".equals(cur.kind) && cur.description.isEmpty()
                    && (cur.npcId == -2 || cur.npcId == clickedNpcId);
            if (isSpacer || isAutoCompletedStep(cur)) {
                advanceSingleQuestStep(q);
            } else {
                break;
            }
        }
        grantMissingQuestTool(q);
    }

    private void advanceSingleQuestStep(QuestCatalog.QuestDef q) throws IOException {
        if (activeChar.mainTaskStep >= q.steps.size() - 1) {
            completeMainQuest(q);
            return;
        }
        activeChar.mainTaskStep++;
        activeChar.mainTaskCount = 0;
        codec.writeToClient(out, Packet.builder(48).build());
        QuestCatalog.QuestStep next = q.steps.get(activeChar.mainTaskStep);
        if (!next.description.isEmpty()) {
            sendToast("Bước kế: " + next.description);
        }
    }

    private void completeMainQuest(QuestCatalog.QuestDef q) throws IOException {
        codec.writeToClient(out, Packet.builder(49).build());
        activeChar.mainTaskId = q.taskId + 1;
        activeChar.mainTaskAccepted = false;
        activeChar.mainTaskStep = 0;
        activeChar.mainTaskCount = 0;

        activeChar.yen += q.rewardYen;
        activeChar.xu += q.rewardXu;
        activeChar.luong += q.rewardLuong;
        boolean leveled = activeChar.addExpAndCheckLevelUp(q.rewardExp);
        if (q.rewardExp > 0) {
            codec.writeToClient(out, Packet.builder(5).writeLong(q.rewardExp).build());
        }
        if (q.rewardItemId >= 0) {
            int slot = activeChar.addBagItem(q.rewardItemId, 1, true, catalogs.items());
            if (slot >= 0) {
                sendAddItem(slot, activeChar.bag[slot]);
            }
        }
        sendToast("Hoàn thành '" + q.title + "'! +" + q.rewardYen + " Yên, +"
                + q.rewardXu + " Xu, +" + q.rewardLuong + " Lượng!");
        if (leveled) {
            sendCharInfo();
        } else {
            sendCurrencyAndHpMp();
        }
    }

    private int countBagItem(int templateId) {
        int total = 0;
        for (OfflineProfile.BagItem item : activeChar.bag) {
            if (item != null && item.templateId == templateId) {
                total += Math.max(1, item.quantity);
            }
        }
        return total;
    }

    private void grantBagItemAndNotify(int templateId, int qty, boolean isLock) throws IOException {
        int slot = activeChar.addBagItem(templateId, qty, isLock, catalogs.items());
        if (slot < 0) {
            sendToast("Hành trang đã đầy!");
            return;
        }
        sendAddItem(slot, activeChar.bag[slot]);
    }

    private void removeBagItems(int templateId, int maxToRemove) throws IOException {
        int remaining = maxToRemove;
        for (int i = 0; i < activeChar.bag.length && remaining > 0; i++) {
            OfflineProfile.BagItem item = activeChar.bag[i];
            if (item != null && item.templateId == templateId) {
                int take = Math.min(remaining, Math.max(1, item.quantity));
                consumeBagSlot(i, take);
                remaining -= take;
            }
        }
    }

    private static boolean isUpgradeGroupMatch(int itemType, int group) {
        if (group <= 0) {
            return true;
        }
        return switch (group) {
            case 1 -> itemType == 1; // Vu khi
            case 2 -> itemType == 0 || itemType == 2 || itemType == 4 || itemType == 6 || itemType == 8; // Y phuc
            case 3 -> itemType == 3 || itemType == 5 || itemType == 7 || itemType == 9; // Trang suc
            default -> false;
        };
    }

    private void grantMissingQuestTool(QuestCatalog.QuestDef q) throws IOException {
        if (!activeChar.mainTaskAccepted || q == null
                || activeChar.mainTaskStep < 0 || activeChar.mainTaskStep >= q.steps.size()) {
            return;
        }
        QuestCatalog.QuestStep step = q.steps.get(activeChar.mainTaskStep);
        if ("use_item".equals(step.kind) && step.itemTemplateId >= 0 && countBagItem(step.itemTemplateId) == 0) {
            grantBagItemAndNotify(step.itemTemplateId, 1, true);
            ItemCatalog.ItemTemplate tpl = catalogs.items().get(step.itemTemplateId);
            if (tpl != null) {
                sendToast("Nhận vật phẩm nhiệm vụ: " + tpl.name);
            }
        }
    }

    private boolean isAutoCompletedStep(QuestCatalog.QuestStep step) {
        return switch (step.kind) {
            case "equip" -> {
                for (OfflineProfile.BagItem eq : activeChar.equipped) {
                    if (eq != null && (step.itemTemplateId < 0 || eq.templateId == step.itemTemplateId)) {
                        yield true;
                    }
                }
                yield false;
            }
            case "class" -> activeChar.nClass > 0;
            case "add_skill", "skill_book" -> activeChar.skillPoint <= 0 && activeChar.skills.size() > 1;
            case "add_potential" -> activeChar.potentialPoint <= 0
                    && (activeChar.potentials[0] + activeChar.potentials[1]
                    + activeChar.potentials[2] + activeChar.potentials[3]) > 40;
            default -> false;
        };
    }

    private boolean onQuestAction(String kind, int targetId) throws IOException {
        if (!activeChar.mainTaskAccepted || catalogs.quests() == null) {
            return false;
        }
        QuestCatalog.QuestDef q = catalogs.quests().get(activeChar.mainTaskId);
        if (q == null || activeChar.mainTaskStep < 0 || activeChar.mainTaskStep >= q.steps.size()) {
            return false;
        }
        QuestCatalog.QuestStep step = q.steps.get(activeChar.mainTaskStep);
        boolean kindMatch = kind.equals(step.kind)
                || ("skill_book".equals(kind) && "add_skill".equals(step.kind));
        if (!kindMatch) {
            return false;
        }
        boolean matched = switch (step.kind) {
            case "equip", "eat" -> step.itemTemplateId < 0 || step.itemTemplateId == targetId;
            case "visit" -> step.mapId < 0 || step.mapId == targetId;
            case "upgrade" -> isUpgradeGroupMatch(targetId, step.itemTemplateId);
            case "add_skill", "skill_book", "add_potential" -> true;
            default -> false;
        };
        if (!matched) {
            return false;
        }
        advanceSingleQuestStep(q);
        advancePastSpacerSteps(q, -2);
        autoSave();
        return true;
    }

    private boolean tryUseQuestTool(int slot, ItemCatalog.ItemTemplate tpl) throws IOException {
        if (!activeChar.mainTaskAccepted || catalogs.quests() == null || tpl == null) {
            return false;
        }
        QuestCatalog.QuestDef q = catalogs.quests().get(activeChar.mainTaskId);
        if (q == null || activeChar.mainTaskStep < 0 || activeChar.mainTaskStep >= q.steps.size()) {
            return false;
        }
        QuestCatalog.QuestStep step = q.steps.get(activeChar.mainTaskStep);
        if (!"use_item".equals(step.kind)) {
            return false;
        }
        if (step.itemTemplateId >= 0 && step.itemTemplateId != tpl.id) {
            return false;
        }
        if (step.mapId > 0 && catalogs.hasZone(step.mapId) && currentZone.mapId != step.mapId) {
            sendToast("Hãy đến bản đồ #" + step.mapId + " để sử dụng " + tpl.name + "!");
            return true;
        }
        consumeBagSlot(slot, 1);
        if (tpl.id == 219) {
            grantBagItemAndNotify(220, 1, true);
            sendToast("Đã lấy đầy Bình nước!");
        } else if (tpl.id == 266) {
            grantBagItemAndNotify(267, 1, true);
            sendToast("Câu được Guốc gỗ nhiệm vụ!");
        } else if (tpl.id == 272) {
            activeChar.yen += 5000;
            activeChar.xu += 2000;
            sendCurrencyAndHpMp();
            sendToast("Mở Rương may mắn! +5000 Yên, +2000 Xu!");
        } else {
            sendToast("Đã sử dụng " + tpl.name + "!");
        }
        advanceSingleQuestStep(q);
        advancePastSpacerSteps(q, -2);
        autoSave();
        return true;
    }

    private void onQuestPickupKilled(ZoneInstance.MobState mob) throws IOException {
        if (mob.templateId == 0 || !activeChar.mainTaskAccepted || catalogs.quests() == null) {
            return;
        }
        QuestCatalog.QuestDef q = catalogs.quests().get(activeChar.mainTaskId);
        if (q == null || activeChar.mainTaskStep < 0 || activeChar.mainTaskStep >= q.steps.size()) {
            return;
        }
        QuestCatalog.QuestStep step = q.steps.get(activeChar.mainTaskStep);
        if (!"pickup".equals(step.kind)) {
            return;
        }
        if (step.mapId > 0 && catalogs.hasZone(step.mapId) && currentZone.mapId != step.mapId) {
            return;
        }
        if (step.mobTemplateId >= 0 && mob.templateId != step.mobTemplateId) {
            return;
        }
        if (ThreadLocalRandom.current().nextInt(100) >= 45) {
            return;
        }
        String itemName = "vật phẩm nhiệm vụ";
        if (step.itemTemplateId >= 0) {
            grantBagItemAndNotify(step.itemTemplateId, 1, true);
            ItemCatalog.ItemTemplate tpl = catalogs.items().get(step.itemTemplateId);
            if (tpl != null) {
                itemName = tpl.name;
            }
        }
        activeChar.mainTaskCount++;
        codec.writeToClient(out, Packet.builder(50).writeShort(activeChar.mainTaskCount).build());
        if (step.targetCount > 0) {
            sendToast("Thu thập " + itemName + " (" + activeChar.mainTaskCount + "/" + step.targetCount + ")");
        }
        if (step.targetCount > 0 && activeChar.mainTaskCount >= step.targetCount) {
            if (step.itemTemplateId >= 0) {
                removeBagItems(step.itemTemplateId, step.targetCount);
            }
            advanceSingleQuestStep(q);
            advancePastSpacerSteps(q, -2);
        }
        autoSave();
    }

    private void onQuestMobHit(ZoneInstance.MobState mob) throws IOException {
        if (mob.templateId != 0 || !activeChar.mainTaskAccepted || catalogs.quests() == null) {
            return;
        }
        QuestCatalog.QuestDef q = catalogs.quests().get(activeChar.mainTaskId);
        if (q == null || activeChar.mainTaskStep < 0 || activeChar.mainTaskStep >= q.steps.size()) {
            return;
        }
        QuestCatalog.QuestStep step = q.steps.get(activeChar.mainTaskStep);
        if (!"kill".equals(step.kind) && !"hit".equals(step.kind)) {
            return;
        }
        if (step.mapId > 0 && catalogs.hasZone(step.mapId) && currentZone.mapId != step.mapId) {
            return;
        }
        if (step.mobTemplateId != 0) {
            return;
        }
        activeChar.mainTaskCount++;
        codec.writeToClient(out, Packet.builder(50).writeShort(activeChar.mainTaskCount).build());
        if (step.targetCount > 0 && activeChar.mainTaskCount >= step.targetCount) {
            advanceSingleQuestStep(q);
            advancePastSpacerSteps(q, -2);
        }
        autoSave();
    }

    private void onQuestMobKilled(ZoneInstance.MobState mob) throws IOException {
        if (mob.templateId == 0 || !activeChar.mainTaskAccepted || catalogs.quests() == null) {
            return;
        }
        QuestCatalog.QuestDef q = catalogs.quests().get(activeChar.mainTaskId);
        if (q == null || activeChar.mainTaskStep < 0 || activeChar.mainTaskStep >= q.steps.size()) {
            return;
        }
        QuestCatalog.QuestStep step = q.steps.get(activeChar.mainTaskStep);
        if (!"kill".equals(step.kind)) {
            return;
        }
        if (step.mapId > 0 && catalogs.hasZone(step.mapId) && currentZone.mapId != step.mapId) {
            return;
        }
        if (step.mobTemplateId >= 0 && mob.templateId != step.mobTemplateId) {
            return;
        }
        activeChar.mainTaskCount++;
        codec.writeToClient(out, Packet.builder(50).writeShort(activeChar.mainTaskCount).build());
        if (step.targetCount > 0 && activeChar.mainTaskCount >= step.targetCount) {
            advanceSingleQuestStep(q);
            advancePastSpacerSteps(q, -2);
        }
        autoSave();
    }

    private void onQuestClassJoined() throws IOException {
        if (!activeChar.mainTaskAccepted || catalogs.quests() == null) {
            return;
        }
        QuestCatalog.QuestDef q = catalogs.quests().get(activeChar.mainTaskId);
        if (q == null || activeChar.mainTaskStep < 0 || activeChar.mainTaskStep >= q.steps.size()) {
            return;
        }
        QuestCatalog.QuestStep step = q.steps.get(activeChar.mainTaskStep);
        if ("class".equals(step.kind)) {
            advanceSingleQuestStep(q);
            advancePastSpacerSteps(q, -2);
        }
    }

    private void sendMainTaskPacket() throws IOException {
        if (catalogs.quests() == null) {
            return;
        }
        QuestCatalog.QuestDef q = catalogs.quests().get(activeChar.mainTaskId);
        if (q == null) {
            return;
        }
        Packet.Builder b = Packet.builder(47)
                .writeShort(q.taskId)
                .writeByte(activeChar.mainTaskStep)
                .writeUTF(q.title)
                .writeUTF(q.detail)
                .writeByte(q.steps.size());
        for (QuestCatalog.QuestStep step : q.steps) {
            b.writeUTF(step.description);
        }
        b.writeShort(activeChar.mainTaskCount);
        for (QuestCatalog.QuestStep step : q.steps) {
            b.writeShort(step.targetCount);
        }
        codec.writeToClient(out, b.build());
    }

    private void sendCurrencyAndHpMp() throws IOException {
        Packet pkt = Packet.builder(-30)
                .writeByte(-123)
                .writeInt(activeChar.xu)
                .writeInt(activeChar.yen)
                .writeInt(activeChar.luong)
                .writeInt(activeChar.hp)
                .writeInt(activeChar.mp)
                .writeByte(0)
                .build();
        codec.writeToClient(out, pkt);
    }

    private void handleRmsLoad(DataInputStream r) throws IOException {
        if (r.available() < 1) {
            return;
        }
        String key = r.readUTF();
        codec.writeToClient(out, Packet.builder(-30)
                .writeByte(-65)
                .writeUTF(key)
                .writeInt(0)
                .writeByte(0)
                .build());
    }

    private void sendActiveEffectsToClient() throws IOException {
        long now = System.currentTimeMillis();
        if (activeChar.foodTemplateId >= 0 && activeChar.foodExpiresAtMs > now && activeChar.foodEffectId >= 0) {
            long remMs = Math.min(Integer.MAX_VALUE, activeChar.foodExpiresAtMs - now);
            sendAddEffect(activeChar.foodEffectId, 0, (int) remMs, activeChar.foodHpPerTick);
        }
        for (OfflineProfile.ActiveBuff buff : activeChar.activeBuffs.values()) {
            if (buff.effectId >= 0 && buff.expiresAtMs > now) {
                long remMs = Math.min(Integer.MAX_VALUE, buff.expiresAtMs - now);
                int param = Math.min(Short.MAX_VALUE, Math.max(0, buff.effectId == 11 ? buff.options.getOrDefault(28, 0) : 0));
                sendAddEffect(buff.effectId, 0, (int) remMs, param);
            }
        }
    }

    private void sendAddEffect(int effId, int timeSpentSec, int timeLengthMs, int param) throws IOException {
        codec.writeToClient(out, Packet.builder(-30)
                .writeByte(-101)
                .writeByte(effId)
                .writeInt(timeSpentSec)
                .writeInt(timeLengthMs)
                .writeShort(param)
                .build());
    }

    private void sendEditEffect(int effId, int timeSpentSec, int timeLengthMs, int param) throws IOException {
        codec.writeToClient(out, Packet.builder(-30)
                .writeByte(-100)
                .writeByte(effId)
                .writeInt(timeSpentSec)
                .writeInt(timeLengthMs)
                .writeShort(param)
                .build());
    }

    private void sendRemoveEffect(int effId) throws IOException {
        int effType = resolveSkillBuffEffectType(effId);
        Packet.Builder b = Packet.builder(-30)
                .writeByte(-99)
                .writeByte(effId);
        if (effType == 0 || effType == 12) {
            b.writeInt(activeChar.hp).writeInt(activeChar.mp);
        } else if (effType == 4 || effType == 13 || effType == 17) {
            b.writeInt(activeChar.hp);
        }
        codec.writeToClient(out, b.build());
    }

    private static int resolveFoodEffectTemplateId(int foodItemId) {
        return switch (foodItemId) {
            case 23 -> 0;       // Com nam (icon 953)
            case 24 -> 1;       // Tempura (icon 954)
            case 25 -> 2;       // Katsudon (icon 955)
            case 26, 249 -> 3;  // Sashimi / Sashimi cao cap (icon 956)
            case 27, 250 -> 4;  // Ga quay / Ga quay cao cap (icon 957)
            case 29, 30 -> 28;  // Dui heo sua / cao cap (icon 1249)
            case 409 -> 30;     // Ga Tay (icon 1606)
            case 410 -> 31;     // Tom hum (icon 1607)
            case 567 -> 35;     // Haggis (icon 2263)
            default -> 0;
        };
    }

    private static int resolveSkillBuffEffectTemplateId(Map<Integer, Integer> opts) {
        if (opts.containsKey(53)) return 15;                       // Tang hinh (type 11)
        if (opts.containsKey(52)) return 16;                       // An than (type 12)
        if (opts.containsKey(30)) return 10;                       // Mana Shield (type 6)
        if (opts.containsKey(56)) return 17;                       // Giam mau tang cong (type 13)
        if (opts.containsKey(27) || opts.containsKey(43)) return 8; // Hoi HP (type 4)
        if (opts.containsKey(28)) return 11;                       // Tang ne tranh (type 7)
        if (opts.containsKey(45) || opts.containsKey(46)) return 19; // Tang khang/cong (type 15)
        if (opts.containsKey(40) || opts.containsKey(47)) return 20; // Giam thoi gian (type 16)
        if (opts.containsKey(64)) return 26;                       // Giam sat thuong (type 22)
        return 25;                                                 // Kage Bunshin / Tang suc manh (type 21)
    }

    private static int resolveSkillBuffEffectType(int effId) {
        return switch (effId) {
            case 0, 1, 2, 3, 4, 28, 30, 31, 35 -> 0;
            case 8 -> 4;
            case 10 -> 6;
            case 11 -> 7;
            case 15 -> 11;
            case 16 -> 12;
            case 17 -> 13;
            case 19 -> 15;
            case 20 -> 16;
            case 25 -> 21;
            case 26 -> 22;
            default -> 0;
        };
    }

    public void sendDialog(String message) throws IOException {
        codec.writeToClient(out, Packet.builder(-26).writeUTF(message).build());
    }

    public void sendToast(String message) throws IOException {
        codec.writeToClient(out, Packet.builder(-24).writeUTF(message).build());
    }

    private static int parseIntSafe(String s, int fallback) {
        try {
            return Integer.parseInt(s);
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private void autoSave() {
        if (currentProfile != null) {
            try {
                profiles.save(currentProfile);
            } catch (IOException e) {
                System.err.println("[Save] Failed for " + currentProfile.username + ": " + e.getMessage());
            }
        }
    }
}
