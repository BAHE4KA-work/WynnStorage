# Wynn ME Storage

Client-side **Fabric** quality-of-life mod for **Minecraft 26.4** that brings an **AE2 / ME-terminal-style unified storage interface** to **Wynncraft's Account Bank & Character Bank**, styled in Wynncraft's warm walnut-wood, brass-gold, and emerald aesthetic.

Out of the box, the mod runs in **100% Wynncraft-compliant Safe Mode**: passive local caching of pages you visit plus a step-by-step **Manual Guided Mode** that highlights the exact slots and keys to click without sending any automated clicks.

## Features

- **Unified ME-Style Bank View (Tiles & List)**
  - Aggregates all cached pages of your **Account Bank** (up to 21 pages) and **Character Bank** (up to 12 pages) into a single scrollable view.
  - Switch instantly between **Tile Grid** (ME terminal style) and **Compact List** views.
  - Optional **Stack Grouping** merges identical items scattered across multiple bank pages into one combined total count.
  - One-click switching between the **ME Interface** and Wynncraft's **Standard Bank** view without closing the chest.

- **Wynncraft 2.1+ Filters, Search & Sorting**
  - **10 Icon-Labeled Category Tabs**: `All`, `Weapons`, `Armor`, `Accessories`, `Ingredients`, `Materials`, `Consumables`, `Powders`, `Emeralds`, `Misc` (parsed using Wynncraft 2.1+ emblem glyphs, colors, and lore signatures).
  - **Icon Filter Chips & Extended Filters Modal**:
    - Quick bar filters for **Rarity** (`Mythic` → `Normal`), **Tier Stars** (`1★+` / `2★+` / `3★+`), **Bank Page**, and **Stack Grouping**.
    - **Advanced Filters (`Filters` button)**: filter by **Level Range** (Combat & Crafting Level + presets), **Ingredient Crafting Professions** (all 8 crafting professions), **Multi-Stat Rules** (`AND`/`OR` logic across both existing gear stats and ingredient resulting craft stats/durability/duration/charges/effectiveness, with a live bank stat dropdown picker), and **Market Price Range** (`E / EB / LE / STX`, per-unit or total stack) powered by a local **WynnTrade** cache (`item_catalog_cache.json` + `client_price_baseline.json` / exported listings) plus passive local Trade Market price observation.
  - **Smart Sorting**: sort ascending or descending by **Count**, **Name**, **Rarity**, **Level** (recognizes both `Combat Level` and `Crafting Level`), **Market Price**, or **Page**.
  - **Middle-Click Pinning (`MMB`)**: pin favorite items to the top of the list across all sort modes (orthogonal to filters — pinned items still respect active filters).
  - **Power Search**: supports plain name/lore search plus `@mythic`, `@legendary`, `@ingred`, `$lv>90`, `$lv>=100`, `p:3`, `t:3`, and `~lore` queries.

- **Item Actions & Whole-Bank Stack Compaction**
  - **Take X**, **Take All**, **Deposit X**, **Deposit All** with quick amount chips (`1`, `16`, `64`, `Max`, `-16`, `-1`, `+1`, `+16`) and direct mouse shortcuts (`2×LMB` for stack, `Shift+LMB` for all, `RMB` for 1).
  - **Compact (`+N` freeable slots)**: detects all partial stacks of identical items across pages (e.g. `15 + 23 → 38`) and guides you through merging them to free bank slots.

- **Persistent Disk Caching**
  - Saves scanned pages to compressed local NBT files (`config/wynnmestorage/cache_account_bank.nbt` and `cache_character_bank.nbt`) so your entire bank stays searchable across restarts without re-flipping pages.

- **Rule-Compliant Manual Guided Mode (Default)**
  - Never sends automated container clicks in default settings.
  - For any multi-page **Take**, **Deposit**, **Compact**, or **Page Sync** action, switches to the live bank screen, highlights the exact next slot/arrow/hotbar quick-jump key (`[1]`–`[9]`), automatically adapts if you change pages, auto-completes when finished, and lets you press `Esc` anytime to cancel without closing the bank.

- **Mod Menu + Cloth Config Integration (Optional)**
  - When **Mod Menu** and **Cloth Config** are installed, settings move cleanly into **Mod Menu → Wynn ME Storage** and the toolbar `⚙` button hides to give more room to the search bar.
  - Without them, the mod falls back cleanly to its built-in `⚙` settings overlay inside the bank UI.
  - Optional advanced modes (*auto-clicks*, *guide cursor assist*, *auto-scan on open*) are **OFF by default**, live under a separate **`⚠ Outside Server Rules`** section, and display a mandatory **3-second confirmation warning** upon saving if newly enabled.

- **Multilingual Support**
  - Built-in localizations for **English (`en_us`)**, **Russian (`ru_ru`)**, **French (`fr_fr`)**, and **Spanish (`es_es`)**.

## Controls & Search Reference

| Input / Query | Action |
|---|---|
| `LMB` on item | Select item in the Action Dock |
| `MMB` (Middle Click) | Pin / unpin item to the top of the list |
| `2×LMB` on bank item | Take 1 stack |
| `Shift + LMB` | Take All (bank) / Deposit All (inventory) |
| `RMB` on item | Take 1 (bank) / Deposit 1 (inventory) |
| `RMB` on filter chip | Reset category / rarity / star / page filter, or flip sort direction |
| `Esc` (during guide) | Cancel active manual guide without closing the bank |
| `@mythic` / `@rare` / `@ingred` | Filter by rarity or category in search |
| `$lv>90` / `$lv<=50` | Filter by Combat Level or Crafting Level |
| `$prof:jeweling` | Filter ingredients by crafting profession |
| `$price>=1le` / `$price:1eb-1le` | Filter by cached market price (`E / EB / LE / STX`) |
| `$stat:walk_speed>=15` / `$stat:durability>=-50` | Filter by item stats or ingredient resulting craft stats |
| `p:3` / `t:3` | Filter by bank page (`p:`) or ingredient/material star tier (`t:`) |

## Wynncraft Server Rules & Safe Mode

By default, **Wynn ME Storage** operates in **100% manual, read-only/visual-guide mode** designed to comply with Wynncraft's third-party mod rules (no automated clicks, no macros, no automatic cursor movement).

Optional automation toggles exist in settings solely for private/offline/non-restricted environments, are **disabled by default**, and require explicit confirmation through a 3-second warning screen before saving. **Do not enable restricted options on servers that prohibit automated inventory clicks.**

## Requirements

- **Minecraft**: `26.4`
- **Mod Loader**: Fabric Loader `>= 0.20.1`
- **Required Dependency**: [Fabric API](https://modrinth.com/mod/fabric-api)
- **Optional Integrations**: [Mod Menu](https://modrinth.com/mod/modmenu) + [Cloth Config API](https://modrinth.com/mod/cloth-config)
- **Environment**: Client-side only

## Building from Source

Requires **JDK 25**.

```bash
./gradlew clean test build
```

The built JAR is written to `build/libs/wynn-me-storage-<version>+mc26.4.jar`.

## License

[MIT](LICENSE) © 2026 BAHE4KA1

- Source: https://github.com/BAHE4KA-work/WynnStorage
- Issues: https://github.com/BAHE4KA-work/WynnStorage/issues
