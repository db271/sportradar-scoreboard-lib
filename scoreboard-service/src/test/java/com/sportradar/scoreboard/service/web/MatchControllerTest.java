package com.sportradar.scoreboard.service.web;

import com.sportradar.scoreboard.Scoreboard;
import com.sportradar.scoreboard.model.Match;
import com.sportradar.scoreboard.service.config.ScoreboardConfig;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * HTTP contract of the API: status codes, bodies and the error mapping. Uses the real
 * {@link Scoreboard}, so these tests also check that the library's rules reach the client.
 */
@WebMvcTest({MatchController.class, TeamController.class})
@Import(ScoreboardConfig.class)
class MatchControllerTest {

    private static final String PROBLEM_JSON = "application/problem+json";

    @Autowired
    private MockMvcTester mvc;

    @Autowired
    private Scoreboard scoreboard;

    /** The scoreboard bean is shared by the cached Spring context, so each test empties it. */
    @AfterEach
    void finishAllMatches() {
        for (Match match : scoreboard.getSummary()) {
            scoreboard.finishMatch(match.homeTeam(), match.awayTeam());
        }
    }

    @Nested
    class StartMatch {

        @Test
        void returnsCreatedMatchAtZeroZeroWithLocation() {
            assertThat(start("Mexico", "Canada"))
                    .hasStatus(HttpStatus.CREATED)
                    .hasHeader("Location", "http://localhost/api/v1/matches/Mexico/Canada")
                    .bodyJson().isLenientlyEqualTo("""
                            {"homeTeam":"Mexico","awayTeam":"Canada","homeScore":0,"awayScore":0,"totalScore":0}
                            """);
        }

        @Test
        void encodesTeamNamesInLocation() {
            assertThat(start("Côte d'Ivoire", "South Korea"))
                    .hasStatus(HttpStatus.CREATED)
                    .hasHeader("Location",
                            "http://localhost/api/v1/matches/C%C3%B4te%20d'Ivoire/South%20Korea");
        }

        @Test
        void rejectsTeamAlreadyPlayingWithConflict() {
            start("Mexico", "Canada");

            assertThat(start("Spain", "mexico"))
                    .hasStatus(HttpStatus.CONFLICT)
                    .hasContentType(PROBLEM_JSON)
                    .bodyJson().isLenientlyEqualTo("""
                            {"status":409,"title":"Team already playing","team":"mexico"}
                            """);
        }

        @Test
        void rejectsBlankTeamName() {
            assertThat(start(" ", "Canada"))
                    .hasStatus(HttpStatus.BAD_REQUEST)
                    .hasContentType(PROBLEM_JSON);
        }

        @Test
        void rejectsTeamPlayingItself() {
            assertThat(start("Spain", " spain "))
                    .hasStatus(HttpStatus.BAD_REQUEST)
                    .hasContentType(PROBLEM_JSON)
                    .bodyJson().extractingPath("$.detail").asString().contains("cannot play against itself");
        }

        @Test
        void rejectsMalformedJson() {
            assertThat(mvc.post().uri("/api/v1/matches").contentType(MediaType.APPLICATION_JSON).content("{"))
                    .hasStatus(HttpStatus.BAD_REQUEST)
                    .hasContentType(PROBLEM_JSON);
        }
    }

    @Nested
    class GetSummary {

        @Test
        void isEmptyWithoutMatches() {
            assertThat(mvc.get().uri("/api/v1/matches")).hasStatusOk().bodyJson().isEqualTo("[]");
        }

        @Test
        void ordersByTotalScoreThenMostRecentlyStarted() {
            start("Mexico", "Canada");
            start("Spain", "Brazil");
            start("Germany", "France");
            score("Spain", "Brazil", 1, 1);
            score("Mexico", "Canada", 2, 0);

            assertThat(mvc.get().uri("/api/v1/matches"))
                    .hasStatusOk()
                    .bodyJson().extractingPath("$[*].homeTeam").asArray()
                    .containsExactly("Spain", "Mexico", "Germany");
        }
    }

    @Nested
    class GetMatch {

        @Test
        void returnsMatchIgnoringCase() {
            start("Spain", "Brazil");
            score("Spain", "Brazil", 3, 1);

            assertThat(mvc.get().uri("/api/v1/matches/{home}/{away}", "SPAIN", "brazil"))
                    .hasStatusOk()
                    .bodyJson().isLenientlyEqualTo("""
                            {"homeTeam":"Spain","awayTeam":"Brazil","homeScore":3,"awayScore":1,"totalScore":4}
                            """);
        }

        @Test
        void returnsNotFoundWhenHomeAndAwayAreSwapped() {
            start("Spain", "Brazil");

            assertThat(mvc.get().uri("/api/v1/matches/{home}/{away}", "Brazil", "Spain"))
                    .hasStatus(HttpStatus.NOT_FOUND)
                    .hasContentType(PROBLEM_JSON);
        }
    }

    @Nested
    class UpdateScore {

        @Test
        void setsAbsoluteScore() {
            start("Spain", "Brazil");

            assertThat(score("Spain", "Brazil", 10, 2))
                    .hasStatusOk()
                    .bodyJson().isLenientlyEqualTo("""
                            {"homeScore":10,"awayScore":2,"totalScore":12}
                            """);
        }

        @Test
        void isIdempotent() {
            start("Spain", "Brazil");
            score("Spain", "Brazil", 1, 0);

            assertThat(score("Spain", "Brazil", 1, 0))
                    .hasStatusOk()
                    .bodyJson().isLenientlyEqualTo("""
                            {"homeScore":1,"awayScore":0}
                            """);
        }

        @Test
        void rejectsUnknownMatchWithNotFound() {
            assertThat(score("Spain", "Brazil", 1, 0))
                    .hasStatus(HttpStatus.NOT_FOUND)
                    .hasContentType(PROBLEM_JSON)
                    .bodyJson().isLenientlyEqualTo("""
                            {"status":404,"title":"Match not found"}
                            """);
        }

        @Test
        void rejectsNegativeScore() {
            start("Spain", "Brazil");

            assertThat(score("Spain", "Brazil", -1, 0))
                    .hasStatus(HttpStatus.BAD_REQUEST)
                    .hasContentType(PROBLEM_JSON);
        }

        @Test
        void rejectsMissingScore() {
            start("Spain", "Brazil");

            assertThat(mvc.put().uri("/api/v1/matches/Spain/Brazil/score")
                    .contentType(MediaType.APPLICATION_JSON).content("{\"homeScore\":1}"))
                    .hasStatus(HttpStatus.BAD_REQUEST)
                    .hasContentType(PROBLEM_JSON);
        }
    }

    @Nested
    class FinishMatch {

        @Test
        void returnsFinalScoreAndRemovesMatch() {
            start("Spain", "Brazil");
            score("Spain", "Brazil", 2, 1);

            assertThat(finish("Spain", "Brazil"))
                    .hasStatusOk()
                    .bodyJson().isLenientlyEqualTo("""
                            {"homeTeam":"Spain","awayTeam":"Brazil","homeScore":2,"awayScore":1}
                            """);
            assertThat(mvc.get().uri("/api/v1/matches")).bodyJson().isEqualTo("[]");
        }

        @Test
        void returnsNotFoundWhenFinishedTwice() {
            start("Spain", "Brazil");
            finish("Spain", "Brazil");

            assertThat(finish("Spain", "Brazil")).hasStatus(HttpStatus.NOT_FOUND);
        }
    }

    @Nested
    class GetGoals {

        @Test
        void returnsGoalsOfAwayTeam() {
            start("Spain", "Brazil");
            score("Spain", "Brazil", 10, 2);

            assertThat(mvc.get().uri("/api/v1/teams/{team}/goals", "brazil"))
                    .hasStatusOk()
                    .bodyJson().isEqualTo("""
                            {"team":"brazil","goals":2}
                            """);
        }

        @Test
        void returnsNotFoundForTeamNotPlaying() {
            assertThat(mvc.get().uri("/api/v1/teams/{team}/goals", "Mexico"))
                    .hasStatus(HttpStatus.NOT_FOUND)
                    .hasContentType(PROBLEM_JSON)
                    .bodyJson().isLenientlyEqualTo("""
                            {"status":404,"title":"Team not playing","team":"Mexico"}
                            """);
        }
    }

    private MvcTestResult start(String homeTeam, String awayTeam) {
        return mvc.post().uri("/api/v1/matches")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"homeTeam\":\"%s\",\"awayTeam\":\"%s\"}".formatted(homeTeam, awayTeam))
                .exchange();
    }

    private MvcTestResult score(String homeTeam, String awayTeam, int homeScore, int awayScore) {
        return mvc.put().uri("/api/v1/matches/{home}/{away}/score", homeTeam, awayTeam)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"homeScore\":%d,\"awayScore\":%d}".formatted(homeScore, awayScore))
                .exchange();
    }

    private MvcTestResult finish(String homeTeam, String awayTeam) {
        return mvc.delete().uri("/api/v1/matches/{home}/{away}", homeTeam, awayTeam).exchange();
    }
}
