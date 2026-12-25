package io.github.inbox.loyalty.config;

import io.github.dmitriyiliyov.oncebox.starter.EnableOncebox;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.cache.RedisCache;
import org.springframework.data.redis.cache.RedisCacheConfiguration;
import org.springframework.data.redis.cache.RedisCacheManager;
import org.springframework.data.redis.cache.RedisCacheWriter;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.serializer.RedisSerializationContext.SerializationPair;
import org.springframework.data.redis.serializer.RedisSerializer;

import java.time.Duration;

/**
 * Switches the inbox on. Kept off the application class so that test slices, which do not load configuration
 * classes, do not start it.
 */
@Configuration(proxyBeanMethods = false)
@EnableOncebox
public class OnceboxConfiguration {

    @Bean
    @ConditionalOnProperty(prefix = "oncebox.inbox", name = {"enabled", "cache.enabled"}, havingValue = "true")
    public RedisCacheManager inboxCacheManager(
            RedisConnectionFactory connections,
            @Value("${oncebox.inbox.cache.cache-name}") String cacheName,
            @Value("${oncebox.inbox.clean-up.ttl}") Duration ttl) {
        RedisCacheConfiguration config = RedisCacheConfiguration.defaultCacheConfig()
                .entryTtl(ttl)
                .serializeValuesWith(SerializationPair.fromSerializer(RedisSerializer.string()));
        RedisCacheWriter writer = RedisCacheWriter.nonLockingRedisCacheWriter(connections);
        return new RedisCacheManager(writer, config, false, cacheName) {
            @Override
            protected RedisCache createRedisCache(String name, RedisCacheConfiguration configuration) {
                return new InboxRedisCache(name, writer, configuration);
            }
        };
    }
}
