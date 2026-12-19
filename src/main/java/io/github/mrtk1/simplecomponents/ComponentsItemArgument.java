package io.github.mrtk1.simplecomponents;

import com.google.gson.JsonObject;
import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import net.fabricmc.fabric.api.command.v2.ArgumentTypeRegistry;
import net.minecraft.command.CommandRegistryAccess;
import net.minecraft.command.argument.serialize.ArgumentSerializer;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.registry.Registries;
import net.minecraft.util.Identifier;

import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;

/**
 * {@code <item>[bileşen=değer, ...]} biçimindeki eşya argümanı.
 *
 * <p>Durum (state) tutmaz: eşya kayıt defteri (registry) doğrudan
 * {@link Registries#ITEM} üzerinden okunur. Bu sayede sunucu komut ağacını
 * istemciye gönderirken argüman tipi kayıpsız aktarılabilir.
 */
public final class ComponentsItemArgument implements ArgumentType<ComponentItemInput> {
	private static final List<String> EXAMPLES = List.of(
		"totem_of_undying[max_stack_size=99,enchantments={unbreaking=3}]",
		"diamond_sword[unbreakable={},custom_name=\"Excalibur\"]",
		"golden_apple[rarity=epic,lore=[\"Tatlı\",{text:\"ve ekşi\",color:\"gold\"}]]",
		"diamond_pickaxe[max_damage=5000,damage=10,enchantments={minecraft:sharpness=5}]",
		"diamond_sword[max_stack_size=99,!max_damage]"
	);

	public static ComponentsItemArgument componentsItem() {
		return new ComponentsItemArgument();
	}

	@Override
	public ComponentItemInput parse(StringReader reader) throws CommandSyntaxException {
		return ComponentItemParser.parse(reader);
	}

	@Override
	public <S> CompletableFuture<Suggestions> listSuggestions(CommandContext<S> context, SuggestionsBuilder builder) {
		return suggest(builder);
	}

	@Override
	public Collection<String> getExamples() {
		return EXAMPLES;
	}

	private static CompletableFuture<Suggestions> suggest(SuggestionsBuilder builder) {
		String remaining = builder.getRemaining();
		int bracket = remaining.indexOf('[');
		if (bracket >= 0) {
			int tokenStart = bracket + 1;
			for (int i = bracket + 1; i < remaining.length(); i++) {
				if (remaining.charAt(i) == ',') {
					tokenStart = i + 1;
				}
			}
			String tail = remaining.substring(tokenStart);
			int leading = 0;
			while (leading < tail.length() && Character.isWhitespace(tail.charAt(leading))) {
				leading++;
			}
			String token = tail.substring(leading);
			int tokenOffset = builder.getStart() + tokenStart + leading;

			if (token.startsWith("!")) {
				SuggestionsBuilder sub = builder.createOffset(tokenOffset + 1);
				String prefix = token.substring(1).toLowerCase(Locale.ROOT);
				for (String component : ComponentItemParser.KNOWN_COMPONENTS) {
					if (component.startsWith(prefix)) {
						sub.suggest(component);
					}
				}
				return sub.buildFuture();
			}

			int equals = token.indexOf('=');
			if (equals >= 0) {
				String key = token.substring(0, equals).trim().toLowerCase(Locale.ROOT);
				if (key.startsWith("minecraft:")) {
					key = key.substring("minecraft:".length());
				}
				int valueStart = equals + 1;
				while (valueStart < token.length() && Character.isWhitespace(token.charAt(valueStart))) {
					valueStart++;
				}
				String valuePrefix = token.substring(valueStart).toLowerCase(Locale.ROOT);
				List<String> values = switch (key) {
					case "rarity" -> List.of("common", "uncommon", "rare", "epic");
					case "unbreakable", "enchantment_glint_override" -> List.of("true", "false");
					default -> List.of();
				};
				SuggestionsBuilder sub = builder.createOffset(tokenOffset + valueStart);
				for (String value : values) {
					if (value.startsWith(valuePrefix)) {
						sub.suggest(value);
					}
				}
				return sub.buildFuture();
			}

			if (token.startsWith("]")) {
				return builder.buildFuture();
			}
			SuggestionsBuilder sub = builder.createOffset(tokenOffset);
			String prefix = token.toLowerCase(Locale.ROOT);
			for (String component : ComponentItemParser.KNOWN_COMPONENTS) {
				if (component.startsWith(prefix)) {
					sub.suggest(component);
				}
			}
			return sub.buildFuture();
		}

		if (remaining.indexOf('{') >= 0) {
			// Klasik NBT sözdizimi: serbest biçimli, öneri yok.
			return builder.buildFuture();
		}

		String lower = remaining.toLowerCase(Locale.ROOT);
		for (Identifier id : Registries.ITEM.getIds()) {
			String full = id.toString();
			if (full.startsWith(lower)) {
				builder.suggest(full);
			} else if ("minecraft".equals(id.getNamespace()) && id.getPath().startsWith(lower)) {
				builder.suggest(id.getPath());
			}
		}
		return builder.buildFuture();
	}

	// ------------------------------------------------------------------
	// Kayıt / ağ serileştirme (durum yok)
	// ------------------------------------------------------------------

	public static void register() {
		ArgumentTypeRegistry.registerArgumentType(
			new Identifier("simplecomponents", "item_with_components"),
			ComponentsItemArgument.class,
			new Serializer()
		);
	}

	public static final class Properties implements ArgumentSerializer.ArgumentTypeProperties<ComponentsItemArgument> {
		@Override
		public ComponentsItemArgument createType(CommandRegistryAccess commandRegistryAccess) {
			return new ComponentsItemArgument();
		}

		@Override
		public ArgumentSerializer<ComponentsItemArgument, ?> getSerializer() {
			return Serializer.INSTANCE;
		}
	}

	public static final class Serializer implements ArgumentSerializer<ComponentsItemArgument, Properties> {
		public static final Serializer INSTANCE = new Serializer();

		@Override
		public void writePacket(Properties properties, PacketByteBuf buf) {
			// Durum yok.
		}

		@Override
		public Properties fromPacket(PacketByteBuf buf) {
			return new Properties();
		}

		@Override
		public void writeJson(Properties properties, JsonObject json) {
			// Durum yok.
		}

		@Override
		public Properties getArgumentTypeProperties(ComponentsItemArgument argumentType) {
			return new Properties();
		}
	}
}
