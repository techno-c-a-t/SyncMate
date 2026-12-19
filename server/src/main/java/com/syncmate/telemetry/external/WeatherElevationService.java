package com.syncmate.telemetry.external;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

@Service
public class WeatherElevationService {

    private static final Logger log = LoggerFactory.getLogger(WeatherElevationService.class);
    private static final long WEATHER_CACHE_TTL_MS = 15 * 60 * 1000L;
    private static final long NEGATIVE_CACHE_TTL_MS = 60_000L;
    private static final long CIRCUIT_OPEN_MS = 30_000L;

    public record WeatherInfo(float tempC, float windMps, int weatherCode, String summary, long fetchedAtMs) {}

    private final boolean enabled;
    private final Duration timeout;
    private final HttpClient httpClient;
    private final ObjectMapper objectMapper;

    private final ConcurrentHashMap<String, Double> elevationCache = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, WeatherInfo> weatherCache = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Long> failedElevationCache = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Long> failedWeatherCache = new ConcurrentHashMap<>();
    private final java.util.concurrent.atomic.AtomicInteger consecutiveFailures = new java.util.concurrent.atomic.AtomicInteger(0);
    private volatile long circuitOpenUntilMs = 0L;

    public WeatherElevationService(
            @Value("${syncmate.external.open-meteo.enabled:true}") boolean enabled,
            @Value("${syncmate.external.open-meteo.timeout-ms:1500}") long timeoutMs,
            ObjectMapper objectMapper
    ) {
        this.enabled = enabled;
        this.timeout = Duration.ofMillis(Math.max(300L, timeoutMs));
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(this.timeout)
                .build();
        this.objectMapper = objectMapper;
    }

    public Optional<Double> getElevationMeters(double lat, double lon) {
        if (!enabled || !Double.isFinite(lat) || !Double.isFinite(lon)) {
            return Optional.empty();
        }
        // ~50m grid cache key
        String key = String.format(Locale.US, "%.4f,%.4f",
                Math.round(lat * 2000.0) / 2000.0,
                Math.round(lon * 2000.0) / 2000.0);
        Double cached = elevationCache.get(key);
        if (cached != null) {
            return Optional.of(cached);
        }
        long now = System.currentTimeMillis();
        if (now < circuitOpenUntilMs) {
            return Optional.empty();
        }
        Long failedAt = failedElevationCache.get(key);
        if (failedAt != null && (now - failedAt) < NEGATIVE_CACHE_TTL_MS) {
            return Optional.empty();
        }

        try {
            String url = String.format(Locale.US,
                    "https://api.open-meteo.com/v1/elevation?latitude=%.5f&longitude=%.5f", lat, lon);
            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .timeout(timeout)
                    .GET()
                    .build();
            HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
            if (resp.statusCode() == 200 && resp.body() != null) {
                JsonNode root = objectMapper.readTree(resp.body());
                JsonNode arr = root.get("elevation");
                if (arr != null && arr.isArray() && !arr.isEmpty() && arr.get(0).isNumber()) {
                    double elev = arr.get(0).asDouble();
                    consecutiveFailures.set(0);
                    if (elevationCache.size() > 50_000) {
                        elevationCache.clear();
                    }
                    elevationCache.put(key, elev);
                    return Optional.of(elev);
                }
            }
            recordFailure(failedElevationCache, key, now);
        } catch (Exception ex) {
            recordFailure(failedElevationCache, key, now);
            log.debug("Open-Meteo elevation lookup failed (fallback used): {}", ex.getMessage());
        }
        return Optional.empty();
    }

    public Optional<WeatherInfo> getCurrentWeather(double lat, double lon) {
        if (!enabled || !Double.isFinite(lat) || !Double.isFinite(lon)) {
            return Optional.empty();
        }
        // ~2km grid cache key
        String key = String.format(Locale.US, "%.2f,%.2f",
                Math.round(lat * 50.0) / 50.0,
                Math.round(lon * 50.0) / 50.0);
        long now = System.currentTimeMillis();
        WeatherInfo cached = weatherCache.get(key);
        if (cached != null && (now - cached.fetchedAtMs()) < WEATHER_CACHE_TTL_MS) {
            return Optional.of(cached);
        }
        if (now < circuitOpenUntilMs) {
            return Optional.empty();
        }
        Long failedAt = failedWeatherCache.get(key);
        if (failedAt != null && (now - failedAt) < NEGATIVE_CACHE_TTL_MS) {
            return Optional.empty();
        }

        try {
            String url = String.format(Locale.US,
                    "https://api.open-meteo.com/v1/forecast?latitude=%.4f&longitude=%.4f&current=temperature_2m,wind_speed_10m,weather_code&wind_speed_unit=ms",
                    lat, lon);
            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .timeout(timeout)
                    .GET()
                    .build();
            HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
            if (resp.statusCode() == 200 && resp.body() != null) {
                JsonNode current = objectMapper.readTree(resp.body()).get("current");
                if (current != null) {
                    float tempC = (float) current.path("temperature_2m").asDouble(15.0);
                    float windMps = (float) current.path("wind_speed_10m").asDouble(0.0);
                    int code = current.path("weather_code").asInt(0);
                    String summary = describeWmoCode(code);
                    WeatherInfo info = new WeatherInfo(tempC, windMps, code, summary, now);
                    consecutiveFailures.set(0);
                    if (weatherCache.size() > 10_000) {
                        weatherCache.clear();
                    }
                    weatherCache.put(key, info);
                    return Optional.of(info);
                }
            }
            recordFailure(failedWeatherCache, key, now);
        } catch (Exception ex) {
            recordFailure(failedWeatherCache, key, now);
            log.debug("Open-Meteo weather lookup failed (continuing without weather): {}", ex.getMessage());
        }
        return Optional.empty();
    }

    private void recordFailure(ConcurrentHashMap<String, Long> negCache, String key, long now) {
        if (negCache.size() > 10_000) {
            negCache.clear();
        }
        negCache.put(key, now);
        if (consecutiveFailures.incrementAndGet() >= 2) {
            circuitOpenUntilMs = now + CIRCUIT_OPEN_MS;
            consecutiveFailures.set(0);
        }
    }

    public static double weatherCalorieMultiplier(Float tempC, Float windMps) {
        double extra = 0.0;
        if (tempC != null && Float.isFinite(tempC)) {
            if (tempC > 20.0f) {
                extra += Math.min(0.12, (tempC - 20.0) * 0.004);
            } else if (tempC < 10.0f) {
                extra += Math.min(0.10, (10.0 - tempC) * 0.003);
            }
        }
        if (windMps != null && Float.isFinite(windMps) && windMps > 3.0f) {
            extra += Math.min(0.12, (windMps - 3.0) * 0.006);
        }
        return Math.min(1.25, 1.0 + extra);
    }

    public static String describeWmoCode(int code) {
        return switch (code) {
            case 0 -> "Ясно";
            case 1, 2 -> "Переменная облачность";
            case 3 -> "Пасмурно";
            case 45, 48 -> "Туман";
            case 51, 53, 55, 56, 57 -> "Морось";
            case 61, 63, 65, 66, 67, 80, 81, 82 -> "Дождь";
            case 71, 73, 75, 77, 85, 86 -> "Снег";
            case 95, 96, 99 -> "Гроза";
            default -> "Облачно";
        };
    }
}
