package com.sportradar.scoreboard.service.events;

import com.sportradar.scoreboard.service.web.dto.MatchResponse;

/**
 * Data of a {@code score-changed} event.
 *
 * @param previous the match before the update
 * @param current  the match after the update
 */
public record ScoreChangedEvent(MatchResponse previous, MatchResponse current) {
}
