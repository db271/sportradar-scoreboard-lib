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

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Runs the whole service on a real port and drives it over HTTP, the way a client would.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "scoreboard.api-key=" + ScoreboardServiceIntegrationTest.API_KEY)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
class ScoreboardServiceIntegrationTest {

    static final String API_KEY = "integration-test-key";

    @LocalServerPort
    private int port;

    private RestClient client;

    @BeforeEach
    void createClient() {
        // Don't throw on 4xx/5xx; the tests check the status themselves.
        client = RestClient.builder()
                .baseUrl("http://localhost:" + port)
                .defaultHeader("X-API-Key", API_KEY)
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
                .contains("/api/v1/matches/{homeTeam}/{awayTeam}/score", "/api/v1/teams/{team}/goals",
                        "/api/v1/matches/events", "X-API-Key");
    }

    @Test
    void streamsSummaryThenScoreChanges() throws Exception {
        startWithScore("Mexico", "Canada", 0, 1);

        HttpClient http = HttpClient.newHttpClient();
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/v1/matches/events"))
                    .header("Accept", "text/event-stream")
                    .build();
            HttpResponse<Stream<String>> response = http.send(request, HttpResponse.BodyHandlers.ofLines());
            assertThat(response.statusCode()).isEqualTo(200);
            assertThat(response.headers().firstValue("Content-Type")).hasValueSatisfying(
                    type -> assertThat(type).startsWith("text/event-stream"));

            BlockingQueue<String> lines = new LinkedBlockingQueue<>();
            Thread reader = Thread.ofVirtual().start(() -> response.body().forEach(lines::add));
            try {
                assertThat(nextEvent(lines)).containsExactly("event:summary",
                        "data: [{\"homeTeam\":\"Mexico\",\"awayTeam\":\"Canada\",\"homeScore\":0,\"awayScore\":1,\"totalScore\":1}]");

                client.put().uri("/api/v1/matches/Mexico/Canada/score")
                        .contentType(MediaType.APPLICATION_JSON)
                        .body(Map.of("homeScore", 1, "awayScore", 1))
                        .retrieve().toBodilessEntity();

                assertThat(nextEvent(lines)).containsExactly("event:score-changed",
                        "data: {\"previous\":{\"homeTeam\":\"Mexico\",\"awayTeam\":\"Canada\",\"homeScore\":0,\"awayScore\":1,\"totalScore\":1},"
                                + "\"current\":{\"homeTeam\":\"Mexico\",\"awayTeam\":\"Canada\",\"homeScore\":1,\"awayScore\":1,\"totalScore\":2}}");
            } finally {
                response.body().close();
                reader.interrupt();
            }
        } finally {
            // close() would wait for the open stream to end; shutdownNow() doesn't.
            http.shutdownNow();
        }
    }

    @Test
    void writesNeedTheApiKeyButReadsDoNot() {
        RestClient anonymous = RestClient.builder()
                .baseUrl("http://localhost:" + port)
                .defaultStatusHandler(status -> true, (request, response) -> { })
                .build();

        var write = anonymous.post().uri("/api/v1/matches")
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("homeTeam", "Spain", "awayTeam", "Brazil"))
                .retrieve().toEntity(String.class);
        assertThat(write.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(write.getHeaders().getContentType()).hasToString("application/problem+json");

        assertThat(anonymous.get().uri("/api/v1/matches").retrieve().toBodilessEntity().getStatusCode())
                .isEqualTo(HttpStatus.OK);
        assertThat(anonymous.get().uri("/actuator/health").retrieve().toBodilessEntity().getStatusCode())
                .isEqualTo(HttpStatus.OK);
        assertThat(anonymous.get().uri("/actuator/metrics").retrieve().toBodilessEntity().getStatusCode())
                .isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(client.get().uri("/actuator/metrics").retrieve().toBodilessEntity().getStatusCode())
                .isEqualTo(HttpStatus.OK);
    }

    /** Reads the lines of the next event, up to the blank line that ends it. */
    private static List<String> nextEvent(BlockingQueue<String> lines) throws InterruptedException {
        List<String> event = new ArrayList<>();
        while (true) {
            String line = lines.poll(5, TimeUnit.SECONDS);
            assertThat(line).as("next SSE line within 5 s").isNotNull();
            if (line.isEmpty()) {
                if (!event.isEmpty()) {
                    return event;
                }
            } else {
                event.add(line);
            }
        }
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
