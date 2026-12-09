package com.sportradar.scoreboard.service;

import com.sportradar.scoreboard.service.web.dto.MatchResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.web.client.RestClient;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Runs the whole service on a real port and drives it over HTTP, the way a client would.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@DirtiesContext
class ScoreboardServiceIntegrationTest {

    @LocalServerPort
    private int port;

    private RestClient client;

    @BeforeEach
    void createClient() {
        // Don't throw on 4xx/5xx; the tests check the status themselves.
        client = RestClient.builder()
                .baseUrl("http://localhost:" + port)
                .defaultStatusHandler(status -> true, (request, response) -> { })
                .build();
    }

    @Test
    void exampleScenarioFromTheTask() {
        startWithScore("Mexico", "Canada", 0, 5);
        startWithScore("Spain", "Brazil", 10, 2);
        startWithScore("Germany", "France", 2, 2);
        startWithScore("Uruguay", "Italy", 6, 6);
        startWithScore("Argentina", "Australia", 3, 1);

        List<MatchResponse> summary = client.get().uri("/api/v1/matches")
                .retrieve()
                .body(new ParameterizedTypeReference<>() { });

        assertThat(summary)
                .extracting(m -> m.homeTeam() + " " + m.homeScore() + " – " + m.awayTeam() + " " + m.awayScore())
                .containsExactly(
                        "Uruguay 6 – Italy 6",
                        "Spain 10 – Brazil 2",
                        "Mexico 0 – Canada 5",
                        "Argentina 3 – Australia 1",
                        "Germany 2 – France 2");
    }

    @Test
    void handlesTeamNamesWithSpacesAndAccentsInThePath() {
        var created = client.post().uri("/api/v1/matches")
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("homeTeam", "Côte d'Ivoire", "awayTeam", "South Korea"))
                .retrieve()
                .toEntity(MatchResponse.class);
        assertThat(created.getStatusCode()).isEqualTo(HttpStatus.CREATED);

        // Follow the Location header exactly as a client would.
        var fetched = client.get().uri(created.getHeaders().getLocation())
                .retrieve()
                .toEntity(MatchResponse.class);

        assertThat(fetched.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(fetched.getBody()).isEqualTo(new MatchResponse("Côte d'Ivoire", "South Korea", 0, 0, 0));
    }

    @Test
    void reportsHealthAndPublishesOpenApi() {
        assertThat(client.get().uri("/actuator/health").retrieve().body(String.class)).contains("\"UP\"");
        assertThat(client.get().uri("/v3/api-docs").retrieve().body(String.class))
                .contains("/api/v1/matches/{homeTeam}/{awayTeam}/score", "/api/v1/teams/{team}/goals");
    }

    private void startWithScore(String homeTeam, String awayTeam, int homeScore, int awayScore) {
        var started = client.post().uri("/api/v1/matches")
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("homeTeam", homeTeam, "awayTeam", awayTeam))
                .retrieve().toBodilessEntity();
        assertThat(started.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        var updated = client.put().uri("/api/v1/matches/{home}/{away}/score", homeTeam, awayTeam)
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("homeScore", homeScore, "awayScore", awayScore))
                .retrieve().toBodilessEntity();
        assertThat(updated.getStatusCode()).isEqualTo(HttpStatus.OK);
    }
}
