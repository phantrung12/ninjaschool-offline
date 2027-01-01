---
summary: Project testing rules for running targeted per-task tests without re-running the entire suite.
---

# Project Rules

## Testing Policy

- When completing a task or bugfix and adding a test in `tests/ProtocolAndServerTest.java`, **only run the test(s) for that specific task** by passing the test method name(s) as CLI arguments to `ProtocolAndServerTest`, e.g.:
  ```powershell
  java -cp "build\classes;build\test-classes" ProtocolAndServerTest <testMethodName>
  ```
- **Do not re-run the entire test suite** (`ProtocolAndServerTest` with no arguments) after every individual task unless the user explicitly asks for a full regression run.
