package io.github.mrtk1.simplecomponents;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;

/**
 * Simple Components (Minecraft 1.20.1, Fabric)
 *
 * <p>Minecraft 26.3'ün bileşenli eşya sözdizimini {@code /give} komutuna geri getirir:
 * {@code /give @s totem_of_undying[max_stack_size=99, enchantments={unbreaking=3}]}
 */
public class SimpleComponentsMod implements ModInitializer {
	@Override
	public void onInitialize() {
		// Sunucu komut ağacında ve istemci tarafında argüman tipinin tanınması için.
		ComponentsItemArgument.register();

		// Vanilla komutlar kaydedildikten sonra /give'yi kendi sürümümüzle değiştir.
		CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) ->
			GiveCommandWithComponents.register(dispatcher));
	}
}
