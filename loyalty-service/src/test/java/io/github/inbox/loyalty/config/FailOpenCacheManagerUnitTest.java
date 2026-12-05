package io.github.inbox.loyalty.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.cache.support.SimpleValueWrapper;

import java.util.List;
import java.util.concurrent.Callable;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class FailOpenCacheManagerUnitTest {

    @Test
    @DisplayName("UT getCache() when delegate returns null should return null and delegate cache names")
    void getCache_whenDelegateReturnsNull_shouldReturnNull() {
        // given
        CacheManager delegate = mock(CacheManager.class);
        when(delegate.getCache("missing")).thenReturn(null);
        when(delegate.getCacheNames()).thenReturn(List.of("loyalty-service:oncebox:inbox"));
        FailOpenCacheManager manager = new FailOpenCacheManager(delegate);

        // when / then
        assertThat(manager.getCache("missing")).isNull();
        assertThat(manager.getCacheNames()).containsExactly("loyalty-service:oncebox:inbox");
    }

    @Test
    @DisplayName("UT FailOpenCache when backing cache succeeds should delegate all operations")
    void cache_whenBackingCacheSucceeds_shouldDelegateOperations() {
        // given
        Cache delegate = mock(Cache.class);
        CacheManager managerDelegate = mock(CacheManager.class);
        when(managerDelegate.getCache("inbox")).thenReturn(delegate);
        when(delegate.getName()).thenReturn("inbox");
        Object nativeCache = new Object();
        when(delegate.getNativeCache()).thenReturn(nativeCache);
        Cache.ValueWrapper wrapper = new SimpleValueWrapper("");
        when(delegate.get("k1")).thenReturn(wrapper);
        when(delegate.get("k1", String.class)).thenReturn("");
        Callable<String> loader = () -> "v";
        when(delegate.get("k1", loader)).thenReturn("v");

        Cache cache = new FailOpenCacheManager(managerDelegate).getCache("inbox");

        // when / then
        assertThat(cache).isNotNull();
        assertThat(cache.getName()).isEqualTo("inbox");
        assertThat(cache.getNativeCache()).isSameAs(nativeCache);
        assertThat(cache.get("k1")).isSameAs(wrapper);
        assertThat(cache.get("k1", String.class)).isEmpty();
        assertThat(cache.get("k1", loader)).isEqualTo("v");

        cache.put("k1", "");
        cache.evict("k1");
        cache.clear();

        verify(delegate).put("k1", "");
        verify(delegate).evict("k1");
        verify(delegate).clear();
    }

    @Test
    @DisplayName("UT FailOpenCache when backing cache throws should return null on get and swallow write errors")
    void cache_whenBackingCacheThrows_shouldFailOpen() {
        // given
        Cache delegate = mock(Cache.class);
        when(delegate.getName()).thenReturn("inbox");
        when(delegate.get("k1")).thenThrow(new IllegalStateException("redis down"));
        when(delegate.get("k1", String.class)).thenThrow(new IllegalStateException("redis down"));
        doThrow(new IllegalStateException("redis down")).when(delegate).put("k1", "");
        doThrow(new IllegalStateException("redis down")).when(delegate).evict("k1");
        doThrow(new IllegalStateException("redis down")).when(delegate).clear();

        Cache cache = new FailOpenCacheManager.FailOpenCache(delegate);

        // when / then
        assertThat(cache.get("k1")).isNull();
        assertThat(cache.get("k1", String.class)).isNull();
        cache.put("k1", "");
        cache.evict("k1");
        cache.clear();
    }
}
