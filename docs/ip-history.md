# Player IP and connection history

AuthMe records successful player joins and departures in a dedicated SQLite database at
`plugins/AuthMe/ip-history.db`. This is intentionally separate from AuthMe's configured
account database, so the history feature works with SQLite, MySQL/MariaDB, and PostgreSQL
account backends without changing their schemas.

Writes are serialized on a dedicated daemon thread and never run on the Minecraft event
thread. The database uses SQLite WAL mode, a busy timeout, and indexes for IP and player-name
lookups. Its write queue is bounded; if it fills, updates are dropped and a warning is logged.
On POSIX filesystems, the database and WAL sidecars are restricted to owner read/write where
supported. The database is not encrypted at rest, so protect the server volume and backups.

## Tables

### `player_connection_history`

| Column | Meaning |
| --- | --- |
| `player_uuid` | Stable Minecraft UUID; primary key |
| `player_name` | Most recently observed player name |
| `first_join` | First successful join recorded, Unix epoch milliseconds |
| `last_join` | Most recent successful join, Unix epoch milliseconds |
| `last_leave` | Most recent departure recorded, Unix epoch milliseconds; NULL until a departure |
| `is_online` | `1` after join, `0` after leave |

### `player_ip_history`

| Column | Meaning |
| --- | --- |
| `player_uuid` | Minecraft UUID |
| `ip_address` | IP address observed for that player |
| `first_seen` | First join/leave event observed for this UUID/IP pair, Unix epoch milliseconds |
| `last_seen` | Most recent event observed for this UUID/IP pair, Unix epoch milliseconds |

The `(player_uuid, ip_address)` pair is the primary key. Historical addresses are retained
when a player changes IP. IP addresses are stored as reported by the server socket; behind a
proxy, configure secure forwarding so the backend sees the real client address. Otherwise,
the database may contain the proxy address instead.

## Account count per IP

The `ip_account_counts` view provides one row per observed IP and counts distinct UUIDs:

```sql
SELECT ip_address, account_count
FROM ip_account_counts
ORDER BY account_count DESC, ip_address;
```

To list accounts associated with one address:

```sql
SELECT p.player_uuid, p.player_name, p.first_join, p.last_join, p.last_leave, p.is_online,
       h.first_seen, h.last_seen
FROM player_ip_history h
JOIN player_connection_history p ON p.player_uuid = h.player_uuid
WHERE h.ip_address = '203.0.113.10'
ORDER BY p.last_join DESC;
```

To inspect a player's complete IP history:

```sql
SELECT ip_address, first_seen, last_seen
FROM player_ip_history
WHERE player_uuid = '00000000-0000-0000-0000-000000000000'
ORDER BY first_seen;
```

Timestamps are Unix epoch milliseconds. Convert them in SQLite with
`datetime(first_join / 1000, 'unixepoch')` (and the corresponding column name).

## Scope and privacy

Only events observed after this feature is installed are recorded; earlier IP and join
history cannot be reconstructed reliably. A player who has never connected to this server
cannot have their IP discovered by AuthMe. This local database does not verify ownership of a Minecraft account. IP addresses are personal
network data and shared addresses do not prove that accounts belong to one person. Restrict
filesystem/database access and include the file in protected backups. AuthMe does not currently
automatically expire or delete history rows; administrators should define and enforce a retention
policy appropriate for their server.
