package fr.wasabii.voxelbench.extensions.chunky;

import org.popcraft.chunky.api.ChunkyAPI;
import org.popcraft.chunky.api.event.task.GenerationCompleteEvent;
import org.popcraft.chunky.api.event.task.GenerationProgressEvent;

import java.util.concurrent.atomic.AtomicReference;

/**
 * The single link to Chunky's events. Its API offers no way to unsubscribe:
 * subscribing on every run would pile up listeners forever. So we subscribe
 * once, at startup, and each event goes to the current run, if it concerns
 * that run's world.
 */
final class ChunkyBridge {

    private final ChunkyAPI chunky;
    private final AtomicReference<PregenRun> active = new AtomicReference<>();

    ChunkyBridge(ChunkyAPI chunky) {
        this.chunky = chunky;
        chunky.onGenerationProgress(this::onProgress);
        chunky.onGenerationComplete(this::onComplete);
    }

    ChunkyAPI chunky() {
        return chunky;
    }

    /** Reserves the bridge for {@code run}; false if another run holds it. */
    boolean claim(PregenRun run) {
        return active.compareAndSet(null, run);
    }

    void release(PregenRun run) {
        active.compareAndSet(run, null);
    }

    PregenRun active() {
        return active.get();
    }

    // On Chunky's threads: we only pass the event on.
    private void onProgress(GenerationProgressEvent e) {
        PregenRun run = active.get();
        if (run != null && run.concerns(e.world())) run.onProgress(e.chunks(), e.rate(), e.complete());
    }

    private void onComplete(GenerationCompleteEvent e) {
        PregenRun run = active.get();
        if (run != null && run.concerns(e.world())) run.onComplete();
    }
}
