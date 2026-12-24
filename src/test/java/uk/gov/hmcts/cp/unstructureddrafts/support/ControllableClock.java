package uk.gov.hmcts.cp.unstructureddrafts.support;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/**
 * A fixed UTC clock for tests, whose time can be set, and which can hold one chosen thread at its
 * next reading until released: the writer reads the clock between loading a draft and flushing it,
 * so a test can let another save commit in that window (TS-205).
 */
public class ControllableClock extends Clock {

    private volatile Instant now;
    private final AtomicReference<Thread> heldThread = new AtomicReference<>();
    private volatile CountDownLatch reached;
    private volatile CountDownLatch release;

    /**
     * Creates the clock at a time.
     *
     * @param now the time it reads
     */
    public ControllableClock(final Instant now) {
        this.now = now;
    }

    /**
     * Sets the time the clock reads.
     *
     * @param instant the time
     */
    public void set(final Instant instant) {
        this.now = instant;
    }

    /**
     * Holds the thread at its next reading of the clock: counts {@code reachedLatch} down, then
     * waits for {@code releaseLatch}.
     *
     * @param thread the thread to hold
     * @param reachedLatch counted down when the thread reads the clock
     * @param releaseLatch the thread waits for it before going on
     */
    public void holdNextReading(final Thread thread, final CountDownLatch reachedLatch,
                                final CountDownLatch releaseLatch) {
        this.reached = reachedLatch;
        this.release = releaseLatch;
        this.heldThread.set(thread);
    }

    @Override
    public Instant instant() {
        if (heldThread.compareAndSet(Thread.currentThread(), null)) {
            reached.countDown();
            try {
                if (!release.await(10, TimeUnit.SECONDS)) {
                    throw new IllegalStateException("The held thread was never released");
                }
            } catch (final InterruptedException exception) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(exception);
            }
        }
        return now;
    }

    @Override
    public ZoneId getZone() {
        return ZoneOffset.UTC;
    }

    @Override
    public Clock withZone(final ZoneId zone) {
        throw new UnsupportedOperationException("Always UTC");
    }
}
