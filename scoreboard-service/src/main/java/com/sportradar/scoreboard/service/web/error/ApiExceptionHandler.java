package com.sportradar.scoreboard.service.web.error;

import com.sportradar.scoreboard.exception.MatchNotFoundException;
import com.sportradar.scoreboard.exception.TeamAlreadyPlayingException;
import com.sportradar.scoreboard.exception.TeamNotPlayingException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/**
 * Maps exceptions to RFC 9457 problem details. Spring MVC's own errors (malformed JSON, failed
 * validation, unknown paths) are handled by {@link ResponseEntityExceptionHandler}; the
 * library's exceptions are mapped here.
 */
@RestControllerAdvice
public class ApiExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger LOG = LoggerFactory.getLogger(ApiExceptionHandler.class);

    /** The library throws it for invalid arguments: blank names, a team playing itself, negative scores. */
    @ExceptionHandler
    ProblemDetail handleIllegalArgument(IllegalArgumentException e) {
        return problem(HttpStatus.BAD_REQUEST, "Invalid request", e.getMessage());
    }

    @ExceptionHandler
    ProblemDetail handleMatchNotFound(MatchNotFoundException e) {
        return problem(HttpStatus.NOT_FOUND, "Match not found", e.getMessage());
    }

    @ExceptionHandler
    ProblemDetail handleTeamNotPlaying(TeamNotPlayingException e) {
        ProblemDetail problem = problem(HttpStatus.NOT_FOUND, "Team not playing", e.getMessage());
        problem.setProperty("team", e.getTeam());
        return problem;
    }

    @ExceptionHandler
    ProblemDetail handleTeamAlreadyPlaying(TeamAlreadyPlayingException e) {
        ProblemDetail problem = problem(HttpStatus.CONFLICT, "Team already playing", e.getMessage());
        problem.setProperty("team", e.getTeam());
        return problem;
    }

    /** Anything unexpected: logged in full, but the client only gets a generic message. */
    @ExceptionHandler
    ProblemDetail handleUnexpected(Exception e) {
        LOG.error("Unexpected error", e);
        return problem(HttpStatus.INTERNAL_SERVER_ERROR, "Internal error", "An unexpected error occurred");
    }

    private static ProblemDetail problem(HttpStatus status, String title, String detail) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setTitle(title);
        return problem;
    }
}
