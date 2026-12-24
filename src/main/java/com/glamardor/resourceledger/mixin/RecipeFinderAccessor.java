package com.glamardor.resourceledger.mixin;

import net.minecraft.item.Item;
import net.minecraft.recipe.RecipeFinder;
import net.minecraft.recipe.RecipeMatcher;
import net.minecraft.registry.entry.RegistryEntry;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(RecipeFinder.class)
public interface RecipeFinderAccessor {
	@Accessor("recipeMatcher")
	RecipeMatcher<RegistryEntry<Item>> resourceledger$matcher();
}
