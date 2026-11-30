package io.github.inbox.loyaltyvt.support;

import org.awaitility.Awaitility;
import org.awaitility.core.ConditionFactory;

import java.time.Duration;

/**
 * The waits of this module's tests, with their timeouts defined once.
 */
public final class Await {

    private static final Duration AT_MOST = Duration.ofSeconds(30);
    private static final Duration POLL_INTERVAL = Duration.ofMillis(200);

    private Await() {
    }

    public static ConditionFactory awaitAtMost() {
        return Awaitility.await().atMost(AT_MOST).pollInterval(POLL_INTERVAL);
    }

    /**
     * A wait that also bounds how long the effect may take - for an effect that must not be delayed by retries.
     */
    public static ConditionFactory awaitWithin(Duration limit) {
        return Awaitility.await().atMost(limit).pollInterval(POLL_INTERVAL);
    }
}
