import fs from "node:fs";
const p = "F:\\xiangmu\\mod\\图标库\\overrides.json";
const j = JSON.parse(fs.readFileSync(p, "utf8"));
const add = {
  chest: "entity/chest/normal",
  trapped_chest: "entity/chest/trapped",
  ender_chest: "entity/chest/ender",
  copper_chest: "entity/chest/copper",
  waxed_copper_chest: "entity/chest/copper",
  exposed_copper_chest: "entity/chest/copper_exposed",
  waxed_exposed_copper_chest: "entity/chest/copper_exposed",
  weathered_copper_chest: "entity/chest/copper_weathered",
  waxed_weathered_copper_chest: "entity/chest/copper_weathered",
  oxidized_copper_chest: "entity/chest/copper_oxidized",
  waxed_oxidized_copper_chest: "entity/chest/copper_oxidized",
  tripwire_hook: "block/tripwire_hook",
  bell: "block/bell_side",
  barrel: "block/barrel_side",
  ancient_debris: "block/ancient_debris_side",
  cactus: "block/cactus_side",
  cake: "block/cake_top",
  campfire: "block/campfire_log",
  soul_campfire: "block/soul_campfire_log_lit",
  enchanting_table: "block/enchanting_table_top",
  blast_furnace: "block/blast_furnace_front",
  cartography_table: "block/cartography_table_top",
  lectern: "block/lectern_top",
  loom: "block/loom_top",
  jukebox: "block/jukebox_side",
  beehive: "block/beehive_front",
  bee_nest: "block/bee_nest_front",
  basalt: "block/basalt_side",
  polished_basalt: "block/polished_basalt_side",
  bone_block: "block/bone_block_side",
  azalea: "block/azalea_top",
  flowering_azalea: "block/flowering_azalea_top",
  dripstone_block: "block/dripstone_block",
  pointed_dripstone: "block/pointed_dripstone_up_tip",
  composter: "block/composter_side",
  stonecutter: "block/stonecutter_saw",
  smithing_table: "block/smithing_table_front",
  fletching_table: "block/fletching_table_front",
  grindstone: "block/grindstone_side",
  cauldron: "block/cauldron_side",
  water_cauldron: "block/water_cauldron_side",
  lava_cauldron: "block/lava_cauldron_side",
  powdered_snow_cauldron: "block/powder_snow_cauldron_side",
  respawn_anchor: "block/respawn_anchor_side0",
  lodestone: "block/lodestone_side",
  target: "block/target_side",
  scaffolding: "block/scaffolding_side",
  chain: "block/chain",
  lantern: "block/lantern",
  soul_lantern: "block/soul_lantern"
};
let n = 0;
for (const [k, v] of Object.entries(add)) {
  if (!fs.existsSync("F:\\tmp\\texscan\\assets\\minecraft\\textures\\" + v + ".png")) { console.log("  跳过(贴图不存在):", k, "->", v); continue; }
  j.overrides[k] = v; n++;
}
fs.writeFileSync(p, JSON.stringify(j, null, 2) + "\n", "utf8");
console.log("新增覆盖:", n, " 总条目:", Object.keys(j.overrides).length);