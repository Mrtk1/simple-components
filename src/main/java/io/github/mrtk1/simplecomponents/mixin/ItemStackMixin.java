package io.github.mrtk1.simplecomponents.mixin;

import io.github.mrtk1.simplecomponents.ComponentItemParser;
import io.github.mrtk1.simplecomponents.ComponentNbt;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.text.MutableText;
import net.minecraft.text.Text;
import net.minecraft.util.Rarity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Locale;

/**
 * 1.20.1'de veri bileşeni olmayan (max_stack_size, max_damage, rarity,
 * item_name, enchantment_glint_override) özellikleri eşyanın
 * {@code SimpleComponents} işaretçi NBT'sinden okur.
 */
@Mixin(ItemStack.class)
public abstract class ItemStackMixin {
	@Shadow
	public abstract NbtCompound getNbt();

	@Shadow
	public abstract boolean isEmpty();

	@Shadow
	public abstract int getMaxDamage();

	@Inject(method = "getMaxCount", at = @At("HEAD"), cancellable = true)
	private void simplecomponents$getMaxCount(CallbackInfoReturnable<Integer> cir) {
		NbtCompound nbt = getNbt();
		if (nbt == null) {
			return;
		}
		NbtCompound marker = ComponentNbt.getMarker(nbt);
		if (marker != null && marker.contains(ComponentItemParser.KEY_MAX_STACK_SIZE, NbtElement.INT_TYPE)) {
			int value = marker.getInt(ComponentItemParser.KEY_MAX_STACK_SIZE);
			cir.setReturnValue(value <= 0 ? 1 : value);
		}
	}

	@Inject(method = "getMaxDamage", at = @At("HEAD"), cancellable = true)
	private void simplecomponents$getMaxDamage(CallbackInfoReturnable<Integer> cir) {
		NbtCompound nbt = getNbt();
		if (nbt == null) {
			return;
		}
		NbtCompound marker = ComponentNbt.getMarker(nbt);
		if (marker == null) {
			return;
		}
		if (marker.contains(ComponentItemParser.KEY_NO_MAX_DAMAGE, NbtElement.BYTE_TYPE)
			&& marker.getBoolean(ComponentItemParser.KEY_NO_MAX_DAMAGE)) {
			cir.setReturnValue(0);
		} else if (marker.contains(ComponentItemParser.KEY_MAX_DAMAGE, NbtElement.INT_TYPE)) {
			cir.setReturnValue(marker.getInt(ComponentItemParser.KEY_MAX_DAMAGE));
		}
	}

	@Inject(method = "isDamageable", at = @At("HEAD"), cancellable = true)
	private void simplecomponents$isDamageable(CallbackInfoReturnable<Boolean> cir) {
		if (isEmpty()) {
			cir.setReturnValue(false);
			return;
		}
		if (getMaxDamage() <= 0) {
			cir.setReturnValue(false);
			return;
		}
		NbtCompound nbt = getNbt();
		if (nbt != null && nbt.getBoolean("Unbreakable")) {
			cir.setReturnValue(false);
			return;
		}
		cir.setReturnValue(true);
	}

	@Inject(method = "getRarity", at = @At("HEAD"), cancellable = true)
	private void simplecomponents$getRarity(CallbackInfoReturnable<Rarity> cir) {
		NbtCompound nbt = getNbt();
		if (nbt == null) {
			return;
		}
		NbtCompound marker = ComponentNbt.getMarker(nbt);
		if (marker != null && marker.contains(ComponentItemParser.KEY_RARITY, NbtElement.STRING_TYPE)) {
			try {
				cir.setReturnValue(Rarity.valueOf(marker.getString(ComponentItemParser.KEY_RARITY).toUpperCase(Locale.ROOT)));
			} catch (IllegalArgumentException ignored) {
				// Geçersiz işaretçi değeri: vanilla davranışına dön.
			}
		}
	}

	@Inject(method = "hasGlint", at = @At("HEAD"), cancellable = true)
	private void simplecomponents$hasGlint(CallbackInfoReturnable<Boolean> cir) {
		NbtCompound nbt = getNbt();
		if (nbt == null) {
			return;
		}
		NbtCompound marker = ComponentNbt.getMarker(nbt);
		if (marker != null && marker.contains(ComponentItemParser.KEY_ENCHANTMENT_GLINT_OVERRIDE, NbtElement.BYTE_TYPE)) {
			cir.setReturnValue(marker.getBoolean(ComponentItemParser.KEY_ENCHANTMENT_GLINT_OVERRIDE));
		}
	}

	@Inject(method = "getName", at = @At("HEAD"), cancellable = true)
	private void simplecomponents$getName(CallbackInfoReturnable<Text> cir) {
		NbtCompound nbt = getNbt();
		if (nbt == null) {
			return;
		}
		NbtCompound display = ComponentNbt.getDisplay(nbt);
		if (display != null && display.contains("Name", NbtElement.STRING_TYPE)) {
			// Özel ad (custom_name) her zaman item_name'in önüne geçer.
			try {
				MutableText custom = Text.Serializer.fromJson(display.getString("Name"));
				if (custom != null) {
					cir.setReturnValue(custom);
					return;
				}
			} catch (Exception ignored) {
				// Bozuk JSON: vanilla gibi davranıp aşağı devam et.
			}
		}
		NbtCompound marker = ComponentNbt.getMarker(nbt);
		if (marker != null && marker.contains(ComponentItemParser.KEY_ITEM_NAME, NbtElement.STRING_TYPE)) {
			try {
				MutableText itemName = Text.Serializer.fromJson(marker.getString(ComponentItemParser.KEY_ITEM_NAME));
				if (itemName != null) {
					cir.setReturnValue(itemName);
				}
			} catch (Exception ignored) {
				// Bozuk JSON: vanilla adına dön.
			}
		}
	}
}
