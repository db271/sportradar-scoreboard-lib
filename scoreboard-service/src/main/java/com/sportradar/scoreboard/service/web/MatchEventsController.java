package com.sportradar.scoreboard.service.web;

import com.sportradar.scoreboard.service.events.SseBroadcaster;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * Live score updates as Server-Sent Events, so clients don't have to poll the summary.
 */
@RestController
public class MatchEventsController {

    private final SseBroadcaster broadcaster;

    public MatchEventsController(SseBroadcaster broadcaster) {
        this.broadcaster = broadcaster;
    }

    /**
     * Opens a stream: first a {@code summary} event with the matches in progress, then a
     * {@code score-changed} event ({@code {previous, current}}) for each change.
     */
    @GetMapping(path = MatchController.BASE_PATH + "/events", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter events() {
        return broadcaster.subscribe();
    }
}
