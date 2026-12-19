# Simple Components (Minecraft 1.20.1)

A **Fabric (Loader 0.16.14)** mod for **Minecraft 1.20.1** that brings Minecraft 26.3's simplified item component syntax to `/give`:

```mcfunction
/give @s totem_of_undying[max_stack_size=99, enchantments={unbreaking=3}]
```

The legacy 1.20.1 syntax keeps working too:

```mcfunction
/give @s diamond_sword{Enchantments:[{id:"minecraft:sharpness",lvl:5}]}
```

Full documentation: **[Simple Components wiki](https://simplecomponentswiki.github.io/)**

## Installation

1. Install [Fabric Loader 0.16.14](https://fabricmc.net/use/installer/) for Minecraft 1.20.1.
2. Place [Fabric API `0.92.13+1.20.1`](https://modrinth.com/mod/fabric-api) in `.minecraft/mods`.
3. Place `simplecomponents-1.0.0.jar` in `.minecraft/mods`.

> **Multiplayer:** install the mod on **both the client and the server**. The client registers the custom argument type and suggestions; the server executes the command. In singleplayer, putting the jar in `mods` is enough.

> This jar is **for 1.20.1 only**. It replaces the vanilla `/give` command, so it may conflict with other mods that modify `/give`.

## Syntax

```mcfunction
/give <targets> <item>[<component>=<value>, ...] [<count>]
```

- Components go inside `[...]`, separated by commas. Whitespace is allowed.
- `component=value` sets a component; `!component` removes it.
- Each component can be used only **once** per command (`component=...` and `!component` together are rejected).
- Values use 26.3-style flexible SNBT: both `:` and `=` work as map separators, and unquoted strings (`unbreaking`, `epic`, `true`) are accepted.
- Legacy `{NBT}` may be placed before `[...]`; components are applied on top of it.

## Supported components

| Component | Values | Notes |
|---|---|---|
| `max_stack_size` | `1`–`99` | Cannot be greater than 1 on a damageable item; use `!max_damage` first. `!max_stack_size` forces 1. |
| `max_damage` | `>= 1` | Maximum durability. `!max_damage` removes damageability. |
| `damage` | `>= 0` | Must be less than `max_damage`. `!damage` resets to 0. |
| `unbreakable` | `{}`, `true`, `false` | `{}` means `true`. `false` or `!unbreakable` removes it. |
| `enchantments` | `{unbreaking=3, sharpness:5}` or `{levels:{...}, show_in_tooltip:...}` | Levels 1–255. Namespaced or short names; unknown enchantments are rejected. `show_in_tooltip` is accepted but not applied on 1.20.1. `!enchantments` clears it. |
| `stored_enchantments` | Same as `enchantments` | Stored enchantments (`StoredEnchantments`), e.g. for enchanted books. `!stored_enchantments` clears it. |
| `custom_name` | Text component: `"Excalibur"` or `{text:"Excalibur", color:"gold", italic:false}` | Stored as `display.Name`. `!custom_name` removes it. |
| `item_name` | Text component | Name shown when there is no `custom_name`. `!item_name` removes it. |
| `lore` | List of text components: `["Line 1", {text:"Line 2", color:"gold"}]` | Stored as `display.Lore`. `!lore` clears it. |
| `rarity` | `common`, `uncommon`, `rare`, `epic` | Item rarity. `!rarity` forces `common`. |
| `repair_cost` | `>= 0` | Anvil repair cost (`RepairCost`). `!repair_cost` clears it. |
| `custom_data` | Compound: `{foo:1, bar:"baz", list:[1,2]}` | Merges keys into the item's root NBT. `!custom_data` removes keys added by `custom_data` in the same component list. |
| `enchantment_glint_override` | `true` / `false` | Forces the enchantment glint on or off. `!enchantment_glint_override` removes it. |
| `dyed_color` | `0`–`16777215` or `{rgb:16711680}` | Leather armor color (`display.color`). `!dyed_color` removes it. |

The `minecraft:` prefix is optional for component names (`minecraft:max_stack_size` equals `max_stack_size`). Tab completion suggests item IDs, component names, and values for `rarity`, `unbreakable`, and `enchantment_glint_override`.

## Examples

```mcfunction
# 99-stack totem with Unbreaking III
/give @s totem_of_undying[max_stack_size=99, enchantments={unbreaking=3}]

# Unbreakable sword with a custom name
/give @s diamond_sword[unbreakable={}, custom_name={text:"Excalibur", color:"gold", italic:false}]

# Stackable sword (remove damageability first)
/give @s diamond_sword[max_stack_size=99, !max_damage]

# Custom durability, damage and repair cost
/give @s diamond_pickaxe[max_damage=5000, damage=10, enchantments={sharpness=5}, repair_cost=3]

# Rarity and lore
/give @s golden_apple[rarity=epic, lore=["Sweet", {text:"and sour", color:"gold"}]]

# Namespaced enchantment and the 26.3 {levels:{...}} format
/give @s diamond_sword[enchantments={levels:{minecraft:sharpness=3}, show_in_tooltip:false}]

# Enchanted book
/give @s enchanted_book[stored_enchantments={mending=1}]

# Leather armor color
/give @s leather_chestplate[dyed_color={rgb:16711680}]

# Custom NBT data
/give @s stick[custom_data={foo:1, bar:"baz", tags:[1,2,3]}]

# Legacy 1.20.1 syntax (still works)
/give @s diamond_sword{Enchantments:[{id:"minecraft:sharpness",lvl:5}]}
```

## Limitations

- Not every 26.3 component exists. Components such as `fire_resistant`, `attribute_modifiers`, `tooltip_display`, `food`, `consumable`, `equippable`, `banner_layers`, and `map_color` are not supported.
- `show_in_tooltip` inside `enchantments` is accepted, but 1.20.1 does not track tooltip visibility as a separate flag, so it is not applied.
- Unquoted values containing `:` can be ambiguous. The parser treats a `:` as part of a key (namespace) when another `:` or `=` follows at the same level, so `{id:minecraft:sharpness}` parses as key `id:minecraft` with value `sharpness`. Quote namespaced values (`{id:"minecraft:sharpness"}`) or prefer `{minecraft:sharpness:3}`. In unquoted keys and values, `,`, `}`, `]`, whitespace, and `=` act as separators.
- `enchantments` levels are limited to 1–255; values above 255 have no meaning in 1.20.1 anyway.
- 1.20.1 has no real data component system, so components are converted to NBT. For `max_stack_size`, `max_damage`, `rarity`, `item_name`, and `enchantment_glint_override`, the item's root NBT carries a marker compound named `SimpleComponents`; clients without the mod see these items as vanilla (stack size, rarity, and similar differences only apply where the mod is installed).
- `!max_stack_size` and `!rarity` cannot truly "unset" a value in 1.20.1, so they force `1` and `common` respectively; other `!component` expressions delete the corresponding NBT.
- `!custom_data` only removes keys added by `custom_data` in the same component list and does not touch keys supplied by legacy `{NBT}`. Since the same component cannot appear twice, `!custom_data` is effectively a no-op on its own.

## Building

```powershell
./gradlew.bat build
```

Output: `build/libs/simplecomponents-1.0.0.jar`

Requirements: **Java 17+** as the Gradle JVM, and internet access (Minecraft and dependencies download on the first build).

## How it works

- `ComponentsItemArgument`: a custom Brigadier argument type that reads `<item>{NBT}[component=value, ...]`. It is stateless, so the server command tree is serialized to the client without loss.
- `GiveCommandWithComponents`: removes the vanilla `/give` node from the command tree root and registers its own `/give`. Stack splitting, inventory insertion, dropping on the ground, and feedback match vanilla 1.20.1.
- `ItemStackMixin`: reads the `SimpleComponents` marker for `getMaxCount`, `getMaxDamage`, `isDamageable`, `getRarity`, `hasGlint`, and `getName`, so stack size, durability, rarity color, name, and glint work correctly throughout the game.

## License

MIT — see [LICENSE](LICENSE). Copyright (c) 2026 Mrtk1.
