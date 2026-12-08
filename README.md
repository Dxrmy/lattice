# Lattice

Dynamic Windows CPU topology affinity optimizer for Fabric 26.3 (Java 25).

## Features
- Detects L3 cache / CCD groups and P/E-core topology at startup via Java 25 FFM (`kernel32.dll` `GetLogicalProcessorInformationEx`).
- Pins `Render thread` and `Server thread` to the primary CCD/cache group (`CCD0`).
- Pins background worker pools (`Sodium ChunkBuilder`, vanilla `Worker-Main`, and `C2ME` global executors) to secondary CCDs/cores (`CCD1`) to avoid cross-die cache thrashing.
