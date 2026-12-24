# Modrinth listing: Caravan Roads

Fill these fields when creating the project (after Conner's OK).

## Project
- Name: Caravan Roads
- Slug: `caravan-roads` (free on Modrinth, checked 2026-12-15, see RELEASE.md)
- Summary: A server-side add-on for Country Roads that records its village road network as a saved, queryable graph with an add-on API.
- Project type: Mod. Loader: NeoForge. Game version: 1.21.1.
- Environment: client optional (only for the Atlas map overlay), server required.
- Categories: `worldgen`, `library`
- License: MIT
- Source / Issues: https://github.com/connerkward/caravan-roads and https://github.com/connerkward/caravan-roads/issues (proposed public repo, not created yet)
- Icon: `publish/icon.png`

## Dependencies
- Map Atlases (optional, client). Modrinth: https://modrinth.com/mod/map-atlases-forge
- Country Roads (required). It is **not on Modrinth**, so there is no project to link. Add it as a dependency by file name (`countryroads-1.0.0-beta.10-1.21.1-neoforge.jar`) if the version form allows it, and say so in the description (below). It is on CurseForge: https://www.curseforge.com/minecraft/mc-mods/country-roads (project id 1777943).

## Description (paste the body below)

Every village in your world, joined by road, and remembered.

**Caravan Roads** works beside **Country Roads**, which lays real roads across the land between villages. This mod remembers them: which towns connect, by which road and how far. Traders, caravans and other mods can then follow the same roads you walk. Lone wheat fields along the way gain a small farmhouse in the nearest village's style, with a farmer living in it.

<!-- gallery -->

## What it adds
- **A living road map.** Every village a road reaches is recorded as the world forms, and kept up to date when a planned road is actually built.
- **Farmsteads on the roads.** A field by the roadside gets a farmhouse in the style of the village it belongs to, and a farmer to work it.
- **A network you can shape.** Add extra destinations or thin out how many villages are linked.
- **Roads on your Atlas.** With the Map Atlases mod, press M and every village, port and road Caravan Roads knows is drawn on the Atlas map: solid lines for built roads, dashed for planned ones, blue for sea routes. Hover a village for its name. Integrated with Map Atlases.
- **A map you can take out.** One command writes the network out for maps, websites or planning a trade route.
- **A base for other mods.** Contracts and Crates, Caravan Encounters and Growing Villages use it to know which towns are joined.

## Getting started
Nothing to craft. Install it with Country Roads and explore: the roads you find are the ones it keeps track of. The farmsteads can be turned off in the config.

## Works with
- **Map Atlases:** optional. Install it and Caravan Roads on your client too, and the Atlas map shows the whole road network (R hides it). Without either, nothing changes.
- **Lost Cities:** roads stay out of the cities.
- **Create:** the road network and Create get along.
- **Contracts and Crates, Caravan Encounters, Growing Villages:** each gains real routes to follow.

## Requirements
Minecraft 1.21.1 and NeoForge, plus [Country Roads](https://www.curseforge.com/minecraft/mc-mods/country-roads), installed separately. Server required; players only need it (with Map Atlases) to see the roads on their Atlas map. An unofficial add-on, not affiliated with Country Roads.
