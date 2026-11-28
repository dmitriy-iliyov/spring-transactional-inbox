package io.github.inbox.orderdebezium.support;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestConstructor;

/**
 * Base of the tests that start the whole service: the shared Postgres container, one context for every
 * class extending it.
 */
@SpringBootTest
@TestConstructor(autowireMode = TestConstructor.AutowireMode.ALL)
public abstract class ApplicationIntegrationTest extends PostgresIntegrationTest {
}
