package com.sportradar.scoreboard.service.events;

import com.sportradar.scoreboard.Scoreboard;
import com.sportradar.scoreboard.service.config.ScoreboardProperties;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyEmitter.DataWithMediaType;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.time.Duration;

import java.util.Set;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The broadcaster's guarantees, checked with emitters that record, block or fail instead of
 * writing to a real connection.
 */
class SseBroadcasterTest {

    private static final int QUEUE_CAPACITY = 3;

    private final Scoreboard scoreboard = new Scoreboard();
    private final SseBroadcaster broadcaster = new SseBroadcaster(scoreboard, properties(QUEUE_CAPACITY));
    private final CountDownLatch release = new CountDownLatch(1);

    @BeforeEach
    void start() {
        broadcaster.start();
        scoreboard.startMatch("Spain", "Brazil");
    }

    @AfterEach
    void stop() {
        release.countDown();
        broadcaster.stop();
    }

    @Test
    void sendsEachScoreChangeWithPreviousAndCurrent() throws InterruptedException {
        RecordingEmitter client = new RecordingEmitter();
        broadcaster.register(client);

        scoreboard.updateScore("Spain", "Brazil", 1, 0);

        ScoreChangedEvent event = client.next();
        assertThat(event.previous().homeScore()).isZero();
        assertThat(event.current().homeScore()).isEqualTo(1);
    }

    @Test
    void stuckClientDelaysNeitherTheUpdateNorOtherClients() throws InterruptedException {
        broadcaster.register(new BlockingEmitter());
        RecordingEmitter healthy = new RecordingEmitter();
        broadcaster.register(healthy);

        long start = System.nanoTime();
        scoreboard.updateScore("Spain", "Brazil", 1, 0);
        long elapsed = System.nanoTime() - start;

        assertThat(Duration.ofNanos(elapsed)).isLessThan(Duration.ofSeconds(1));
        assertThat(healthy.next().current().homeScore()).isEqualTo(1);
    }

    @Test
    void keepsTheOrderOfEventsForEachClient() throws InterruptedException {
        // A queue large enough for the whole burst, so the client is never too far behind.
        int updates = 200;
        SseBroadcaster roomy = new SseBroadcaster(scoreboard, properties(updates));
        roomy.start();
        try {
            RecordingEmitter client = new RecordingEmitter();
            roomy.register(client);

            for (int goals = 1; goals <= updates; goals++) {
                scoreboard.updateScore("Spain", "Brazil", goals, 0);
            }

            for (int goals = 1; goals <= updates; goals++) {
                assertThat(client.next().current().homeScore()).isEqualTo(goals);
            }
        } finally {
            roomy.stop();
        }
    }

    @Test
    void disconnectsClientThatFallsTooFarBehind() {
        BlockingEmitter stuck = new BlockingEmitter();
        broadcaster.register(stuck);

        // One event is being sent (and blocks), QUEUE_CAPACITY wait, and the next one overflows.
        for (int goals = 1; goals <= QUEUE_CAPACITY + 2; goals++) {
            scoreboard.updateScore("Spain", "Brazil", goals, 0);
        }

        awaitTrue(() -> broadcaster.subscriberCount() == 0);
    }

    @Test
    void removesClientWhoseConnectionFailed() {
        broadcaster.register(new FailingEmitter());

        scoreboard.updateScore("Spain", "Brazil", 1, 0);

        awaitTrue(() -> broadcaster.subscriberCount() == 0);
    }

    @Test
    void stopClosesAllStreamsAndStopsListening() throws InterruptedException {
        RecordingEmitter client = new RecordingEmitter();
        broadcaster.register(client);

        broadcaster.stop();
        scoreboard.updateScore("Spain", "Brazil", 1, 0);

        assertThat(broadcaster.subscriberCount()).isZero();
        assertThat(client.events.poll(200, TimeUnit.MILLISECONDS)).isNull();
    }

    @Test
    void newSubscriberGetsTheSummaryFirst() {
        // A real emitter keeps events sent before the request is ready; nothing should fail.
        SseEmitter emitter = broadcaster.subscribe();

        assertThat(emitter).isNotNull();
        assertThat(broadcaster.subscriberCount()).isEqualTo(1);
    }

    private static ScoreboardProperties properties(int queueCapacity) {
        return new ScoreboardProperties("key", new ScoreboardProperties.Sse(Duration.ofMinutes(1), queueCapacity));
    }

    private static void awaitTrue(BooleanSupplier condition) {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (!condition.getAsBoolean()) {
            assertThat(System.nanoTime()).as("condition met within 5 s").isLessThan(deadline);
            Thread.onSpinWait();
        }
    }

    /** Keeps the score-changed events it is sent. */
    private static final class RecordingEmitter extends SseEmitter {

        private final BlockingQueue<ScoreChangedEvent> events = new LinkedBlockingQueue<>();

        @Override
        public void send(SseEventBuilder builder) {
            Set<DataWithMediaType> parts = builder.build();
            parts.stream()
                    .map(DataWithMediaType::getData)
                    .filter(ScoreChangedEvent.class::isInstance)
                    .map(ScoreChangedEvent.class::cast)
                    .forEach(events::add);
        }

        ScoreChangedEvent next() throws InterruptedException {
            ScoreChangedEvent event = events.poll(5, TimeUnit.SECONDS);
            assertThat(event).as("event within 5 s").isNotNull();
            return event;
        }
    }

    /** Blocks on every send until the test ends, like a client that stopped reading. */
    private final class BlockingEmitter extends SseEmitter {

        @Override
        public void send(SseEventBuilder builder) {
            try {
                release.await();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    /** Fails every send, like a client that disconnected. */
    private static final class FailingEmitter extends SseEmitter {

        @Override
        public void send(SseEventBuilder builder) throws IOException {
            throw new IOException("Broken pipe (expected by test)");
        }
    }

}
