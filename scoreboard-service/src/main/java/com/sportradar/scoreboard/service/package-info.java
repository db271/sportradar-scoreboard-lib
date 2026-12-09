/**
 * REST service that exposes the {@link com.sportradar.scoreboard.Scoreboard} library over HTTP.
 *
 * <p>The service is a thin adapter: all scoreboard rules live in the library. The service runs as
 * a single instance, because the scoreboard's lock only protects one JVM.
 */
package com.sportradar.scoreboard.service;
