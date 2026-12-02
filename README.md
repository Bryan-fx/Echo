# 🧠 Echo

**Echo is an intelligent, medium-weight server history and forensics plugin that lets your Minecraft server remember what happened.**

Instead of endlessly storing massive amounts of raw data, Echo intelligently prioritizes important events, compresses repetitive activity, and automatically removes outdated information.

### 🔎 Search Your Server's History

Quickly investigate questions like:

* Who took the diamonds from this chest?
* Who destroyed this build?
* Where did this item go?
* Who killed this player?
* What happened at this location?
* When was this block broken?
* What did a player do before they were banned?

### ⚡ Built for Performance

Echo is designed with large servers in mind.

* Medium-weight event tracking
* SQLite support out of the box
* MySQL/MariaDB support for larger servers
* Configurable data retention
* Automatic cleanup
* Event aggregation to reduce storage
* Only records information that actually matters

Instead of storing thousands of identical events:

> Bryan broke stone
> Bryan broke stone
> Bryan broke stone
> Bryan broke stone

Echo can summarize them as:

> **Bryan mined 47 stone blocks in this area over 3 minutes.**

### 🧠 Intelligent History

Echo separates events into different importance levels.

**Critical**

* Container transactions
* Valuable item transfers
* Player deaths
* Economy transactions
* Important administrative actions

**Normal**

* Block placement
* Block destruction
* Crafting
* Interactions

**Ignored**

* Movement
* Looking around
* Unimportant repetitive actions

### 🛠️ Example

```text
/Echo search diamonds
```

> 💎 **Diamond activity found**
>
> Player: Steve
> Time: September 29, 9:42 PM
> Action: Removed 14 diamonds
> Location: Bryan's storage room
> Destination: Steve's inventory

Minecraft doesn't just log your server anymore.

**It remembers it.**

## Current implementation

Echo is a Paper plugin (Java 25, Paper API 26.2). It currently records:

| Importance | What is recorded |
|---|---|
| Critical | Container transactions (items taken from / stored in chests, barrels, shulkers, furnaces...), valuable item drops, pickups and transfers, player deaths, economy commands, admin commands |
| Normal | Block placement and destruction, crafting, door / gate / lever / button interactions |

Normal events are **aggregated**: repeated actions by one player in one area merge into a single
entry such as "Bryan broke stone x47 over 3 min". Blocks listed under `ignored-blocks` are only ever
stored as part of such a summary.

### Commands

| Command | Description |
|---|---|
| `/echo search <query>` | Search players, actions, items and details. `diamonds` finds `DIAMOND`. |
| `/echo player <name>` | Recent activity of one player (useful before a ban) |
| `/echo near [radius]` | History around you (default and maximum radius are configurable) |
| `/echo reload` | Reload `config.yml` (needs `echo.reload`) |

Permissions: `echo.use` (search commands) and `echo.reload`, both default to ops.

### Storage

* **SQLite** by default: zero setup.
* **MySQL / MariaDB**: set `database.type: mysql` and fill in `database.mysql`. Uses HikariCP.
* Existing SQLite databases are upgraded automatically.
* Retention is configurable per importance level and cleaned up on a timer.

### Notes and limits

* **Economy and admin tracking is command based.** Echo logs the commands listed under
  `economy.commands` and `admin.commands`. Economy plugins can record exact transactions by calling
  `EchoPlugin#recordEconomy(...)`. There is no Vault hook, because Vault has no transaction event.
* **Container tracking compares contents** when a player opens and closes a container, so drags and
  shift-clicks are handled. If two players use the same container at once, changes can be
  misattributed. Items are counted by material, so renamed or enchanted variants are merged.
* Search results can lag by up to the flush interval while an aggregated entry is still open.
* Upgrading: new keys (`economy`, `admin`, `search.max-radius`) have built-in defaults, but copy them
  from the bundled `config.yml` if you want to edit them.

### Building

```text
mvn package
```

Runtime libraries (SQLite, HikariCP, MariaDB driver) are not shaded into the jar. Paper downloads them
from Maven Central on first start through the `libraries:` list in `plugin.yml`, so the server needs
internet access once. Copy `target/Echo-1.0.0.jar` into your Paper server's `plugins/` directory.

Tests run with `mvn test`. Java and Maven projects work directly in VS Code with the Extension Pack
for Java.
