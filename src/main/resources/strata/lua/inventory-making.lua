local function item_id(item)
    return item:find(":", 1, true) and item or "minecraft:" .. item
end

local function grid_cells(window)
    local size = 0
    for _, slot in ipairs(window.slots or {}) do
        if slot.side == "grid" then size = size + 1 end
    end
    return size
end

local function is_table(name)
    return name == "minecraft:crafting_table" or name == "crafting_table"
end

local function open_table(cell)
    local ok, window = pcall(strata.craft_state.open, cell)
    if not ok then
        local kind = window.kind
        if kind == "not_found" or kind == "no_path" or kind == "out_of_reach" or kind == "failed" then
            return false, tostring(window)
        end
        error(window, 0)
    end
    local opened = window.block and window.block.pos
    if opened and opened.x == cell.x and opened.y == cell.y and opened.z == cell.z
            and is_table(window.block.name) and grid_cells(window) == 9 then
        return true
    end
    if window.slots then numen.gui.close() end
    return false, "The crafting table did not open a 3x3 grid"
end

local function open_workbench()
    local reason
    for _, cluster in ipairs(numen.scan.blocks("minecraft:crafting_table", {radius = 16})) do
        for _, table_block in ipairs(cluster.blocks) do
            local opened, why = open_table(table_block.pos)
            if opened then return end
            reason = why
        end
    end
    if numen.inv.count("minecraft:crafting_table") == 0 then
        if reason then raise("out_of_reach", reason) end
        raise("not_found", "No crafting table within 16 blocks and none in your pack",
            "numen.inv.make(\"minecraft:crafting_table\") makes one from four planks")
    end

    for _, cell in ipairs(strata.craft_state.sites()) do
        local result = numen.build.place({{name = "minecraft:crafting_table", pos = cell}})
        if result.completed == 1 and is_table(numen.scan.block(cell).name) then
            local opened, why = open_table(cell)
            if opened then return end
            -- The carried table is already in the world. Keep its coordinates in the error.
            raise("failed", ("Crafting table placed at %d,%d,%d but not opened: %s")
                :format(cell.x, cell.y, cell.z, why))
        end
        local missed = result.unplaced and result.unplaced[1]
        reason = missed and missed.says or reason
    end
    raise("failed", reason or "No clear cell beside you for a crafting table")
end

---Make an item by choosing a recipe and opening a grid, or execute an exact recipe in the current grid.
---Examples: `numen.inv.make("minecraft:bread", 12)` or `numen.inv.make({recipe = "minecraft:bread", count = 12})`.
---@param item string|table Item ID, or {recipe = recipe_id, count = n} for the current grid.
---@param count? integer Number to make when using an item ID, default 1.
---@return integer|table Items made, or the exact recipe receipt with crafted, carrying, used, got_back and more.
function M.make(item, count)
    if type(item) == "table" then
        if type(item.recipe) ~= "string" or count ~= nil then
            raise("bad_argument", "Pass an item ID and count, or {recipe = recipe_id, count = n}")
        end
        return numen.inv.craft(item_id(item.recipe), {count = item.count})
    end
    if type(item) ~= "string" then raise("bad_argument", "Pass an item ID to make") end
    count = count or 1
    if type(count) ~= "number" or count ~= math.floor(count) or count < 0 then
        raise("bad_argument", "Count must be a nonnegative integer")
    end
    if count == 0 then return 0 end

    item = item_id(item)
    local recipe, closest
    for _, candidate in ipairs(numen.recipes_source.read(item).recipes) do
        if candidate.category == "minecraft:crafting" and candidate.grid > 0 then
            if not candidate.missing then
                recipe = candidate
                break
            end
            if not closest or #candidate.missing < #closest.missing then closest = candidate end
        end
    end
    if not recipe then
        if closest then
            raise("no_material", "Not enough materials for " .. item .. ". Missing: " .. table.concat(closest.missing, ", "),
                nil, {missing = closest.missing})
        end
        raise("not_found", "No crafting recipe makes " .. item, "Use numen.inv.recipes to check its recipes")
    end

    local current = grid_cells(numen.gui.view())
    local opened = recipe.grid == 3 and current < 9
    if opened then
        open_workbench()
    elseif current == 0 then
        numen.gui.close()
    end

    local ok, result = pcall(function()
        local made = 0
        while made < count do
            local batch = numen.inv.craft(recipe.id, {count = count - made})
            if batch.crafted == 0 then raise("failed", "Crafting made no progress", nil, {crafted = made}) end
            made = made + batch.crafted
        end
        return made
    end)
    if opened then numen.gui.close() end
    if not ok then error(result, 0) end
    return result
end

return M
