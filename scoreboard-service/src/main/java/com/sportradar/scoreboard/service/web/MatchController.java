package com.sportradar.scoreboard.service.web;

import com.sportradar.scoreboard.Scoreboard;
import com.sportradar.scoreboard.exception.MatchNotFoundException;
import com.sportradar.scoreboard.model.Match;
import com.sportradar.scoreboard.service.web.dto.MatchResponse;
import com.sportradar.scoreboard.service.web.dto.StartMatchRequest;
import com.sportradar.scoreboard.service.security.SecurityConfig;
import com.sportradar.scoreboard.service.web.dto.UpdateScoreRequest;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.net.URI;
import java.util.List;

/**
 * Matches in progress. A match is addressed by its home and away team names in the path, the
 * same key the library uses: names are compared ignoring case and surrounding whitespace, and
 * the home/away order matters. Clients must URL-encode the names.
 *
 * <p>Reads are public; changes need the API key (see {@link SecurityConfig}).
 */
@RestController
@RequestMapping(MatchController.BASE_PATH)
public class MatchController {

    static final String BASE_PATH = "/api/v1/matches";

    private final Scoreboard scoreboard;

    public MatchController(Scoreboard scoreboard) {
        this.scoreboard = scoreboard;
    }

    /** Starts a match at 0–0. Not idempotent: starting the same match again gives 409. */
    @SecurityRequirement(name = SecurityConfig.API_KEY_SCHEME)
    @PostMapping
    public ResponseEntity<MatchResponse> startMatch(@Valid @RequestBody StartMatchRequest request) {
        Match match = scoreboard.startMatch(request.homeTeam(), request.awayTeam());
        // pathSegment encodes each name as one segment, so spaces and accents are escaped.
        URI location = ServletUriComponentsBuilder.fromCurrentContextPath()
                .path(BASE_PATH)
                .pathSegment("{homeTeam}", "{awayTeam}")
                .buildAndExpand(match.homeTeam(), match.awayTeam())
                .encode()
                .toUri();
        return ResponseEntity.created(location).body(MatchResponse.from(match));
    }

    /** The summary: highest total score first; on a tie, the most recently started match first. */
    @GetMapping
    public List<MatchResponse> getSummary() {
        return scoreboard.getSummary().stream().map(MatchResponse::from).toList();
    }

    @GetMapping("/{homeTeam}/{awayTeam}")
    public MatchResponse getMatch(@PathVariable String homeTeam, @PathVariable String awayTeam) {
        return scoreboard.findMatch(homeTeam, awayTeam)
                .map(MatchResponse::from)
                .orElseThrow(() -> new MatchNotFoundException(homeTeam, awayTeam));
    }

    /** Sets the absolute score. Idempotent; a lower score is accepted as a correction. */
    @SecurityRequirement(name = SecurityConfig.API_KEY_SCHEME)
    @PutMapping("/{homeTeam}/{awayTeam}/score")
    public MatchResponse updateScore(@PathVariable String homeTeam, @PathVariable String awayTeam,
                                     @Valid @RequestBody UpdateScoreRequest request) {
        return MatchResponse.from(scoreboard.updateScore(
                homeTeam, awayTeam, request.homeScore(), request.awayScore()));
    }

    /** Finishes the match and returns its final score. Finishing it again gives 404. */
    @SecurityRequirement(name = SecurityConfig.API_KEY_SCHEME)
    @DeleteMapping("/{homeTeam}/{awayTeam}")
    public MatchResponse finishMatch(@PathVariable String homeTeam, @PathVariable String awayTeam) {
        return MatchResponse.from(scoreboard.finishMatch(homeTeam, awayTeam));
    }
}
