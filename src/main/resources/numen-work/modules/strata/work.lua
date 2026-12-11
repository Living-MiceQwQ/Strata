---Dig named blocks and optionally pick up their drops.
local M = {}

---Dig positions, Blocks or a cluster. Use count for a limit and collect to pick up the drops from this dig.
---Example: `strata.work.dig(cluster, {count = 8, collect = true})`.
---@param targets Pos|Block|Cluster|Cells|table The blocks or positions to dig.
---@param opts? table count = maximum target blocks (1 to 256), collect = pick up this dig's drops (default false).
---@return table The dig receipt with dug, left, out_of_reach, nearest and drops. Picked counts the drops collected after digging.
function M.dig(targets, opts)
    if opts == nil then opts = {} end
    if type(opts) ~= "table" then raise("bad_argument", "Pass count and collect in an options table") end
    local limit = opts.count
    if limit ~= nil and (type(limit) ~= "number" or limit ~= math.floor(limit) or limit < 1 or limit > 256) then
        raise("bad_argument", "Count must be an integer from 1 to 256")
    end
    if opts.collect == nil or opts.collect == false then
        return numen.work.dig(targets, {count = limit})
    end
    if opts.collect ~= true then raise("bad_argument", "Collect must be true or false") end

    local dug, picked, drops = 0, 0, {}
    while true do
        local result = numen.work.dig(targets, {count = limit and limit - dug})
        local step = result.dug
        dug = dug + step
        for _, drop in ipairs(result.drops) do drops[#drops + 1] = drop end
        if #result.drops > 0 then
            picked = picked + numen.work.collect({items = result.drops})
        end
        result.dug, result.picked, result.drops = dug, picked, drops
        if result.left == 0 or limit and dug >= limit then return result end
        if step == 0 then raise("failed", "Digging made no progress", nil, result) end
    end
end

return M
