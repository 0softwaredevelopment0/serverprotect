# Commands

ServerProtect commands are registered through Paper's Brigadier command API. The canonical command roots are:

- `/co`
- `/core`
- `/serverprotect`

All three roots expose the same subcommands. The shorter root names are aliases for the command root only; subcommands do not have CoreProtect-style shortcuts such as `rb`, `rs`, `i`, or `l`.

For access control, the root itself and the requested subcommand are checked separately. See [Permissions](/permissions/).

## Command overview

| Command | Description | Execution |
| --- | --- | --- |
| `/co help [topic]` | Show command help or help for a topic. | Player or console |
| `/co inspect [on\|off\|toggle]` | Enable or disable the block inspector. | Player |
| `/co lookup <filters>` | Search logged activity. | Player or console, subject to lookup scope |
| `/co near [filters]` | Search activity near your current location. | Player |
| `/co page -p <page[:rows]>` | Show another page of the latest lookup or inspector results. | Player |
| `/co rollback <filters>` | Revert matching logged activity. | Player or console |
| `/co restore <filters>` | Re-apply matching logged activity. | Player or console |
| `/co apply` | Apply a rollback or restore preview. | Player |
| `/co cancel` | Cancel a pending preview. | Player |
| `/co undo` | Reverse the most recent rollback or restore. | Player or console |
| `/co purge <filters>` | Permanently delete matching old log data. | Player or console |
| `/co teleport [world] <x> [y] <z>` | Teleport yourself to coordinates. | Player |
| `/co reload` | Reload the plugin configuration. | Player or console |
| `/co status` | Display plugin, database, queue and system status. | Player or console |
| `/co consumer <pause\|resume>` | Pause or resume queued log processing. | Console only |
| `/co migrate-db <type> [--full-validation]` | Migrate data to another database backend. | Console only |
| `/co network-debug [value]` | Run the plugin-channel diagnostic test. | Player or console; config option required |
| `/co give <itemId>` | Give a supported ServerProtect item by its numeric ID. | Player; permission is opt-in |

The command list available to a sender is filtered by their permissions. The `consumer` and `migrate-db` commands are console-only even when the sender has the required permission.

---

## Lookup, rollback and restore

These commands share the same filters:

```text
/co lookup <filters>
/co rollback <filters>
/co restore <filters>
```

Most filters are optional. The most useful ones are:

| Flag | Description | Example |
| --- | --- | --- |
| `-u <users>` | Include one or more users. Separate names with commas. | `-u Notch,Steve` |
| `-t <time>` | Limit results to a time range. | `-t 2d5h` |
| `-r <radius>` | Limit the area, select a world, or use a WorldEdit selection. | `-r 20` |
| `-c <x,y,z>` | Set the centre coordinates for a radius-based search or operation. | `-c 100,64,-20` |
| `-a <action>` | Select the logged action types. | `-a -block` |
| `-i <include>` | Include only the specified blocks, items or entities. | `-i stone,dirt` |
| `-e <exclude>` | Exclude specified blocks, entities or users. | `-e tnt` |
| `-f <filter>` | Filter chat, command or sign text by prefix. | `-a command -f /ban` |
| `-p <page[:rows]>` | Open a result page and optionally set rows per page. | `-p 2:10` |

### User filter: `-u`

Specify one user or a comma-separated list:

```text
/co lookup -u Notch
/co lookup -u Notch,Steve
```

Special user selectors can also be used where supported, for example `#fire`, `#tnt`, `#creeper`, and `#explosion`.

### Time filter: `-t`

Time values can combine weeks, days, hours, minutes and seconds. Decimal values and ranges are supported.

```text
-t 2w
-t 5d2h
-t 2w,5d,7h,2m,10s
-t 2.5h
-t 1h-2h
```

A range such as `1h-2h` means activity from one to two hours ago.

### Radius and world filter: `-r`

A number selects an area around the command sender. A world selector or WorldEdit selector can be used instead.

| Value | Meaning |
| --- | --- |
| `-r 10` | Within 10 blocks of your location. |
| `-r 20` | Within 20 blocks of your location. |
| `-r #global` | Search or operate across all worlds. |
| `-r #world` | Select the world named `world`. Replace it with the actual world name. |
| `-r #we` or `-r #worldedit` | Use your WorldEdit selection. Requires a supported WorldEdit integration. |

For a lookup, omitting `-r` searches globally by default. For rollback and restore, the standard default radius is 10 blocks; set `-r #global` for a global operation. The configured maximum radius still applies.

Use `-c <x,y,z>` with a radius when you need to centre the area somewhere other than your current position.

### Action filter: `-a`

Actions can be selected individually or combined with a leading `+` or `-` to distinguish additions from removals.

| Action | Logged activity |
| --- | --- |
| `block` | Blocks placed or broken. |
| `+block` | Blocks placed. |
| `-block` | Blocks broken. |
| `chat` | Chat messages. |
| `click` | Player interactions. |
| `command` | Player commands. |
| `container` | Items moved into or out of containers. |
| `+container` | Items put into containers. |
| `-container` | Items taken from containers. |
| `inventory` | Player inventory transactions. |
| `+inventory` | Items added to player inventories. |
| `-inventory` | Items removed from player inventories. |
| `item` | Items dropped, thrown, picked up, deposited or withdrawn by players. |
| `+item` | Items picked up or withdrawn by players. |
| `-item` | Items dropped, thrown or deposited by players. |
| `kill` | Entity kills. |
| `spawn` | Entities placed or spawned by players. |
| `session` | Player logins and logouts. |
| `+session` | Player logins. |
| `-session` | Player logouts. |
| `sign` | Sign text changes. |
| `username` | Player username changes. |

### Include and exclude filters: `-i` and `-e`

Use `-i` to restrict the result to specific block, item or entity types:

```text
/co lookup -i diamond_ore
/co lookup -i stone,dirt,bedrock
```

Use `-e` to exclude specific block, item, entity or user targets:

```text
/co lookup -e tnt
/co rollback -u Notch -t 1h -e stone,dirt
```

### Message prefix filter: `-f`

Use `-f` with `-a chat`, `-a command` or `-a sign`. Prefixes are comma-separated. Prefixes beginning with `-` are exclusions.

```text
/co lookup -a command -f /ban
/co lookup -a command -f /ban,/kick
/co lookup -a command -f /ban,-/banlist
/co lookup -a chat -f -hello
```

Each prefix must contain at least three characters, excluding the leading exclusion marker. Spaces are allowed.

### Pagination

Lookup and inspector results can contain multiple pages:

```text
/co lookup -p 2
/co lookup -p 2:10
/co page -p 2:10
```

The `page` subcommand opens a page from the latest available result session. The optional value after the colon controls the number of rows displayed.

---

## Rollback and restore previews

Append `#preview` to a rollback or restore to inspect the proposed changes before applying them:

```text
/co rollback -u Notch -t 1h -r 20 #preview
```

After reviewing the preview:

- Run `/co apply` to apply the preview.
- Run `/co cancel` to discard the preview.

A preview must be created in-game. Sign actions cannot be previewed.

### Undo

`/co undo` reverses the most recent rollback or restore associated with the sender. A rollback is reversed with a restore; a restore is reversed with a rollback. It also cancels a preview when one is pending.

---

## Inspector

Enable or disable the inspector:

```text
/co inspect
/co inspect on
/co inspect off
/co inspect toggle
```

The inspector is player-only.

| Action | Result |
| --- | --- |
| Left-click a block | Show who placed the block. |
| Right-click a block | Show what adjacent block was removed. |
| Right-click while placing a block at a location | Show what was removed at that location. |
| Right-click while placing a block into another block | Show who placed the existing block, such as water. |
| Right-click a door, button, lever or container | Show who last used it. |

---

## Near

`/co near` performs a lookup around your current location, using a default 5-block area:

```text
/co near
/co near -t 1h
/co near -u Notch -t 1h
```

The dedicated `serverprotect.lookup.near` permission controls this command. Supplying a custom scope, such as a different radius or coordinates, also requires `serverprotect.lookup`.

---

## Purge

Purge permanently deletes old log records. Unlike rollback and restore, purged records cannot be recovered with `/co undo`.

```text
/co purge -t 30d
/co purge -t 30d -r #world_nether
/co purge -t 30d -i stone,dirt
/co purge -t 30d -a kill
/co purge -t 30d -i zombie,skeleton
```

| Filter | Description |
| --- | --- |
| `-t <time>` | Required age threshold for records to delete. |
| `-r <world>` | Optionally limit the purge to a world. |
| `-r <radius>` | Limit eligible block or entity-kill records around your current location. |
| `-i <targets>` | Limit deletion to selected blocks or entities. |
| `-e <targets>` | Exclude selected entities or users where supported. |
| `-a kill` | Purge entity-kill records separately from other activity. |

**Minimum age restrictions:**

- In-game purges can only delete data at least 30 days old.
- Console purges can only delete data at least 24 hours old.

A radius-based purge is only available in-game, applies to the current world, and must be restricted to block data or entity kills using `-i` or `-a kill`. It cannot be combined with a world selector.

### Database optimization: `#optimize`

Append `#optimize` to request additional database optimization after a purge:

```text
/co purge -t 30d #optimize
```

The effect depends on the database backend. SQLite already rebuilds the database during a manual purge; DuckDB checkpoints after deletion; MySQL and ClickHouse can perform additional cleanup or table optimization. This option can make MySQL and ClickHouse purges significantly slower and is usually unnecessary.

---

## Teleport

Teleport yourself to coordinates in the current world or a named world:

```text
/co teleport 100 200
/co teleport 100 64 200
/co teleport world 100 64 200
```

The two-coordinate form uses the current height. The three-coordinate form specifies X, Y and Z. Add a world name before the coordinates to change worlds. This command is player-only.

---

## Consumer

Pause or resume queue processing from the server console:

```text
/co consumer pause
/co consumer resume
```

The command also accepts `stop`/`disable` as pause aliases and `start`/`enable` as resume aliases. It is console-only. Pausing the consumer stops queued log records from being processed until it is resumed; use this only when you understand the storage and queue implications.

---

## Database migration

Migrate data to another supported backend from the console:

```text
/co migrate-db sqlite
/co migrate-db mysql
/co migrate-db duckdb
/co migrate-db clickhouse
/co migrate-db duckdb --full-validation
```

The target namespace must not already contain ServerProtect data. A DuckDB target must use a new database file, and `database-lock` must remain enabled. By default, migration validates table statistics and samples large history tables; `--full-validation` compares every copied row.

After a successful migration, ServerProtect updates `database-type` in `config.toml` before queued writes resume. Read the [Database Migration guide](/database-migration/) before migrating a live server.

The command is console-only and requires `serverprotect.migrate`.

---

## Network diagnostics

```text
/co network-debug
```

Runs the plugin-channel diagnostic test. The command requires `serverprotect.networking` and the `network-debug` configuration option to be enabled. It is intended for troubleshooting integrations, not routine administration.

---

## Give

```text
/co give <itemId>
```

Gives the player a supported ServerProtect item identified by its numeric item ID. The command is player-only and requires `serverprotect.give`, which is disabled by default. Do not grant this permission to ordinary staff groups.

---

## Status and reload

```text
/co status
/co reload
```

- `status` displays the plugin version, database backend/state, consumer queue information, auto-purge statistics and system information.
- `reload` reloads the plugin configuration. It may be temporarily unavailable while a purge or database migration is in progress.

---

## Help

Use `/co help` to display available commands. For focused help, use a topic:

```text
/co help lookup
/co help rollback
/co help restore
/co help params
/co help purge
/co help inspect
/co help teleport
```

---

## Hashtags

Hashtags add special behavior to supported commands.

| Hashtag | Effect |
| --- | --- |
| `#preview` | Preview a rollback or restore instead of immediately applying it. |
| `#count` | Return the number of rows found by a lookup. |
| `#sum` | Alias for the lookup count/summary output mode. |
| `#summary` | Show the row count and per-user material totals. |
| `#verbose` | Show additional information during a rollback or restore. |
| `#silent` | Show minimal information during a rollback or restore. |
| `#optimize` | Request additional database optimization during a purge. |

---

## Legacy syntax

The canonical syntax uses dash flags, for example:

```text
/co rollback -u Notch -t 1h -r 20
```

Legacy key-value parameters are still accepted for compatibility:

```text
/co rollback u:Notch t:1h r:20
```

This compatibility does not add abbreviated subcommands. Use full subcommand names such as `lookup`, `rollback`, `restore` and `inspect`.

## More information

- [Permissions](/permissions/)
- [Configuration](/config/)
- [Database migration](/database-migration/)
- [Automatic purging](/auto-purge/)
