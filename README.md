# Ninja School Offline (from `NinjaSchool_251.jar`)

Dự án chuyển đổi client J2ME **Ninja School Online v251** thành phiên bản chơi đơn offline chạy trên giả lập J2ME (**KEmulator** trên PC / **J2ME Loader** trên Android).

## Tài liệu thiết kế

- [GLOSSARY.md](./GLOSSARY.md) — Thuật ngữ miền của dự án.
- [ARCHITECTURE.md](./ARCHITECTURE.md) — Phân tích bytecode `NinjaSchool_251.jar`, kiến trúc 3 thành phần và lộ trình triển khai.
- Quyết định kiến trúc (ADR):
  - [0001 — Patched J2ME Client + External Local Offline Server](./docs/adr/0001-local-server-with-patched-client.md)
  - [0002 — Soft-Stub Online UI Server-Side & Proxy Bootstrap](./docs/adr/0002-soft-stub-online-ui-and-proxy-bootstrap.md)
  - [0003 — Java Offline Server with Hybrid JSON & Raw Catalog Blobs](./docs/adr/0003-java-server-with-json-and-raw-catalog-blobs.md)

## Thành phần Phase 1 đã triển khai

- **Client Patcher**: [ClientPatcher.java](./tools/client-patcher/src/ClientPatcher.java) — đã xuất sẵn bản patch tại [NinjaSchool_251_Offline.jar](./dist/NinjaSchool_251_Offline.jar) (trỏ về `127.0.0.1:14444`, vô hiệu hóa `NJVI.txt`/`NJEN.txt` và đổi `NJlink` -> `NJlink_off`).
- **Shared Protocol**: [Packet.java](./shared/src/nso/protocol/Packet.java), [XorCodec.java](./shared/src/nso/protocol/XorCodec.java), [JsonUtil.java](./shared/src/nso/protocol/JsonUtil.java).
- **Recording Proxy**: [RecordingProxy.java](./tools/recording-proxy/src/RecordingProxy.java) — ghi 4 gói Static Catalog (`data/catalogs/*.bin`), các `MAP_INFO` (`data/zones/`) và log phiên.
- **Offline Server (khung Solo Core)**: [OfflineServer.java](./server/src/nso/server/OfflineServer.java), [ClientSession.java](./server/src/nso/server/ClientSession.java), [ProfileRepository.java](./server/src/nso/server/ProfileRepository.java), [CatalogStore.java](./server/src/nso/server/CatalogStore.java), [GmCommandHandler.java](./server/src/nso/server/GmCommandHandler.java), [ProgressionConfig.java](./server/src/nso/server/ProgressionConfig.java).
- **Automated Tests**: [ProtocolAndServerTest.java](./tests/ProtocolAndServerTest.java).

## Hướng dẫn chạy nhanh (Windows)

1. **Build toàn bộ mã nguồn**:
   ```bat
   tools\build-all.bat
   ```
2. **Bước 1 — Chạy Recording Proxy để ghi Static Catalog từ phiên chơi hợp lệ**:
   ```bat
   tools\run-proxy.bat <upstreamHost> <upstreamPort> 14444
   ```
   Sau đó mở `dist\NinjaSchool_251_Offline.jar` bằng KEmulator / J2ME Loader và đăng nhập chơi bình thường qua các map muốn thu dữ liệu (`data\catalogs\update*.bin` và `data\zones\` sẽ tự động được ghi).
3. **Bước 2 — Chạy Offline Server**:
   ```bat
   tools\run-offline.bat
   ```
   Mở `dist\NinjaSchool_251_Offline.jar`, nhập bất kỳ tên tài khoản nào để tạo **Offline Profile** cục bộ trong `saves\<username>.json`. Có thể chỉnh hệ số XP/drop và bật/tắt **GM Commands** (`/help`, `/addxp`, `/xu`, `/yen`, `/luong`, `/tele`, `/heal`) trong [progression.json](./config/progression.json).
