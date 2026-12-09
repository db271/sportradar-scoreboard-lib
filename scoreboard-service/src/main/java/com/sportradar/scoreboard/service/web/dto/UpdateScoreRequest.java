package com.sportradar.scoreboard.service.web.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;

/**
 * Body of {@code PUT /api/v1/matches/{homeTeam}/{awayTeam}/score}. The scores are absolute, not
 * increments, so sending the same request twice gives the same result.
 *
 * <p>The fields are {@code Integer} so a missing score is reported as a validation error instead
 * of silently becoming 0.
 *
 * @param homeScore goals of the home team
 * @param awayScore goals of the away team
 */
public record UpdateScoreRequest(@NotNull @PositiveOrZero Integer homeScore,
                                 @NotNull @PositiveOrZero Integer awayScore) {
}
