# Modrinth Release Package Guide

This file contains:
1. A **ready-to-paste Modrinth project description** (Summary + Body).
2. An **upload checklist** with exact metadata values for Modrinth.

---

## 1. Ready-to-Paste Modrinth Summary (short tagline, max 250 chars)

> AE2/ME-style unified interface for Wynncraft Account & Character Banks with persistent caching, icon filters & search, MMB pinning, stack compaction, and a rule-compliant manual guide.

---

## 2. Ready-to-Paste Modrinth Project Body

```markdown
**Wynn Storage** is a client-side **Fabric** quality-of-life mod for **Wynncraft** that turns your multi-page **Account Bank** and **Character Bank** into a unified **AE2 / ME-terminal-style** storage screen styled to match Wynncraft's UI.

Out of the box, the mod runs in **100% Wynncraft-compliant Safe Mode**: passive local caching of visited pages plus a step-by-step **Manual Guided Mode** with visual slot highlights and zero automated clicks.

---

### Features

#### Unified ME-Style Bank Interface
- View all cached pages of your **Account Bank** (up to 21 pages) and **Character Bank** (up to 12 pages) in one scrollable **Tile Grid** or **List** view.
- Combine identical stacks across all pages into one entry with summed counts (toggleable anytime).
- Switch smoothly between the **ME Interface** and Wynncraft's standard bank GUI without closing the chest.

#### Smart Wynncraft 2.1+ Filters, Search & Pinning
- **10 Icon Category Tabs**: `All`, `Weapons`, `Armor`, `Accessories`, `Ingredients`, `Materials`, `Consumables`, `Powders`, `Emeralds`, `Misc`.
- **Filter & Sort Chips + Extended Filters Modal**: filter by **Rarity**, **Tier Stars (`1★+`–`3★+`)**, **Bank Page**, **Level Range**, **8 Ingredient Crafting Professions**, **Multi-Stat Rules** (existing gear stats + ingredient resulting craft stats/durability/effectiveness with a bank stat picker), and **Market Price** (`E/EB/LE/STX` from local WynnTrade cache or passive Trade Market prices). Sort ascending/descending by **Count**, **Name**, **Rarity**, **Level** (including **Crafting Level**), **Price**, or **Page**.
- **Power Search**: search names & item lore, plus shorthand filters like `@mythic`, `$lv>90`, `$prof:jeweling`, `$price>=1le`, `$stat:walk_speed>=15`, `p:3`, and `t:3`.
- **Middle-Click Pinning (`MMB`)**: pin frequently used items to the top of the list across all sort modes without bypassing filters.

#### Transfers & Whole-Bank Stack Compaction
- **Take X**, **Take All**, **Deposit X**, **Deposit All** with quick amount buttons (`1`, `16`, `64`, `Max`, `±1`, `±16`) and mouse shortcuts (`2×LMB`, `Shift+LMB`, `RMB`).
- **Stack Compaction (`+N` freeable slots)**: finds incomplete stacks of identical items across your bank (e.g. `15 + 23 → 38`) and guides you through combining them to free up storage slots.

#### Build Auto-Equip (Synchronized with Wynntils)
- Dedicated **Builds** interface (`N` keybind, or buttons inside Bank, Inventory, and Wynntils's Build Loadouts screen) with **live two-way sync** to Wynntils `LoadoutService`.
- Tracks all 9 build slots (Armor, Accessories, Weapon + customizable Hotbar slot `1–7`) with exact roll matching across your equipped gear, inventory, open bank, and Account/Character bank caches.
- Pulls missing pieces from your bank in one batch, stashes old gear away, equips in SP-dependency order, and chains with Wynntils Skill Points / Full Build loading — using **Safe Manual Guided Mode** by default.

#### Rule-Compliant Manual Guided Mode & Persistent Cache
- **Persistent Local NBT Cache**: remembers visited pages between game sessions so you don't need to re-browse your bank every time.
- **Step-by-Step Manual Guide (Default)**: highlights the exact slot, page arrow, or quick-jump hotbar key (`[1]`–`[9]`) for every action, auto-updates if you flip pages manually, auto-completes once finished, and cancels cleanly with `Esc`.
- **Mod Menu + Cloth Config Support (Optional)**: configures cleanly inside Mod Menu when installed (falling back to the built-in `⚙` overlay otherwise). Any optional automation settings are **disabled by default** and gated behind a mandatory 3-second server-rules warning on save.

#### Built-in Languages
- English (`en_us`)
- Русский (`ru_ru`)
- Français (`fr_fr`)
- Español (`es_es`)

---

### Requirements

- **Minecraft 26.4** (client-side only)
- **Fabric Loader** `0.20.1+`
- **Fabric API** *(required)*
- **Mod Menu** & **Cloth Config API** *(optional, for external settings menu)*
- **Wynntils** *(optional, for live two-way Build Loadouts synchronization)*
```

---

## 3. Modrinth Upload Checklist

- **File to upload**: `build/libs/wynn-me-storage-1.0.0+mc26.4.jar`
- **Project Icon**: `src/main/resources/assets/wynnmestorage/icon.png` (256×256 PNG, also bundled inside the JAR)
- **Project Type**: Mod
- **Environment**: Client-side (`Client: Required`, `Server: Unsupported`)
- **Loader**: `Fabric`
- **Game Version**: `26.4`
- **Required Dependency**: `Fabric API` (`P7dR8mSH`)
- **Optional Dependencies**:
  - `Mod Menu` (`mOgUt4GM`)
  - `Cloth Config API` (`9s6osm5g`)
- **Categories**: `Storage`, `Utility`
- **License**: `MIT`
- **Version Number**: `1.0.0+mc26.4`
- **Release Channel**: `Release`
- **Changelog**: copy the `[1.0.0+mc26.4]` section from `CHANGELOG.md`
- **Author**: `BAHE4KA1`
- **Source Code URL**: `https://github.com/BAHE4KA-work/WynnStorage`
- **Issues URL**: `https://github.com/BAHE4KA-work/WynnStorage/issues`
- **Gallery Screenshots (recommended)**:
  1. Unified ME Storage Tile Grid view styled in Wynncraft wood/gold theme with icon filter tabs
  2. List View with search query (`@mythic` / `$lv>90`) and MMB-pinned items at the top
  3. Manual Guided Mode overlay highlighting target slots & quick-jump keys on the live bank screen
  4. Stack Compaction (`+N` freeable slots) action dock & tooltip breakdown
  5. Mod Menu + Cloth Config settings screen showing General (Rule-Compliant) tab
