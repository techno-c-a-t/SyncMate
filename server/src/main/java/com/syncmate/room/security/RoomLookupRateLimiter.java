package com.syncmate.room.security;

import com.syncmate.room.exception.RateLimitExceededException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.concurrent.ConcurrentHashMap;

@Component
public class RoomLookupRateLimiter {

    private static final Logger log = LoggerFactory.getLogger(RoomLookupRateLimiter.class);

    private final boolean enabled;
    private final int publicPerSecond;
    private final int privatePerMinute;
    private final int maxMissesPerMinute;
    private final long blockMillis;

    private final ConcurrentHashMap<String, Deque<Long>> publicHits = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Deque<Long>> privateHits = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Deque<Long>> missHits = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Long> blockedUntil = new ConcurrentHashMap<>();

    public RoomLookupRateLimiter(
            @Value("${syncmate.ratelimit.enabled:true}") boolean enabled,
            @Value("${syncmate.ratelimit.public-per-second:20}") int publicPerSecond,
            @Value("${syncmate.ratelimit.private-per-minute:10}") int privatePerMinute,
            @Value("${syncmate.ratelimit.max-misses-per-minute:5}") int maxMissesPerMinute,
            @Value("${syncmate.ratelimit.block-seconds:60}") long blockSeconds
    ) {
        this.enabled = enabled;
        this.publicPerSecond = publicPerSecond;
        this.privatePerMinute = privatePerMinute;
        this.maxMissesPerMinute = maxMissesPerMinute;
        this.blockMillis = blockSeconds * 1000L;
    }

    public void checkPublicBrowse(String key) {
        if (!enabled) {
            return;
        }
        long now = System.currentTimeMillis();
        checkBlocked(key, now);
        if (!recordAndCheck(publicHits, key, now, 1000L, publicPerSecond)) {
            log.warn("Public browse rate limit exceeded for key={}", key);
            throw new RateLimitExceededException("Слишком много запросов к открытым комнатам. Подождите секунду.", 1L);
        }
    }

    public void checkBeforeCodeLookup(String key, String inviteCode) {
        if (!enabled) {
            return;
        }
        long now = System.currentTimeMillis();
        checkBlocked(key, now);

        if (inviteCode != null && inviteCode.toUpperCase().startsWith("PUB-")) {
            if (!recordAndCheck(publicHits, key, now, 1000L, publicPerSecond)) {
                log.warn("Public code lookup rate limit exceeded for key={}", key);
                throw new RateLimitExceededException("Слишком частые запросы описаний открытых комнат.", 1L);
            }
        } else {
            if (!recordAndCheck(privateHits, key, now, 60_000L, privatePerMinute)) {
                log.warn("Private code lookup rate limit exceeded for key={}", key);
                throw new RateLimitExceededException("Слишком много попыток поиска закрытой комнаты. Попробуйте позже.", 15L);
            }
        }
    }

    public void recordMiss(String key) {
        if (!enabled) {
            return;
        }
        long now = System.currentTimeMillis();
        Deque<Long> deque = missHits.computeIfAbsent(key, k -> new ArrayDeque<>());
        synchronized (deque) {
            prune(deque, now, 60_000L);
            deque.addLast(now);
            if (deque.size() >= maxMissesPerMinute) {
                blockedUntil.put(key, now + blockMillis);
                deque.clear();
                log.warn("Key={} temporarily blocked for {} ms due to {} room lookup misses",
                        key, blockMillis, maxMissesPerMinute);
            }
        }
    }

    private void checkBlocked(String key, long now) {
        Long until = blockedUntil.get(key);
        if (until != null) {
            if (until > now) {
                long retryAfter = Math.max(1L, (until - now + 999L) / 1000L);
                throw new RateLimitExceededException(
                        "Слишком много неудачных попыток ввода кода комнаты. Повторите через " + retryAfter + " сек.",
                        retryAfter
                );
            }
            blockedUntil.remove(key, until);
        }
    }

    private boolean recordAndCheck(
            ConcurrentHashMap<String, Deque<Long>> map,
            String key,
            long now,
            long windowMillis,
            int limit
    ) {
        Deque<Long> deque = map.computeIfAbsent(key, k -> new ArrayDeque<>());
        synchronized (deque) {
            prune(deque, now, windowMillis);
            if (deque.size() >= limit) {
                return false;
            }
            deque.addLast(now);
            return true;
        }
    }

    private static void prune(Deque<Long> deque, long now, long windowMillis) {
        long cutoff = now - windowMillis;
        while (!deque.isEmpty() && deque.peekFirst() <= cutoff) {
            deque.pollFirst();
        }
    }
}
