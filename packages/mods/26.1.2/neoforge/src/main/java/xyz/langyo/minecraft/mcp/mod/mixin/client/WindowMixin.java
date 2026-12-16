package xyz.langyo.minecraft.mcp.mod.mixin.client;

import com.mojang.blaze3d.platform.Window;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import xyz.langyo.minecraft.mcp.common.ControlModeHelper;

@Mixin(Window.class)
public class WindowMixin {
    @Inject(method = {"toggleFullScreen", "changeFullscreenVideoMode"}, at = @At("HEAD"), cancellable = true)
    private void mcpmod$keepWindowMode(CallbackInfo callback) {
        if (ControlModeHelper.isSyntheticInput()) callback.cancel();
    }
}
