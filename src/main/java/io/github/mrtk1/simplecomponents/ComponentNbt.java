package io.github.mrtk1.simplecomponents;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.Dynamic2CommandExceptionType;
import net.minecraft.nbt.AbstractNbtNumber;
import net.minecraft.nbt.NbtByte;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtList;
import net.minecraft.nbt.NbtString;
import net.minecraft.text.Text;

/**
 * SNBT AST'sini NBT'ye / 1.20.1 metin bileşeni JSON'una çeviren yardımcılar.
 */
public final class ComponentNbt {
	public static final Dynamic2CommandExceptionType INVALID_VALUE =
		new Dynamic2CommandExceptionType((component, detail) ->
			Text.translatable("commands.simplecomponents.invalid_value", component, detail));

	/** 1.20.1'de özel eşya davranışlarını taşıyan kök NBT bileşeni. */
	public static final String MARKER = "SimpleComponents";

	private static final Gson GSON = new Gson();

	private ComponentNbt() {
	}

	// ------------------------------------------------------------------
	// AST -> NBT
	// ------------------------------------------------------------------

	public static NbtElement toNbt(StringReader reader, SnbtParser.Node node, String component) throws CommandSyntaxException {
		if (node instanceof SnbtParser.PrimitiveNode primitive) {
			return primitive.nbt;
		}
		if (node instanceof SnbtParser.BooleanNode bool) {
			return NbtByte.of(bool.value);
		}
		if (node instanceof SnbtParser.CompoundNode compoundNode) {
			NbtCompound compound = new NbtCompound();
			for (var entry : compoundNode.entries.entrySet()) {
				compound.put(entry.getKey(), toNbt(reader, entry.getValue(), component));
			}
			return compound;
		}
		if (node instanceof SnbtParser.ListNode listNode) {
			NbtList list = new NbtList();
			byte elementType = 0;
			for (SnbtParser.Node item : listNode.items) {
				NbtElement converted = toNbt(reader, item, component);
				if (elementType == 0) {
					elementType = converted.getType();
				} else if (converted.getType() != elementType) {
					throw INVALID_VALUE.createWithContext(reader, component, "list elements must all have the same NBT type");
				}
				list.add(converted);
			}
			return list;
		}
		throw INVALID_VALUE.createWithContext(reader, component, "unsupported value");
	}

	// ------------------------------------------------------------------
	// AST -> JSON (metin bileşenleri)
	// ------------------------------------------------------------------

	public static JsonElement toJson(SnbtParser.Node node) {
		if (node instanceof SnbtParser.BooleanNode bool) {
			return new JsonPrimitive(bool.value);
		}
		if (node instanceof SnbtParser.PrimitiveNode primitive) {
			NbtElement nbt = primitive.nbt;
			if (nbt instanceof NbtString string) {
				return new JsonPrimitive(string.asString());
			}
			if (nbt instanceof AbstractNbtNumber number) {
				if (nbt instanceof NbtByte) {
					return new JsonPrimitive(number.byteValue());
				}
				if (nbt instanceof net.minecraft.nbt.NbtFloat) {
					return new JsonPrimitive(number.floatValue());
				}
				if (nbt instanceof net.minecraft.nbt.NbtDouble) {
					return new JsonPrimitive(number.doubleValue());
				}
				return new JsonPrimitive(number.longValue());
			}
			if (nbt instanceof NbtList nbtList) {
				JsonArray array = new JsonArray();
				for (int i = 0; i < nbtList.size(); i++) {
					array.add(nbtValueToJson(nbtList.get(i)));
				}
				return array;
			}
			if (nbt instanceof net.minecraft.nbt.NbtIntArray intArray) {
				JsonArray array = new JsonArray();
				for (int value : intArray.getIntArray()) {
					array.add(value);
				}
				return array;
			}
			if (nbt instanceof net.minecraft.nbt.NbtByteArray byteArray) {
				JsonArray array = new JsonArray();
				for (byte value : byteArray.getByteArray()) {
					array.add(value);
				}
				return array;
			}
			if (nbt instanceof net.minecraft.nbt.NbtLongArray longArray) {
				JsonArray array = new JsonArray();
				for (long value : longArray.getLongArray()) {
					array.add(value);
				}
				return array;
			}
			return new JsonPrimitive(nbt.asString());
		}
		if (node instanceof SnbtParser.CompoundNode compoundNode) {
			JsonObject object = new JsonObject();
			for (var entry : compoundNode.entries.entrySet()) {
				object.add(entry.getKey(), toJson(entry.getValue()));
			}
			return object;
		}
		if (node instanceof SnbtParser.ListNode listNode) {
			JsonArray array = new JsonArray();
			for (SnbtParser.Node item : listNode.items) {
				array.add(toJson(item));
			}
			return array;
		}
		return new JsonPrimitive("");
	}

	private static JsonElement nbtValueToJson(NbtElement nbt) {
		if (nbt instanceof NbtString string) {
			return new JsonPrimitive(string.asString());
		}
		if (nbt instanceof AbstractNbtNumber number) {
			return new JsonPrimitive(number.numberValue());
		}
		return new JsonPrimitive(nbt.asString());
	}

	/**
	 * Bir SNBT değerini 1.20.1'ün beklediği JSON metin bileşeni string'ine çevirir
	 * (ör. {@code "Excalibur"} veya {@code {"text":"Kılıç","color":"gold"}}).
	 */
	public static String toTextJson(StringReader reader, SnbtParser.Node node, String component) throws CommandSyntaxException {
		JsonElement json = toJson(node);
		boolean validShape = json.isJsonObject() || json.isJsonArray()
			|| (json.isJsonPrimitive() && json.getAsJsonPrimitive().isString());
		if (!validShape) {
			throw INVALID_VALUE.createWithContext(reader, component, "expected a text component (string, compound or list)");
		}
		String jsonString = GSON.toJson(json);
		try {
			Text.Serializer.fromJson(jsonString);
		} catch (Exception e) {
			String detail = e.getMessage() == null ? "invalid text component" : e.getMessage();
			throw INVALID_VALUE.createWithContext(reader, component, detail);
		}
		return jsonString;
	}

	// ------------------------------------------------------------------
	// Tipli değer okuyucular
	// ------------------------------------------------------------------

	public static int requireInt(StringReader reader, SnbtParser.Node node, String component, int min, int max) throws CommandSyntaxException {
		if (node instanceof SnbtParser.PrimitiveNode primitive
			&& primitive.nbt.getType() == NbtElement.INT_TYPE) {
			int value = ((AbstractNbtNumber) primitive.nbt).intValue();
			if (value < min || value > max) {
				throw INVALID_VALUE.createWithContext(reader, component, "must be between " + min + " and " + max);
			}
			return value;
		}
		throw INVALID_VALUE.createWithContext(reader, component, "expected an integer");
	}

	public static boolean requireBoolean(StringReader reader, SnbtParser.Node node, String component) throws CommandSyntaxException {
		if (node instanceof SnbtParser.BooleanNode bool) {
			return bool.value;
		}
		throw INVALID_VALUE.createWithContext(reader, component, "expected true or false");
	}

	public static String requireString(StringReader reader, SnbtParser.Node node, String component) throws CommandSyntaxException {
		if (node instanceof SnbtParser.PrimitiveNode primitive
			&& primitive.nbt instanceof NbtString string) {
			return string.asString();
		}
		throw INVALID_VALUE.createWithContext(reader, component, "expected a string");
	}

	public static SnbtParser.CompoundNode requireCompound(StringReader reader, SnbtParser.Node node, String component) throws CommandSyntaxException {
		if (node instanceof SnbtParser.CompoundNode compound) {
			return compound;
		}
		throw INVALID_VALUE.createWithContext(reader, component, "expected a compound {...}");
	}

	public static SnbtParser.ListNode requireList(StringReader reader, SnbtParser.Node node, String component) throws CommandSyntaxException {
		if (node instanceof SnbtParser.ListNode list) {
			return list;
		}
		throw INVALID_VALUE.createWithContext(reader, component, "expected a list [...]");
	}

	// ------------------------------------------------------------------
	// NBT bileşen erişimcileri
	// ------------------------------------------------------------------

	public static NbtCompound getMarker(NbtCompound root) {
		NbtElement element = root.get(MARKER);
		return element instanceof NbtCompound compound ? compound : null;
	}

	public static NbtCompound getOrCreateMarker(NbtCompound root) {
		NbtCompound marker = getMarker(root);
		if (marker == null) {
			marker = new NbtCompound();
			root.put(MARKER, marker);
		}
		return marker;
	}

	public static NbtCompound getDisplay(NbtCompound root) {
		NbtElement element = root.get("display");
		return element instanceof NbtCompound compound ? compound : null;
	}

	public static NbtCompound getOrCreateDisplay(NbtCompound root) {
		NbtCompound display = getDisplay(root);
		if (display == null) {
			display = new NbtCompound();
			root.put("display", display);
		}
		return display;
	}

	public static void cleanup(NbtCompound root) {
		NbtCompound marker = getMarker(root);
		if (marker != null && marker.isEmpty()) {
			root.remove(MARKER);
		}
		NbtCompound display = getDisplay(root);
		if (display != null && display.isEmpty()) {
			root.remove("display");
		}
	}
}
