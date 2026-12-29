# TickRate API

TickRate API lets you slow down or speed up selected parts of a world without changing the server's global tick rate.

The server stays at 20 TPS. Areas are square regions measured in chunks. Inside an area, you choose what runs at a different tick rate: blocks, world entities, specific entities, players, or everything.

Requires **Minecraft 26.1.2**, **NeoForge**, and **Java 25**. Install the mod on the server and on clients for correct movement interpolation.

## Features

- Local tick rate from **1** to **2000**
- Values below 20 slow down; values above 20 speed up
- Chunk-based square areas
- Separate control for blocks, world entities, players, and filtered entities
- Entity filters with vanilla selectors, including type, tags, and scoreboards
- Areas can overlap with different tick rates
- Optional auto-remove when the creator leaves the area
- Areas persist after restart

## Commands

Permission: gamemaster / OP level 2.

`/tickrate area` and `/tickrate edit` must be run by a player. The area is centered on the player's current chunk.

```text
/tickrate area <tickrate> <radius> [toggle_on_leave] [target]
/tickrate area <tickrate> <radius> <toggle_on_leave> entity <selector>
/tickrate edit <tickrate> [target]
/tickrate clear <player>
/tickrate reset
```

### Targets

| Target | Affects |
| --- | --- |
| `block` | Random ticks, crops, furnaces, hoppers, and other block entities |
| `world` | Blocks and non-player entities |
| `entity` | Only entities matching the selector |
| `player` | Players only |
| `all` | Players, entities, and blocks |

If `target` is omitted, the default is `world`.

### Arguments

- `tickrate`: `1` to `2000`
- `radius`: chunk radius. `0` is only the current chunk, `1` is a 3x3 chunk square
- `toggle_on_leave`: `true` removes the area when the creator leaves it or disconnects. Default is `false`
- `selector`: vanilla selector such as `@e[type=minecraft:zombie]` or `@e[scores={slow=1}]`

## Examples

```text
/tickrate area 5 2
/tickrate area 5 2 false block
/tickrate area 10 1 false player
/tickrate area 5 1 false entity @e[type=minecraft:zombie]
/tickrate area 10 2 false entity @e[scores={slow=1}]
/tickrate area 40 2 false all
/tickrate edit 20
/tickrate area 5 1 false world
/tickrate edit 20 block
/tickrate clear Steve
/tickrate reset
```

You can combine areas in the same place:

```text
/tickrate area 5 1 false world
/tickrate area 10 1 false player
```

This keeps the world at 5 ticks/s and players at 10 ticks/s.

## Notes

- Vanilla `/tick` is unchanged. This mod uses `/tickrate`.
- `/tickrate reset` clears areas in the current dimension.
- `/tickrate clear <player>` removes every area created by that player.
- Very high tick rates, especially near 2000, can be expensive.
- Scheduled block/fluid ticks and the day cycle still follow the server clock.
