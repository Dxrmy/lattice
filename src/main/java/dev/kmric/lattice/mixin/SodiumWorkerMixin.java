package dev.kmric.lattice.mixin;

import dev.kmric.lattice.CpuTopology;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(targets = "net.caffeinemc.mods.sodium.client.render.chunk.compile.executor.ChunkBuilder$WorkerRunnable", remap = false)
public abstract class SodiumWorkerMixin {
    @Inject(method = "run", at = @At("HEAD"), remap = false)
    private void lattice$pinSodiumWorker(CallbackInfo ci) {
        CpuTopology.pinCurrentThreadToWorkers("Sodium ChunkBuilder");
    }
}
