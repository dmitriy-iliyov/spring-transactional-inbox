package io.github.inbox.loyalty.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.cache.RedisCache;
import org.springframework.data.redis.cache.RedisCacheConfiguration;
import org.springframework.data.redis.cache.RedisCacheWriter;

/**
 * Oncebox calls the cache directly. A read failure falls through to the transactional inbox,
 * and a write failure must not fail a delivery that has already committed.
 */
final class InboxRedisCache extends RedisCache {

    private static final Logger log = LoggerFactory.getLogger(InboxRedisCache.class);

    InboxRedisCache(String name, RedisCacheWriter writer, RedisCacheConfiguration configuration) {
        super(name, writer, configuration);
    }

    @Override
    protected Object lookup(Object key) {
        try {
            return super.lookup(key);
        } catch (DataAccessException e) {
            log.warn("Inbox cache read failed, checking PostgreSQL: {}", e.toString());
            return null;
        }
    }

    @Override
    public void put(Object key, Object value) {
        try {
            super.put(key, value);
        } catch (DataAccessException e) {
            log.warn("Inbox cache write failed after commit: {}", e.toString());
        }
    }
}
