package io.github.mrtk1.simplecomponents;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NbtCompound;

/**
 * Ayrıştırılmış eşya argümanı: eşya + (varsa) son NBT.
 *
 * <p>1.20.1'de veri bileşeni sistemi olmadığından tüm bileşenler NBT'ye
 * (vanilla anahtarlar + {@code SimpleComponents} işaretçi bileşeni) çevrilir.
 */
public final class ComponentItemInput {
	private final Item item;
	private final NbtCompound nbt;

	public ComponentItemInput(Item item, NbtCompound nbt) {
		this.item = item;
		this.nbt = nbt;
	}

	public Item getItem() {
		return item;
	}

	/** NBT'nin kopyasını döndürür; NBT yoksa {@code null}. */
	public NbtCompound getNbt() {
		return nbt == null ? null : nbt.copy();
	}

	/** Verilen adette yeni bir eşya yığını üretir (NBT her seferinde kopyalanır). */
	public ItemStack createStack(int count) {
		ItemStack stack = new ItemStack(item, count);
		if (nbt != null) {
			stack.setNbt(nbt.copy());
		}
		return stack;
	}
}
