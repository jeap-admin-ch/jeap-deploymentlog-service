package ch.admin.bit.jeap.deploymentlog.web.api.docs;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * Keeps the serialized systems and Jira projects indexes, with their entity tags, for a short time per instance.
 * <p>
 * To list the entity tag of every resource, these indexes compute every resource; without the cache, each poll would
 * pay that, even one answered {@code 304}. While an index is cached, its entries may lag behind the resources they list
 * by up to {@code jeap.deploymentlog.docs-api.index-cache-ttl}: a consumer then reads a resource once more, the next
 * poll lists its current tag. Each index is computed by one request at a time; the others wait for it.
 */
@Component
class DocsApiIndexCache {

    private final DocsApiEtagSupport etagSupport;
    private final Duration timeToLive;
    private final Map<String, Entry> entries = new ConcurrentHashMap<>();
    private final Map<String, Object> locks = new ConcurrentHashMap<>();

    DocsApiIndexCache(DocsApiEtagSupport etagSupport,
                      @Value("${jeap.deploymentlog.docs-api.index-cache-ttl:PT1M}") Duration timeToLive) {
        this.etagSupport = etagSupport;
        this.timeToLive = timeToLive;
    }

    DocsApiEtagSupport.Serialized get(String index, Supplier<?> compute) {
        if (timeToLive.isZero()) {
            return etagSupport.serialized(compute.get());
        }
        Entry entry = entries.get(index);
        if (entry != null && entry.isFresh(timeToLive)) {
            return entry.serialized();
        }
        synchronized (locks.computeIfAbsent(index, ignored -> new Object())) {
            entry = entries.get(index);
            if (entry == null || !entry.isFresh(timeToLive)) {
                entry = new Entry(etagSupport.serialized(compute.get()), Instant.now());
                entries.put(index, entry);
            }
            return entry.serialized();
        }
    }

    private record Entry(DocsApiEtagSupport.Serialized serialized, Instant computedAt) {
        boolean isFresh(Duration timeToLive) {
            return computedAt.plus(timeToLive).isAfter(Instant.now());
        }
    }
}
