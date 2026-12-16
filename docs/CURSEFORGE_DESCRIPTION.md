<h1>Socket Reforge</h1>

<p><strong>Upgrade equipment, build socket combinations, and shape your combat style.</strong> Socket Reforge adds configurable refinement, socketing, essence, lore, and resonance systems to Hytale, with native in-game interfaces and server-side settings.</p>

<h2>Core systems</h2>

<h3>Equipment refinement</h3>
<p>Use Refinement Globs at a Reforge Bench to improve weapons and armor. Each attempt can upgrade, grant a two-level jackpot, leave the item unchanged, lower its refinement, or break it. Risk and outcomes increase with refinement level. Server owners can configure the level cap, tier materials, outcome weights, damage and defense bonuses, and support tools.</p>

<h3>Socket punching</h3>
<p>Add regular or lore sockets to eligible equipment at the Socket Punch Bench. Socket Punchers are required; optional support materials can adjust the results. Success rates, break chances, and socket limits are configurable, and the UI previews the item’s current sockets and lore colors.</p>

<h3>Essences</h3>
<p>Place essences into equipment sockets to gain stat bonuses. The six essence themes are Fire, Ice, Lightning, Life, Void, and Water. Repeated essences can build stronger consecutive tiers, and socket order can matter for resonance combinations. Essence effects can include damage, elemental effects, critical stats, attack speed, health, regeneration, evasion, and life steal.</p>
<p>Use the supported bench tools to clear or repair socket states and rework a build.</p>

<h3>Lore spirits</h3>
<p>Socket a matching Spirit gem and lore socket, then defeat eligible enemies to bind a spirit to the weapon. Bound spirits can trigger combat abilities. Procs grant lore XP; feed the spirit at its thresholds to continue leveling it. Socket color, spirit pools, XP, and feeding costs are configurable.</p>

<h3>Resonance and socketed loot</h3>
<p>Discover ordered essence combinations that grant additional effects when the required sockets are filled. Eligible enemies and containers can also roll equipment with sockets; loot chances and socket ranges are configurable.</p>

<h3>Combat feedback and gear progression</h3>
<p>Refinement and socket bonuses feed into combat calculations. Native damage numbers can show elemental damage colors, and the affinity HUD helps identify enemy elemental affinities. Optional ascension and corruption systems provide further equipment progression.</p>

<h2>How to play</h2>
<ol>
  <li>Refine equipment at a Reforge Bench with the required refinement material.</li>
  <li>Use a Socket Punch Bench and Socket Punchers to add sockets. Add support materials when you want to alter the roll.</li>
  <li>Use the Essence Socket Bench to fill regular sockets and arrange essence combinations.</li>
  <li>For lore abilities, add a lore socket, place a matching Spirit gem, then defeat eligible enemies and feed the spirit as it levels.</li>
  <li>Check the in-game previews and tooltips to review socket state, bonuses, and outcomes.</li>
</ol>

<h2>Native interfaces</h2>
<p>Bench screens, runtime configuration, the compendium, and equipment tools use Hytale’s native Custom UI. Socket Reforge does not require HyUI.</p>

<h2>Optional Forgified addon</h2>
<p><strong>Forgified</strong> is a separate optional addon that adds a class-focused skill tree for daggers, swords, axes, maces, spears, shortbows, crossbows, and staves, plus general combat and survivability paths. Players can earn progression XP and spend skill points in the tree. Server operators can edit and publish the tree in-game.</p>
<ul>
  <li>Install both Socket Reforge and the Forgified addon JARs in the server’s <code>mods</code> folder.</li>
  <li>Players can open the tree through the Forgified statue interaction. The <code>Furniture_Human_Ruins_Statue</code> can be crafted at the Goblin Lab Tinkering Bench under Decoration with 20 <code>Rock_Volcanic</code> and 1 <code>Ingredient_Gobliterator_Core</code>.</li>
  <li>Operators can use <code>/forgified</code> to open the player view and <code>/forgifiededit</code> to edit the tree.</li>
</ul>

<h2>Configuration</h2>
<p>Settings are generated as JSON when the server starts. Common files include:</p>
<ul>
  <li><code>RefinementConfig</code> — refinement limits, materials, bonuses, and outcome rates.</li>
  <li><code>SocketConfig</code> — socket limits, success rates, and break chances.</li>
  <li><code>LootSocketRollConfig</code> — socketed equipment loot rolls.</li>
  <li><code>LoreConfig</code> and <code>LoreMappingConfig</code> — lore XP, feeding, gem colors, spirits, and ability mappings.</li>
  <li><code>AscensionConfig</code>, <code>CorruptionConfig</code>, and <code>ElementalAffinityConfig</code> — optional progression and combat settings.</li>
  <li><code>SFXConfig</code> — sound effects and supported bench blocks.</li>
</ul>
<p>Many settings can also be adjusted through the runtime configuration UI.</p>

<h2>Commands</h2>
<ul>
  <li><code>/socketpunch</code> and <code>/essence</code> — open the corresponding bench interfaces.</li>
  <li><code>/loregem</code> and <code>/lorefeed</code> — open lore socketing and feeding interfaces.</li>
  <li><code>/reforgeadmin</code> — administrator tools for testing refinement and socket metadata.</li>
  <li>With Forgified installed: <code>/forgified</code>, <code>/forgifiededit</code>, and <code>/forgifiedadmin</code>.</li>
</ul>

<h2>Installation</h2>
<ol>
  <li>Place the Socket Reforge JAR in the Hytale server’s <code>mods</code> folder.</li>
  <li>Restart the server. Configuration files are created automatically.</li>
  <li>Install the separate Forgified JAR as well if you want the skill tree addon.</li>
</ol>

<h2>Links</h2>
<ul>
  <li><a href="https://legacy.curseforge.com/hytale/mods/socket-reforge/settings/issues">Report an issue</a></li>
  <li><a href="https://github.com/Rizrokkz">Source code</a></li>
  <li><a href="https://www.youtube.com/watch?v=QZYTjpr7mms">Test video</a></li>
  <li><a href="https://discord.gg/ATXAqrKGF4">Discord</a></li>
  <li><a href="https://ko-fi.com/P5P41T8LCR">Support the project</a></li>
</ul>

<p><em>Made by iRaiden</em></p>
