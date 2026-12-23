# Changelog

All notable changes to **Wynn ME Storage** are documented in this file.

## [1.0.0+mc26.4] - 2026-12-23

### Added
- **Unified AE2/ME-style Bank Interface** for Wynncraft's **Account Bank** and **Character Bank**, styled in Wynncraft's warm walnut-wood, brass-gold, and emerald theme with Tile Grid and List views.
- **Wynncraft 2.1+ Classification, Extended Filters & WynnTrade Market Cache**:
  - 10 icon-labeled category tabs, rarity/tier-star/page/merge/sort chips with icons and tooltips, `Combat Level` + `Crafting Level` + `Market Price` sorting, lore search, and query syntax (`@mythic`, `$lv>90`, `$prof:jeweling`, `$price>=1le`, `$stat:walk_speed>=15`, `p:3`, `t:3`).
  - Dedicated **Advanced Filters** modal for **Level range**, **8 Ingredient Crafting Professions**, **Multi-Stat rules** (`AND`/`OR` across existing gear stats & ingredient resulting crafting stats/modifiers with live bank stat picker), and **Market Price range** (`E/EB/LE/STX`, per-unit or stack) loaded from local `WynnTrade` caches (`item_catalog_cache.json`, `client_price_baseline.json`, exported listings) and passive Trade Market price recording.
- **Middle-Click Item Pinning (`MMB`)**: pin items to the top of the storage view regardless of sort order while preserving active filter behavior.
- **Take X / Take All / Deposit X / Deposit All & Whole-Bank Stack Compaction**: merge partial stacks across single or multiple pages to reclaim bank slots.
- **Persistent Disk Cache**: automatically saves visited bank pages to compressed local NBT cache files across sessions.
- **Dedicated Build Auto-Equip Interface (Wynntils Two-Way Sync)**: standalone Wynncraft-themed Builds screen (keybind `N`, plus quick buttons in ME Bank, Vanilla Bank, Player Inventory, and Wynntils Build Loadouts) synced live with Wynntils `LoadoutService` (exact Base64 roll matching, 9-slot availability across equipped / inventory / Account & Character Bank caches, SP-dependency equip ordering, batch bank withdraw/stash, one-click Wynntils Skill Points / Full Build sync, and both Safe Guided and optional Auto modes).
- **Rule-Compliant Manual Guided Mode (Default)**: step-by-step slot/arrow/quick-jump (`[1]`–`[9]`) overlay with live client-predicted slot tracking, auto-completion on finish, and `Esc` cancel shortcut — zero automated clicks by default.
- **Optional Mod Menu + Cloth Config Integration**: hosts settings inside Mod Menu when both optional mods are present (hiding the in-bank gear icon), with automatic fallback to the built-in settings overlay when absent.
- **Deferred 3-Second Server-Rule Warning**: optional restricted toggles default to OFF and trigger a single 3-second confirmation screen only upon saving/closing settings if newly enabled.
- **Multilingual Support & Mod Icon**: full **English (`en_us`)**, **Russian (`ru_ru`)**, **French (`fr_fr`)**, and **Spanish (`es_es`)** localizations, crisp 256×256 Wynncraft pixel-art `icon.png`, and JUnit 5 test suite.
