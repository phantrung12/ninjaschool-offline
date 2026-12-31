---
status: accepted
---

# Java Offline Server with Hybrid JSON and Raw Binary Catalog Storage

We implement both the **Recording Proxy** and **Offline Server** in Java (17/21+), persisting **Offline Profiles**, **Zone Layouts**, and **Server-Only Rules** as JSON while keeping the four **Static Catalogs** as raw binary payloads captured from the wire.

## Considered Options

- **Java + Hybrid JSON / Raw Binary Blobs**: Matches J2ME `DataInputStream`/`DataOutputStream` and modified UTF-8 natively, avoids reverse-serializing complex sprite/effect binary blobs, and keeps editable gameplay tables human-readable.
- **Node.js / Python + SQLite**: Faster initial proxy scripting, but requires custom modified-UTF-8/signed-byte codecs and introduces binary/runtime friction on Android Termux.
- **Full JSON Deserialization of Static Catalogs**: Requires maintaining exact encoders for `nj_arrow`, `nj_effect`, `nj_image`, `nj_part`, and `nj_skill` without adding offline gameplay value.

## Consequences

- World tuning (**Progression Config**, drops, NPC shops, quests) can be edited directly in text files.
- A lightweight binary-to-JSON reference extractor is still helpful so authors can look up item, skill, NPC, and monster IDs when authoring **Server-Only Rules**.
