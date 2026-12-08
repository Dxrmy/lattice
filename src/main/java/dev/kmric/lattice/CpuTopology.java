package dev.kmric.lattice;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.foreign.ValueLayout;
import java.lang.invoke.MethodHandle;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeMap;

/**
 * Dynamically detects Windows CPU L3-cache (CCD) and hybrid P/E-core topology
 * using kernel32.dll GetLogicalProcessorInformationEx via Java 25 FFM API.
 */
public final class CpuTopology {
    private static final Logger LOGGER = LoggerFactory.getLogger("lattice");

    private static final int RELATION_PROCESSOR_CORE = 0;
    private static final int RELATION_CACHE = 2;

    private static final boolean SUPPORTED;
    private static final long PRIMARY_MASK;
    private static final long WORKER_MASK;
    private static final String TOPOLOGY_DESC;

    private static MethodHandle getCurrentThread;
    private static MethodHandle setThreadAffinityMask;

    static {
        boolean ok = false;
        long pMask = 0L;
        long wMask = 0L;
        String desc = "none";

        String os = System.getProperty("os.name", "").toLowerCase();
        if (os.contains("win")) {
            try {
                Linker linker = Linker.nativeLinker();
                SymbolLookup kernel32 = SymbolLookup.libraryLookup("kernel32.dll", Arena.global());

                getCurrentThread = linker.downcallHandle(
                        kernel32.find("GetCurrentThread").orElseThrow(),
                        FunctionDescriptor.of(ValueLayout.ADDRESS)
                );
                setThreadAffinityMask = linker.downcallHandle(
                        kernel32.find("SetThreadAffinityMask").orElseThrow(),
                        FunctionDescriptor.of(ValueLayout.JAVA_LONG, ValueLayout.ADDRESS, ValueLayout.JAVA_LONG)
                );
                MethodHandle getLogicalProcInfoEx = linker.downcallHandle(
                        kernel32.find("GetLogicalProcessorInformationEx").orElseThrow(),
                        FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.ADDRESS)
                );

                // 1. Try L3 cache topology (dual-CCD Ryzen / X3D)
                Map<Long, Integer> l3MaskToSize = queryL3Caches(getLogicalProcInfoEx);
                if (l3MaskToSize.size() >= 2) {
                    long bestMask = 0L;
                    int bestSize = -1;
                    for (Map.Entry<Long, Integer> e : l3MaskToSize.entrySet()) {
                        if (e.getValue() > bestSize) {
                            bestSize = e.getValue();
                            bestMask = e.getKey();
                        }
                    }
                    long otherMask = 0L;
                    for (long m : l3MaskToSize.keySet()) {
                        if (m != bestMask) otherMask |= m;
                    }
                    if (bestMask != 0L && otherMask != 0L) {
                        pMask = bestMask;
                        wMask = otherMask;
                        ok = true;
                        desc = String.format("Multi-CCD (%d L3 groups, primary=%dMB mask=0x%X, workers=0x%X)",
                                l3MaskToSize.size(), bestSize / (1024 * 1024), pMask, wMask);
                    }
                } else {
                    // 2. Fallback: hybrid P-core / E-core topology (Intel 12th-15th gen / Core Ultra)
                    TreeMap<Integer, Long> effClassToMask = queryEfficiencyClasses(getLogicalProcInfoEx);
                    if (effClassToMask.size() >= 2) {
                        pMask = effClassToMask.lastEntry().getValue();
                        long other = 0L;
                        int highest = effClassToMask.lastKey();
                        for (Map.Entry<Integer, Long> e : effClassToMask.entrySet()) {
                            if (e.getKey() != highest) other |= e.getValue();
                        }
                        if (pMask != 0L && other != 0L) {
                            wMask = other;
                            ok = true;
                            desc = String.format("Hybrid P/E-core (P-cores=0x%X, E-cores=0x%X)", pMask, wMask);
                        }
                    } else {
                        desc = "Homogeneous single-CCD CPU (no pinning needed)";
                    }
                }
            } catch (Throwable t) {
                desc = "Unavailable: " + t.getClass().getSimpleName() + ": " + t.getMessage();
            }
        }

        SUPPORTED = ok;
        PRIMARY_MASK = pMask;
        WORKER_MASK = wMask;
        TOPOLOGY_DESC = desc;
        LOGGER.info("[Lattice] CPU topology: {}", TOPOLOGY_DESC);
    }

    private CpuTopology() {}

    private static Map<Long, Integer> queryL3Caches(MethodHandle fn) throws Throwable {
        Map<Long, Integer> result = new LinkedHashMap<>();
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment buf = fetchTopologyBuffer(arena, fn, RELATION_CACHE);
            if (buf == null) return result;
            long len = buf.byteSize();
            long pos = 0;
            while (pos + 48 <= len) {
                int rel = buf.get(ValueLayout.JAVA_INT, pos);
                int size = buf.get(ValueLayout.JAVA_INT, pos + 4);
                if (size <= 0 || pos + size > len) break;
                if (rel == RELATION_CACHE) {
                    int level = buf.get(ValueLayout.JAVA_BYTE, pos + 8) & 0xFF;
                    int cacheSize = buf.get(ValueLayout.JAVA_INT, pos + 12);
                    long mask = buf.get(ValueLayout.JAVA_LONG, pos + 40);
                    short group = buf.get(ValueLayout.JAVA_SHORT, pos + 48);
                    if (level == 3 && group == 0 && mask != 0L) {
                        result.putIfAbsent(mask, cacheSize);
                    }
                }
                pos += size;
            }
        }
        return result;
    }

    private static TreeMap<Integer, Long> queryEfficiencyClasses(MethodHandle fn) throws Throwable {
        TreeMap<Integer, Long> result = new TreeMap<>();
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment buf = fetchTopologyBuffer(arena, fn, RELATION_PROCESSOR_CORE);
            if (buf == null) return result;
            long len = buf.byteSize();
            long pos = 0;
            while (pos + 42 <= len) {
                int rel = buf.get(ValueLayout.JAVA_INT, pos);
                int size = buf.get(ValueLayout.JAVA_INT, pos + 4);
                if (size <= 0 || pos + size > len) break;
                if (rel == RELATION_PROCESSOR_CORE) {
                    int effClass = buf.get(ValueLayout.JAVA_BYTE, pos + 9) & 0xFF;
                    long mask = buf.get(ValueLayout.JAVA_LONG, pos + 32);
                    short group = buf.get(ValueLayout.JAVA_SHORT, pos + 40);
                    if (group == 0 && mask != 0L) {
                        result.merge(effClass, mask, (a, b) -> a | b);
                    }
                }
                pos += size;
            }
        }
        return result;
    }

    private static MemorySegment fetchTopologyBuffer(Arena arena, MethodHandle fn, int relation) throws Throwable {
        MemorySegment lenSeg = arena.allocate(ValueLayout.JAVA_INT);
        lenSeg.set(ValueLayout.JAVA_INT, 0, 0);
        int ignored = (int) fn.invokeExact(relation, MemorySegment.NULL, lenSeg);
        int needed = lenSeg.get(ValueLayout.JAVA_INT, 0);
        if (needed <= 0) return null;
        MemorySegment buf = arena.allocate(needed, 8);
        int ok = (int) fn.invokeExact(relation, buf, lenSeg);
        return ok != 0 ? buf : null;
    }

    public static void pinCurrentThreadToPrimary(String label) {
        if (!SUPPORTED || PRIMARY_MASK == 0L) return;
        pinCurrentThread(PRIMARY_MASK, label, "primary");
    }

    public static void pinCurrentThreadToWorkers(String label) {
        if (!SUPPORTED || WORKER_MASK == 0L) return;
        pinCurrentThread(WORKER_MASK, label, "workers");
    }

    public static Runnable wrapWorkerRunnable(String label, Runnable original) {
        if (original == null || !SUPPORTED || WORKER_MASK == 0L) return original;
        return () -> {
            pinCurrentThreadToWorkers(label);
            original.run();
        };
    }

    private static void pinCurrentThread(long mask, String label, String tier) {
        try {
            MemorySegment handle = (MemorySegment) getCurrentThread.invokeExact();
            long prev = (long) setThreadAffinityMask.invokeExact(handle, mask);
            if (prev != 0L) {
                LOGGER.info("[Lattice] Pinned '{}' ({}) -> {} (mask 0x{})",
                        label, Thread.currentThread().getName(), tier, Long.toHexString(mask));
            }
        } catch (Throwable ignored) {}
    }

    public static String describe() {
        return TOPOLOGY_DESC;
    }

    public static void main(String[] args) {
        System.out.println("Lattice self-test -> " + describe());
    }
}
