package io.github.inbox.loyalty.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.cache.CacheManager;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.cache.RedisCacheConfiguration;
import org.springframework.data.redis.cache.RedisCacheManager;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.serializer.RedisSerializationContext;
import org.springframework.data.redis.serializer.StringRedisSerializer;

import java.time.Duration;

/**
 * Configures the Redis cache used by oncebox's inbox decorator to answer known event ids without hitting PostgreSQL.
 * <p>
 * The entry TTL defaults to 7 days — strictly shorter than {@code oncebox.inbox.clean-up.ttl} (14 days) — and the
 * cache manager fails open so a Redis outage falls back to the database instead of stalling consumption.
 */
@Configuration(proxyBeanMethods = false)
public class InboxCacheConfiguration {

    @Bean
    public CacheManager cacheManager(
            RedisConnectionFactory connectionFactory,
            @Value("${oncebox.inbox.cache.cache-name:loyalty-service:oncebox:inbox}") String cacheName,
            @Value("${loyalty.inbox.cache.ttl:7d}") Duration entryTtl) {
        RedisCacheConfiguration cacheConfiguration = RedisCacheConfiguration.defaultCacheConfig()
                .entryTtl(entryTtl)
                .disableCachingNullValues()
                .serializeKeysWith(RedisSerializationContext.SerializationPair.fromSerializer(
                        StringRedisSerializer.UTF_8))
                .serializeValuesWith(RedisSerializationContext.SerializationPair.fromSerializer(
                        StringRedisSerializer.UTF_8));

        RedisCacheManager redisCacheManager = RedisCacheManager.builder(connectionFactory)
                .withCacheConfiguration(cacheName, cacheConfiguration)
                .build();
        return new FailOpenCacheManager(redisCacheManager);
    }
}
