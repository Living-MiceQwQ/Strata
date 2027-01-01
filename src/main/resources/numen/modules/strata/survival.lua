-- Gather, craft, travel and retreat. Nearby threats are handled by automatic self-defense.
-- Numen's task slot runs both world tasks and Vex combat on the same body.
local M = {}
local CRAFTING_TABLE = "minecraft:crafting_table"

local function option(opts, name, fallback)
  local value = opts[name]
  return value == nil and fallback or value
end

local function prepare_crafting_table()
  if #numen.scan.blocks(CRAFTING_TABLE, {radius = 16}) > 0 then
    return
  end
  local pos = numen.status.self().pos
  local x, y, z = math.floor(pos.x), math.floor(pos.y), math.floor(pos.z)
  -- Leave room for the body when it stopped near a cell boundary after collecting drops.
  for _, offset in ipairs({{2, 0}, {-2, 0}, {0, 2}, {0, -2}}) do
    local cell = {x = x + offset[1], y = y, z = z + offset[2]}
    if numen.scan.block(cell).is_air
        and numen.scan.block({x = cell.x, y = y - 1, z = cell.z}).is_solid then
      local result = numen.build.place({{name = CRAFTING_TABLE, pos = cell}})
      if result.placed > 0 then
        return
      end
    end
  end
end

---Gather wood and stone, craft tools, and optionally retreat from nearby threats.
---@param opts? {log?: string, stone?: string, radius?: integer, threat_radius?: integer, retreat_distance?: integer}
---@return table result dug integer, crafted table, retreat boolean
function M.run(opts)
  opts = opts or {}
  strata.survival_state.mark("collect")
  local radius = option(opts, "radius", 24)
  local log_name = option(opts, "log", "minecraft:oak_log")
  local stone_name = option(opts, "stone", "minecraft:stone")
  local threat_radius = option(opts, "threat_radius", 16)
  local retreat_distance = option(opts, "retreat_distance", 0)

  local logs = numen.scan.blocks(log_name, {radius = radius})
  if #logs == 0 then
    raise("not_found", "no " .. log_name .. " cluster is loaded within " .. radius .. " blocks",
        "walk closer to a tree and run strata.survival.run again")
  end

  local log_cluster = logs[1]
  strata.move.travel(log_cluster.nearest, 2)
  local dug = strata.work.dig(log_cluster).dug

  strata.survival_state.mark("craft")
  local crafted = {}
  local function make(item, count)
    local made = numen.inv.make(item, count)
    crafted[#crafted + 1] = {item = item, count = made}
    return made
  end

  make("minecraft:oak_planks", 12)
  make(CRAFTING_TABLE, 1)
  make("minecraft:stick", 6)
  prepare_crafting_table()
  make("minecraft:wooden_pickaxe", 1)

  local stones = numen.scan.blocks(stone_name, {radius = radius})
  if #stones > 0 then
    strata.survival_state.mark("navigate")
    strata.move.travel(stones[1].nearest, 2)
    dug = dug + strata.work.dig(stones[1]).dug
    make("minecraft:stone_pickaxe", 1)
  end

  local retreated = false
  local nearby = numen.scan.entities("hostile", {radius = threat_radius})
  if retreat_distance > 0 and #nearby > 0 then
    strata.survival_state.mark("retreat")
    strata.vex.retreat(nearby[1], retreat_distance)
    retreated = true
  end

  strata.survival_state.mark("complete")
  -- Older callers can still read the number of fights initiated by this script.
  return {dug = dug, crafted = crafted, fights = 0, retreat = retreated}
end

return M
