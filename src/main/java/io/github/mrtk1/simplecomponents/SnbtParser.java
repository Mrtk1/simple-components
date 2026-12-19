package io.github.mrtk1.simplecomponents;

import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.DynamicCommandExceptionType;
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType;
import net.minecraft.nbt.AbstractNbtNumber;
import net.minecraft.nbt.NbtByteArray;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtIntArray;
import net.minecraft.nbt.NbtList;
import net.minecraft.nbt.NbtLongArray;
import net.minecraft.nbt.NbtString;
import net.minecraft.text.Text;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * 26.3 tarzı, esnek SNBT okuyucu.
 *
 * <p>Standart 1.20.1 SNBT'den farklı olarak:
 * <ul>
 *   <li>Tırnaksız metin değerlerine izin verir: {@code unbreaking}, {@code epic}, {@code true}.</li>
 *   <li>Bileşen (compound) anahtarlarında hem {@code :} hem {@code =} ayırıcısını kabul eder.</li>
 *   <li>{@code {minecraft:sharpness=3}} gibi ad alanlı (namespaced) tırnaksız anahtarları tanır.</li>
 * </ul>
 *
 * <p>Sonuç olarak NBT'ye doğrudan bağlı olmayan küçük bir AST döndürür; böylece
 * metin bileşenlerindeki karışık tipli listeler (ör. lore içinde string + compound)
 * kayıpsız temsil edilebilir.
 */
public final class SnbtParser {
	private static final SimpleCommandExceptionType EXPECTED_VALUE =
		new SimpleCommandExceptionType(Text.translatable("commands.simplecomponents.snbt.expected_value"));
	private static final SimpleCommandExceptionType EXPECTED_KEY =
		new SimpleCommandExceptionType(Text.translatable("commands.simplecomponents.snbt.expected_key"));
	private static final SimpleCommandExceptionType EXPECTED_SEPARATOR =
		new SimpleCommandExceptionType(Text.translatable("commands.simplecomponents.snbt.expected_separator"));
	private static final SimpleCommandExceptionType EXPECTED_END =
		new SimpleCommandExceptionType(Text.translatable("commands.simplecomponents.snbt.expected_end"));
	private static final SimpleCommandExceptionType UNTERMINATED_STRING =
		new SimpleCommandExceptionType(Text.translatable("commands.simplecomponents.snbt.unterminated_string"));
	private static final SimpleCommandExceptionType INVALID_ESCAPE =
		new SimpleCommandExceptionType(Text.translatable("commands.simplecomponents.snbt.invalid_escape"));
	private static final DynamicCommandExceptionType INVALID_NUMBER =
		new DynamicCommandExceptionType(value -> Text.translatable("commands.simplecomponents.snbt.invalid_number", value));
	private static final DynamicCommandExceptionType INVALID_ARRAY =
		new DynamicCommandExceptionType(value -> Text.translatable("commands.simplecomponents.snbt.invalid_array", value));

	private static final Pattern INTEGER = Pattern.compile("[-+]?\\d+");
	private static final Pattern DECIMAL = Pattern.compile("[-+]?(?:\\d+\\.\\d*|\\.\\d+|\\d+)(?:[eE][-+]?\\d+)?");

	private SnbtParser() {
	}

	// ------------------------------------------------------------------
	// AST
	// ------------------------------------------------------------------

	public interface Node {
	}

	public static final class CompoundNode implements Node {
		public final Map<String, Node> entries = new LinkedHashMap<>();

		public Node get(String key) {
			return entries.get(key);
		}

		public boolean containsKey(String key) {
			return entries.containsKey(key);
		}
	}

	public static final class ListNode implements Node {
		public final List<Node> items = new ArrayList<>();
	}

	public static final class PrimitiveNode implements Node {
		public final NbtElement nbt;

		public PrimitiveNode(NbtElement nbt) {
			this.nbt = nbt;
		}
	}

	public static final class BooleanNode implements Node {
		public final boolean value;

		public BooleanNode(boolean value) {
			this.value = value;
		}
	}

	// ------------------------------------------------------------------
	// Giriş noktaları
	// ------------------------------------------------------------------

	public static Node parseElement(StringReader reader) throws CommandSyntaxException {
		skipWhitespace(reader);
		if (!reader.canRead()) {
			throw EXPECTED_VALUE.createWithContext(reader);
		}
		char c = reader.peek();
		if (c == '{') {
			return parseCompound(reader);
		}
		if (c == '[') {
			return parseListOrArray(reader);
		}
		if (c == '"' || c == '\'') {
			return new PrimitiveNode(NbtString.of(readQuoted(reader)));
		}
		String token = readValueToken(reader);
		if (token.isEmpty()) {
			throw EXPECTED_VALUE.createWithContext(reader);
		}
		return parsePrimitiveToken(reader, token);
	}

	// ------------------------------------------------------------------
	// Compound
	// ------------------------------------------------------------------

	private static CompoundNode parseCompound(StringReader reader) throws CommandSyntaxException {
		reader.skip(); // {
		skipWhitespace(reader);
		CompoundNode compound = new CompoundNode();
		if (reader.canRead() && reader.peek() == '}') {
			reader.skip();
			return compound;
		}
		while (true) {
			skipWhitespace(reader);
			if (!reader.canRead()) {
				throw EXPECTED_KEY.createWithContext(reader);
			}
			if (reader.peek() == '}') {
				reader.skip();
				return compound;
			}
			String key;
			if (reader.peek() == '"' || reader.peek() == '\'') {
				key = readQuoted(reader);
				skipWhitespace(reader);
			} else {
				key = readKey(reader);
				skipWhitespace(reader);
			}
			if (!reader.canRead() || (reader.peek() != ':' && reader.peek() != '=')) {
				throw EXPECTED_SEPARATOR.createWithContext(reader);
			}
			if (key.isEmpty()) {
				throw EXPECTED_KEY.createWithContext(reader);
			}
			reader.skip(); // : or =
			Node value = parseElement(reader);
			compound.entries.put(key, value);
			skipWhitespace(reader);
			if (!reader.canRead()) {
				throw EXPECTED_END.createWithContext(reader);
			}
			char c = reader.peek();
			if (c == ',') {
				reader.skip();
				skipWhitespace(reader);
				if (reader.canRead() && reader.peek() == '}') {
					reader.skip();
					return compound;
				}
				continue;
			}
			if (c == '}') {
				reader.skip();
				return compound;
			}
			throw EXPECTED_END.createWithContext(reader);
		}
	}

	/**
	 * Tırnaksız anahtar okur. {@code :} karakteri hem ad alanı ayırıcısı
	 * ({@code minecraft:sharpness}) hem de anahtar-değer ayırıcısı olabilir.
	 * Bu yüzden bir iki nokta üst üste gördüğümüzde ileriye bakıp karar veririz:
	 * aynı seviyede daha sonra başka bir {@code :} veya {@code =} varsa bu iki nokta
	 * anahtara aittir; yoksa ayırıcıdır.
	 */
	private static String readKey(StringReader reader) {
		StringBuilder sb = new StringBuilder();
		while (reader.canRead()) {
			char c = reader.peek();
			if (c == '=') {
				break;
			}
			if (c == ':') {
				if (isColonSeparator(reader)) {
					break;
				}
				sb.append(reader.read());
				continue;
			}
			if (c == ',' || c == '}' || c == ']' || c == '{' || c == '[' || c == '"' || c == '\'' || Character.isWhitespace(c)) {
				break;
			}
			sb.append(reader.read());
		}
		return sb.toString();
	}

	private static boolean isColonSeparator(StringReader reader) {
		String input = reader.getString();
		int i = reader.getCursor() + 1;
		while (i < input.length() && Character.isWhitespace(input.charAt(i))) {
			i++;
		}
		if (i >= input.length()) {
			return true;
		}
		char next = input.charAt(i);
		if (next == '{' || next == '[' || next == '"' || next == '\'') {
			return true;
		}
		int depth = 0;
		boolean inQuote = false;
		char quote = 0;
		for (int j = i; j < input.length(); j++) {
			char ch = input.charAt(j);
			if (inQuote) {
				if (ch == '\\') {
					j++;
				} else if (ch == quote) {
					inQuote = false;
				}
				continue;
			}
			if (ch == '"' || ch == '\'') {
				inQuote = true;
				quote = ch;
				continue;
			}
			if (ch == '{' || ch == '[') {
				depth++;
				continue;
			}
			if (ch == '}' || ch == ']') {
				if (depth == 0) {
					return true;
				}
				depth--;
				continue;
			}
			if (depth > 0) {
				continue;
			}
			if (ch == ',') {
				return true;
			}
			if (ch == ':' || ch == '=') {
				return false;
			}
		}
		return true;
	}

	// ------------------------------------------------------------------
	// List / typed array
	// ------------------------------------------------------------------

	private static Node parseListOrArray(StringReader reader) throws CommandSyntaxException {
		reader.skip(); // [
		skipWhitespace(reader);
		if (reader.canRead(2) && reader.peek(1) == ';') {
			char type = reader.peek();
			if (type == 'B' || type == 'I' || type == 'L') {
				return parseTypedArray(reader, type);
			}
		}
		ListNode list = new ListNode();
		if (reader.canRead() && reader.peek() == ']') {
			reader.skip();
			return list;
		}
		while (true) {
			list.items.add(parseElement(reader));
			skipWhitespace(reader);
			if (!reader.canRead()) {
				throw EXPECTED_END.createWithContext(reader);
			}
			char c = reader.peek();
			if (c == ',') {
				reader.skip();
				skipWhitespace(reader);
				if (reader.canRead() && reader.peek() == ']') {
					reader.skip();
					return list;
				}
				continue;
			}
			if (c == ']') {
				reader.skip();
				return list;
			}
			throw EXPECTED_END.createWithContext(reader);
		}
	}

	private static Node parseTypedArray(StringReader reader, char type) throws CommandSyntaxException {
		reader.skip(); // B / I / L
		reader.skip(); // ;
		skipWhitespace(reader);
		if (type == 'B') {
			byte[] values = new byte[0];
			List<Byte> collected = new ArrayList<>();
			while (true) {
				skipWhitespace(reader);
				if (!reader.canRead()) {
					throw EXPECTED_END.createWithContext(reader);
				}
				if (reader.peek() == ']') {
					reader.skip();
					break;
				}
				collected.add((byte) readArrayNumber(reader));
				skipWhitespace(reader);
				if (!reader.canRead()) {
					throw EXPECTED_END.createWithContext(reader);
				}
				char c = reader.peek();
				if (c == ',') {
					reader.skip();
					continue;
				}
				if (c == ']') {
					reader.skip();
					break;
				}
				throw EXPECTED_END.createWithContext(reader);
			}
			values = new byte[collected.size()];
			for (int i = 0; i < values.length; i++) {
				values[i] = collected.get(i);
			}
			return new PrimitiveNode(new NbtByteArray(values));
		}
		if (type == 'I') {
			List<Integer> collected = new ArrayList<>();
			while (true) {
				skipWhitespace(reader);
				if (!reader.canRead()) {
					throw EXPECTED_END.createWithContext(reader);
				}
				if (reader.peek() == ']') {
					reader.skip();
					break;
				}
				collected.add(readArrayNumber(reader));
				skipWhitespace(reader);
				if (!reader.canRead()) {
					throw EXPECTED_END.createWithContext(reader);
				}
				char c = reader.peek();
				if (c == ',') {
					reader.skip();
					continue;
				}
				if (c == ']') {
					reader.skip();
					break;
				}
				throw EXPECTED_END.createWithContext(reader);
			}
			int[] values = new int[collected.size()];
			for (int i = 0; i < values.length; i++) {
				values[i] = collected.get(i);
			}
			return new PrimitiveNode(new NbtIntArray(values));
		}
		List<Long> collected = new ArrayList<>();
		while (true) {
			skipWhitespace(reader);
			if (!reader.canRead()) {
				throw EXPECTED_END.createWithContext(reader);
			}
			if (reader.peek() == ']') {
				reader.skip();
				break;
			}
			collected.add((long) readArrayNumber(reader));
			skipWhitespace(reader);
			if (!reader.canRead()) {
				throw EXPECTED_END.createWithContext(reader);
			}
			char c = reader.peek();
			if (c == ',') {
				reader.skip();
				continue;
			}
			if (c == ']') {
				reader.skip();
				break;
			}
			throw EXPECTED_END.createWithContext(reader);
		}
		long[] values = new long[collected.size()];
		for (int i = 0; i < values.length; i++) {
			values[i] = collected.get(i);
		}
		return new PrimitiveNode(new NbtLongArray(values));
	}

	private static int readArrayNumber(StringReader reader) throws CommandSyntaxException {
		Node node = parseElement(reader);
		if (node instanceof PrimitiveNode primitive && primitive.nbt instanceof AbstractNbtNumber number) {
			return number.intValue();
		}
		throw INVALID_ARRAY.createWithContext(reader, reader.getRead());
	}

	// ------------------------------------------------------------------
	// Token / primitive
	// ------------------------------------------------------------------

	private static String readValueToken(StringReader reader) {
		StringBuilder sb = new StringBuilder();
		while (reader.canRead()) {
			char c = reader.peek();
			if (Character.isWhitespace(c) || c == ',' || c == ']' || c == '}') {
				break;
			}
			sb.append(reader.read());
		}
		return sb.toString();
	}

	private static Node parsePrimitiveToken(StringReader reader, String token) throws CommandSyntaxException {
		if (token.equals("true")) {
			return new BooleanNode(true);
		}
		if (token.equals("false")) {
			return new BooleanNode(false);
		}
		if (token.length() > 1) {
			char last = token.charAt(token.length() - 1);
			String body = token.substring(0, token.length() - 1);
			try {
				switch (last) {
					case 'b', 'B':
						if (INTEGER.matcher(body).matches()) {
							return new PrimitiveNode(net.minecraft.nbt.NbtByte.of(Byte.parseByte(body)));
						}
						break;
					case 's', 'S':
						if (INTEGER.matcher(body).matches()) {
							return new PrimitiveNode(net.minecraft.nbt.NbtShort.of(Short.parseShort(body)));
						}
						break;
					case 'l', 'L':
						if (INTEGER.matcher(body).matches()) {
							return new PrimitiveNode(net.minecraft.nbt.NbtLong.of(Long.parseLong(body)));
						}
						break;
					case 'f', 'F':
						if (DECIMAL.matcher(body).matches()) {
							return new PrimitiveNode(net.minecraft.nbt.NbtFloat.of(Float.parseFloat(body)));
						}
						break;
					case 'd', 'D':
						if (DECIMAL.matcher(body).matches()) {
							return new PrimitiveNode(net.minecraft.nbt.NbtDouble.of(Double.parseDouble(body)));
						}
						break;
					default:
						break;
				}
			} catch (NumberFormatException e) {
				throw INVALID_NUMBER.createWithContext(reader, token);
			}
		}
		if (INTEGER.matcher(token).matches()) {
			try {
				return new PrimitiveNode(net.minecraft.nbt.NbtInt.of(Integer.parseInt(token)));
			} catch (NumberFormatException e) {
				try {
					return new PrimitiveNode(net.minecraft.nbt.NbtLong.of(Long.parseLong(token)));
				} catch (NumberFormatException e2) {
					throw INVALID_NUMBER.createWithContext(reader, token);
				}
			}
		}
		if (DECIMAL.matcher(token).matches()) {
			try {
				return new PrimitiveNode(net.minecraft.nbt.NbtDouble.of(Double.parseDouble(token)));
			} catch (NumberFormatException e) {
				throw INVALID_NUMBER.createWithContext(reader, token);
			}
		}
		// Tırnaksız metin (ör. unbreaking, epic)
		return new PrimitiveNode(NbtString.of(token));
	}

	private static String readQuoted(StringReader reader) throws CommandSyntaxException {
		char quote = reader.read();
		StringBuilder sb = new StringBuilder();
		while (reader.canRead()) {
			char c = reader.read();
			if (c == quote) {
				return sb.toString();
			}
			if (c == '\\') {
				if (!reader.canRead()) {
					throw UNTERMINATED_STRING.createWithContext(reader);
				}
				char esc = reader.read();
				switch (esc) {
					case '\\' -> sb.append('\\');
					case '"' -> sb.append('"');
					case '\'' -> sb.append('\'');
					case 'n' -> sb.append('\n');
					case 't' -> sb.append('\t');
					case 'b' -> sb.append('\b');
					case 'f' -> sb.append('\f');
					case 'r' -> sb.append('\r');
					case 'u' -> {
						if (!reader.canRead(4)) {
							throw INVALID_ESCAPE.createWithContext(reader);
						}
						String hex = reader.getString().substring(reader.getCursor(), reader.getCursor() + 4);
						try {
							sb.append((char) Integer.parseInt(hex, 16));
						} catch (NumberFormatException e) {
							throw INVALID_ESCAPE.createWithContext(reader);
						}
						for (int i = 0; i < 4; i++) {
							reader.skip();
						}
					}
					default -> throw INVALID_ESCAPE.createWithContext(reader);
				}
			} else {
				sb.append(c);
			}
		}
		throw UNTERMINATED_STRING.createWithContext(reader);
	}

	private static void skipWhitespace(StringReader reader) {
		while (reader.canRead() && Character.isWhitespace(reader.peek())) {
			reader.skip();
		}
	}
}
