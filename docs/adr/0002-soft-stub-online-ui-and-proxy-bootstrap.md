---
status: accepted
---

# Soft-Stub Online Actions Server-Side and Bootstrap Data via Passive Proxy

Rather than stripping multiplayer buttons out of the obfuscated 252 KB `dg.class` UI or manually transcribing all items, skills, and maps, we leave the **J2ME Client** interface intact—returning local offline notices for **Online-Only Stubs** from the **Offline Server**—and capture **Static Catalogs** and **Zone Layouts** passively via a **Recording Proxy** during legitimate gameplay sessions while authoring **Server-Only Rules** locally.

## Consequences

- Multiplayer buttons remain visible in menus, which would look unexpected without this decision, but avoids brittle UI bytecode surgery and keeps future **Solo-ized Features** easy to re-enable.
- Initial world population depends on running legitimate play sessions through the **Recording Proxy** (or importing external data) before full offline play.
