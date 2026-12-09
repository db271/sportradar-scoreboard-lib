package com.sportradar.scoreboard.service.web;

import com.sportradar.scoreboard.Scoreboard;
import com.sportradar.scoreboard.service.web.dto.GoalsResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Lookups by team.
 */
@RestController
@RequestMapping("/api/v1/teams")
public class TeamController {

    private final Scoreboard scoreboard;

    public TeamController(Scoreboard scoreboard) {
        this.scoreboard = scoreboard;
    }

    /** Goals of the team in its match in progress, home or away. */
    @GetMapping("/{team}/goals")
    public GoalsResponse getGoals(@PathVariable String team) {
        return new GoalsResponse(team.strip(), scoreboard.getGoals(team));
    }
}
