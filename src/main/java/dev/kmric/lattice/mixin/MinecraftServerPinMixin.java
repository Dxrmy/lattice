package dev.kmric.lattice.mixin;

import dev.kmric.lattice.CpuTopology;
import net.minecraft.server.MinecraftServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = MinecraftServer.class, remap = false)
public abstract class MinecraftServerPinMixin {
    @Inject(method = "runServer", at = @At("HEAD"), remap = false)
    private void lattice$pinServerThread(CallbackInfo ci) {
        CpuTopology.pinCurrentThreadToPrimary("Server thread");
    }
}
