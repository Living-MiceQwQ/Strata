local function fail(fn, kind, msg, hint, data)
    pcall(strata.craft_state.note_error, fn, kind)
    raise(kind, msg, hint, data)
end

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

local function compass_dir(dx, dz)
    if math.abs(dx) < 1 and math.abs(dz) < 1 then return "here" end
    local ns = dz < -1 and "north" or (dz > 1 and "south" or "")
    local ew = dx > 1 and "east" or (dx < -1 and "west" or "")
    return (ns .. ew) ~= "" and (ns .. ew) or "here"
end

local function find_distant_table()
    local ok, clusters = pcall(numen.scan.blocks, "minecraft:crafting_table", {radius = 48})
    if not ok or type(clusters) ~= "table" or #clusters == 0 then return nil end
    local self_pos = numen.status.self().pos
    local best, best_d2 = nil, math.huge
    for _, cluster in ipairs(clusters) do
        for _, tb in ipairs(cluster.blocks or {}) do
            local p = tb.pos
            local dx, dy, dz = p.x - self_pos.x, p.y - self_pos.y, p.z - self_pos.z
            local d2 = dx * dx + dy * dy + dz * dz
            if d2 < best_d2 then
                best_d2 = d2
                best = {pos = p, dist = math.floor(math.sqrt(d2) + 0.5), dir = compass_dir(dx, dz)}
            end
        end
    end
    return best
end

local function distant_hint()
    local t = find_distant_table()
    if not t then return "" end
    return (" (Existing crafting_table ~%dm %s at %d,%d,%d)"):format(t.dist, t.dir, t.pos.x, t.pos.y, t.pos.z)
end

local function open_workbench(recipe, count)
    local reason
    for _, cluster in ipairs(numen.scan.blocks("minecraft:crafting_table", {radius = 16})) do
        for _, table_block in ipairs(cluster.blocks) do
            local opened, why = open_table(table_block.pos)
            if opened then return table_block.pos, false end
            reason = why
        end
    end
    local sites = strata.craft_state.sites()
    if #sites == 0 and strata.craft_state.clearableSites then
        local clearable = strata.craft_state.clearableSites()
        if #clearable > 0 then
            pcall(strata.work.dig, {clearable[1]}, {count = 1})
            sites = strata.craft_state.sites()
        end
    end
    if #sites == 0 then
        fail("numen.inv.make", "out_of_reach", "No clear, supported crafting table site in reach. Move to open ground." .. distant_hint())
    end
    if numen.inv.count("minecraft:crafting_table") == 0 then
        if not strata.craft_state.spare(recipe.id, math.ceil(count / recipe.makes)) then
            fail("numen.inv.make", "no_material", "Need a crafting table or four spare planks. Recipe materials are reserved." .. distant_hint())
        end
        M.make("crafting_table", 1)
    end
    for _, cell in ipairs(sites) do
        local before = numen.inv.count("minecraft:crafting_table")
        local result = numen.build.place({{name = "minecraft:crafting_table", pos = cell}})
        if is_table(numen.scan.block(cell).name) then
            local opened, why = open_table(cell)
            if opened then return cell, true end
            -- The carried table is already in the world. Keep its coordinates in the error.
            fail("numen.inv.make", "failed", ("Crafting table placed at %d,%d,%d but not opened: %s")
                :format(cell.x, cell.y, cell.z, why))
        end
        if numen.inv.count("minecraft:crafting_table") < before then
            fail("numen.inv.make", "failed", "Table consumed but placement could not be verified. Inspect the site before retrying.")
        end
        local missed = result.unplaced and result.unplaced[1]
        reason = missed and missed.says or reason
    end
    fail("numen.inv.make", "failed", reason or "No usable cell in reach for a crafting table")
end

local function choose_recipe(item)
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
    return recipe, closest
end

---Read the next batch capacity by materials and station availability without opening or placing anything.
---@param item string Output item ID.
---@return table batch_items, missing (for one craft), station, site_available (when carried), nearby_table (when >16m), recipe. Capacity excludes output space.
function M.requirements(item)
    local recipe, closest = choose_recipe(item_id(item))
    local r = recipe or closest
    if not r then raise("not_found", "No crafting recipe makes " .. item) end
    local station, site_available, nearby_table = "inventory", nil, nil
    if r.grid == 3 then
        if grid_cells(numen.gui.view()) == 9 then station = "open"
        elseif #numen.scan.blocks("minecraft:crafting_table", {radius=16}) > 0 then station = "nearby"
        elseif numen.inv.count("minecraft:crafting_table") > 0 then
            station = "carried"
            site_available = #strata.craft_state.sites() > 0
            nearby_table = find_distant_table()
        elseif recipe and strata.craft_state.spare(recipe.id, 1) then
            station = "craftable"
            site_available = #strata.craft_state.sites() > 0
            nearby_table = find_distant_table()
        else
            station = "missing"
            nearby_table = find_distant_table()
        end
    end
    local batches = recipe and strata.craft_state.capacity(recipe.id) or 0
    return {recipe=r.id, batch_items=batches*r.makes, missing=r.missing or {}, station=station, site_available=site_available, nearby_table=nearby_table}
end

---Make at least count output items (or a batch list {{item="...",count=n},...} in one window).
---Examples: `numen.inv.make("minecraft:bread", 12)`, `numen.inv.make({{"stone_pickaxe",2},{"furnace",1}}, {pickup_table=true})`,
---or `numen.inv.make({recipe = "minecraft:bread", count = 12})`.
---@param item string|table Item ID, batch list, or {recipe = recipe_id, count = n} for the current grid.
---@param count? integer|table Number to make (default 1), or opts ({pickup_table=true}) for a batch list.
---@param opts? table Optional {pickup_table=true} to dig back a temporary table we placed.
---@return integer|table Items made, batch receipt {crafted,status,reason}, or exact recipe receipt.
function M.make(item, count, opts)
    if type(item) == "table" and item.recipe == nil then
        opts = type(count) == "table" and count or opts or {}
        if #item == 0 then fail("numen.inv.make", "bad_argument", "Pass an item ID, {recipe=...}, or non-empty batch list") end
        local plan = {}
        local needs_grid = false
        for i, entry in ipairs(item) do
            if type(entry) ~= "table" then fail("numen.inv.make", "bad_argument", "Invalid batch entry #" .. i) end
            local id_raw = entry.item or entry[1]
            local n = entry.count or entry[2] or 1
            if type(id_raw) ~= "string" or type(n) ~= "number" or n ~= math.floor(n) or n < 0 then
                fail("numen.inv.make", "bad_argument", "Invalid batch entry #" .. i)
            end
            if n > 0 then
                local full = item_id(id_raw)
                local recipe, closest = choose_recipe(full)
                if recipe and recipe.grid == 3 then needs_grid = true end
                plan[#plan + 1] = {item = full, count = n, recipe = recipe, closest = closest}
            end
        end
        local current = grid_cells(numen.gui.view())
        local opened = needs_grid and current < 9
        local station, placed_temp = nil, false
        if opened then
            local seed
            for _, p in ipairs(plan) do
                if p.recipe and p.recipe.grid == 3 then seed = p break end
            end
            if seed then
                station, placed_temp = open_workbench(seed.recipe, seed.count)
            end
        end
        local out = {crafted = {}, status = "done"}
        local ok, err = pcall(function()
            for _, p in ipairs(plan) do
                local recipe, closest = choose_recipe(p.item)
                if not recipe then
                    local msg = closest and ("Not enough materials for " .. p.item .. ". Missing: " .. table.concat(closest.missing, ", "))
                        or ("No crafting recipe makes " .. p.item)
                    out.status = next(out.crafted) and "partial" or "failed"
                    out.reason = msg
                    fail("numen.inv.make", closest and "no_material" or "not_found", msg, nil,
                        closest and {missing = closest.missing} or nil)
                end
                if recipe.grid == 3 and grid_cells(numen.gui.view()) < 9 then
                    station, placed_temp = open_workbench(recipe, p.count)
                    opened = true
                elseif recipe.grid < 3 and grid_cells(numen.gui.view()) == 0 then
                    numen.gui.close()
                end
                local made = 0
                while made < p.count do
                    local capacity = strata.craft_state.capacity(recipe.id) * recipe.makes
                    if capacity <= 0 then
                        out.status = (made > 0 or next(out.crafted)) and "partial" or "failed"
                        out.reason = "No complete batch left for " .. p.item
                        fail("numen.inv.make", "no_material", out.reason, nil, {crafted = made, station = station})
                    end
                    local cok, batch = pcall(numen.inv.craft, recipe.id, {count = math.min(p.count - made, capacity, 64)})
                    if not cok then
                        out.status = (made > 0 or next(out.crafted)) and "partial" or "failed"
                        out.reason = tostring(batch)
                        fail("numen.inv.make", "failed", "Crafting stopped: " .. out.reason, nil, {crafted = made, station = station})
                    end
                    if batch.crafted == 0 then
                        out.status = (made > 0 or next(out.crafted)) and "partial" or "failed"
                        out.reason = "Crafting made no progress for " .. p.item
                        fail("numen.inv.make", "failed", out.reason, nil, {crafted = made})
                    end
                    made = made + batch.crafted
                end
                out.crafted[p.item] = (out.crafted[p.item] or 0) + made
            end
        end)
        if opened then numen.gui.close() end
        if placed_temp and opts.pickup_table and station then
            pcall(strata.work.dig, {station}, {count = 1})
        end
        if not ok then error(err, 0) end
        return out
    end
    if type(item) == "table" then
        if type(item.recipe) ~= "string" or (count ~= nil and type(count) ~= "table") then
            fail("numen.inv.make", "bad_argument", "Pass an item ID and count, or {recipe = recipe_id, count = n}")
        end
        return numen.inv.craft(item_id(item.recipe), {count = item.count})
    end
    if type(item) ~= "string" then fail("numen.inv.make", "bad_argument", "Pass an item ID to make") end
    if type(count) == "table" then
        opts = count
        count = 1
    end
    opts = opts or {}
    count = count or 1
    if type(count) ~= "number" or count ~= math.floor(count) or count < 0 then
        fail("numen.inv.make", "bad_argument", "Count must be a nonnegative integer")
    end
    if count == 0 then return 0 end

    item = item_id(item)
    local recipe, closest = choose_recipe(item)
    if not recipe then
        if closest then
            fail("numen.inv.make", "no_material", "Not enough materials for " .. item .. ". Missing: " .. table.concat(closest.missing, ", "),
                nil, {missing = closest.missing})
        end
        fail("numen.inv.make", "not_found", "No crafting recipe makes " .. item, "Use numen.inv.recipes to check its recipes")
    end

    local current = grid_cells(numen.gui.view())
    local opened = recipe.grid == 3 and current < 9
    local station, placed_temp = nil, false
    if opened then
        station, placed_temp = open_workbench(recipe, count)
    elseif current == 0 then
        numen.gui.close()
    end

    local ok, result = pcall(function()
        local made = 0
        while made < count do
            local capacity = strata.craft_state.capacity(recipe.id) * recipe.makes
            if capacity <= 0 then fail("numen.inv.make", "no_material", "No complete batch left", nil, {crafted=made,station=station}) end
            local cok, batch = pcall(numen.inv.craft, recipe.id, {count=math.min(count-made,capacity,64)})
            if not cok then
                if made == 0 then error(batch,0) end
                fail("numen.inv.make", "failed","Crafting stopped: " .. tostring(batch),nil,{crafted=made,station=station})
            end
            if batch.crafted == 0 then fail("numen.inv.make", "failed", "Crafting made no progress", nil, {crafted = made}) end
            made = made + batch.crafted
        end
        return made
    end)
    if opened then numen.gui.close() end
    if placed_temp and opts.pickup_table and station then
        pcall(strata.work.dig, {station}, {count = 1})
    end
    if not ok then error(result, 0) end
    return result
end

local function positive(n)
    return type(n) == "number" and n >= 1 and n == math.floor(n)
end

local function checked_window(pos)
    local w = numen.use.block(pos)
    local p, q = pos.pos or pos, w.block and w.block.pos
    if not w.slots or not q or q.x ~= p.x or q.y ~= p.y or q.z ~= p.z then
        if w.slots then numen.gui.close() end
        fail("numen.inv.container", "failed", "Expected the requested container window")
    end
    return w
end

local function closed(fn)
    local ok, result = pcall(fn)
    numen.gui.close()
    if not ok then error(result,0) end
    return result
end

local function transfer(at,item,count,taking)
    local single = type(item) == "string"
    local list = single and {{item=item,count=count}} or item
    if type(list) ~= "table" or #list == 0 or (not single and count ~= nil) then
        fail(taking and "numen.inv.fetch" or "numen.inv.store", "bad_argument","Pass item and count, or {{item='bread',count=2}}")
    end
    for _, entry in ipairs(list) do
        if type(entry) ~= "table" or type(entry.item) ~= "string" or
                (entry.count ~= nil and not positive(entry.count)) then
            fail(taking and "numen.inv.fetch" or "numen.inv.store", "bad_argument","Invalid transfer entry")
        end
        numen.inv.count(item_id(entry.item))
    end
    local w = checked_window(at)
    return closed(function()
        local result = {moved={},status="done"}
        for _, entry in ipairs(list) do
            local id = item_id(entry.item)
            local ok, n = pcall(function()
                if taking then return w:take(id,entry.count) end
                return w:put(id,entry.count)
            end)
            if single then
                if not ok then error(n,0) end
                return n
            end
            if not ok then
                result.status = next(result.moved) and "partial" or "failed"
                result.reason = tostring(n)
                break
            end
            result.moved[id] = (result.moved[id] or 0)+n
            if entry.count and n < entry.count then result.status="partial" end
        end
        return result
    end)
end

---Deposit one item or a list in one window.
---@param at table Container position.
---@param item string|table Item ID or {{item="bread",count=2}}.
---@param count? integer Amount, default all.
---@return integer|table Actual amount or moved by ID.
function M.store(at,item,count)
    return transfer(at,item,count,false)
end

---Take one item or a list in one window. Opens real loot.
---@param at table Container position.
---@param item string|table Item ID or {{item="bread",count=2}}.
---@param count? integer Amount, default all.
---@return integer|table Actual amount or moved by ID.
function M.fetch(at,item,count)
    return transfer(at,item,count,true)
end

---Load and close immediately with mode="load". Omit mode to wait and collect.
---@param furnace table Furnace position.
---@param item string Input ID.
---@param count? integer Input amount.
---@param opts? table mode="load" or "wait", fuel="coal", timeout in seconds.
---@return integer|table Collected count or deposited, fuel, eta_ticks and status ("loaded" or "partial_load").
function M.smelt(furnace, item, count, opts)
    opts = opts or {}
    item = item_id(item)
    local available = numen.inv.count(item)
    count = count or available
    if not positive(count) or (opts.mode and opts.mode ~= "load" and opts.mode ~= "wait")
            or (opts.timeout and not positive(opts.timeout)) then fail("numen.inv.smelt", "bad_argument","Check smelt amount, timeout or mode") end
    local fuel = item_id(opts.fuel or "coal")
    local w = checked_window(furnace)
    local committed = {deposited=0,fuel=0,requested=count}
    local ok, result = pcall(function()
        local plan = strata.craft_state.check(item,math.min(available,count))
        local n = plan.additional
        if n == 0 or (n < count and opts.mode ~= "load") then
            fail("numen.inv.smelt", "no_material","Check available input and furnace space")
        end
        local function budget(extra)
            return strata.craft_state.fuel(fuel, extra, {duration=plan.duration})
        end
        local b = budget(n)
        if b.need > math.min(b.available,b.capacity) then fail("numen.inv.smelt", "no_material","Insufficient usable fuel or fuel space") end
        committed.deposited = w:put(item,n)
        if committed.deposited == 0 then fail("numen.inv.smelt", "failed","No input deposited") end
        b = budget(0)
        if b.need > 0 then committed.fuel = w:put(fuel,b.need) end
        b = budget(0)
        if b.need > 0 then fail("numen.inv.smelt", "failed","Fuel not fully deposited") end
        committed.eta_ticks, committed.pos, committed.output = b.remaining, plan.pos, plan.output
        committed.status = committed.deposited == count and "loaded" or "partial_load"
        if opts.mode == "load" then return committed end
        local elapsed, stalled, previous = 0, 0, nil
        local limit = opts.timeout or math.max(count*12,b.remaining/20+10)
        while b.input > 0 do
            if elapsed >= limit then fail("numen.inv.smelt", "timeout","Smelting timed out") end
            if previous and b.remaining >= previous then stalled = stalled+1 else stalled = 0 end
            if stalled >= 3 then fail("numen.inv.smelt", "failed","Furnace stalled") end
            previous = b.remaining
            numen.gui.close()
            elapsed = elapsed + numen.time.wait(math.min(limit-elapsed,math.max(1,math.min(30,b.remaining/20))))
            w = checked_window(furnace)
            local now = strata.craft_state.check(item,0)
            if now.output ~= plan.output then fail("numen.inv.smelt", "failed","Output changed") end
            b = budget(0)
        end
        local before = numen.inv.count(plan.output)
        for _, slot in ipairs(numen.gui.view().slots) do
            if slot.output and slot.item == plan.output then numen.gui.quick(slot.index) end
        end
        return numen.inv.count(plan.output)-before
    end)
    numen.gui.close()
    if not ok then
        if committed.deposited > 0 then fail("numen.inv.smelt", "failed",tostring(result)..". Input already deposited. Check furnace.",nil,committed) end
        error(result,0)
    end
    return result
end

local function same_stack(a,b)
    return a and b and a.item == b.item and a.count == b.count and a.detail == b.detail
end

local function matches(t,offer)
    if not t or t.locked or not same_stack(t.get,offer.get) or #t.pay ~= #offer.pay then return false end
    for i,s in ipairs(t.pay) do if not same_stack(s,offer.pay[i]) then return false end end
    return true
end

---Trade at the observed price, at most times exchanges. Never shift-clicks.
---@param villager string|table Merchant ID.
---@param offer table One entry from numen.use.entity(villager).screen.trades.
---@param times? integer Default 1.
---@return table Actual trades, spent and received.
function M.trade(villager,offer,times)
    times = times or 1
    if not positive(times) or type(offer) ~= "table" or not positive(offer.n) or not offer.get or not offer.pay then
        raise("bad_argument","Pass an observed screen.trades entry and a positive limit")
    end
    if numen.gui.view().screen then numen.gui.close() end
    local w = numen.use.entity(villager)
    local out = {trades=0,spent={},received={},status="done"}
    return closed(function()
        for i=1,times do
            local t = w.screen and w.screen.trades and w.screen.trades[offer.n]
            if not matches(t,offer) then out.reason="offer_changed_or_sold_out" break end
            local before = numen.inv.count(t.get.item)
            local dest = strata.craft_state.destination()
            if dest < 0 then out.reason="inventory_full" break end
            local chosen = numen.gui.choose(offer.n)
            local output
            for _,s in ipairs(chosen.slots) do if s.output and same_stack(s,t.get) then output=s.index break end end
            if not output or not matches(chosen.screen.trades[offer.n],offer) then out.reason="payment_or_offer_changed" break end
            numen.gui.move(output,dest)
            w = numen.gui.view()
            local after = w.screen and w.screen.trades and w.screen.trades[offer.n]
            if not after or after.used ~= t.used+1 then out.reason="outcome_unknown" break end
            out.trades = out.trades + 1
            for _,s in ipairs(t.pay) do out.spent[s.item]=(out.spent[s.item] or 0)+s.count end
            out.received[t.get.item]=(out.received[t.get.item] or 0)+t.get.count
            if numen.inv.count(t.get.item)<before+t.get.count then out.reason="outcome_unknown" break end
        end
        if out.reason then out.status = out.trades>0 and "partial" or "failed" end
        return out
    end)
end

return M
