package io.github.inbox.loyalty.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.lang.Nullable;

import java.util.Collection;
import java.util.Objects;
import java.util.concurrent.Callable;

/**
 * Wraps a {@link CacheManager} so that runtime failures from the backing store (for example, Redis being
 * unreachable) are logged and treated as cache misses instead of aborting inbox consumption.
 */
final class FailOpenCacheManager implements CacheManager {

    private final CacheManager delegate;

    FailOpenCacheManager(CacheManager delegate) {
        this.delegate = Objects.requireNonNull(delegate, "delegate cannot be null");
    }

    @Override
    @Nullable
    public Cache getCache(String name) {
        Cache cache = delegate.getCache(name);
        return cache != null ? new FailOpenCache(cache) : null;
    }

    @Override
    public Collection<String> getCacheNames() {
        return delegate.getCacheNames();
    }

    static final class FailOpenCache implements Cache {

        private static final Logger log = LoggerFactory.getLogger(FailOpenCache.class);

        private final Cache delegate;

        FailOpenCache(Cache delegate) {
            this.delegate = Objects.requireNonNull(delegate, "delegate cannot be null");
        }

        @Override
        public String getName() {
            return delegate.getName();
        }

        @Override
        public Object getNativeCache() {
            return delegate.getNativeCache();
        }

        @Override
        @Nullable
        public ValueWrapper get(Object key) {
            try {
                return delegate.get(key);
            } catch (RuntimeException e) {
                log.warn("Inbox cache '{}' get failed, falling back to database: {}", delegate.getName(), e.getMessage());
                return null;
            }
        }

        @Override
        @Nullable
        public <T> T get(Object key, @Nullable Class<T> type) {
            try {
                return delegate.get(key, type);
            } catch (RuntimeException e) {
                log.warn("Inbox cache '{}' get failed, falling back to database: {}", delegate.getName(), e.getMessage());
                return null;
            }
        }

        @Override
        @Nullable
        public <T> T get(Object key, Callable<T> valueLoader) {
            return delegate.get(key, valueLoader);
        }

        @Override
        public void put(Object key, @Nullable Object value) {
            try {
                delegate.put(key, value);
            } catch (RuntimeException e) {
                log.warn("Inbox cache '{}' put failed, continuing without caching: {}", delegate.getName(), e.getMessage());
            }
        }

        @Override
        public void evict(Object key) {
            try {
                delegate.evict(key);
            } catch (RuntimeException e) {
                log.warn("Inbox cache '{}' evict failed: {}", delegate.getName(), e.getMessage());
            }
        }

        @Override
        public void clear() {
            try {
                delegate.clear();
            } catch (RuntimeException e) {
                log.warn("Inbox cache '{}' clear failed: {}", delegate.getName(), e.getMessage());
            }
        }
    }
}
