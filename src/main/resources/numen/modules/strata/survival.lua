-- The first Strata survival slice: gather, craft, travel, fight and retreat.
-- The module composes Numen's native atoms. It never drives a second body.
local M = {}

local function option(opts, name, fallback)
  local value = opts[name]
  return value == nil and fallback or value
end

---Run the bounded survival milestone in one serial Numen program.
---It mines a nearby log cluster and picks up its drops, crafts a wooden tool chain,
---walks to a nearby stone cluster and upgrades the tool, retreats from a visible
---hostile when requested, then clears the remaining nearby hostiles. Native Numen
---reflection chains can interrupt every body task and resume it afterward.
---@param opts? {log?: string, stone?: string, radius?: integer, threat_radius?: integer, fight_radius?: integer, retreat_distance?: integer}
---@return table result dug integer, crafted table, fights integer, retreat boolean
function M.run(opts)
  opts = opts or {}
  strata.survival.begin()
  local radius = option(opts, "radius", 24)
  local log_name = option(opts, "log", "minecraft:oak_log")
  local stone_name = option(opts, "stone", "minecraft:stone")
  local threat_radius = option(opts, "threat_radius", 16)
  local fight_radius = option(opts, "fight_radius", 16)
  local retreat_distance = option(opts, "retreat_distance", 0)

  local logs = numen.scan.blocks(log_name, {radius = radius})
  if #logs == 0 then
    raise("not_found", "no " .. log_name .. " cluster is loaded within " .. radius .. " blocks",
        "walk closer to a tree and run strata.survival.run again")
  end

  local log_cluster = logs[1]
  strata.survival.mark("collect")
  numen.move.walk(log_cluster.nearest, 2)
  local dug = numen.work.mine(log_cluster)

  strata.survival.mark("craft")
  local crafted = {}
  local function make(item, count)
    local made = numen.inv.make(item, count)
    crafted[#crafted + 1] = {item = item, count = made}
    return made
  end

  make("minecraft:oak_planks", 12)
  make("minecraft:crafting_table", 1)
  make("minecraft:stick", 6)
  make("minecraft:wooden_pickaxe", 1)

  local stones = numen.scan.blocks(stone_name, {radius = radius})
  if #stones > 0 then
    strata.survival.mark("navigate")
    numen.move.walk(stones[1].nearest, 2)
    dug = dug + numen.work.mine(stones[1])
    make("minecraft:stone_pickaxe", 1)
  end

  local retreated = false
  local nearby = numen.scan.entities("hostile", {radius = threat_radius})
  if retreat_distance > 0 and #nearby > 0 then
    strata.survival.mark("retreat")
    numen.move.away(nearby[1], retreat_distance)
    retreated = true
  end

  strata.survival.mark("combat")
  local fights = numen.fight.clear(fight_radius)
  strata.survival.mark("complete")
  return {dug = dug, crafted = crafted, fights = fights, retreat = retreated}
end

return M
