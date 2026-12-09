package dev.kmric.lattice;

import net.fabricmc.api.ClientModInitializer;
import net.minecraft.util.Util;

import java.lang.reflect.Field;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;

public final class LatticeClient implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        CpuTopology.pinCurrentThreadToPrimary("Render thread");
        scheduleBackgroundPoolPinning();
    }

    private static void scheduleBackgroundPoolPinning() {
        Thread watcher = new Thread(() -> {
            int[] delaysMs = { 3000, 12000 };
            for (int delay : delaysMs) {
                try {
                    Thread.sleep(delay);
                } catch (InterruptedException e) {
                    return;
                }
                pinVanillaBackgroundPool();
                pinC2meGlobalExecutor();
            }
        }, "Lattice-Pool-Pinner");
        watcher.setDaemon(true);
        watcher.setPriority(Thread.MIN_PRIORITY);
        watcher.start();
    }

    private static void pinPool(Executor exec, String label) {
        int count = Math.max(4, Runtime.getRuntime().availableProcessors());
        CountDownLatch release = new CountDownLatch(1);
        for (int i = 0; i < count; i++) {
            exec.execute(() -> {
                CpuTopology.pinCurrentThreadToWorkers(label);
                try {
                    release.await(150, TimeUnit.MILLISECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            });
        }
        try {
            Thread.sleep(50);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            release.countDown();
        }
    }

    private static void pinVanillaBackgroundPool() {
        try {
            pinPool(Util.backgroundExecutor(), "Worker-Main");
        } catch (Throwable ignored) {}
    }

    private static void pinC2meGlobalExecutor() {
        try {
            Class<?> cls = Class.forName("com.ishland.c2me.base.common.GlobalExecutors");
            for (String fieldName : new String[] { "prioritizedScheduler", "invokingExecutor", "executor" }) {
                try {
                    Field f = cls.getField(fieldName);
                    Object obj = f.get(null);
                    if (obj instanceof Executor exec) {
                        pinPool(exec, "C2ME");
                    }
                } catch (NoSuchFieldException ignored) {}
            }
        } catch (Throwable ignored) {}
    }
}
