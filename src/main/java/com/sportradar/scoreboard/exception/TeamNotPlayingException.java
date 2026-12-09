package com.sportradar.scoreboard.exception;

import java.io.Serial;

/**
 * Thrown when an operation refers to a team that isn't playing in any match in progress: it
 * hasn't started a match, or its match has already finished.
 */
public class TeamNotPlayingException extends ScoreboardException {

    @Serial
    private static final long serialVersionUID = 1L;

    private final String team;

    public TeamNotPlayingException(String team) {
        super("Team '" + team + "' is not playing in any match in progress");
        this.team = team;
    }

    /** Returns the team name as given by the caller, without surrounding whitespace. */
    public String getTeam() {
        return team;
    }
}
