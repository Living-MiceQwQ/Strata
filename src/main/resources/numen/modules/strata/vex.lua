local M = {}

local function find_hostile(options, missing)
  for _, hostile in ipairs(numen.scan.entities("hostile", options)) do
    if not missing[hostile.id] then
      return hostile
    end
  end
end

---Clear nearby hostile mobs.
---@param radius? integer How far to look, default 16.
---@return integer fights The number of completed fights.
function M.clear(radius)
  if not strata.vex.status().enabled then
    raise("denied", "Combat is disabled on this server")
  end
  local options = {radius = radius or 16}
  local missing = {}
  local completed = 0
  local target = find_hostile(options, missing)
  while target do
    local success, result = pcall(strata.vex.attack, target)
    if success then
      completed = completed + 1
    elseif result.kind ~= "not_found" then
      error(result, 0)
    else
      missing[target.id] = true
    end
    target = find_hostile(options, missing)
  end
  return completed
end

local compass = {north = {0, -1}, south = {0, 1}, east = {1, 0}, west = {-1, 0}}

---Search in a direction until a check returns a result or the budget expires.
---@param direction string|Pos A cardinal direction or a position to head towards.
---@param opts table until_ = a callback that returns a result to stop, seconds = walking budget (default 60), hop = hop length (default 16).
---@return any found The callback's result, or nil when the walking budget expires.
function M.explore(direction, opts)
  opts = opts or {}
  local check, seconds, hop = opts.until_, opts.seconds or 60, opts.hop or 16
  if type(check) ~= "function" or type(seconds) ~= "number" or seconds < 0 or type(hop) ~= "number" or hop < 1 then
    raise("bad_argument", "explore needs until_ = a function, a nonnegative time and hop >= 1")
  end
  local dx, dz
  if type(direction) == "string" and compass[direction] then
    dx, dz = table.unpack(compass[direction])
  elseif type(direction) == "table" and type(direction.x) == "number" and type(direction.z) == "number" then
    local here = numen.status.self().pos
    dx, dz = direction.x - here.x, direction.z - here.z
    local length = math.sqrt(dx * dx + dz * dz)
    if length < 1 then
      raise("bad_argument", "the destination is too close to define a direction")
    end
    dx, dz = dx / length, dz / length
  else
    raise("bad_argument", "explore needs north, south, east, west or a position")
  end

  local remaining = seconds * 5
  while remaining > 0 do
    local start = numen.status.self().pos
    local column = {x = math.floor(start.x + dx * hop), z = math.floor(start.z + dz * hop)}
    strata.vex.travel(column, 4)
    local finish = numen.status.self().pos
    local progress = math.sqrt((finish.x - start.x)^2 + (finish.z - start.z)^2)
    if progress < 1 then
      raise("no_path", "could not make progress towards the next column")
    end
    remaining = remaining - progress
    local found = check()
    if found then
      return found
    end
  end
end

---Dig a selected resource cluster or cells and pick up only what this harvest dropped.
---@param cluster Cluster|Cells The blocks to harvest, typically from numen.scan.blocks.
---@return integer dug The number of cells harvested.
function M.harvest(cluster)
  local dug = 0
  while true do
    local round = strata.vex.mine(cluster, {track_drops = true})
    dug = dug + round.dug
    numen.work.collect({items = round.drops})
    if round.left == 0 then
      return dug
    end
    if round.dug == 0 then
      raise("failed", "no blocks were harvested this round", nil, {left = round.left, nearest = round.nearest})
    end
  end
end

return M
