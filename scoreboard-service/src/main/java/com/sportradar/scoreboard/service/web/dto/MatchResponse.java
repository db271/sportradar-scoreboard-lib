package com.sportradar.scoreboard.service.web.dto;

import com.sportradar.scoreboard.model.Match;

/**
 * A match in progress as returned by the API. Kept separate from {@link Match}, so the library
 * can change without changing the JSON contract.
 *
 * @param homeTeam   name of the home team, as given when the match was started
 * @param awayTeam   name of the away team, as given when the match was started
 * @param homeScore  goals of the home team
 * @param awayScore  goals of the away team
 * @param totalScore sum of both scores, the value the summary is ordered by
 */
public record MatchResponse(String homeTeam, String awayTeam, int homeScore, int awayScore,
                            long totalScore) {

    public static MatchResponse from(Match match) {
        return new MatchResponse(match.homeTeam(), match.awayTeam(), match.homeScore(),
                match.awayScore(), match.totalScore());
    }
}
