# Modrinth listing: Caravan Roads

Fill these fields when creating the project (after Conner's OK).

## Project
- Name: Caravan Roads
- Slug: `caravan-roads` (free on Modrinth, checked 2026-12-15, see RELEASE.md)
- Summary: A server-side add-on for Country Roads that records its village road network as a saved, queryable graph with an add-on API.
- Project type: Mod. Loader: NeoForge. Game version: 1.21.1.
- Environment: client unsupported (optional), server required.
- Categories: `worldgen`, `library`
- License: MIT
- Source / Issues: https://github.com/connerkward/caravan-roads and https://github.com/connerkward/caravan-roads/issues (proposed public repo, not created yet)
- Icon: `publish/icon-512.png`

## Dependencies
- Country Roads (required). It is **not on Modrinth**, so there is no project to link. Add it as a dependency by file name (`countryroads-1.0.0-beta.10-1.21.1-neoforge.jar`) if the version form allows it, and say so in the description (below). It is on CurseForge: https://www.curseforge.com/minecraft/mc-mods/country-roads (project id 1777943).

## Description (paste the body below)

# Caravan Roads

A server-side add-on for **Country Roads** (by Profet, CurseForge only) that records the village road network it builds as a graph you can query.

Country Roads connects villages with real, terrain-following roads. Caravan Roads watches it do that and saves the result in your world:

- **Nodes**: every village a road leads to, with position, name and structure tag.
- **Edges**: every road, with its real centreline, length, sign distance and a status (`PLANNED`, then `PAINTED` once the road exists in the world).
- **A public API** (`dev.connerward.caravanroads.api`) so other mods can listen for road changes, find routes between villages, and register their own endpoints.

With the default config it does not change where Country Roads puts roads. Optional config can add extra road destinations, thin out the network with per-structure keep chances, and more.

## Requirements
- Minecraft 1.21.1, NeoForge 21.1.x
- **Country Roads 1.0.0-beta.10 or newer** (required; download it from its CurseForge page: https://www.curseforge.com/minecraft/mc-mods/country-roads). It is All Rights Reserved and cannot be bundled.
- Server side only. Clients do not need it.

## Commands
- `/countryroads graph status`: node and edge counts, paint progress
- `/countryroads graph export`: write `world/data/countryroads/graph.json`

## Config
`config/countryroads-caravan.json`, reloaded while running. Main keys: `captureGraph`, `roadDestinations`, `villageConnectChance`, `roadTiers`, `streetElements`, `waysideStructures`, `spawnRoadRadius`, `farmsteads`. Full table in the README.

**Farmsteads** are on by default: each lone wheat field that Country Roads plans gets a small farmhouse (from the nearest village's own building set) and one farmer villager. Set `"farmsteads": false` for an observer-only install.

## Compatibility
Optional, no hard dependency: Lost Cities (roads stay out of city chunks), Sable, Create (drawbridge operator, needs a data file), canal-towns.

Caravan Roads ships none of Country Roads' code or assets.
