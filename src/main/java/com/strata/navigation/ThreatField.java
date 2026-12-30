package com.strata.navigation;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.combat.Menace;
import com.dwinovo.numen.pathing.plan.*;
import com.strata.StrataMod;
import com.strata.tactics.AutomaticThreats;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.entity.AreaEffectCloud;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.EnderMan;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.*;
import net.minecraft.world.phys.Vec3;
import java.util.*;
import com.google.common.collect.MapMaker;
import static com.strata.navigation.SurvivalPolicy.*;

/** Only values cross the boundary to worker threads. The port stays on the server. */
public record ThreatField(List<Source> sources, double hp, long clock, Map<Long, Integer> light, boolean urgent,
        Set<Long> avoid, Map<Long, List<Source>> spatial, Set<Transition> blocked, int stock) {
    public ThreatField(List<Source> sources, double hp, long clock, Map<Long,Integer> light, boolean urgent,
            Set<Long> avoid, Map<Long,List<Source>> spatial, Set<Transition> blocked) {
        this(sources,hp,clock,light,urgent,avoid,spatial,blocked,0);
    }
    public record Transition(long from, long to) {}
    public static final Map<CostModel, ThreatField> MODELS = new MapMaker().weakKeys().makeMap();
    public record Port(NumenPlayer player, boolean urgent, Set<Long> avoid, Set<Transition> blocked)
            implements Threats {
        public List<Threat> current() {
            return List.of();
        }
        public ThreatField snapshot() {
            var f = sample(player);
            var hazards = new HashSet<>(avoid);
            hazards.addAll(com.strata.tactics.SpawnerPolicy.of(player).hazards(player));
            return new ThreatField(
                    f.sources, f.hp, f.clock, f.light, urgent, Set.copyOf(hazards), f.spatial, Set.copyOf(blocked), WalkResources.carried(player).blocks());
        }
    }

    private record Seen(Source source, long time, int id, long pursuit) {}
    private static final class Observer {
        Level level;
        long tick = Long.MIN_VALUE;
        final Map<UUID, Seen> last = new HashMap<>();
        ThreatField field;
        long scanTick = Long.MIN_VALUE;
        List<Mob> nearby = List.of();
        float previousHealth;
        double recentDamage;
        int hits;
        long lastHit = -100;
        long spent;
        Map<Long, Integer> lights = Map.of();
    }

    public static List<Mob> nearby(NumenPlayer body) {
        Observer obs = body.state(Observer.class, Observer::new);
        long now = body.level().getGameTime();
        if (obs.scanTick != now || obs.level != body.level()) {
            long start = System.nanoTime();
            if (obs.level != body.level()) {
                obs.last.clear();
                obs.hits = 0;
                obs.recentDamage = 0;
                obs.previousHealth = body.getHealth();
                obs.lights = Map.of();
                obs.tick = Long.MIN_VALUE;
                obs.level = body.level();
            }
            obs.scanTick = now;
            obs.nearby = List.copyOf(body.level().getEntitiesOfClass(Mob.class, body.getBoundingBox().inflate(64),
                    mob
                    -> mob.isAlive()
                            && (mob instanceof EnderMan || Menace.threatens(mob, body)
                                    || AutomaticThreats.targetOf(mob) == body)));
            if (now - obs.lastHit > 40) {
                obs.recentDamage = 0;
                obs.hits = 0;
            }
            if (obs.previousHealth > body.getHealth()) {
                obs.lastHit = now;
                obs.hits++;
                obs.recentDamage += obs.previousHealth - body.getHealth();
            }
            obs.previousHealth = body.getHealth();
            obs.spent = System.nanoTime() - start;
        }
        return obs.nearby;
    }

    /** Returns true for lingering damage clouds (Dragon Breath, harming/poison/wither potions, etc.). */
    public static boolean isHarmfulCloud(AreaEffectCloud cloud) {
        if (cloud == null || !cloud.isAlive() || cloud.getRadius() <= 0.2f) {
            return false;
        }
        if (cloud.getOwner() instanceof EnderDragon) {
            return true;
        }
        if (cloud.getParticle().getType() == ParticleTypes.DRAGON_BREATH) {
            return true;
        }
        var contents = ((com.strata.mixin.AreaEffectCloudAccess) cloud).strata$potionContents();
        if (contents != null) {
            for (var effect : contents.getAllEffects()) {
                if (effect.getEffect().value().getCategory() == MobEffectCategory.HARMFUL) {
                    return true;
                }
            }
        }
        return false;
    }

    public static boolean insideHarmfulCloud(NumenPlayer body) {
        for (AreaEffectCloud cloud : body.level().getEntitiesOfClass(
                AreaEffectCloud.class, body.getBoundingBox().inflate(12.0, 4.0, 12.0), ThreatField::isHarmfulCloud)) {
            double r = cloud.getRadius() + 1.0;
            double dx = body.getX() - cloud.getX();
            double dz = body.getZ() - cloud.getZ();
            if (dx * dx + dz * dz <= r * r && Math.abs(body.getY() - cloud.getY()) <= 2.5) {
                return true;
            }
        }
        return false;
    }

    public static boolean takingHeavyDamage(NumenPlayer body) {
        Observer obs = body.state(Observer.class, Observer::new);
        return obs.hits >= 2 && obs.recentDamage >= body.getHealth() * 0.5;
    }

    public static boolean overBudget(NumenPlayer body, long since) {
        return body.state(Observer.class, Observer::new).spent + System.nanoTime() - since >= SAMPLE_NS;
    }

    public static void charge(NumenPlayer body, long since) {
        body.state(Observer.class, Observer::new).spent += System.nanoTime() - since;
    }

    private static long sector(int x, int z) {
        return ((long) (x >> 4) << 32) | ((z >> 4) & 0xffffffffL);
    }

    static Map<Long, List<Source>> index(List<Source> sources) {
        if (sources.size() <= 4)
            return Map.of();
        Map<Long, List<Source>> grid = new HashMap<>();
        for (Source s : sources) {
            double r = s.reach() + s.speed() * 35 + Math.hypot(s.vx(), s.vz()) * 20 + 3;
            int left = (int) Math.floor(s.x() - r) >> 4, right = (int) Math.floor(s.x() + r) >> 4;
            int top = (int) Math.floor(s.z() - r) >> 4, bottom = (int) Math.floor(s.z() + r) >> 4;
            for (int x = left; x <= right; x++)
                for (int z = top; z <= bottom; z++)
                    grid.computeIfAbsent(sector(x * 16, z * 16), k -> new ArrayList<>()).add(s);
        }
        grid.replaceAll((k, v) -> List.copyOf(v));
        return Map.copyOf(grid);
    }

    public static ThreatField sample(NumenPlayer body) {
        Observer obs = body.state(Observer.class, Observer::new);
        Level world = body.level();
        long now = world.getGameTime();
        if (obs.level == world && obs.tick == now)
            return obs.field;
        var nearby = nearby(body);
        long started = System.nanoTime();
        boolean defended = !nearby.isEmpty() && AutomaticThreats.hasRangedDefense(body);
        List<Source> found = new ArrayList<>();
        var mobs = new ArrayList<>(nearby);
        mobs.sort(Comparator.comparingDouble(body::distanceToSqr));
        boolean guarded = java.util.stream.Stream.of(body.getOffhandItem(),body.getMainHandItem())
                .anyMatch(stack -> stack.is(Items.SHIELD) && !body.getCooldowns().isOnCooldown(stack)
                    && stack.getMaxDamage()-stack.getDamageValue() > 8);
        for (var mob : mobs) {
            if (body.distanceToSqr(mob) > 1600)
                continue;
            boolean chasing = AutomaticThreats.targetOf(mob) == body;
            if (!mob.isAlive() || mob instanceof EnderMan && !chasing)
                continue;
            boolean ranged = AutomaticThreats.hasRangedAttack(mob);
            boolean blast = mob instanceof Creeper;
            double reach = blast ? 6 : ranged ? (body.getLastHurtByMob()==mob && body.tickCount-body.getLastHurtByMobTimestamp()<MEMORY ? 36 : 16) : 1.6 + mob.getBbWidth();
            double damage = blast ? 16
                    : ranged      ? 6
                    : mob.getAttributes().hasAttribute(Attributes.ATTACK_DAMAGE)
                    ? Math.max(2, mob.getAttributeValue(Attributes.ATTACK_DAMAGE))
                    : 3;
            Vec3 v = mob.getDeltaMovement();
            double speed = Math.clamp(mob.getAttributeValue(Attributes.MOVEMENT_SPEED), 0.05, 0.55);
            var previous = obs.last.get(mob.getUUID());
            long pursuit = chasing ? now : previous == null ? -MEMORY : previous.pursuit;
            boolean recentlyHit = body.getLastHurtByMob() == mob && body.tickCount-body.getLastHurtByMobTimestamp()<MEMORY;
            boolean exposed = ranged && !guarded && (recentlyHit || now - pursuit < MEMORY
                    && (body.getHealth() < 8 || body.getArmorValue() < 8 && !defended));
            var s = new Source(mob.getX(), mob.getY(), mob.getZ(), Math.clamp(v.x, -speed, speed),
                    Math.clamp(v.z, -speed, speed), speed, reach, damage * (guarded && ranged ? 0.72 : 1), chasing, 1,
                    mob.getType().getDescriptionId(), exposed);
            found.add(s);
            obs.last.put(mob.getUUID(), new Seen(s, now, mob.getId(), pursuit));
        }
        for (AreaEffectCloud cloud : world.getEntitiesOfClass(
                AreaEffectCloud.class, body.getBoundingBox().inflate(32.0, 8.0, 32.0), ThreatField::isHarmfulCloud)) {
            found.add(new Source(cloud.getX(), cloud.getY(), cloud.getZ(), 0, 0, 0,
                    cloud.getRadius() + 1.5, 10.0, true, 1.0, "area_effect_cloud", true));
        }
        obs.last.values().removeIf(entry -> {
            var entity = world.getEntity(entry.id);
            return now - entry.time >= MEMORY || entity != null && !entity.isAlive();
        });
        for (Seen seen : obs.last.values())
            if (seen.time != now) {
                var s = seen.source;
                found.add(new Source(s.x(), s.y(), s.z(), 0, 0, s.speed(), s.reach(), s.hit(), false,
                        1 - (now - seen.time) / (double) MEMORY, s.kind(), s.exposed() && now - seen.pursuit < MEMORY));
            }
        long sampled = System.nanoTime();
        Map<Long, Integer> lights = new HashMap<>();
        if (world.dimension() == Level.OVERWORLD && !overBudget(body, started)) {
            BlockPos origin = body.blockPosition();
            for (int radius = 0; radius <= 12 && !overBudget(body, started); radius += 3) {
                for (int x = -radius; x <= radius; x += 3)
                    for (int z = -radius; z <= radius; z += 3) {
                        if (Math.max(Math.abs(x), Math.abs(z)) != radius)
                            continue;
                        BlockPos pos = origin.offset(x, 0, z);
                        if (world.hasChunkAt(pos) && world.getBrightness(LightLayer.BLOCK, pos) == 0)
                            lights.put(
                                    cell(pos.getX(), pos.getY(), pos.getZ()), world.getBrightness(LightLayer.SKY, pos));
                    }
            }
        }
        obs.tick = now;
        double health = Math.max(1, Menace.effectiveHealth(body));
        if (!overBudget(body, started) || obs.lights.isEmpty())
            obs.lights = Map.copyOf(lights);
        obs.field = new ThreatField(List.copyOf(found), health, world.getDayTime(), obs.lights, false, Set.of(),
                overBudget(body, started) ? Map.of() : index(found), Set.of());
        charge(body, started);
        long end = System.nanoTime();
        if (now % 200 == 0 || end - started > 50_000_000)
            StrataMod.LOG.info("[strata-risk] sources={} sampleUs={} lightUs={} limited={}", found.size(),
                    (sampled - started) / 1000, (end - sampled) / 1000, end - started > SAMPLE_NS);
        return obs.field;
    }

    private static long cell(int x, int y, int z) {
        return BlockPos.asLong(Math.floorDiv(x, 3), Math.floorDiv(y, 3), Math.floorDiv(z, 3));
    }

    // Keep an unprotected walker out of the firing lane it just escaped.
    public String reentry(BlockGetter view, BlockPos from, BlockPos p, double eta, List<Edit> edits) {
        if (eta > 20)
            return null;
        for (Source s : sources) {
            if (!s.exposed() || s.confidence() < 0.4)
                continue;
            double x = p.getX() + 0.5, y = p.getY(), z = p.getZ() + 0.5;
            Vec3 shooter = new Vec3(s.x(), s.y(), s.z());
            if (p.distToCenterSqr(shooter) > from.distToCenterSqr(shooter)
                    && visible(view, from.getX() + 0.5, from.getY(), from.getZ() + 0.5, eta, edits, s))
                continue;
            if (s.damage(x, y, z, eta, true) >= s.hit() * s.confidence() * 0.60
                    && visible(view, x, y, z, eta, edits, s))
                return s.kind();
        }
        return null;
    }

    public double danger(BlockGetter view, double x, double y, double z, double eta, List<Edit> edits) {
        if (eta > 120 || sources.isEmpty())
            return 0;
        double total = 0;
        List<Source> local = spatial.isEmpty()
                ? sources
                : spatial.getOrDefault(sector((int) Math.floor(x), (int) Math.floor(z)), List.of());
        for (Source s : local) {
            double raw = s.damage(x, y, z, eta, true);
            if (raw <= 0)
                continue;
            total += raw * (visible(view, x, y, z, eta, edits, s) ? 1 : 0.06);
        }
        return total;
    }

    private static boolean visible(
            BlockGetter view, double x, double y, double z, double eta, List<Edit> edits, Source s) {
        double dx = s.x() + s.vx() * Math.min(20, eta) - x, dy = s.y() - y, dz = s.z() + s.vz() * Math.min(20, eta) - z;
        int count = (int) Math.ceil(Math.max(Math.abs(dx), Math.max(Math.abs(dy), Math.abs(dz))) * 2);
        boolean clear = true;
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int i = 1; i < count; i++) {
            double t = i / (double) count;
            pos.set(x + dx * t, y + 1.25 + dy * t, z + dz * t);
            if (view instanceof Level level && !level.hasChunkAt(pos))
                break;
            boolean solid = view.getBlockState(pos).isSolidRender();
            for (Edit edit : edits)
                if (edit.pos().equals(pos))
                    solid = edit instanceof Edit.Place;
            if (solid) {
                clear = false;
                break;
            }
        }
        return clear;
    }

    // Measure the complete gap against the original terrain, before applying planned placements.
    public boolean bridge(BlockGetter terrain, BlockPos from, BlockPos to) {
        if (stock == 0 || from.getY()!=to.getY() || from.distManhattan(to)!=1) return false;
        var dir = net.minecraft.core.Direction.getNearest(to.getX()-from.getX(), 0, to.getZ()-from.getZ(), net.minecraft.core.Direction.NORTH);
        int length = 1;
        if (!terrain.getBlockState(to.below()).isAir()) return false;
        for (var side : List.of(dir,dir.getOpposite())) {
            for (var cell=to.relative(side); ; cell=cell.relative(side)) {
                if (!terrain.getBlockState(cell).isAir() || !terrain.getBlockState(cell.above()).isAir()) return false;
                var floor = terrain.getBlockState(cell.below());
                if (floor.isSolidRender()) break;
                if (!floor.isAir() || ++length > 6) return false;
            }
        }
        return shortSpan(length,stock);
    }

    public static double edgeCost(BlockGetter view, BlockPos pos) {
        // Only assess a supported walking cell. Bridges planned over gaps gain support later.
        if (!view.getBlockState(pos.below()).isSolidRender()) return 0;
        double cost = 0;
        for (var side : net.minecraft.core.Direction.Plane.HORIZONTAL) {
            var below = pos.relative(side).below();
            if (!view.getBlockState(below).isAir() && !view.getFluidState(below).is(net.minecraft.tags.FluidTags.LAVA)) continue;
            for (int depth=0;depth<4;depth++) {
                var state = view.getBlockState(below.below(depth));
                if (state.getFluidState().is(net.minecraft.tags.FluidTags.LAVA)) return 12;
                if (!state.isAir()) break;
                if (depth==3) cost += 2;
            }
        }
        return cost;
    }

    public double darkness(BlockGetter view, BlockPos pos, double eta) {
        Integer sky = light.get(cell(pos.getX(), pos.getY(), pos.getZ()));
        if (sky == null || sky > 0 && !night(clock + (long) eta))
            return 0;
        return view.getBlockState(pos.below()).isSolidRender() && view.getBlockState(pos).isAir()
                        && view.getBlockState(pos.above()).isAir()
                ? 0.35
                : 0;
    }
}
