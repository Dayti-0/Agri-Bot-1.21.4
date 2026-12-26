package fr.nix.agribot.ui.kit

import net.minecraft.item.ItemStack
import net.minecraft.registry.Registries
import net.minecraft.util.Identifier

/** Objet du jeu à dessiner. @param id Identifiant sans « minecraft: » */
fun itemStack(id: String): ItemStack = Registries.ITEM.get(Identifier.ofVanilla(id)).defaultStack
