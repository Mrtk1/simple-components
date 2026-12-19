package io.github.mrtk1.simplecomponents;

import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.Dynamic2CommandExceptionType;
import com.mojang.brigadier.exceptions.DynamicCommandExceptionType;
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType;
import net.minecraft.item.Item;
import net.minecraft.nbt.AbstractNbtNumber;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtList;
import net.minecraft.nbt.NbtString;
import net.minecraft.nbt.StringNbtReader;
import net.minecraft.registry.Registries;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;

import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * {@code <item>[bileşen=değer, !bileşen, ...]} sözdizimini ayrıştırır ve
 * 1.20.1 NBT'sine uygular. Geriye dönük uyumluluk için klasik
 * {@code <item>{NBT}} sözdizimi de desteklenir.
 */
public final class ComponentItemParser {
	private static final DynamicCommandExceptionType ERROR_UNKNOWN_ITEM =
		new DynamicCommandExceptionType(id -> Text.translatable("commands.simplecomponents.unknown_item", id));
	private static final DynamicCommandExceptionType ERROR_UNKNOWN_COMPONENT =
		new DynamicCommandExceptionType(id -> Text.translatable("commands.simplecomponents.unknown_component", id));
	private static final DynamicCommandExceptionType ERROR_REPEATED_COMPONENT =
		new DynamicCommandExceptionType(id -> Text.translatable("commands.simplecomponents.repeated_component", id));
	private static final SimpleCommandExceptionType ERROR_EXPECTED_COMPONENT =
		new SimpleCommandExceptionType(Text.translatable("commands.simplecomponents.expected_component"));
	private static final DynamicCommandExceptionType ERROR_EXPECTED_ASSIGNMENT =
		new DynamicCommandExceptionType(id -> Text.translatable("commands.simplecomponents.expected_assignment", id));
	private static final SimpleCommandExceptionType ERROR_EXPECTED_SEPARATOR =
		new SimpleCommandExceptionType(Text.translatable("commands.simplecomponents.expected_separator"));
	private static final SimpleCommandExceptionType ERROR_STACK_DAMAGE =
		new SimpleCommandExceptionType(Text.translatable("commands.simplecomponents.conflict.stack_size_damage"));
	private static final SimpleCommandExceptionType ERROR_DAMAGE_NOT_DAMAGEABLE =
		new SimpleCommandExceptionType(Text.translatable("commands.simplecomponents.damage.not_damageable"));
	private static final Dynamic2CommandExceptionType ERROR_DAMAGE_TOO_HIGH =
		new Dynamic2CommandExceptionType((damage, max) -> Text.translatable("commands.simplecomponents.damage.too_high", damage, max));

	// İşaretçi (geriye dönük uyumluluk için 1.20.1'de karşılığı olmayan bileşenler)
	public static final String KEY_MAX_STACK_SIZE = "max_stack_size";
	public static final String KEY_MAX_DAMAGE = "max_damage";
	public static final String KEY_NO_MAX_DAMAGE = "no_max_damage";
	public static final String KEY_RARITY = "rarity";
	public static final String KEY_ITEM_NAME = "item_name";
	public static final String KEY_ENCHANTMENT_GLINT_OVERRIDE = "enchantment_glint_override";

	/** Desteklenen bileşen adları (görülme sırası korunur). */
	public static final List<String> KNOWN_COMPONENTS = List.of(
		"max_stack_size",
		"max_damage",
		"damage",
		"unbreakable",
		"enchantments",
		"stored_enchantments",
		"custom_name",
		"item_name",
		"lore",
		"rarity",
		"repair_cost",
		"custom_data",
		"enchantment_glint_override",
		"dyed_color"
	);

	private static final Set<String> KNOWN_COMPONENT_SET = new LinkedHashSet<>(KNOWN_COMPONENTS);
	private static final Set<String> RARITIES = Set.of("common", "uncommon", "rare", "epic");

	private ComponentItemParser() {
	}

	public static ComponentItemInput parse(StringReader reader) throws CommandSyntaxException {
		Identifier itemId = Identifier.fromCommandInput(reader);
		Item item = Registries.ITEM.getOrEmpty(itemId)
			.orElseThrow(() -> ERROR_UNKNOWN_ITEM.createWithContext(reader, itemId.toString()));

		NbtCompound base = null;
		if (reader.canRead() && reader.peek() == '{') {
			// Klasik 1.20.1 sözdizimi: minecraft:diamond_sword{Enchantments:[...]}
			base = new StringNbtReader(reader).parseCompound();
		}

		boolean hasComponents = reader.canRead() && reader.peek() == '[';
		if (!hasComponents) {
			return new ComponentItemInput(item, base);
		}

		NbtCompound root = base != null ? base.copy() : new NbtCompound();
		Set<String> customDataKeys = new LinkedHashSet<>();
		parseComponentList(reader, item, root, customDataKeys);
		validate(reader, item, root);
		ComponentNbt.cleanup(root);
		return new ComponentItemInput(item, root.isEmpty() ? null : root);
	}

	private static void parseComponentList(StringReader reader, Item item, NbtCompound root, Set<String> customDataKeys) throws CommandSyntaxException {
		reader.expect('[');
		skipWhitespace(reader);
		if (reader.canRead() && reader.peek() == ']') {
			reader.skip();
			return;
		}

		Set<String> seen = new HashSet<>();
		while (true) {
			skipWhitespace(reader);
			if (!reader.canRead()) {
				throw ERROR_EXPECTED_COMPONENT.createWithContext(reader);
			}
			boolean removal = false;
			if (reader.peek() == '!') {
				removal = true;
				reader.skip();
			}
			Identifier rawName = Identifier.fromCommandInput(reader);
			if (!"minecraft".equals(rawName.getNamespace()) || !KNOWN_COMPONENT_SET.contains(rawName.getPath())) {
				throw ERROR_UNKNOWN_COMPONENT.createWithContext(reader, rawName.toString());
			}
			String name = rawName.getPath();
			if (!seen.add(name)) {
				throw ERROR_REPEATED_COMPONENT.createWithContext(reader, name);
			}

			if (removal) {
				applyRemoval(name, root, customDataKeys);
			} else {
				skipWhitespace(reader);
				if (!reader.canRead() || reader.peek() != '=') {
					throw ERROR_EXPECTED_ASSIGNMENT.createWithContext(reader, name);
				}
				reader.skip();
				skipWhitespace(reader);
				SnbtParser.Node value = SnbtParser.parseElement(reader);
				applyComponent(reader, name, value, item, root, customDataKeys);
			}

			skipWhitespace(reader);
			if (!reader.canRead()) {
				throw ERROR_EXPECTED_SEPARATOR.createWithContext(reader);
			}
			char c = reader.peek();
			if (c == ',') {
				reader.skip();
				skipWhitespace(reader);
				if (reader.canRead() && reader.peek() == ']') {
					throw ERROR_EXPECTED_COMPONENT.createWithContext(reader);
				}
				continue;
			}
			if (c == ']') {
				reader.skip();
				return;
			}
			throw ERROR_EXPECTED_SEPARATOR.createWithContext(reader);
		}
	}

	private static void skipWhitespace(StringReader reader) {
		while (reader.canRead() && Character.isWhitespace(reader.peek())) {
			reader.skip();
		}
	}

	// ------------------------------------------------------------------
	// !bileşen (kaldırma)
	// ------------------------------------------------------------------

	private static void applyRemoval(String name, NbtCompound root, Set<String> customDataKeys) {
		switch (name) {
			case "max_stack_size" -> ComponentNbt.getOrCreateMarker(root).putInt(KEY_MAX_STACK_SIZE, 0);
			case "max_damage" -> {
				NbtCompound marker = ComponentNbt.getOrCreateMarker(root);
				marker.remove(KEY_MAX_DAMAGE);
				marker.putBoolean(KEY_NO_MAX_DAMAGE, true);
			}
			case "damage" -> {
				root.remove("Damage");
				customDataKeys.remove("Damage");
			}
			case "unbreakable" -> {
				root.remove("Unbreakable");
				customDataKeys.remove("Unbreakable");
			}
			case "enchantments" -> {
				root.remove("Enchantments");
				customDataKeys.remove("Enchantments");
			}
			case "stored_enchantments" -> {
				root.remove("StoredEnchantments");
				customDataKeys.remove("StoredEnchantments");
			}
			case "custom_name" -> removeDisplay(root, "Name", customDataKeys);
			case "item_name" -> {
				NbtCompound marker = ComponentNbt.getMarker(root);
				if (marker != null) {
					marker.remove(KEY_ITEM_NAME);
				}
			}
			case "lore" -> removeDisplay(root, "Lore", customDataKeys);
			case "rarity" -> ComponentNbt.getOrCreateMarker(root).putString(KEY_RARITY, "common");
			case "repair_cost" -> {
				root.remove("RepairCost");
				customDataKeys.remove("RepairCost");
			}
			case "custom_data" -> {
				for (String key : customDataKeys) {
					root.remove(key);
				}
				customDataKeys.clear();
			}
			case "enchantment_glint_override" -> {
				NbtCompound marker = ComponentNbt.getMarker(root);
				if (marker != null) {
					marker.remove(KEY_ENCHANTMENT_GLINT_OVERRIDE);
				}
			}
			case "dyed_color" -> removeDisplay(root, "color", customDataKeys);
			default -> {
				// KNOWN_COMPONENT_SET sayesinde buraya ulaşılmaz.
			}
		}
	}

	private static void removeDisplay(NbtCompound root, String key, Set<String> customDataKeys) {
		NbtCompound display = ComponentNbt.getDisplay(root);
		if (display != null) {
			display.remove(key);
			if (display.isEmpty()) {
				root.remove("display");
				customDataKeys.remove("display");
			}
		}
	}

	// ------------------------------------------------------------------
	// bileşen=değer
	// ------------------------------------------------------------------

	private static void applyComponent(StringReader reader, String name, SnbtParser.Node value, Item item, NbtCompound root, Set<String> customDataKeys) throws CommandSyntaxException {
		switch (name) {
			case "max_stack_size" -> {
				int size = ComponentNbt.requireInt(reader, value, name, 1, 99);
				ComponentNbt.getOrCreateMarker(root).putInt(KEY_MAX_STACK_SIZE, size);
			}
			case "max_damage" -> {
				int maxDamage = ComponentNbt.requireInt(reader, value, name, 1, Integer.MAX_VALUE);
				NbtCompound marker = ComponentNbt.getOrCreateMarker(root);
				marker.remove(KEY_NO_MAX_DAMAGE);
				marker.putInt(KEY_MAX_DAMAGE, maxDamage);
			}
			case "damage" -> {
				int damage = ComponentNbt.requireInt(reader, value, name, 0, Integer.MAX_VALUE);
				root.putInt("Damage", damage);
				customDataKeys.remove("Damage");
			}
			case "unbreakable" -> {
				boolean unbreakable;
				if (value instanceof SnbtParser.CompoundNode) {
					unbreakable = true;
				} else {
					unbreakable = ComponentNbt.requireBoolean(reader, value, name);
				}
				if (unbreakable) {
					root.putBoolean("Unbreakable", true);
				} else {
					root.remove("Unbreakable");
				}
				customDataKeys.remove("Unbreakable");
			}
			case "enchantments" -> setEnchantments(reader, value, root, "Enchantments", name, customDataKeys);
			case "stored_enchantments" -> setEnchantments(reader, value, root, "StoredEnchantments", name, customDataKeys);
			case "custom_name" -> {
				String json = ComponentNbt.toTextJson(reader, value, name);
				ComponentNbt.getOrCreateDisplay(root).putString("Name", json);
				customDataKeys.remove("display");
			}
			case "item_name" -> {
				String json = ComponentNbt.toTextJson(reader, value, name);
				ComponentNbt.getOrCreateMarker(root).putString(KEY_ITEM_NAME, json);
			}
			case "lore" -> {
				SnbtParser.ListNode listNode = ComponentNbt.requireList(reader, value, name);
				NbtList lore = new NbtList();
				for (SnbtParser.Node line : listNode.items) {
					lore.add(NbtString.of(ComponentNbt.toTextJson(reader, line, name)));
				}
				if (lore.isEmpty()) {
					removeDisplay(root, "Lore", customDataKeys);
				} else {
					ComponentNbt.getOrCreateDisplay(root).put("Lore", lore);
					customDataKeys.remove("display");
				}
			}
			case "rarity" -> {
				String rarity = ComponentNbt.requireString(reader, value, name).toLowerCase(Locale.ROOT);
				if (!RARITIES.contains(rarity)) {
					throw ComponentNbt.INVALID_VALUE.createWithContext(reader, name, "expected one of common, uncommon, rare, epic");
				}
				ComponentNbt.getOrCreateMarker(root).putString(KEY_RARITY, rarity);
			}
			case "repair_cost" -> {
				int cost = ComponentNbt.requireInt(reader, value, name, 0, Integer.MAX_VALUE);
				root.putInt("RepairCost", cost);
				customDataKeys.remove("RepairCost");
			}
			case "custom_data" -> {
				SnbtParser.CompoundNode compound = ComponentNbt.requireCompound(reader, value, name);
				for (var entry : compound.entries.entrySet()) {
					root.put(entry.getKey(), ComponentNbt.toNbt(reader, entry.getValue(), name));
					customDataKeys.add(entry.getKey());
				}
			}
			case "enchantment_glint_override" -> {
				boolean glint = ComponentNbt.requireBoolean(reader, value, name);
				ComponentNbt.getOrCreateMarker(root).putBoolean(KEY_ENCHANTMENT_GLINT_OVERRIDE, glint);
			}
			case "dyed_color" -> {
				int rgb;
				if (value instanceof SnbtParser.CompoundNode compound) {
					SnbtParser.Node rgbNode = compound.get("rgb");
					if (rgbNode == null) {
						throw ComponentNbt.INVALID_VALUE.createWithContext(reader, name, "missing 'rgb' field");
					}
					rgb = ComponentNbt.requireInt(reader, rgbNode, name, 0, 0xFFFFFF);
				} else {
					rgb = ComponentNbt.requireInt(reader, value, name, 0, 0xFFFFFF);
				}
				ComponentNbt.getOrCreateDisplay(root).putInt("color", rgb);
				customDataKeys.remove("display");
			}
			default -> {
				// KNOWN_COMPONENT_SET sayesinde buraya ulaşılmaz.
			}
		}
	}

	private static void setEnchantments(StringReader reader, SnbtParser.Node value, NbtCompound root, String nbtKey, String component, Set<String> customDataKeys) throws CommandSyntaxException {
		SnbtParser.CompoundNode mapNode = ComponentNbt.requireCompound(reader, value, component);

		// 26.3'te bileşen {levels:{...}, show_in_tooltip:...} biçiminde de yazılabilir.
		SnbtParser.Node levelsNode = mapNode.get("levels");
		if (levelsNode instanceof SnbtParser.CompoundNode levels
			&& mapNode.entries.keySet().stream().allMatch(k -> k.equals("levels") || k.equals("show_in_tooltip"))) {
			mapNode = levels;
		}

		NbtList list = new NbtList();
		for (var entry : mapNode.entries.entrySet()) {
			Identifier enchantmentId = parseResourceId(entry.getKey());
			if (enchantmentId == null || !Registries.ENCHANTMENT.containsId(enchantmentId)) {
				throw ComponentNbt.INVALID_VALUE.createWithContext(reader, component, "unknown enchantment '" + entry.getKey() + "'");
			}
			int level = ComponentNbt.requireInt(reader, entry.getValue(), component, 1, 255);
			NbtCompound entryNbt = new NbtCompound();
			entryNbt.putString("id", enchantmentId.toString());
			entryNbt.putInt("lvl", level);
			list.add(entryNbt);
		}
		if (list.isEmpty()) {
			root.remove(nbtKey);
		} else {
			root.put(nbtKey, list);
		}
		customDataKeys.remove(nbtKey);
	}

	private static Identifier parseResourceId(String raw) {
		if (raw == null || raw.isEmpty()) {
			return null;
		}
		String normalized = raw.indexOf(':') >= 0 ? raw : "minecraft:" + raw;
		return Identifier.tryParse(normalized);
	}

	// ------------------------------------------------------------------
	// Doğrulama (26.3 ItemStack.validateComponents benzeri)
	// ------------------------------------------------------------------

	private static void validate(StringReader reader, Item item, NbtCompound root) throws CommandSyntaxException {
		int maxStack = effectiveMaxCount(root, item);
		int maxDamage = effectiveMaxDamage(root, item);

		if (maxDamage > 0 && maxStack > 1) {
			throw ERROR_STACK_DAMAGE.createWithContext(reader);
		}

		NbtElement damageElement = root.get("Damage");
		if (damageElement instanceof AbstractNbtNumber damageNumber) {
			int damage = damageNumber.intValue();
			if (damage < 0) {
				throw ComponentNbt.INVALID_VALUE.createWithContext(reader, "damage", "must be at least 0");
			}
			if (maxDamage <= 0) {
				if (damage > 0) {
					throw ERROR_DAMAGE_NOT_DAMAGEABLE.createWithContext(reader);
				}
			} else if (damage >= maxDamage) {
				throw ERROR_DAMAGE_TOO_HIGH.createWithContext(reader, damage, maxDamage);
			}
		}
	}

	public static int effectiveMaxCount(NbtCompound root, Item item) {
		NbtCompound marker = root == null ? null : ComponentNbt.getMarker(root);
		if (marker != null && marker.contains(KEY_MAX_STACK_SIZE, NbtElement.INT_TYPE)) {
			int value = marker.getInt(KEY_MAX_STACK_SIZE);
			return value <= 0 ? 1 : value;
		}
		return item.getMaxCount();
	}

	public static int effectiveMaxDamage(NbtCompound root, Item item) {
		NbtCompound marker = root == null ? null : ComponentNbt.getMarker(root);
		if (marker != null) {
			if (marker.contains(KEY_NO_MAX_DAMAGE, NbtElement.BYTE_TYPE) && marker.getBoolean(KEY_NO_MAX_DAMAGE)) {
				return 0;
			}
			if (marker.contains(KEY_MAX_DAMAGE, NbtElement.INT_TYPE)) {
				return marker.getInt(KEY_MAX_DAMAGE);
			}
		}
		return item.getMaxDamage();
	}
}
