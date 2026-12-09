package com.sportradar.scoreboard.service.web.dto;

/**
 * Body of {@code GET /api/v1/teams/{team}/goals}.
 *
 * @param team  the team name as given in the request, without surrounding whitespace
 * @param goals the team's goals in its match in progress
 */
public record GoalsResponse(String team, int goals) {
}
