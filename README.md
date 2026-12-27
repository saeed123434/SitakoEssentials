# SitakoEssentials

> All-in-one Survival Essentials for Paper 1.20.1 — Vault Economy, clickable TPA, Homes GUI, Back history, Flight + Trails, Warps, and Mail.

**Version:** `1.0.0` · **Platform:** `Paper 1.20+` · **Java:** `17+` · **Source Files:** `21 main / 1 test`

---

## How It Works

Serves as the core Survival utility and Vault economy provider for TakoMC. Bundles clickable `/tpa`/`/tpahere` requests, interactive Homes & Warps GUIs, multi-step `/back` history, safe flight with cosmetic trails, offline mail, and everyday survival utilities in one lightweight plugin.

## Key Features

- Built-in Vault Economy provider with pay/balance/eco commands.
- Clickable MiniMessage TPA suite (`/tpa`, `/tpahere`, `/tpaccept`, `/tpdeny`, `/tptoggle`, `/tpauto`).
- Interactive Homes GUI, Warps, multi-history `/back`, safe flight + trails, and player mail.

## Commands

| Command | Usage | Description |
| :--- | :--- | :--- |
| `/tpa` | `/tpa <player>` | Request to teleport to another player |
| `/tpahere` | `/tpahere <player>` | Request another player to teleport to you |
| `/tpaall` | `/tpaall` | Request all online players to teleport to you |
| `/tpaccept` | `/tpaccept [player]` | Accept a pending teleport request |
| `/tpdeny` | `/tpdeny [player]` | Deny a pending teleport request |
| `/tpacancel` | `/tpacancel [player]` | Cancel your outgoing teleport request |
| `/tptoggle` | `/tptoggle` | Toggle incoming teleport requests on or off |
| `/tpauto` | `/tpauto` | Toggle auto-accepting incoming teleport requests |

## Permissions

| Permission Node | Default | Description |
| :--- | :---: | :--- |
| `sitakoessentials.*` | `op` | Full SitakoEssentials access |
| `sitakoessentials.admin` | `op` | — |
| `sitakoessentials.teleport.warmup.bypass` | `op` | — |
| `sitakoessentials.sethome.unlimited` | `op` | — |
| `sitakoessentials.fly` | `op` | — |
| `sitakoessentials.fly.safelogin` | `op` | — |
| `sitakoessentials.fly.trail` | `op` | — |
| `sitakoessentials.fly.others` | `op` | — |
| `sitakoessentials.tpa` | `true` | — |
| `sitakoessentials.tpaccept` | `true` | — |
| `sitakoessentials.tpdeny` | `true` | — |
| `sitakoessentials.tpacancel` | `true` | — |
| `sitakoessentials.tptoggle` | `true` | — |
| `sitakoessentials.tpauto` | `true` | — |
| `sitakoessentials.tpahere` | `op` | — |
| `sitakoessentials.home` | `true` | — |
| `sitakoessentials.sethome` | `true` | — |
| `sitakoessentials.delhome` | `true` | — |
| `sitakoessentials.renamehome` | `true` | — |
| `sitakoessentials.back` | `true` | — |
| `sitakoessentials.back.ondeath` | `true` | — |
| `sitakoessentials.back.gui` | `op` | — |
| `sitakoessentials.balance` | `true` | — |
| `sitakoessentials.baltop` | `true` | — |
| `sitakoessentials.pay` | `true` | — |
| *(+45 more)* | — | See `src/main/resources/plugin.yml` for the full permission tree |

## Configuration & Integrations

- SQLite (`data.db` / WAL mode)
- Vault API
- Optional integrations: `Vault`
- `config.yml` sections: `prefix`, `migration`, `economy`, `teleport`, `homes`, `flight`, `afk`, `repair`, `heal`, `feed`, `smelt`, `skull`, `near`, `vaults`, `rules`

## Build & Installation

```bash
mvn clean package
```

1. Copy the compiled JAR from `target/` into your server's `plugins/` folder.
2. Restart the server to generate default configuration files.

---

*Part of the **TakoMC / Sitako** custom Minecraft plugin suite.*
