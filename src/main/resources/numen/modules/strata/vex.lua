local M = {}

local function find_hostile(options, missing)
  for _, hostile in ipairs(numen.scan.entities("hostile", options)) do
    if not missing[hostile.id] then
      return hostile
    end
  end
end

---Clear nearby hostile mobs using Vex's combat controller.
---@param radius? integer How far to look, default 16.
---@return integer fights The number of completed fights.
function M.clear(radius)
  if not strata.vex.status().enabled then
    return numen.fight.clear(radius)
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

return M
