# VoxelBench extensions

Benchmark tests for popular Minecraft server plugins, built on the
[VoxelBench extension API](https://voxelbench.com/docs/api/extension-api).
Each extension is a small Bukkit plugin: drop it next to VoxelBench and the
plugin it measures, and its tests appear in `/bench test`, in custom profiles
and in the benchmark menu, with their results in your VoxelBench reports.

They are also worked examples of the API: read the source to write your own.

| Extension | Tests | What it tells you |
|---|---|---|
| **VoxelBench-Chunky** | `chunky.pregen` | How fast Chunky pre-generates fresh chunks on this machine, and how long a 5,000 or 10,000 block radius would take. |
| **VoxelBench-Vault** | `vault.economy`, `vault.permissions` | The cost of economy calls (EssentialsX, CMI, ...) and permission checks (LuckPerms, ...) made through Vault: calls per second and p50/p99 latency. |
| **VoxelBench-WorldEdit** | `worldedit.fill`, `worldedit.paste` | Blocks per second for a `//set` and a `//paste`, and the longest server tick during the edit. Works with WorldEdit and FastAsyncWorldEdit: the gap between the two shows in that tick. |
| **VoxelBench-CoreProtect** | `coreprotect.lookup`, `coreprotect.logging` | How long moderators wait on `/co inspect` and `/co lookup`, and how fast the log reaches the database (SQLite or MySQL). |
| **VoxelBench-MythicMobs** | `mythicmobs.load` | The tick rate and the longest tick while N MythicMobs creatures of a given type are around, and the cost of one spawn. |

Two of them also give the [simulated players](https://voxelbench.com/docs) of a
campaign what these plugins make a real server carry: see
[Simulated players](#simulated-players).

VoxelBench already measures TPS and MSPT around every test; these tests create
the load and add what is specific to each plugin.

## Requirements

- VoxelBench 3.0.0 or later (extension API 2.x), and 3.3.0 for what they bring
  to simulated players. On VoxelBench 2.x, use the 1.0.0 releases: see
  [Versions](#versions).
- Java 17 or later
- The plugin each extension measures

## Versions

| Extensions | VoxelBench | Extension API |
|---|---|---|
| 2.1.0 (VoxelBench-MythicMobs and VoxelBench-Vault) | 3.0.0 or later; 3.3.0 for simulated players | 2.x, `com.voxelbench.api`; 2.1 for simulated players |
| 2.0.0 | 3.0.0 or later | 2.x, `com.voxelbench.api` |
| 1.0.0 | 2.9.0 to 2.12.x (VoxelBench-WorldEdit and VoxelBench-MythicMobs: 2.10.0 or later) | 1.x, `fr.wasabii.voxelBench.api` |

2.0.0 follows the extension API to its new package, `com.voxelbench.api`,
which VoxelBench 3.0.0 introduced. The tests, their parameters and their
results are unchanged. A 1.0.0 jar does not load on VoxelBench 3.0.0, and a
2.0.0 jar does not load on VoxelBench 2.x: update both together.

## Install

Download the jar from the
[releases](https://github.com/Wasabules/voxelbench-extensions/releases): each
extension has its own, tagged `<extension>-v<version>` (`worldedit-v2.0.0`).
Put it in `plugins/`, next to VoxelBench and the plugin it measures, and
restart. The VoxelBench log lists the tests it loaded:

```
[VoxelBench] Loaded 2 extension test(s) from VoxelBench-Vault: vault.economy, vault.permissions
```

## Run

```
/bench test chunky.pregen radius=512
/bench test vault.economy accounts=100
/bench test worldedit.fill size=96
/bench test coreprotect.lookup samples=100 radius=10
/bench test mythicmobs.load mob=SkeletalKnight count=200 duration=60
```

`/bench test <id>` with tab completion lists each test's parameters. In a
custom profile:

```yaml
name: "Plugin stack"
tests:
  - id: vault.permissions
  - id: coreprotect.lookup
    params:
      samples: 100
  - id: worldedit.fill
```

### Tests that write

Reading is the default. Two tests write to your server's data, and only when
you pass `write=true`:

- `vault.economy write=true` deposits then withdraws on a dedicated test
  account, leaving its balance unchanged;
- `coreprotect.logging write=true` logs test placements under the
  `#voxelbench` user, 100,000 blocks away from the bench zone. Those rows stay
  in CoreProtect's database.

`worldedit.fill`, `worldedit.paste` and `mythicmobs.load` build and spawn, so
they declare it, and VoxelBench runs them in a benchmark world (the pinned one,
its standing one or a temporary one), never in the world your players are in.
They also undo or remove what they made. With `mythicmobs.load` the player who
starts the test is brought above the arena in spectator mode and taken back
afterwards: mobs only run their AI near a player.

`chunky.pregen` runs in the world of the test zone, because that is the map you
want to pre-generate: it generates a new area far from spawn on each run, and
the generated chunks stay on disk.

## Simulated players

A [player scenario](https://voxelbench.com/docs) of VoxelBench 3.3.0 or later can
surround its simulated players with your MythicMobs creatures, and give them
money:

```yaml
format: 1
name: My shop, with its bosses

layout: {kind: plots, spacing: 48}

surroundings:
  - extension: mythicmobs:SkeletonKing     # the mob's internal name, capitals included
    count: {low: 1, medium: 3, high: 8}
  - extension: mythicmobs:Shopkeeper
    count: 1

roles:
  - name: Customers
    prepare:
      - {extension: vault:money, value: 1000}
    steps:
      - interact: {extension: mythicmobs:Shopkeeper}
        expect: menu
        name: talk to the shopkeeper
      - close
      - wait: 5s
```

- **`mythicmobs:<internal name>`** (VoxelBench-MythicMobs): creatures in a pen on
  each player's plot, with the skills, equipment and AI you gave them. Changing a
  mob's file changes what a scenario weighs: compare two results only when it
  stayed the same. A mob that summons others, as the SkeletonKing that comes with
  MythicMobs does, can weigh more and more as a step goes on. One that throws
  players off their plot, or whose own conditions refuse the place, ends the
  campaign with a sentence.
- **`vault:money`** (VoxelBench-Vault): the player's balance is set to exactly
  this amount, in whatever economy is behind Vault. When it leaves, what it still
  has is withdrawn. **Its account is deleted only if the economy can do it**,
  which takes [VaultUnlocked](https://github.com/TheNewEconomy/VaultUnlocked) and
  an economy that supports it: Vault itself has no way to. Otherwise an empty
  account stays, once per simulated player (they keep the same identities from one
  campaign to the next), and the log says so.

Nothing is left when a campaign fails or the server stops in the middle: VoxelBench
takes back what was placed and given, at the next start if it could not before.

## What a run looks like

One local Paper 26.1.2 server, the same machine and parameters, with
VoxelBench-WorldEdit measuring each engine in turn:

| Test | WorldEdit 7.4.6 | FastAsyncWorldEdit 2.16.2 |
|---|---|---|
| `worldedit.fill size=64` (262,144 blocks) | 103,110 blocks/s, longest tick 2,550 ms | 510,267 blocks/s, longest tick 105 ms |
| `worldedit.paste size=48` (110,592 blocks) | 180,003 blocks/s, longest tick 753 ms | 893,273 blocks/s, longest tick 71 ms |

The throughput is one thing; the longest tick is what your players feel. Your
numbers will differ with the machine: run the tests on yours.

## Build

```
./gradlew build
```

The jars land in `<module>/build/libs/`. Each module compiles against the
oldest version of its plugin's API that has what it needs (Chunky 1.3,
WorldEdit 7.2, CoreProtect 22, MythicMobs 5.6), so it runs on that version and
the later ones. What only a later VoxelBench or VaultUnlocked has is kept in
classes of its own, loaded after a check (`MythicCreatures`, `StartingMoney`,
`UnlockedAccounts`).

## Writing your own

Start from the [extension guide](https://voxelbench.com/docs/api/extension-api)
and the [API reference](https://cdn.voxelbench.com/javadoc/voxelbench-api/index.html).
The API is published on `https://cdn.voxelbench.com/maven/` as
`com.voxelbench:voxelbench-api`, with the version of the VoxelBench release
that carries it (`3.0.0` for API 2.0.0, `3.3.0` for API 2.1.0). Up to VoxelBench 2.12, it was
`fr.wasabii:voxelbench-api`.

## License

The extensions are MIT, see [LICENSE](LICENSE). The extension API they compile
against is MIT too; VoxelBench itself is under the PolyForm Shield License
1.0.0.
