package xyz.langyo.minecraft.mcp.mod.mixin.client;

import net.minecraft.client.KeyboardHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import xyz.langyo.minecraft.mcp.common.ControlModeHelper;

@Mixin(KeyboardHandler.class)
public class KeyboardClipboardMixin {
    @Inject(method = "getClipboard", at = @At("HEAD"), cancellable = true)
    private void mcpmod$avoidReadingClipboard(CallbackInfoReturnable<String> result) {
        if (ControlModeHelper.isSyntheticInput()) result.setReturnValue("");
    }

    @Inject(method = "setClipboard", at = @At("HEAD"), cancellable = true)
    private void mcpmod$avoidWritingClipboard(String text, CallbackInfo callback) {
        if (ControlModeHelper.isSyntheticInput()) callback.cancel();
    }
}
