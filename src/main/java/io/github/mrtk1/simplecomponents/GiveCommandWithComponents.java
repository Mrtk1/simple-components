package io.github.mrtk1.simplecomponents;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.tree.CommandNode;
import net.minecraft.command.argument.EntityArgumentType;
import net.minecraft.entity.ItemEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.server.command.CommandManager;
import net.minecraft.server.command.ServerCommandSource;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;

import java.lang.reflect.Field;
import java.util.Collection;
import java.util.Map;

/**
 * Vanilla {@code /give} komutunu, 26.3 tarzı bileşen sözdizimini kabul eden
 * argüman tipiyle yeniden kaydeder.
 *
 * <p>Brigadier'da aynı adlı literal düğümler birleştirilir (override edilmez);
 * bu yüzden eski {@code give} düğümü kökten çıkarılıp yenisi eklenir.
 */
public final class GiveCommandWithComponents {
	private GiveCommandWithComponents() {
	}

	public static void register(CommandDispatcher<ServerCommandSource> dispatcher) {
		removeVanillaGive(dispatcher);

		dispatcher.register(CommandManager.literal("give")
			.requires(source -> source.hasPermissionLevel(2))
			.then(CommandManager.argument("targets", EntityArgumentType.players())
				.then(CommandManager.argument("item", ComponentsItemArgument.componentsItem())
					.executes(context -> execute(
						context.getSource(),
						context.getArgument("item", ComponentItemInput.class),
						EntityArgumentType.getPlayers(context, "targets"),
						1))
					.then(CommandManager.argument("count", IntegerArgumentType.integer(1))
						.executes(context -> execute(
							context.getSource(),
							context.getArgument("item", ComponentItemInput.class),
							EntityArgumentType.getPlayers(context, "targets"),
							IntegerArgumentType.getInteger(context, "count")))))));
	}

	private static void removeVanillaGive(CommandDispatcher<ServerCommandSource> dispatcher) {
		CommandNode<ServerCommandSource> root = dispatcher.getRoot();
		if (root.getChild("give") == null) {
			return;
		}
		for (String fieldName : new String[]{"children", "literals", "arguments"}) {
			try {
				Field field = findField(root.getClass(), fieldName);
				if (field == null) {
					continue;
				}
				field.setAccessible(true);
				Object value = field.get(root);
				if (value instanceof Map<?, ?> map) {
					map.remove("give");
				}
			} catch (ReflectiveOperationException e) {
				throw new IllegalStateException("Could not replace vanilla /give command", e);
			}
		}
		if (root.getChild("give") != null) {
			throw new IllegalStateException("Vanilla /give command could not be removed");
		}
	}

	private static Field findField(Class<?> clazz, String name) {
		Class<?> current = clazz;
		while (current != null) {
			try {
				return current.getDeclaredField(name);
			} catch (NoSuchFieldException e) {
				current = current.getSuperclass();
			}
		}
		return null;
	}

	private static int execute(ServerCommandSource source, ComponentItemInput input, Collection<ServerPlayerEntity> targets, int count) {
		ItemStack prototype = input.createStack(1);
		int maxCount = prototype.getMaxCount();
		int limit = maxCount * 100;

		if (count > limit) {
			source.sendError(Text.translatable("commands.give.failed.toomanyitems", limit, prototype.toHoverableText()));
			return 0;
		}

		for (ServerPlayerEntity player : targets) {
			int remaining = count;
			while (remaining > 0) {
				int stackSize = Math.min(maxCount, remaining);
				remaining -= stackSize;

				ItemStack stack = input.createStack(stackSize);
				boolean inserted = player.getInventory().insertStack(stack);
				if (inserted && stack.isEmpty()) {
					// Vanilla davranışı: envantere tamamen sığdığında kısa bir toplama efekti.
					stack.setCount(1);
					ItemEntity itemEntity = player.dropItem(stack, false);
					if (itemEntity != null) {
						itemEntity.setDespawnImmediately();
					}
					player.getWorld().playSound(
						null,
						player.getX(), player.getY(), player.getZ(),
						SoundEvents.ENTITY_ITEM_PICKUP,
						SoundCategory.PLAYERS,
						0.2F,
						((player.getRandom().nextFloat() - player.getRandom().nextFloat()) * 0.7F + 1.0F) * 2.0F
					);
					player.currentScreenHandler.sendContentUpdates();
				} else {
					ItemEntity itemEntity = player.dropItem(stack, false);
					if (itemEntity != null) {
						itemEntity.resetPickupDelay();
						itemEntity.setOwner(player.getUuid());
					}
				}
			}
		}

		if (targets.size() == 1) {
			ServerPlayerEntity player = targets.iterator().next();
			source.sendFeedback(() -> Text.translatable(
				"commands.give.success.single", count, prototype.toHoverableText(), player.getDisplayName()), true);
		} else {
			source.sendFeedback(() -> Text.translatable(
				"commands.give.success.single", count, prototype.toHoverableText(), targets.size()), true);
		}
		return targets.size();
	}
}
