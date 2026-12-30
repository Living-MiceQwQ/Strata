-- Dig named blocks and gather their drops.
local M = {}

---Dig positions, Blocks or a cluster. Approach, tool selection and drop pickup included. Check picked_items[id] for actual gains. Count limits blocks.
---Example: `strata.work.dig(cluster, {count = 8})`.
---@param targets Pos|Block|Cluster|Cells|table The blocks or positions to dig.
---@param opts? table count = maximum target blocks (1 to 256).
---@return table The dig receipt with dug, left, out_of_reach, nearest, drops and picked (total including clearance) and picked_items (counts by item ID).
function M.dig(targets, opts)
    if opts == nil then opts = {} end
    if type(opts) ~= "table" then raise("bad_argument", "Pass count in an options table") end
    local limit = opts.count
    if limit ~= nil and (type(limit) ~= "number" or limit ~= math.floor(limit) or limit < 1 or limit > 256) then
        raise("bad_argument", "Count must be an integer from 1 to 256")
    end
    local result = numen.work.dig(targets, {count = limit})
    if result.task_id then return result end
    local picked, items = 0, {}
    for _, drop in ipairs(result.drops) do
        if drop.fate == "picked_up" and drop.by == "you" then
            picked = picked + drop.count
            items[drop.item] = (items[drop.item] or 0) + drop.count
        end
    end
    result.picked = picked
    result.picked_items = items
    return result
end

return M
