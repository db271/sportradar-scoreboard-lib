package com.sportradar.scoreboard.service.events;

import com.sportradar.scoreboard.Scoreboard;
import com.sportradar.scoreboard.listener.ScoreChangeListener;
import com.sportradar.scoreboard.model.Match;
import com.sportradar.scoreboard.service.config.ScoreboardProperties;
import com.sportradar.scoreboard.service.web.dto.MatchResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter.SseEventBuilder;

import java.io.IOException;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

/**
 * Pushes score changes to clients over Server-Sent Events.
 *
 * <p>It is registered as a {@link ScoreChangeListener}, which the scoreboard calls on the thread
 * that updated the score. So this class only queues each event and returns. Every client has
 * its own queue and its own (virtual) sender thread, which gives three guarantees:
 * <ul>
 *     <li>a slow or stuck client never delays {@code updateScore} or the other clients;</li>
 *     <li>each client gets events in the order they were queued for it;</li>
 *     <li>memory is bounded: a client that falls more than
 *     {@link ScoreboardProperties.Sse#queueCapacity()} events behind is disconnected, and can
 *     reconnect to get a fresh summary.</li>
 * </ul>
 *
 * <p>A new client first gets a {@value #SUMMARY} event with the current summary, then a
 * {@value #SCORE_CHANGED} event for every change after it subscribed.
 *
 * <h2>Shutdown</h2>
 * An open stream is a request in progress, so the web server's graceful shutdown would wait
 * for it until its timeout. This class is a {@link SmartLifecycle} in the default (last) phase,
 * which stops before graceful shutdown starts, so the streams are closed first and shutdown
 * isn't held up.
 */
@Component
public class SseBroadcaster implements ScoreChangeListener, SmartLifecycle {

    static final String SUMMARY = "summary";
    static final String SCORE_CHANGED = "score-changed";

    private static final Logger LOG = LoggerFactory.getLogger(SseBroadcaster.class);

    private final Scoreboard scoreboard;
    private final ScoreboardProperties.Sse settings;
    private final Set<Subscriber> subscribers = ConcurrentHashMap.newKeySet();
    private volatile boolean running;

    public SseBroadcaster(Scoreboard scoreboard, ScoreboardProperties properties) {
        this.scoreboard = scoreboard;
        this.settings = properties.sse();
    }

    @Override
    public void start() {
        scoreboard.addListener(this);
        running = true;
    }

    /** Stops listening and closes every stream, so clients see the end of the stream. */
    @Override
    public void stop() {
        running = false;
        scoreboard.removeListener(this);
        subscribers.forEach(Subscriber::close);
    }

    @Override
    public boolean isRunning() {
        return running;
    }

    /**
     * Opens a stream for a new client and queues the current summary as its first event.
     */
    public SseEmitter subscribe() {
        SseEmitter emitter = new SseEmitter(settings.timeout().toMillis());
        Subscriber subscriber = register(emitter);
        // Registered before the summary is read, so no change can fall between the two. A
        // change made in between may show up in both; previous/current make that harmless.
        List<MatchResponse> summary = scoreboard.getSummary().stream().map(MatchResponse::from).toList();
        subscriber.enqueue(() -> SseEmitter.event().name(SUMMARY).data(summary));
        return emitter;
    }

    @Override
    public void onScoreChanged(Match previous, Match current) {
        ScoreChangedEvent event = new ScoreChangedEvent(MatchResponse.from(previous), MatchResponse.from(current));
        for (Subscriber subscriber : subscribers) {
            subscriber.enqueue(() -> SseEmitter.event().name(SCORE_CHANGED).data(event));
        }
    }

    /** Visible for tests: lets them plug in emitters that are slow or fail. */
    Subscriber register(SseEmitter emitter) {
        Subscriber subscriber = new Subscriber(emitter);
        subscribers.add(subscriber);
        emitter.onCompletion(subscriber::close);
        emitter.onTimeout(subscriber::close);
        emitter.onError(e -> subscriber.close());
        return subscriber;
    }

    /** Visible for tests. */
    int subscriberCount() {
        return subscribers.size();
    }

    /** One client: its emitter plus a single sender thread with a bounded queue. */
    final class Subscriber {

        private final SseEmitter emitter;
        private final ThreadPoolExecutor sender;

        private Subscriber(SseEmitter emitter) {
            this.emitter = emitter;
            this.sender = new ThreadPoolExecutor(1, 1, 0, TimeUnit.MILLISECONDS,
                    new ArrayBlockingQueue<>(settings.queueCapacity()),
                    Thread.ofVirtual().name("sse-sender").factory());
        }

        /**
         * Queues an event. A builder can only be sent once, so each subscriber builds its own
         * from the supplier.
         */
        void enqueue(Supplier<SseEventBuilder> event) {
            try {
                sender.execute(() -> send(event.get()));
            } catch (RejectedExecutionException e) {
                if (!sender.isShutdown()) {
                    LOG.warn("SSE client fell more than {} events behind; disconnecting it",
                            settings.queueCapacity());
                    close();
                }
            }
        }

        private void send(SseEventBuilder event) {
            try {
                emitter.send(event);
            } catch (IOException | IllegalStateException e) {
                // The client went away, or the stream is already complete.
                LOG.debug("SSE send failed; closing the stream", e);
                close();
            }
        }

        /** Idempotent: called on completion, timeout, error, overflow and shutdown. */
        void close() {
            if (subscribers.remove(this)) {
                sender.shutdownNow();
                emitter.complete();
            }
        }
    }
}
