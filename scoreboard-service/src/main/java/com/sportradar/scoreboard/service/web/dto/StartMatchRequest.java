package com.sportradar.scoreboard.service.web.dto;

import jakarta.validation.constraints.NotBlank;

/**
 * Body of {@code POST /api/v1/matches}.
 *
 * @param homeTeam name of the home team
 * @param awayTeam name of the away team
 */
public record StartMatchRequest(@NotBlank String homeTeam, @NotBlank String awayTeam) {
}
