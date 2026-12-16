package xyz.langyo.minecraft.mcp.mod.mixin.client;

import net.minecraft.util.Util;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import xyz.langyo.minecraft.mcp.common.ControlModeHelper;

@Mixin(Util.OS.class)
public class ExternalLinkMixin {
    @Inject(method = {"openUri", "openFile", "openPath"}, at = @At("HEAD"), cancellable = true)
    private void mcpmod$keepLinksInGame(CallbackInfo callback) {
        if (ControlModeHelper.isSyntheticInput()) callback.cancel();
    }
}
