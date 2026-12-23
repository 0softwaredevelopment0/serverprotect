# Permissions

ServerProtect uses Bukkit/Paper permissions to control command access and lookup visibility. Permissions are registered by the plugin during startup.

**All command permissions default to operators unless otherwise stated.** The two exceptions that matter most are the command-root permissions and `serverprotect.give`.

## How command access works

A command has two permission checks:

1. **Root permission** — allows the sender to use the selected command root.
2. **Subcommand permission** — allows the sender to use the requested action.

The three command roots are:

| Root | Permission | Default | Description |
| --- | --- | --- | --- |
| `/co` | `serverprotect.co` | `true` | Allows use of the short command root. |
| `/core` | `serverprotect.core` | `false` | Allows use of the `/core` command root. |
| `/serverprotect` | `serverprotect.serverprotect` | `false` | Allows use of the full command root. |

The default `/co` root is available to all senders, but the subcommand permissions still apply. The other roots must be granted explicitly. Granting a subcommand permission alone does not bypass the root check.

## Main permissions

| Permission | Default | Description |
| --- | --- | --- |
| `serverprotect.*` | `op` | Grants the permissions listed as children of the wildcard permission, subject to the exclusions described below. |
| `serverprotect.help` | `op` | Use `help`. |
| `serverprotect.inspect` | `op` | Use the inspector. |
| `serverprotect.lookup` | `op` | Search logged activity with `lookup`. |
| `serverprotect.rollback` | `op` | Perform rollbacks. |
| `serverprotect.restore` | `op` | Perform restores. |
| `serverprotect.purge` | `op` | Permanently purge old log data. |
| `serverprotect.teleport` | `op` | Use the teleport command. |
| `serverprotect.reload` | `op` | Reload the configuration. |
| `serverprotect.status` | `op` | View plugin status. |
| `serverprotect.consumer` | `op` | Pause or resume consumer queue processing. |
| `serverprotect.migrate` | `op` | Migrate database backends with `migrate-db`. |
| `serverprotect.networking` | `op` | Use the plugin-channel diagnostic command and networking API. |
| `serverprotect.give` | `false` | Use the restricted `give` command. This is opt-in and is not included in normal operator access. |

The `serverprotect.give` permission defaults to `false` and is explicitly excluded from the wildcard permission's children. Grant it only to trusted administrators who need the command.

### Wildcard permission caveat

On the current implementation, `serverprotect.*` grants the command and lookup permissions listed in the wildcard child map, but it does **not** grant:

- `serverprotect.give` — intentionally excluded.
- `serverprotect.migrate` — the permission is registered separately but is currently missing from the wildcard child map.

Therefore, grant `serverprotect.migrate` explicitly to any group that needs `/co migrate-db`, even when that group already has `serverprotect.*`.

The wildcard does not replace the separate root permissions `serverprotect.co`, `serverprotect.core` or `serverprotect.serverprotect`.

## Lookup permissions

The base permission `serverprotect.lookup` has the following child permissions. They allow you to restrict the categories of data a user can search.

| Permission | Default | Controls |
| --- | --- | --- |
| `serverprotect.lookup.block` | `op` | Block placement and breakage history. |
| `serverprotect.lookup.chat` | `op` | Chat message history. |
| `serverprotect.lookup.click` | `op` | Player interaction history. |
| `serverprotect.lookup.command` | `op` | Player command history. |
| `serverprotect.lookup.container` | `op` | Container transactions. |
| `serverprotect.lookup.inventory` | `op` | Player inventory transactions. |
| `serverprotect.lookup.item` | `op` | Dropped, picked-up, thrown, deposited and withdrawn items. |
| `serverprotect.lookup.kill` | `op` | Entity kill history. |
| `serverprotect.lookup.spawn` | `op` | Entity spawn history. |
| `serverprotect.lookup.session` | `op` | Player login and logout history. |
| `serverprotect.lookup.sign` | `op` | Sign text history. |
| `serverprotect.lookup.username` | `op` | Player username changes. |
| `serverprotect.lookup.near` | `op` | Use the dedicated `near` command. |

The child permissions are attached to `serverprotect.lookup`. Granting the base lookup permission therefore grants its child permissions as well. To prevent a group from searching a specific category, use your permissions plugin to explicitly negate that child node.

### Restricting lookup categories

For example, to allow a moderator to search logs but prevent them from searching chat and player commands, grant `serverprotect.lookup` and negate:

```text
-serverprotect.lookup.chat
-serverprotect.lookup.command
```

The exact method for assigning negative permissions depends on your permissions manager. In LuckPerms, these are normally set as false/negative nodes on the relevant user or group.

The command also checks the relevant category permission when a lookup uses that action. A user who lacks access to a category cannot retrieve that category's records simply by adding an action filter.

### Near and page permissions

- `/co near` requires `serverprotect.lookup.near`.
- A custom radius, coordinate or container scope on `near` also requires `serverprotect.lookup`.
- `/co page` is available to senders with `serverprotect.lookup`, `serverprotect.inspect` or `serverprotect.lookup.near`, so they can navigate an existing result session.

## Permissions by command

| Command | Required permission |
| --- | --- |
| `help` | `serverprotect.help` |
| `inspect` | `serverprotect.inspect` |
| `lookup` | `serverprotect.lookup` plus the relevant lookup category permission |
| `near` | `serverprotect.lookup.near`; custom scope also requires `serverprotect.lookup` |
| `page` | `serverprotect.lookup`, `serverprotect.inspect` or `serverprotect.lookup.near` |
| `rollback` | `serverprotect.rollback` |
| `restore` | `serverprotect.restore` |
| `apply` | `serverprotect.rollback` or `serverprotect.restore` |
| `cancel` | `serverprotect.rollback` or `serverprotect.restore` |
| `undo` | `serverprotect.rollback` or `serverprotect.restore` |
| `purge` | `serverprotect.purge` |
| `teleport` | `serverprotect.teleport` |
| `reload` | `serverprotect.reload` |
| `status` | `serverprotect.status` |
| `consumer` | `serverprotect.consumer` |
| `migrate-db` | `serverprotect.migrate` |
| `network-debug` | `serverprotect.networking` and the `network-debug` configuration option must be enabled |
| `give` | `serverprotect.give` |

The root permission for the chosen command label is also required. For example, a sender using `/core lookup` needs `serverprotect.core` and `serverprotect.lookup`.

## Suggested permission groups

These examples show the permission nodes to consider; adapt them to your permissions plugin and staff policy.

### Lookup-only moderator

Grant:

```text
serverprotect.lookup
serverprotect.lookup.near
```

Optionally negate child permissions such as `serverprotect.lookup.chat`, `serverprotect.lookup.command` or `serverprotect.lookup.inventory` to hide sensitive log categories.

### Rollback moderator

Grant:

```text
serverprotect.rollback
serverprotect.restore
```

Also grant `serverprotect.lookup` if the moderator should be able to inspect and search logs before changing the world.

### Administrator

Grant the required root permission and the relevant command nodes. `serverprotect.*` is the broad operator-level permission, but remember to grant `serverprotect.migrate` separately when database migration access is required. Do not grant `serverprotect.give` unless it is specifically needed.

## Security notes

- Treat `rollback`, `restore` and especially `purge` as high-impact permissions.
- Preview a rollback or restore before applying it to a large area.
- Purging permanently deletes records; it is not an alternative to rollback.
- Keep `serverprotect.give` restricted. It defaults to `false`.
- Database migration should be performed by trusted administrators from the console after reading the [Database Migration guide](/database-migration/).

## Related documentation

- [Commands](/commands/)
- [Configuration](/config/)
- [Database migration](/database-migration/)
