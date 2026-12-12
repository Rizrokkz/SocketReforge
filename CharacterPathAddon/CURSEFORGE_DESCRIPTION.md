# Forgified

**Forgified is an optional skill tree and character progression addon for Socket Reforge.** Build a character around the weapons you use, earn progression XP through supported bench actions, and spend skill points across a class-focused tree.

## Features

- Weapon branches for daggers, swords, axes, maces, spears, shortbows, crossbows, and staves, alongside general combat and survivability paths.
- Persistent character progression with rankable nodes and bonuses for combat, defense, socketing, refining, and lore.
- A native in-game player view with tree navigation, node details, and bonus summaries.
- An OP-only in-game editor for changing nodes and links and publishing the tree.
- A companion Python desktop editor is available in the Socket Reforge source repository for editing the same tree data.
- Optional access to the player view through the Forgified statue interaction.
- Runtime settings for XP awarded by successful and failed supported bench actions.

## Requirements

- Hytale server version `0.8.x`.
- Socket Reforge. Forgified extends its progression and bench systems and does not run by itself.

## Installation

Install both the Socket Reforge JAR and the Forgified addon JAR in the server's `mods` folder, then restart the server. Keep the two mods on compatible versions.

## How to Use

1. Open the tree by interacting with the `Furniture_Human_Ruins_Statue` statue in the craftable via Goblin Lab Tinkering Bench using 20 Rock_Volcanic and a Ingredient_Gobliterator_Core. An OP can also open it with `/forgified`.
2. Earn Forgified XP by using supported Socket Reforge benches, including refining, socketing, essence, and lore services. Successful and failed actions can award different amounts.
3. Every 100 XP earns one skill point. In the tree, select an unlocked node connected to a node you have already allocated, then spend a point to unlock or rank it. Some path nodes ask you to choose a stat bonus.
4. Follow branches that fit your weapon and play style. Use the tree's node details and bonus summary to review your choices.

Server owners can open the OP-only editor with `/forgifiededit` to change the tree and publish it. The runtime configuration includes XP rate controls for successful and failed bench actions.

## Commands

- `/forgified` opens the player tree (OP-only; the statue interaction is available to players).
- `/forgifiededit` opens the OP-only tree editor.
- `/forgifiedadmin` provides OP-only progression testing controls.

The previous `/characterpath`, `/characterpathedit`, and `/characterpathadmin` command names remain available as aliases.
