package fr.nix.agribot.mixin;

import fr.nix.agribot.AgriBotClient;
import net.minecraft.client.network.ClientPlayerEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Le bot marche sans jamais courir : en courant, il irait trop loin à chaque saut.
 * Le jeu fait courir le joueur dès que la touche pour avancer est pressée deux fois de suite, ou quand il a laissé « Courir : basculer » en marche.
 */
@Mixin(ClientPlayerEntity.class)
public abstract class ClientPlayerEntityMixin {
	@Inject(method = "canStartSprinting", at = @At("HEAD"), cancellable = true)
	private void agribot_neverSprint(CallbackInfoReturnable<Boolean> info) {
		if (AgriBotClient.isBotWalking()) info.setReturnValue(false);
	}
}
