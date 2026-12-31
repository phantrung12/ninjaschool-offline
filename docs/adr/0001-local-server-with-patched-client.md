---
status: accepted
---

# Patched J2ME Client with External Local Offline Server

Instead of rewriting game server logic inside `NinjaSchool_251.jar` under Java 1.1 / CLDC-1.0 constraints or porting the client to a new engine, we patch only the server list/host endpoints in the `.jar` to point to `127.0.0.1` and run a local headless **Offline Server** process.

## Considered Options

- **Patched J2ME Client + Local Offline Server**: Minimal bytecode edits (server host/port only), full modern tooling for server logic, save files, and Phase 2 AI/solo features.
- **In-JAR Standalone Engine**: Intercept network classes inside the `.jar` and embed all game logic and data in Java 1.1 / CLDC-1.0 bytecode with `RecordStore` saves.
- **Full Engine Rewrite**: Extract PNGs and `/map/*` tiles and rebuild the client in Web/Unity/Desktop.

## Consequences

- Keeps 100% of the original J2ME visuals, controls, and obfuscated client rendering untouched.
- Requires running the **Offline Server** alongside the emulator (one-click script on PC; Termux or companion process on Android).
