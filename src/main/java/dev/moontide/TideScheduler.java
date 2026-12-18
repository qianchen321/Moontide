package dev.moontide;

import net.fabricmc.fabric.api.networking.v1.PlayerLookup;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.fluid.Fluids;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.World;
import net.minecraft.world.chunk.WorldChunk;

import java.util.*;

/** Server-thread only. Players affect priority, never the tide height. No chunk tickets. */
public final class TideScheduler {
    public static final TideScheduler INSTANCE = new TideScheduler();
    private static final int MASKS = 6, PRIME_WRITES = 768, LIVE_WRITES = 192, LIVE_CHECKS = 1536;
    // Extra work is opportunistic. A slow server keeps the original quotas.
    private static final int MAX_LIVE = 4096, MAX_CHECKS = 8192;
    private static final long EXTRA_WORK_NS = 2_000_000L;
    private static final int MAX_SNAPSHOT = 2048, MAX_MASKS = 12;
    private int writeLimit = LIVE_WRITES, primeLimit = PRIME_WRITES, maskLimit = MASKS;
    private long snapshotNanos;
    private long lastTickMicros;
    private final Map<ChunkPos, Job> jobs = new HashMap<>();
    private final LinkedHashSet<Job> due = new LinkedHashSet<>();
    // Fixed membership during a sweep: travelling into new chunks must not move the finish line.
    private final LinkedHashSet<Job> wave = new LinkedHashSet<>();
    private int phase = -1, direction, round;
    private final Map<UUID, Motion> motion = new HashMap<>();
    private boolean writing;
    private int lastTarget = -1, budgetTick = Integer.MIN_VALUE, masks, primeWrites, primeChecks, liveWrites, liveChecks;
    private static final int WINDOW = 32, VIEWERS_PER_TICK = 4;
    private long windowCursor;
    private SurfaceSurvey survey;
    private final TideFalls falls = new TideFalls();
    private final TideRunoff runoff = new TideRunoff(falls);
    boolean managedWater(BlockPos p) { return falls.managed(p); }
    public boolean derivedSource(ServerWorld w, BlockPos p) { return applies(w) && falls.derived(p); }
    public boolean cleaning(ServerWorld w) { return TideMode.of(w).mode() == TideMode.Mode.LOW; }
    public boolean generatedSource(ServerWorld w, BlockPos p, java.util.function.BooleanSupplier write) {
        return falls.place(w,p,write);
    }
    public boolean feedsFall(ServerWorld w, BlockPos p) { return applies(w) && falls.supplies(p); }

    private void syncSurvey(ServerWorld w) {
        falls.prepare(w);
        var mode = TideMode.of(w);
        boolean strict = mode.largeOnly();
        if (strict == (survey != null)) return;
        survey = strict ? new SurfaceSurvey() : null;
        jobs.values().forEach(this::invalidate);
    }
    private void areaChanged(ChunkPos cp) { invalidateNearby(cp, false); }
    private void invalidateNearby(ChunkPos cp, boolean missingOnly) {
        int r = 1;
        for (int z=-r; z<=r; z++) for (int x=-r; x<=r; x++) {
            Job j = jobs.get(new ChunkPos(cp.x+x,cp.z+z));
            if (j == null || j.mask == null || (missingOnly && !j.mask.missingNeighbor)) continue;
            invalidate(j);
        }
    }

    // Discover preloaded chunks missed by load callbacks (spawn tickets, rejoin, teleport).
    // Two rows from the center out. Limit total probes even with many separate viewers.
    private void discover(ServerWorld w) {
        var players = w.getPlayers();
        int size = players.size();
        for (int n = 0; n < Math.min(size,VIEWERS_PER_TICK); n++, windowCursor++) {
            var cp = players.get((int)(windowCursor % size)).getChunkPos();
            int row = (int)((windowCursor / size) % (WINDOW/2));
            for (int side = 0; side < 2; side++) {
                int z = cp.z + (side == 0 ? row : -row-1);
                for (int x = cp.x - WINDOW/2; x < cp.x + WINDOW/2; x++) {
                    var key = new ChunkPos(x,z);
                    if (!jobs.containsKey(key) && w.getChunkManager().getWorldChunk(x,z) != null) job(key);
                }
            }
        }
    }

    private static final class Job {
        final ChunkPos pos;
        CoastMask mask, previous;
        int settled = -1, goal = -1, cursor, completedRound = -1, invalidatedRound = -1;
        boolean sent, ebb, more;
        Job(ChunkPos pos) { this.pos = pos; }
    }
    private record Motion(double x, double z, int tick) { }

    void reset() {
        survey = null; jobs.clear(); due.clear(); motion.clear(); lastTarget = -1; budgetTick = Integer.MIN_VALUE; writing = false;
        wave.clear(); phase = -1; direction = round = 0; runoff.reset(); falls.reset();
        windowCursor = lastTickMicros = 0; writeLimit = LIVE_WRITES;
    }
    private static boolean applies(ServerWorld w) {
        return w.getRegistryKey().equals(World.OVERWORLD) && !w.isOutOfHeightLimit(w.getSeaLevel());
    }
    private void budget(ServerWorld w) {
        int tick = w.getServer().getTicks();
        if (tick != budgetTick) {
            budgetTick = tick;
            masks = primeWrites = primeChecks = liveChecks = liveWrites = 0;
            snapshotNanos = 0; primeLimit = PRIME_WRITES; maskLimit = MASKS;
        }
    }
    private Job job(ChunkPos pos) {
        return jobs.computeIfAbsent(pos, cp -> { Job j = new Job(cp); runoff.track(cp); falls.track(cp); if (survey != null) survey.dirty(); due.add(j); return j; });
    }
    private void invalidate(Job j) {
        // A terrain edit invalidates the path, not an unfinished chunk's turn in
        // this wave. Skip only if a rebuilt mask is invalidated again in the same
        // round, so a constantly changing roof cannot stall the whole ocean.
        if (j.mask != null && wave.contains(j)) {
            if (j.invalidatedRound == round) wave.remove(j);
            j.invalidatedRound = round;
        }
        if (j.mask != null) j.previous = j.mask;
        j.mask = null; j.settled = -1; j.cursor = 0; j.more = false; due.add(j);
    }
    void loaded(ServerWorld w, WorldChunk c) {
        if (!applies(w)) return;
        // Do not query the loading chunk or mutate the world in the load event.
        ChunkPos cp = c.getPos();
        runoff.loaded(cp);
        invalidateNearby(cp, true);
        int range = w.getServer().getPlayerManager().getViewDistance() + 2;
        for (var p : w.getPlayers()) if (cp.getChebyshevDistance(p.getChunkPos()) <= range) { job(cp); break; }
    }
    void unloaded(ServerWorld w, WorldChunk c) {
        if (!applies(w)) return;
        runoff.unloaded(c.getPos()); falls.unload(c.getPos());
        var j = jobs.remove(c.getPos());
        if (j == null) return;
        var old = j.mask != null ? j.mask : j.previous;
        if (old != null) runoff.forgetFeeds(j.pos,old.mouths);
        due.remove(j); wave.remove(j);
        if (survey != null) survey.forget(c.getPos());
    }
    public void terrainChanged(ServerWorld w, BlockPos p, BlockState old, BlockState state) {
        if (!applies(w) || old == state) return;
        boolean wasManaged = old.isOf(Blocks.WATER) && falls.managed(p);
        falls.changed(w,p,old,state);
        if (jobs.isEmpty()) return;
        if (writing && (state.isOf(TideWater.BLOCK) || (old.isOf(TideWater.BLOCK) && state.isAir()))) return;
        if (p.getY() < w.getSeaLevel()) {
            if (state.getFluidState().isOf(Fluids.FLOWING_WATER)) runoff.wet(p);
            if (!writing && wasManaged && state.isAir() && lastTarget > 0 && p.getY() == w.getSeaLevel()-1) {
                // A bucket can remove the only inlet. Recheck the local supply,
                // not the connected-ocean survey, and only while tide is present.
                var j = jobs.get(new ChunkPos(p));
                if (j != null && j.mask != null && j.mask.mouths.get((p.getZ()&15)*16+(p.getX()&15))) invalidate(j);
            }
            // Flowing water and our own pools are not changes to the beach terrain.
            if ((wasManaged || CoastMask.openDrop(old)) && (CoastMask.openDrop(state) || falls.managed(p))) return;
        }
        runoff.changed(p);
        if (p.getY() < w.getSeaLevel()-4) return;
        if (p.getY() < w.getSeaLevel()-1 && old.getBlock() == state.getBlock()) return;
        if (p.getY() > w.getSeaLevel() && old.isAir() == state.isAir()) return;
        // Property changes (power, crop age, etc.) usually do not alter the open water footprint.
        // They must not trigger an area survey of every loaded chunk.
        if (survey != null && p.getY() >= w.getSeaLevel()-1 && (p.getY() == w.getSeaLevel()-1
                ? SurfaceSurvey.isSurface(old) != SurfaceSurvey.isSurface(state)
                : (old.isAir() || old.isOf(TideWater.BLOCK)) != (state.isAir() || state.isOf(TideWater.BLOCK)))) {
            survey.invalidate(new ChunkPos(p));
        }
        if (old.getBlock() == state.getBlock() && old.getFluidState() == state.getFluidState()
                && old.getBlock() instanceof net.minecraft.block.RedstoneWireBlock) return;
        int r = CoastMask.R;
        for (int cz = (p.getZ()-r)>>4; cz <= (p.getZ()+r)>>4; cz++) for (int cx = (p.getX()-r)>>4; cx <= (p.getX()+r)>>4; cx++) {
            Job j = jobs.get(new ChunkPos(cx, cz));
            if (j == null || j.mask == null) continue;
            if (p.getY() >= w.getSeaLevel()-1 || !j.mask.mouths.isEmpty()) invalidate(j);
        }
    }
    private boolean mask(ServerWorld w, WorldChunk c, Job j) {
        if (j.mask != null) return true;
        if (masks >= maskLimit) return false;
        masks++; j.mask = CoastMask.build(w, c, survey);
        // A cache refresh isn't a physical interruption. Disconnect only lost mouths.
        if (j.previous != null) {
            var prev = j.previous;
            j.previous = null;
            for (int i=prev.mouths.nextSetBit(0); i>=0; i=prev.mouths.nextSetBit(i+1)) {
                if (j.mask.mouths.get(i) && prev.cliffs.get(i) == j.mask.cliffs.get(i)) continue;
                var p = new BlockPos(j.pos.getStartX()+(i&15),w.getSeaLevel()-1,j.pos.getStartZ()+(i>>4));
                falls.feed(w,p,false);
                if (!prev.cliffs.get(i)) runoff.feed(p,false);
            }
        }
        return true;
    }
    private void settle(Job j, int target) {
        j.settled = j.goal = target; j.cursor = 0; j.more = false;
        due.remove(j); wave.remove(j);
    }
    /** One common depth step per complete visible sweep. No tickets, waits or packet barriers.
     * A column still moves by at most one physical step, even if it came from an old save.
     * A reversal may roll back the unfinished step, never finish flooding after /low. */
    private void beginWave(int requested) {
        if (phase < 0) phase = requested;
        int step = Integer.signum(requested-phase);
        boolean reverse = requested != lastTarget && step != 0 && step != direction;
        lastTarget = requested;
        if (!wave.isEmpty() && !reverse) return;
        if (step == 0 && due.isEmpty()) return;
        wave.clear(); round++;
        direction = step;
        if (step != 0) {
            phase += step;
            for (Job j : jobs.values()) {
                if (j.mask == null || j.mask.order.length != 0) due.add(j);
            }
        }
        // Include cold masks. Snapshot only already-visible jobs, not unobserved load events.
        for (Job j : due) if (j.sent) wave.add(j);
    }

    private boolean emptyAtLow(ServerWorld w, WorldChunk c, int target) {
        return target == 0 && !c.getSection(c.getSectionIndex(w.getSeaLevel())).hasAny(s -> s.isOf(TideWater.BLOCK));
    }
    private int apply(ServerWorld w, WorldChunk c, CoastMask m, int index, int target, boolean prime) {
        var cp = c.getPos();
        var pos = new BlockPos(cp.getStartX() + (index & 15), w.getSeaLevel(), cp.getStartZ() + (index >> 4));
        writing = true;
        try {
            if (m.mouths.get(index))
                return TideColumns.inlet(w,c,pos,m.distance[index],target,prime,lastTarget == 0,runoff,m.cliffs.get(index),falls);
            return TideColumns.apply(w, c, pos, m.distance[index], target, prime, !prime && lastTarget == 0);
        } finally { writing = false; }
    }
    private boolean hasLiveNeighbor(ChunkPos pos) {
        for (var dir : net.minecraft.util.math.Direction.Type.HORIZONTAL) {
            Job neighbor = jobs.get(new ChunkPos(pos.x + dir.getOffsetX(), pos.z + dir.getOffsetZ()));
            if (neighbor != null && neighbor.sent) return true;
        }
        return false;
    }

    /** Atomic per chunk, budgeted across ALL new chunks/players in this tick. Never block chunk transmission. */
    private void prime(ServerWorld w, WorldChunk c, Job j, int target) {
        if (j.settled == target || emptyAtLow(w,c,target)) { settle(j,target); return; }
        if (!mask(w,c,j)) return;
        CoastMask m = j.mask;
        // New viewers must not cause an instant drop next to a coastline already being watched.
        // Retain the old surface for the snapshot and let the normal guarded ebb do the work.
        if (target < TideWater.STEPS && (j.settled < 0 || j.settled > target)
                && !emptyAtLow(w,c,0) && hasLiveNeighbor(j.pos)) {
            j.sent = true;
            j.ebb = true;
            j.goal = target;
            j.settled = -1;
            due.add(j);
            return;
        }
        if (primeWrites + m.order.length > primeLimit || primeChecks + m.order.length > primeLimit*2) return;
        boolean more = false;
        for (int i : m.order) {
            primeChecks++;
            int flags = apply(w,c,m,i,target,true);
            if ((flags & TideColumns.CHANGED) != 0) primeWrites++;
            more |= (flags & TideColumns.MORE) != 0;
            if (m != j.mask) return; // external terrain edit during a block-change callback
        }
        // A dry seam can defer an inlet. Do not mark a partial snapshot as settled.
        if (more) { j.settled = -1; due.add(j); }
        else settle(j,target);
    }
    public void beforeSend(ServerWorld w, WorldChunk c, ServerPlayerEntity recipient) {
        if (!applies(w)) return;
        syncSurvey(w);
        Job j = job(c.getPos());
        if (j.sent) return; // a second viewer cannot snap a live coastline
        budget(w);
        // New snapshots join the physical wave, not the final command level 15 steps away.
        if (phase < 0) phase = TideMode.of(w).target(w);
        int target = phase;
        long started = System.nanoTime();
        if (PlayerLookup.tracking(w,c.getPos()).stream().noneMatch(p -> p != recipient)) {
            // Allow a flight burst of up to eight dense new chunks, shared by all viewers.
            // Never hold the packet or let repeated sends each claim a fresh time budget.
            if (snapshotNanos < EXTRA_WORK_NS && w.getServer().getAverageTickTime() < 40f) {
                primeLimit = MAX_SNAPSHOT; maskLimit = MAX_MASKS;
            } else {
                primeLimit = Math.max(primeWrites,PRIME_WRITES); maskLimit = Math.max(masks,MASKS);
            }
            prime(w,c,j,target);
        }
        snapshotNanos += System.nanoTime()-started;
        j.sent = true;
        if (j.settled != target) due.add(j); // overload: let vanilla send now, catch up gently later
    }
    private void work(ServerWorld w, Job j, int target, int writeLimit, int checkLimit) {
        if (j.completedRound == round) return;
        if (j.settled == target) { settle(j,target); return; }
        var c = w.getChunkManager().getWorldChunk(j.pos.x, j.pos.z);
        if (c == null) { wave.remove(j); return; }
        if (!j.sent) {
            if (PlayerLookup.tracking(w,j.pos).isEmpty()) { prime(w,c,j,target); return; }
            j.sent = true; // conservative if another mod already tracked this chunk
        }
        if (emptyAtLow(w,c,target)) { settle(j,target); return; }
        if (!mask(w,c,j)) return;
        CoastMask m = j.mask;
        if (j.goal != target) {
            j.ebb = target < j.goal || target == 0; j.goal = target; j.cursor = 0; j.more = false;
        }
        j.settled = -1;
        // Group one depth step into as few section updates as possible. Keep the cursor
        // when the shared budget runs out; never advance the same chunk twice in a tick.
        while (j.cursor < m.order.length && liveWrites < writeLimit && liveChecks < checkLimit) {
            int i = m.order[j.ebb ? m.order.length - 1 - j.cursor : j.cursor];
            int flags = apply(w,c,m,i,target,false);
            liveChecks++; if ((flags & TideColumns.CHANGED) != 0) liveWrites++;
            if (m != j.mask) return;
            j.more |= (flags & TideColumns.MORE) != 0; j.cursor++;
        }
        if (j.cursor == m.order.length) {
            j.completedRound = round;
            wave.remove(j);
            if (!j.more) settle(j,target);
            else { j.cursor = 0; j.more = false; }
        }
    }
    private void hot(ServerWorld w, Set<Job> hot, double x, double z) {
        var cp = new ChunkPos((int)Math.floor(x) >> 4, (int)Math.floor(z) >> 4);
        Job j = jobs.get(cp);
        if (j == null && w.getChunkManager().getWorldChunk(cp.x,cp.z) != null) j = job(cp);
        if (j != null && due.contains(j) && j.completedRound != round) hot.add(j);
    }

    private void routes(ServerWorld w, Set<Job> hot) {
        var players = w.getPlayers();
        // Rotate players, not samples: always visit the hull before distant points on its route.
        for (int n=0;n<players.size();n++) {
            var p = players.get(Math.floorMod(budgetTick+n, players.size()));
            double x = p.getX(), z = p.getZ();
            hot(w,hot,x,z);
            for (int ox=-6;ox<=6;ox+=12) for (int oz=-6;oz<=6;oz+=12) hot(w,hot,x+ox,z+oz);
            var prev = motion.put(p.getUuid(),new Motion(x,z,budgetTick));
            if (prev == null || prev.tick != budgetTick-1) continue;
            double dx = x-prev.x, dz = z-prev.z, speed = Math.hypot(dx,dz);
            if (speed < 0.05 || speed > 8) continue; // idle or teleport, not a flight vector
            double ux = dx/speed, uz = dz/speed;
            int ahead = (int)Math.clamp(Math.ceil(speed*80),64,192);
            for (int d=8;d<=ahead;d+=8) {
                double fx = x+ux*d, fz = z+uz*d;
                hot(w,hot,fx,fz);
                hot(w,hot,fx-uz*6,fz+ux*6);
                hot(w,hot,fx+uz*6,fz-ux*6);
            }
        }
    }

    void tick(ServerWorld w) {
        if (!applies(w) || w.getPlayers().isEmpty()) return;
        long started = System.nanoTime();
        budget(w);
        syncSurvey(w);
        discover(w);
        if (survey != null) survey.tick(w,jobs.keySet(),this::areaChanged);
        beginWave(TideMode.of(w).target(w));
        if ((budgetTick & 63) == 0) motion.values().removeIf(v -> v.tick < budgetTick-1);
        writeLimit = LIVE_WRITES;
        var hot = new LinkedHashSet<Job>();
        // Track displacement even while idle, so the very first changing tick has a route.
        if (!due.isEmpty()) routes(w,hot);
        else for (var p : w.getPlayers()) motion.put(p.getUuid(),new Motion(p.getX(),p.getZ(),budgetTick));
        long deadline = started + EXTRA_WORK_NS - snapshotNanos;
        boolean spare = w.getServer().getAverageTickTime() < 40f && primeWrites < 256
                && System.nanoTime() < deadline;
        if (spare) maskLimit = MAX_MASKS;
        if (spare) writeLimit = MAX_LIVE;
        for (Job j : hot) {
            int limit = spare ? 1024 : 128;
            if (liveWrites >= limit || liveChecks >= (spare ? 2048 : 768)) break;
            if (due.contains(j)) work(w,j,phase,limit,spare ? 2048 : 768);
            if (System.nanoTime() >= deadline || primeWrites >= 256) spare = false;
        }
        // Reserve some background work even on a busy tick. Check elapsed time between chunks;
        // masks, initial snapshots and vanilla setBlockState are never bypassed to hit a quota.
        // Reserve part of the shared write budget for spill, pool and waterfall work.
        writing = true;
        try {
            var mode = TideMode.of(w);
            boolean purge = mode.mode() == TideMode.Mode.LOW;
            liveWrites += falls.tick(w,lastTarget == 0,purge,Math.max(0,Math.min(purge ? 64 : 12,writeLimit-liveWrites)));
            liveWrites += runoff.tick(w,lastTarget == 0,purge,Math.max(0,Math.min(48,writeLimit-liveWrites)));
        } finally { writing = false; }
        int floor = Math.max(LIVE_WRITES,liveWrites+64);
        int checkFloor = Math.max(LIVE_CHECKS,liveChecks+256);
        int attempts = Math.min(64,due.size());
        while (attempts-- > 0 && !due.isEmpty()) {
            if (!spare || System.nanoTime() >= deadline || primeWrites >= 256) {
                spare = false;
                maskLimit = Math.max(MASKS,masks);
                primeLimit = Math.max(PRIME_WRITES,primeWrites);
                writeLimit = Math.max(liveWrites,floor);
            }
            int checks = spare ? MAX_CHECKS : checkFloor;
            if (liveWrites >= writeLimit || liveChecks >= checks) break;
            // Finish the current cohort first. Newly visible jobs also get the route lane.
            var queue = wave.isEmpty() ? due : wave;
            Job j = queue.removeFirst(); queue.add(j);
            work(w,j,phase,writeLimit,checks);
            if (wave.size() == 1 && wave.contains(j) && masks >= maskLimit && j.mask == null) break;
        }
        lastTickMicros = (System.nanoTime()-started)/1000;
    }
    net.minecraft.text.Text stats() {
        var text = net.minecraft.text.Text.translatable("moontide.stats", jobs.size(), due.size(), masks, maskLimit,
                primeWrites, primeLimit, liveWrites, writeLimit, lastTickMicros);
        if (phase >= 0) text.append(net.minecraft.text.Text.translatable("moontide.stats.wave",phase,wave.size()));
        if (survey != null) text.append(net.minecraft.text.Text.translatable("moontide.stats.area", survey.largest()));
        return text;
    }
}
