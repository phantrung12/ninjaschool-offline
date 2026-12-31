# Architecture & Implementation Blueprint

Tài liệu này chốt phương án kỹ thuật chuyển `NinjaSchool_251.jar` thành bản chơi đơn offline, dựa trên kết quả phân tích bytecode thực tế và toàn bộ các quyết định thiết kế đã thống nhất.

## 1. Bối cảnh kỹ thuật từ `NinjaSchool_251.jar`

- **Nền tảng client**: Java 1.1 bytecode (classfile major `45`, minor `3`), chuẩn `CLDC-1.0` / `MIDP-2.0`, entry point `main.GameMidlet`. Chạy trên giả lập J2ME (**KEmulator / MicroEmulator** trên PC, **J2ME Loader** trên Android).
- **Quản lý server & mạng**:
  - `main.GameMidlet.c()` mặc định gọi HTTP tới `http://teamobi.com/srvips/NJVI.txt` (hoặc `NJEN.txt`) để lấy danh sách server, ghi đè chuỗi hardcoded (`s`, `t`), rồi cache qua `w.a("NJlink", ...)`.
  - `dh.class` quản lý kết nối `socket://` (qua `bs.class` / `Connector`), đóng khung gói tin `ce.class` theo định dạng `DataInputStream` / `DataOutputStream` (big-endian, modified UTF-8) và mã hóa bằng phép XOR tuần tự theo key phiên (`m[t] ^ b`), ngoại trừ lệnh khởi tạo `-31`.
  - `dq.class` gửi gói tin từ client lên server; `an.class` nhận và phân nhánh xử lý gói tin từ server (`tableswitch` từ `-30` đến `126`).
- **Tài nguyên & Cache cục bộ (`w.class` / `RecordStore`)**:
  - Trong `.jar` đã có sẵn 166 ảnh `.png`, font chữ (`/font/*`), và **61 file địa hình** `/map/*` (`1..16`, `20..23`, `25..35`, `38..44`, `46..52`, `57`, `60..72`, `133`, `newmap`).
  - `an.class` nhận 4 gói **Static Catalog** có đánh phiên bản và lưu vào `RecordStore`: `data` (`nj_arrow`, `nj_effect`, `nj_image`, `nj_part`, `nj_skill`), `map` (tên map `af.u`, template NPC `cy.cn`, template quái), `skill` (`skill`, `skillnhanban`), `item`.
  - Vị trí quái, NPC trên từng map và **Portal** chỉ được server gửi theo từng map khi nhân vật bước vào (`MAP_INFO`). Công thức sát thương, tỷ lệ rơi đồ, tỷ lệ cường hóa và logic nhiệm vụ nằm hoàn toàn trên server (**Server-Only Rules**).

---

## 2. Kiến trúc mục tiêu (3 thành phần)

```text
[ NinjaSchool_251_Offline.jar (Patched) ]
        │  TCP 127.0.0.1:14444 (dh/ce protocol)
        ▼
  ┌──────────────────────────────────────────┐
  │  Chế độ 1: Recording Proxy (Java 17/21+) │──► Ghi Static Catalogs (raw bin)
  │  (chuyển tiếp tới server hợp lệ khi chơi) │    + Zone Layouts / Shops (JSON)
  └──────────────────────────────────────────┘
        │  (sau khi có dữ liệu)
        ▼
  ┌──────────────────────────────────────────┐
  │  Chế độ 2: Offline Server (Java 17/21+)  │──► Đọc/ghi Offline Profiles (JSON)
  │  - Solo Core Engine & Mob AI Loop        │    + Progression Config (JSON)
  │  - Online-Only Stubs & GM Commands       │    + Server-Only Rules (JSON)
  └──────────────────────────────────────────┘
```

### Thành phần A — Client Patcher (chỉnh tối thiểu `NinjaSchool_251.jar`)
1. Sửa `main/GameMidlet.class`:
   - Thay chuỗi danh sách server `s` và `t` thành `Offline:127.0.0.1:14444:0:0`.
   - Vô hiệu hóa nhánh HTTP gọi `http://teamobi.com/srvips/NJVI.txt` và `NJEN.txt` trong `GameMidlet.c()` (luôn dùng danh sách local, không chạm mạng ngoài kể cả khi thiết bị có Wi-Fi/4G).
   - Bỏ đọc/ưu tiên cache `NJlink` cũ hoặc ghi đè lại `NJlink` bằng địa chỉ `127.0.0.1:14444`.
   - Tùy chọn: vô hiệu hóa mở trình duyệt ngoài trong `dc.class` (`http://ninjaschool.vn`, reset pass).
2. Giữ nguyên hoàn toàn `dg.class` (UI) và toàn bộ engine hiển thị, rồi đóng gói + preverify lại thành `NinjaSchool_251_Offline.jar`.

### Thành phần B — Recording Proxy (Java 17/21+)
- Đứng trung gian tại `127.0.0.1:14444`, nhận kết nối từ **J2ME Client** đã patch (tạm trỏ đích tới server thật khi bạn tự đăng nhập bằng tài khoản hợp lệ).
- Giải mã luồng byte hai chiều dựa trên thuật toán XOR của `dh.class` (theo dõi gói trao đổi khóa `-27` và lệnh `-31`).
- Tự động trích xuất thụ động trong lúc bạn chơi bình thường:
  - Lưu nguyên vẹn 4 gói nhị phân **Static Catalog** (`data`, `map`, `skill`, `item`) + tạo thêm file JSON tham chiếu ID (tên map, tên item, tên quái, tên NPC, tên skill) để con người tra cứu khi viết **Server-Only Rules**.
  - Ghi nhận **Zone Layout** (NPC, tọa độ bãi quái, **Portal**) của mỗi map bạn bước vào dưới dạng `zones/map_<id>.json`.
  - Ghi nhận danh sách vật phẩm bán trong từng **Shop NPC** khi bạn mở hộp thoại mua bán.

### Thành phần C — Offline Server (Java 17/21+)
- **Lưu trữ lai (Hybrid Storage)**:
  - `data/catalogs/*.bin`: payload nhị phân gốc của 4 **Static Catalog** gửi thẳng cho client khi version khác nhau.
  - `data/zones/map_<id>.json`: **Zone Layout** thu từ proxy (hoặc sinh dự phòng từ 61 file `/map/*` trong `.jar`).
  - `data/rules/*.json`: `shops.json`, `drops.json`, `quests.json`, `combat.json`, `upgrades.json`.
  - `config/progression.json`: **Progression Config** (`xpMultiplier`, `dropMultiplier`, `upgradeRateMultiplier`, `allowGmCommands`, `offlineGoldSources`).
  - `saves/<username>.json`: **Offline Profile** (đa slot theo tên đăng nhập, auto-save khi đổi map, lên cấp, thay đổi túi đồ/cường hóa và ngắt kết nối).
- **Xử lý gói tin theo 2 nhóm**:
  1. **Solo Core (xử lý đầy đủ)**:
     - Handshake & Sync Version (`data/map/skill/item`).
     - Đăng nhập bất kỳ username (tự tạo profile nếu chưa có) / chọn hoặc tạo nhân vật.
     - Vào map, di chuyển trong map, chuyển map qua **Portal** (với **Safe Portal**: nếu `map_<targetId>.json` chưa tồn tại thì giữ nguyên vị trí và gửi thông báo *"Khu vực chưa mở khóa ở bản Offline"*).
     - Vòng lặp AI quái cục bộ (di chuyển, hồi sinh theo timer, đánh trả), tính sát thương/XP/rơi đồ, nhặt vật phẩm.
     - Cộng tiềm năng/kỹ năng, dùng vật phẩm/HP/MP, rương đồ, nâng cấp/luyện đá/tách đá.
     - Tương tác NPC (Shop mua/bán, nhận & trả Quest cốt truyện/hằng ngày, quy đổi Xu/Yên/Lượng offline).
     - Khung chat cục bộ: bắt tiền tố `/` để thực thi **GM Command** (`/addxp`, `/xu`, `/luong`, `/item <id> [qty]`, `/tele <mapId>`, `/heal`) nếu `allowGmCommands = true`.
  2. **Online-Only Stubs (chặn mềm)**:
     - Giao dịch giữa người chơi, Thách đấu/PvP, Mời tổ đội, Gia tộc/Bang hội, Chat thế giới, Bảng xếp hạng, Nạp Lượng → trả toast/dialog *"Tính năng chỉ dành cho bản Online"* mà không crash client.

---

## 3. Lộ trình thực hiện đề xuất

### Giai đoạn 1 — Tooling & Bootstrap dữ liệu
1. Viết **Client Patcher** bằng ASM/Javassist để patch `main/GameMidlet.class` và kiểm tra chạy ổn trên KEmulator / J2ME Loader.
2. Viết **Recording Proxy** hỗ trợ codec `dh`/`ce`, giải mã gói tin và lưu 4 **Static Catalog** + **Zone Layout** từng map.
3. Thực hiện 1 phiên chơi hợp lệ qua proxy qua các Làng/Trường và chuỗi map cấp thấp–trung để có bộ dữ liệu v251 nền tảng.
4. Viết bộ đọc `/map/*` (tùy chọn) để sinh **Zone Layout** dự phòng cho phần còn lại trong 61 file địa hình sẵn có.

### Giai đoạn 2 — Offline Server (**Solo Core**)
1. Dựng khung TCP server (`127.0.0.1:14444`) xử lý handshake, sync 4 catalog, login không cần xác thực online, tạo/tải **Offline Profile**.
2. Dựng vòng lặp Map & Combat (spawn quái, đánh quái, lên cấp, rơi Xu/Yên/Đá/Đồ, chuyển map với **Safe Portal**).
3. Hoàn thiện NPC Shop, Túi đồ/Rương đồ, Cường hóa trang bị, chuỗi Quest cốt truyện ban đầu, **Progression Config**, **GM Commands** và **Online-Only Stubs**.
4. Đóng gói `OfflineServer.jar` + script khởi chạy trên Windows (`run-offline.bat`) và hướng dẫn chạy trên Android (Termux + J2ME Loader).

### Giai đoạn 3 — Mở rộng (**Solo-ized Features**)
1. Cho phép đi **Hang động / Phó bản** ở chế độ 1 người (tự scale số lượng & máu quái).
2. Bổ sung **Lôi đài đấu Bot AI** (mô phỏng đối thủ theo các hệ phái).
3. Bổ sung Boss thế giới theo lịch cục bộ và đưa vật phẩm hiếm (vốn chỉ giao dịch/sự kiện) vào bảng rớt Boss hoặc Shop đặc biệt.
