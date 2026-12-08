package dev.blockshuffle.rbw.bench;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.sun.management.OperatingSystemMXBean;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.server.level.ChunkResult;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.ChunkPos;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Semaphore;

import static net.minecraft.commands.Commands.argument;
import static net.minecraft.commands.Commands.literal;

/** {@code /rbwbench <count> <inFlight> <originChunk>} generates a square of fresh chunks and reports timings. */
public final class BenchMod implements ModInitializer {
    private static final org.slf4j.Logger LOGGER = org.slf4j.LoggerFactory.getLogger("rbwbench");

    private volatile boolean recording;
    private final ConcurrentLinkedQueue<Long> tickNanos = new ConcurrentLinkedQueue<>();
    private long tickStart;

    @Override
    public void onInitialize() {
        ServerTickEvents.START_SERVER_TICK.register(server -> tickStart = System.nanoTime());
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (recording) {
                tickNanos.add(System.nanoTime() - tickStart);
            }
        });
        CommandRegistrationCallback.EVENT.register((dispatcher, registries, environment) -> dispatcher.register(
                literal("rbwbench").then(argument("count", IntegerArgumentType.integer(1, 100_000))
                        .then(argument("inFlight", IntegerArgumentType.integer(1, 2048))
                                .then(argument("origin", IntegerArgumentType.integer())
                                        .executes(context -> {
                                            ServerLevel level = context.getSource().getServer().overworld();
                                            int count = IntegerArgumentType.getInteger(context, "count");
                                            int inFlight = IntegerArgumentType.getInteger(context, "inFlight");
                                            int origin = IntegerArgumentType.getInteger(context, "origin");
                                            Thread driver = new Thread(() -> run(level, count, inFlight, origin),
                                                    "rbw-bench");
                                            driver.setDaemon(true);
                                            driver.start();
                                            return 1;
                                        }))))));
    }

    private void run(ServerLevel level, int count, int inFlight, int origin) {
        try {
            OperatingSystemMXBean os = (OperatingSystemMXBean) ManagementFactory.getOperatingSystemMXBean();
            int side = (int) Math.ceil(Math.sqrt(count));
            long[] latency = new long[count];
            Semaphore slots = new Semaphore(inFlight);
            CountDownLatch done = new CountDownLatch(count);
            List<Long> heap = new ArrayList<>();
            int[] failed = new int[1];

            tickNanos.clear();
            long gcCount = gc(true);
            long gcMillis = gc(false);
            long cpu = os.getProcessCpuTime();
            recording = true;
            long start = System.nanoTime();
            long nextSample = start;
            for (int i = 0; i < count; i++) {
                slots.acquire();
                int index = i;
                long requested = System.nanoTime();
                ChunkPos pos = new ChunkPos(origin + i % side, origin + i / side);
                // A ticket held until the chunk is finished, as a player's would be.
                level.getServer().execute(() -> level.getChunkSource()
                        .addTicketAndLoadWithRadius(TicketType.PLAYER_LOADING, pos, 0)
                        .whenComplete((result, error) -> {
                            latency[index] = System.nanoTime() - requested;
                            if (error != null || result instanceof ChunkResult<?> chunk && !chunk.isSuccess()) {
                                synchronized (failed) {
                                    failed[0]++;
                                }
                            }
                            level.getServer().execute(() -> level.getChunkSource()
                                    .removeTicketWithRadius(TicketType.PLAYER_LOADING, pos, 0));
                            slots.release();
                            done.countDown();
                        }));
                if (System.nanoTime() >= nextSample) {
                    heap.add(usedHeap());
                    nextSample += 200_000_000L;
                }
            }
            done.await();
            long elapsed = System.nanoTime() - start;
            recording = false;
            long cpuUsed = os.getProcessCpuTime() - cpu;
            long gcCountUsed = gc(true) - gcCount;
            long gcMillisUsed = gc(false) - gcMillis;

            Arrays.sort(latency);
            long[] ticks = tickNanos.stream().mapToLong(Long::longValue).sorted().toArray();
            String json = String.format(Locale.ROOT, """
                            {"chunks": %d, "inFlight": %d, "failed": %d, "seconds": %.3f, "chunksPerSecond": %.2f,
                             "latencyMs": {"mean": %.3f, "median": %.3f, "p95": %.3f, "p99": %.3f, "max": %.3f},
                             "cpuSeconds": %.2f, "cpuCoresBusy": %.2f, "logicalProcessors": %d,
                             "heapMiB": {"meanSampled": %.0f, "peakSampled": %.0f},
                             "gc": {"collections": %d, "millis": %d},
                             "ticks": {"count": %d, "meanMs": %.3f, "p95Ms": %.3f, "maxMs": %.3f}}
                            """,
                    count, inFlight, failed[0], elapsed / 1e9, count / (elapsed / 1e9),
                    Arrays.stream(latency).average().orElse(0) / 1e6, percentile(latency, 0.5),
                    percentile(latency, 0.95), percentile(latency, 0.99), percentile(latency, 1),
                    cpuUsed / 1e9, cpuUsed / (double) elapsed, os.getAvailableProcessors(),
                    heap.stream().mapToLong(Long::longValue).average().orElse(0) / 1048576,
                    heap.stream().mapToLong(Long::longValue).max().orElse(0) / 1048576.0,
                    gcCountUsed, gcMillisUsed,
                    ticks.length, Arrays.stream(ticks).average().orElse(0) / 1e6, percentile(ticks, 0.95),
                    percentile(ticks, 1));
            Files.writeString(Path.of("bench-result.json"), json);
            LOGGER.info("BENCH DONE");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (RuntimeException e) {
            LOGGER.error("BENCH FAILED", e);
        }
    }

    private static double percentile(long[] sorted, double q) {
        if (sorted.length == 0) {
            return 0;
        }
        return sorted[Math.max(0, (int) Math.ceil(q * sorted.length) - 1)] / 1e6;
    }

    private static long usedHeap() {
        Runtime runtime = Runtime.getRuntime();
        return runtime.totalMemory() - runtime.freeMemory();
    }

    private static long gc(boolean count) {
        long total = 0;
        for (GarbageCollectorMXBean bean : ManagementFactory.getGarbageCollectorMXBeans()) {
            total += Math.max(0, count ? bean.getCollectionCount() : bean.getCollectionTime());
        }
        return total;
    }
}
