package com.sportradar.scoreboard.service.config;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

/**
 * Settings under {@code scoreboard.*}. They are checked at startup, so the service doesn't start
 * without an API key.
 *
 * @param apiKey the key clients must send in the {@code X-API-Key} header to change the board
 * @param sse    settings of the live event stream
 */
@Validated
@ConfigurationProperties("scoreboard")
public record ScoreboardProperties(@NotBlank String apiKey, @Valid @DefaultValue Sse sse) {

    /**
     * @param timeout       how long a stream stays open; clients such as {@code EventSource}
     *                      reconnect automatically
     * @param queueCapacity events that may wait for one slow client; a client that falls further
     *                      behind is disconnected
     */
    public record Sse(@DefaultValue("30m") Duration timeout,
                      @DefaultValue("256") @Positive int queueCapacity) {
    }

    /** Leaves out the API key, so it can't end up in logs or error messages. */
    @Override
    public String toString() {
        return "ScoreboardProperties[apiKey=***, sse=" + sse + "]";
    }
}
