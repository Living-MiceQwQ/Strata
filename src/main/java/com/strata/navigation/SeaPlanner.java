package com.strata.navigation;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.permission.Action;
import com.dwinovo.numen.api.permission.Permission;
import com.dwinovo.numen.nav.Walking;
import com.dwinovo.numen.pathing.api.Snapshots;
import com.dwinovo.numen.pathing.plan.Breath;
import com.dwinovo.numen.pathing.plan.CostModel;
import com.dwinovo.numen.pathing.plan.Edit;
import com.dwinovo.numen.pathing.plan.Permit;
import com.dwinovo.numen.pathing.plan.TerrainPolicy;
import com.dwinovo.numen.pathing.search.AStar;
import com.dwinovo.numen.pathing.search.Deadline;
import com.dwinovo.numen.pathing.search.Favoring;
import com.dwinovo.numen.pathing.search.Goal;
import com.dwinovo.numen.pathing.search.Origin;
import com.dwinovo.numen.pathing.search.Pending;
import com.dwinovo.numen.pathing.search.PlannedView;
import com.dwinovo.numen.pathing.search.Search;
import com.dwinovo.numen.pathing.search.SearchClock;
import com.dwinovo.numen.pathing.search.SearchResult;
import com.dwinovo.numen.pathing.search.SearchView;
import com.dwinovo.numen.pathing.search.Searches;
import com.dwinovo.numen.pathing.search.WorldSnapshot;
import com.dwinovo.numen.pathing.spec.PositionCosts;
import com.dwinovo.numen.pathing.spec.RouteSpec;
import com.dwinovo.numen.pathing.world.Semantics;
import com.strata.mixin.CompanionModelAccess;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.level.block.IceBlock;
import net.minecraft.world.level.block.InfestedBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.function.BiPredicate;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import java.util.function.Predicate;

/** Verifies a complete route through an entry shaft before any terrain changes. */
public final class SeaPlanner {
    static final double DIG_OFFSET = 0.10;
    private static final int SHAFT_DEPTH = 3;
    private static final int DOOR_RESERVE = 45;
    private static final int EXPANSIONS = 35_000;
    private static final long TIMEOUT = TimeUnit.SECONDS.toNanos(8);
    private static final long COLUMN_TIMEOUT = TimeUnit.MILLISECONDS.toNanos(350);
    private static final int RADIUS = 96;

    public enum Status { READY, ORDINARY, MISSING, INCOMPLETE, UNREACHABLE }

    public record Result(Status status, Route route, String missing, RouteSpec ordinary) {}

    public record Route(BlockPos door, BlockPos shaft, BlockPos goal, List<Vec3> approach, Block seal,
                        RouteSpec walking, List<BlockState> original) {
        public Route {
            approach = List.copyOf(approach);
            original = List.copyOf(original);
        }
    }

    record DoorBlockChoice(Block block, boolean carried) {}

    private record Choice(Route sea, RouteSpec ordinary) {}

    private record Site(BlockPos door, BlockPos shaft, List<BlockState> original, List<Vec3> approach, double ticks) {}

    private SeaPlanner() {}

    public static boolean candidate(NumenPlayer body, BlockPos target) {
        var world = body.level();
        if (body.getBlockY() <= target.getY()
                || (!body.isInWater() && !world.getFluidState(body.blockPosition().below()).is(FluidTags.WATER))) {
            return false;
        }
        if (!world.hasChunkAt(target)) return true;
        for (int y = target.getY() + 1; y < body.getBlockY(); y++) {
            BlockPos pos = target.atY(y);
            if (world.getBlockState(pos).blocksMotion() && world.getBlockState(pos.above()).is(Blocks.WATER)) {
                return true;
            }
        }
        return false;
    }

    public static Pending<Result> submit(NumenPlayer body, BlockPos target, Goal goal) {
        Vec3 from = body.position();
        var world = WorldSnapshot.around(body.level(), body.blockPosition(), WorldSnapshot.SEARCH_RADIUS);
        var spec = Walking.spec(body.level()).edit().consent(false).breakPenalty(0).placeCost(1)
                .jumpPenalty(0).wadePenalty(0).build();
        var model = CompanionModelAccess.strata$model(body, spec);
        var stock = WalkResources.carried(body);
        var door = stock.door() ? DoorSupport.inBag(body) : null;
        var choice = new DoorBlockChoice(door == null ? Blocks.OAK_DOOR : door, door != null);
        var seal = model.placing() == null ? Blocks.COBBLESTONE : model.placing();
        var gate = Permission.gateFor(body);
        double pace = Snapshots.swimTicksPerBlock(body);
        double air = Snapshots.breath(body).now().left();
        double range = (air - DOOR_RESERVE) / pace;
        AABB box = body.getBoundingBox().move(from.scale(-1));
        return Searches.submit(cancelled -> plan(world, model.withPlacing(seal), target, goal, from, box, pace,
                range, choice, stock, (pos, view) -> gate.judge(Action.useBlock(pos, view.getBlockState(pos)), view).allowed(), cancelled));
    }

    static Result plan(SearchView world, CostModel model, BlockPos target, Goal goal, Vec3 from, AABB box,
                               double pace, double range, DoorBlockChoice door, WalkResources stock,
                               BiPredicate<BlockPos, SearchView> canUse, BooleanSupplier cancelled) {
        long end = System.nanoTime() + TIMEOUT;
        boolean incomplete = range > RADIUS || !world.isLoaded(target.getX(), target.getZ());
        var options = new ArrayList<WalkResources.Option<Choice>>();
        RouteSpec ordinary = walking(model.spec(), null, target);
        BlockPos start = Origin.of(world, model.body().stats(), from.x, from.y, from.z)
                .orElse(BlockPos.containing(from));
        var normal = new Search(world, model.withSpec(ordinary), start, goal, EXPANSIONS, Favoring.NONE);
        var ordinaryResult = AStar.run(normal.within(new Deadline(SearchClock.WALL, COLUMN_TIMEOUT)), cancelled);
        incomplete |= WalkResources.incomplete(ordinaryResult.stop());
        double bestReady = addOrdinary(options, ordinary, ordinaryResult, stock);
        if (!ordinaryResult.arrived() || WalkResources.spent(ordinaryResult.route()) > stock.blocks()) {
            var limited = normal.under(model.withSpec(WalkResources.limit(ordinary, stock.blocks())));
            var affordable = AStar.run(limited.within(new Deadline(SearchClock.WALL, COLUMN_TIMEOUT)), cancelled);
            incomplete |= WalkResources.incomplete(affordable.stop());
            bestReady = Math.min(bestReady, addOrdinary(options, ordinary, affordable, stock));
        }

        List<Site> sites = new ArrayList<>();
        int reach = (int) Math.ceil(Math.max(0, Math.min(RADIUS, range)));
        BlockPos origin = BlockPos.containing(from);
        for (int x = origin.getX() - reach; x <= origin.getX() + reach; x++) {
            if (cancelled.getAsBoolean() || System.nanoTime() >= end) {
                incomplete = true;
                break;
            }
            for (int z = origin.getZ() - reach; z <= origin.getZ() + reach; z++) {
                double horizontal = Math.hypot(x + 0.5 - from.x, z + 0.5 - from.z);
                if (horizontal > range) continue;
                if (!world.isLoaded(x, z)) {
                    incomplete = true;
                    continue;
                }
                int lowest = Math.max(world.getMinY() + 4, Mth.ceil(from.y - Math.min(reach, range)));
                for (int y = lowest; y <= origin.getY(); y++) {
                    if (y <= target.getY()) continue;
                    BlockPos at = new BlockPos(x, y, z);
                    Vec3 feet = Vec3.atBottomCenterOf(at);
                    if (feet.distanceTo(from) > range || !doorWater(world, at)) continue;
                    if (world.getBlockState(at.below()).getFluidState().is(FluidTags.WATER)) continue;
                    var approach = new ArrayList<Vec3>(2);
                    boolean[] unknown = {false};
                    if (!SwimLeg.append(approach, from, feet, (a, b) -> clear(world, box, a, b, unknown))) {
                        incomplete |= unknown[0];
                        continue;
                    }
                    double ticks = swimTicks(from, approach, pace);
                    if (ticks > range * pace) continue;
                    for (Direction direction : Direction.Plane.HORIZONTAL) {
                        BlockPos shaft = at.below().relative(direction);
                        var states = new ArrayList<BlockState>(SHAFT_DEPTH);
                        Predicate<BlockPos> loaded = pos -> {
                            boolean present = world.isLoaded(pos.getX(), pos.getZ());
                            unknown[0] |= !present;
                            return present;
                        };
                        if (shaft(world, shaft, loaded, 0, states)) {
                            sites.add(new Site(at, shaft, states, approach, ticks));
                        }
                    }
                    incomplete |= unknown[0];
                }
            }
        }

        sites.sort(Comparator.comparingDouble(Site::ticks));
        for (Site site : sites) {
            if (site.ticks >= bestReady) break;
            long left = end - System.nanoTime();
            if (left <= 0 || cancelled.getAsBoolean()) {
                incomplete = true;
                break;
            }
            var edits = entryEdits(world, model, site, door.block, canUse);
            if (edits.isEmpty()) continue;
            var dug = PlannedView.of(world, edits.subList(0, SHAFT_DEPTH));
            var seal = model.admitPlace(dug, site.shaft, Blocks.WATER.defaultBlockState());
            if (!seal.ok() || !sealSupport(dug, site.shaft, canUse)) continue;
            edits.add(new Edit.Place(site.shaft, Blocks.WATER.defaultBlockState(), model.placing(), seal.permit()));
            var after = PlannedView.of(world, edits);
            RouteSpec walking = walking(model.spec(), site.shaft, target);
            CostModel dry = model.withSpec(walking);
            var query = new Search(after, dry, site.shaft.below(2), goal, EXPANSIONS, Favoring.NONE)
                    .breathing(dry.body().breath().after(dry.body().breath().now(), false, dry.body().breath().maxSupply()))
                    .within(new Deadline(SearchClock.WALL, Math.min(left, COLUMN_TIMEOUT)));
            var found = AStar.run(query, cancelled);
            incomplete |= WalkResources.incomplete(found.stop());
            double enterShaft = pace * (SHAFT_DEPTH + 1);
            double refill = (site.ticks + enterShaft) / Breath.REFILL_PER_TICK;
            double entry = site.ticks + enterShaft + refill + model.digFloor(door.block.defaultBlockState()) + 13;
            for (Edit edit : edits) {
                if (edit instanceof Edit.Dig dig) entry += model.digFloor(dig.state());
            }
            if (found.arrived()) {
                bestReady = Math.min(bestReady,
                        add(options, site, target, model.placing(), walking, stock, found, entry));
            }
            if (door.carried && stock.blocks() >= 1 && (!found.arrived() || WalkResources.spent(found.route()) >= stock.blocks())) {
                var limited = WalkResources.limit(walking, stock.blocks() - 1);
                SearchResult available = AStar.run(query.under(model.withSpec(limited))
                        .within(new Deadline(SearchClock.WALL, Math.min(Math.max(1, end - System.nanoTime()), COLUMN_TIMEOUT))),
                        cancelled);
                incomplete |= WalkResources.incomplete(available.stop());
                if (available.arrived()) {
                    bestReady = Math.min(bestReady,
                            add(options, site, target, model.placing(), walking, stock, available, entry));
                }
            }
        }
        return result(stock, options, incomplete);
    }

    private static Result result(WalkResources stock, List<WalkResources.Option<Choice>> options, boolean incomplete) {
        var best = stock.select(options);
        if (best != null) {
            String missing = best.need().missingFrom(stock);
            if (missing.isEmpty()) {
                Choice choice = best.plan();
                return choice.sea != null ? new Result(Status.READY, choice.sea, "", null)
                        : new Result(Status.ORDINARY, null, "", choice.ordinary);
            }
            return new Result(Status.MISSING, null, missing, null);
        }
        return new Result(incomplete ? Status.INCOMPLETE : Status.UNREACHABLE, null, "", null);
    }

    private static double addOrdinary(List<WalkResources.Option<Choice>> options, RouteSpec walking,
                                      SearchResult found, WalkResources stock) {
        if (!found.arrived()) return Double.POSITIVE_INFINITY;
        var need = new WalkResources(WalkResources.spent(found.route()), false);
        var choice = new Choice(null, committed(walking, found));
        double ticks = found.route().legs().stream().mapToDouble(leg -> leg.ticks()).sum();
        options.add(new WalkResources.Option<>(ticks, need, choice));
        return need.missingFrom(stock).isEmpty() ? ticks : Double.POSITIVE_INFINITY;
    }

    private static RouteSpec committed(RouteSpec walking, SearchResult result) {
        var dig = new LongOpenHashSet();
        var place = new LongOpenHashSet();
        for (Edit edit : result.route().edits()) {
            if (edit instanceof Edit.Dig) dig.add(edit.pos().asLong());
            if (edit instanceof Edit.Place) place.add(edit.pos().asLong());
        }
        var cells = PositionCosts.builder().confine(PositionCosts.Use.DIG, dig)
                .confine(PositionCosts.Use.PLACE, place).build();
        var confined = walking.edit().positions(walking.positions().plus(cells)).build();
        return WalkResources.limit(confined, WalkResources.spent(result.route()));
    }

    private static double add(List<WalkResources.Option<Choice>> options, Site site, BlockPos target, Block seal,
                              RouteSpec walking, WalkResources stock, SearchResult found,
                              double entry) {
        var need = new WalkResources(1 + WalkResources.spent(found.route()), true);
        var route = new Route(site.door, site.shaft, target, site.approach, seal,
                committed(walking, found), site.original);
        double ticks = entry + found.route().legs().stream().mapToDouble(leg -> leg.ticks()).sum();
        options.add(new WalkResources.Option<>(ticks, need, new Choice(route, null)));
        return need.missingFrom(stock).isEmpty() ? ticks : Double.POSITIVE_INFINITY;
    }

    private static RouteSpec walking(RouteSpec spec, BlockPos shaft, BlockPos target) {
        var protectedCells = PositionCosts.builder()
                .forbid(PositionCosts.Use.DIG, target.asLong())
                .forbid(PositionCosts.Use.PLACE, target.asLong());
        if (shaft != null) protectedCells.forbid(PositionCosts.Use.DIG, shaft.asLong());
        return spec.edit().positions(spec.positions().plus(protectedCells.build()))
                .exclude(Semantics.Kind.LAVA).build();
    }

    private static boolean sealSupport(SearchView view, BlockPos shaft, BiPredicate<BlockPos, SearchView> canUse) {
        for (Direction side : Direction.Plane.HORIZONTAL) {
            BlockPos support = shaft.relative(side);
            if (view.getBlockState(support).isFaceSturdy(view, support, side.getOpposite()) && canUse.test(support, view)) {
                return true;
            }
        }
        return false;
    }

    private static boolean digInSight(SearchView view, CostModel model, Site site, BlockPos dig) {
        Vec3 towardShaft = Vec3.atCenterOf(site.shaft.above()).subtract(Vec3.atCenterOf(site.door));
        Vec3 eye = Vec3.atBottomCenterOf(site.door).add(towardShaft.scale(DIG_OFFSET))
                .add(0, model.body().stats().eyeHeight(), 0);
        for (double offset : new double[]{.38, .48, .20, 0}) {
            Vec3 aim = Vec3.atBottomCenterOf(dig.above()).add(towardShaft.scale(offset)).add(0, -.001, 0);
            if (eye.distanceTo(aim) > model.body().stats().blockReach()) continue;
            var ray = view.clip(new ClipContext(eye, aim, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE,
                    CollisionContext.empty()));
            if (ray.getType() == HitResult.Type.BLOCK && ray.getBlockPos().equals(dig)) return true;
        }
        return false;
    }

    private static List<Edit> entryEdits(SearchView world, CostModel model, Site site, Block door,
                                         BiPredicate<BlockPos, SearchView> canUse) {
        if (!canUse.test(site.door.below(), world)) return List.of();
        if (!(model.terrain().judge(new TerrainPolicy.Change.Place(door), site.door,
                world.getBlockState(site.door), world) instanceof Permit.Allow)
                || !(model.terrain().judge(new TerrainPolicy.Change.Place(door),
                site.door.above(), world.getBlockState(site.door.above()), world) instanceof Permit.Allow)
                || !(model.terrain().judge(TerrainPolicy.Change.DIG,
                site.door, door.defaultBlockState(), world) instanceof Permit.Allow)) return List.of();
        var edits = new ArrayList<Edit>(SHAFT_DEPTH + 1);
        for (int depth = 0; depth < SHAFT_DEPTH; depth++) {
            BlockPos pos = site.shaft.below(depth);
            BlockState state = site.original.get(depth);
            // The verified shaft accepts the water above it until the permanent seal goes in.
            // For ordinary dig admission, hide just this temporary inlet.
            var known = PlannedView.of(PlannedView.of(world, List.of(
                    new Edit.Place(site.shaft.above(), world.getBlockState(site.shaft.above()), Blocks.AIR, Permit.ALLOW))), edits);
            var admission = model.admitDig(known, pos, state);
            if (!admission.ok() || !digInSight(known, model, site, pos)) return List.of();
            edits.add(new Edit.Dig(pos, state, admission.permit(), false, true));
        }
        return edits;
    }

    public static boolean intact(NumenPlayer body, Route route, int dug) {
        var world = body.level();
        return shaft(world, route.shaft, world::hasChunkAt, dug, new ArrayList<>(), route.original::get);
    }

    static boolean shaft(BlockGetter world, BlockPos top, Predicate<BlockPos> loaded, int dug,
                         List<BlockState> states) {
        return shaft(world, top, loaded, dug, states, null);
    }

    private static boolean shaft(BlockGetter world, BlockPos top, Predicate<BlockPos> loaded, int dug,
                                 List<BlockState> states, Function<Integer, BlockState> originals) {
        if (!loaded.test(top.above())) return false;
        var water = world.getBlockState(top.above());
        if (!water.is(Blocks.WATER)) return false;
        for (int depth = 0; depth < SHAFT_DEPTH; depth++) {
            BlockPos cell = top.below(depth);
            if (!loaded.test(cell)) return false;
            BlockState state = world.getBlockState(cell);
            if (depth < dug) {
                if (!state.isAir() && !state.is(Blocks.WATER)) return false;
            } else {
                if (originals != null && state != originals.apply(depth)) return false;
                if (!wall(world, cell, loaded) || state.hasBlockEntity()
                        || state.getBlock() instanceof IceBlock || state.getBlock() instanceof InfestedBlock
                        || state.getDestroySpeed(world, cell) < 0
                        || UnstableEdits.releasesGravityBlock(world, cell, Blocks.AIR.defaultBlockState())
                        || UnstableEdits.bearsStalactite(world, cell)) return false;
            }
            for (Direction side : Direction.Plane.HORIZONTAL) {
                if (!wall(world, cell.relative(side), loaded)) return false;
            }
            states.add(state);
        }
        return wall(world, top.below(SHAFT_DEPTH), loaded);
    }

    private static boolean wall(BlockGetter world, BlockPos pos, Predicate<BlockPos> loaded) {
        if (!loaded.test(pos)) return false;
        var state = world.getBlockState(pos);
        return state.getFluidState().isEmpty() && !(state.getBlock() instanceof FallingBlock)
                && Block.isShapeFullBlock(state.getCollisionShape(world, pos));
    }

    private static boolean doorWater(SearchView world, BlockPos pos) {
        for (BlockPos cell : new BlockPos[]{pos, pos.above()}) {
            var state = world.getBlockState(cell);
            if (!state.is(Blocks.WATER) || !state.canBeReplaced()) return false;
        }
        return true;
    }

    private static boolean clear(SearchView world, AABB box, Vec3 from, Vec3 to, boolean[] unknown) {
        AABB swept = box.move(from).expandTowards(to.subtract(from)).deflate(1e-5);
        for (var cell : BlockPos.betweenClosed(BlockPos.containing(swept.minX, swept.minY, swept.minZ),
                BlockPos.containing(swept.maxX, swept.maxY, swept.maxZ))) {
            if (!world.isLoaded(cell.getX(), cell.getZ())) {
                unknown[0] = true;
                return false;
            }
            var state = world.getBlockState(cell);
            if (state.getFluidState().is(FluidTags.LAVA) || state.is(Blocks.BUBBLE_COLUMN)
                    || !world.border().isWithinBounds(cell)) return false;
            for (AABB shape : state.getCollisionShape(world, cell).toAabbs()) {
                if (shape.move(cell).intersects(swept)) return false;
            }
        }
        return true;
    }

    private static double swimTicks(Vec3 from, List<Vec3> approach, double pace) {
        double distance = 0;
        for (Vec3 point : approach) {
            distance += from.distanceTo(point);
            from = point;
        }
        return distance * pace;
    }
}
