package com.sportradar.scoreboard.service.config;

import com.sportradar.scoreboard.Scoreboard;
import com.sportradar.scoreboard.repository.InMemoryMatchRepository;
import com.sportradar.scoreboard.repository.MatchRepository;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Creates the single {@link Scoreboard} the service works with.
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(ScoreboardProperties.class)
public class ScoreboardConfig {

    /** Matches are kept in memory, so they are lost when the service restarts. */
    @Bean
    MatchRepository matchRepository() {
        return new InMemoryMatchRepository();
    }

    @Bean
    Scoreboard scoreboard(MatchRepository matchRepository) {
        return new Scoreboard(matchRepository);
    }
}
