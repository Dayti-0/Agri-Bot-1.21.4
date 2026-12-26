package fr.nix.agribot.mixin;

import net.minecraft.client.MinecraftClient;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** Donne accès au clic droit du jeu : le même code que lorsque le joueur clique lui-même. */
@Mixin(MinecraftClient.class)
public interface MinecraftClientAccessor {
	@Invoker("doItemUse")
	void agribot_useItem();
}
