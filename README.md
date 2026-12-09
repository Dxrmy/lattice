<div align="center">

<img width="100%" src="docs/banner.png" alt="Lattice Banner">

<p><b>Lattice</b> is a client-side Fabric mod that dynamically detects your Windows CPU topology and pins the threads that matter to the right cores &mdash; primary L3/CCD cluster for render and server, secondary cluster for background workers.</p>

<p>
  <img src="https://img.shields.io/badge/Minecraft-26.3-4CAF50?style=for-the-badge&logo=minecraft&logoColor=white" alt="Minecraft 26.3" />
  <img src="https://img.shields.io/badge/Fabric-0.16+-2196F3?style=for-the-badge" alt="Fabric 0.16+" />
  <img src="https://img.shields.io/badge/Java-25-ED8B00?style=for-the-badge&logo=openjdk&logoColor=white" alt="Java 25" />
  <img src="https://img.shields.io/badge/Windows-Only-0078D4?style=for-the-badge&logo=windows&logoColor=white" alt="Windows Only" />
</p>

</div>

---

<div align="center">
  <h2>What It Does</h2>
  <p>
    <b>Topology Detection</b>: queries <code>kernel32.dll</code> via the Java 25 FFM API (<code>GetLogicalProcessorInformationEx</code>) to map L3 cache groups (CCDs) and hybrid P-core / E-core efficiency classes at startup.<br>
    <b>Dual-CCD Ryzen &amp; X3D</b>: when two or more L3 groups exist, prefers the largest cache group as the primary cluster (X3D V-Cache aware) and the remaining groups as workers.<br>
    <b>Intel Hybrid Aware</b>: on CPUs without split L3 groups, selects the highest efficiency class as primary (P-cores) and the remainder as workers (E-cores).<br>
    <b>Primary-Core Pinning</b>: pins the <b>Render thread</b> and <b>Server thread</b> to the primary L3/P-core cluster.<br>
    <b>Worker Pinning</b>: pins Sodium's <code>ChunkBuilder</code> workers, vanilla <code>Worker-Main</code>, and C2ME's global executors to the secondary cluster, avoiding cross-die cache thrashing.<br>
    <b>Safe by Default</b>: homogeneous single-CCD CPUs and non-Windows systems are detected and left unpinned &mdash; no-op instead of a crash.
  </p>
</div>

---

<div align="center">
  <h2>Quick Install</h2>
  <p>
    Requires <b>Minecraft 26.3</b>, <b>Fabric Loader (&gt;= 0.16.0)</b>, and <b>Java 25</b> (FFM API).<br>
    <i>(Optional: <b>Sodium</b> and <b>C2ME</b> &mdash; their workers are pinned only when detected.)</i><br><br>
    Download <code>lattice-1.1.0.jar</code> from <a href="https://github.com/Dxrmy/lattice/releases">Releases</a> and drop it into <code>.minecraft/mods/</code>.
  </p>
</div>

---

<details>
<summary><strong>Technical Details &amp; Building from Source</strong></summary>

- <code>CpuTopology</code> resolves <code>GetCurrentThread</code>, <code>SetThreadAffinityMask</code>, and <code>GetLogicalProcessorInformationEx</code> from <code>kernel32.dll</code> and stores the primary/worker affinity masks once at class-load.
- <code>LatticeClient</code> pins the render thread immediately and schedules worker pinning at 3s and 12s (after Sodium/C2ME pools exist). <code>MinecraftServerPinMixin</code> pins the server thread at <code>runServer()</code> <code>HEAD</code>; <code>SodiumWorkerMixin</code> pins each <code>ChunkBuilder</code> worker.
- <code>LatticeMixinPlugin</code> gates Sodium pinning on <code>sodium</code>; C2ME and vanilla pool pinning are reflective and fail silently when absent.
- Self-test: <code>java -cp ... dev.kmric.lattice.CpuTopology</code> prints the detected topology description.
- Targets <b>JDK 25</b> (FFM). No Gradle wrapper is committed; compile against the Minecraft <code>26.3</code> client jar, <code>fabric-loader</code>, and Mixin, then package <code>src/main/resources</code> plus the compiled classes into a jar.

</details>
