package com.minivercel.analytics;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import com.minivercel.config.AppProperties;

import jakarta.annotation.PreDestroy;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ZSetOperations.TypedTuple;
import org.springframework.stereotype.Service;

/**
 * Web Analytics for deployed sites, collected at the edge: every request Nginx serves is
 * already announced to the API (to find its artifact), so no script is injected into sites.
 *
 * Privacy: no IP address or cookie is stored. A visitor is a hash of IP, user agent, project
 * and day with a secret salt, counted in a HyperLogLog, so visitors can be counted per day but
 * never followed across days or sites.
 *
 * All counters live in Redis, per project and UTC day, and expire after 35 days.
 */
@Service
public class AnalyticsService {

	private static final Logger log = LoggerFactory.getLogger(AnalyticsService.class);

	private static final Duration RETENTION = Duration.ofDays(35);

	private static final Set<String> PAGE_EXTENSIONS = Set.of("", "html", "htm");

	private final StringRedisTemplate redis;

	private final String salt;

	/** Recording never delays serving the site. */
	private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();

	public AnalyticsService(StringRedisTemplate redis, AppProperties properties) {
		this.redis = redis;
		this.salt = properties.jwt().secret();
	}

	public record Hit(UUID projectId, String host, String uri, String referrer, String clientIp, String userAgent) {
	}

	public void recordAsync(Hit hit) {
		executor.execute(() -> {
			try {
				record(hit, ZonedDateTime.now(ZoneOffset.UTC));
			}
			catch (RuntimeException ex) {
				log.debug("Could not record analytics: {}", ex.getMessage());
			}
		});
	}

	void record(Hit hit, ZonedDateTime now) {
		String path = path(hit.uri());
		if (path == null || path.startsWith("/_mv_")) {
			return;
		}
		String prefix = key(hit.projectId(), now.toLocalDate());
		String hour = String.valueOf(now.getHour());
		redis.opsForHash().increment(prefix + ":req", hour, 1);
		if (isPage(path)) {
			redis.opsForHash().increment(prefix + ":pv", hour, 1);
			redis.opsForZSet().incrementScore(prefix + ":pages", path, 1);
			redis.opsForHyperLogLog().add(prefix + ":uv", visitor(hit, now.toLocalDate()));
			String referrer = referrerHost(hit.referrer(), hit.host());
			if (referrer != null) {
				redis.opsForZSet().incrementScore(prefix + ":refs", referrer, 1);
			}
		}
		for (String suffix : List.of(":req", ":pv", ":pages", ":uv", ":refs")) {
			redis.expire(prefix + suffix, RETENTION);
		}
	}

	public record Point(String date, long pageViews, long visitors, long requests) {
	}

	public record Entry(String name, long count) {
	}

	public record Report(int days, long pageViews, long visitors, long requests, double viewsPerVisitor,
			List<Point> series, List<Entry> topPages, List<Entry> topReferrers, List<Point> today) {
	}

	/** Totals, a daily series, today's hours, and the top pages and referrers. */
	public Report report(UUID projectId, int days) {
		LocalDate today = LocalDate.now(ZoneOffset.UTC);
		List<Point> series = new ArrayList<>();
		List<String> visitorKeys = new ArrayList<>();
		Map<String, Long> pages = new LinkedHashMap<>();
		Map<String, Long> refs = new LinkedHashMap<>();
		long pageViews = 0;
		long requests = 0;
		for (int offset = days - 1; offset >= 0; offset--) {
			LocalDate day = today.minusDays(offset);
			String prefix = key(projectId, day);
			long dayViews = sum(prefix + ":pv");
			long dayRequests = sum(prefix + ":req");
			Long dayVisitors = redis.opsForHyperLogLog().size(prefix + ":uv");
			series.add(new Point(day.toString(), dayViews, dayVisitors == null ? 0 : dayVisitors, dayRequests));
			visitorKeys.add(prefix + ":uv");
			pageViews += dayViews;
			requests += dayRequests;
			merge(pages, prefix + ":pages");
			merge(refs, prefix + ":refs");
		}
		Long visitors = redis.opsForHyperLogLog().size(visitorKeys.toArray(String[]::new));
		long visitorCount = visitors == null ? 0 : visitors;

		List<Point> hours = new ArrayList<>();
		String todayKey = key(projectId, today);
		Map<Object, Object> todayViews = redis.opsForHash().entries(todayKey + ":pv");
		Map<Object, Object> todayRequests = redis.opsForHash().entries(todayKey + ":req");
		for (int hour = 0; hour < 24; hour++) {
			String field = String.valueOf(hour);
			hours.add(new Point(String.format("%02d:00", hour), toLong(todayViews.get(field)), 0,
					toLong(todayRequests.get(field))));
		}

		double perVisitor = visitorCount == 0 ? 0 : (double) pageViews / visitorCount;
		return new Report(days, pageViews, visitorCount, requests, perVisitor, series, top(pages), top(refs), hours);
	}

	private long sum(String hashKey) {
		return redis.opsForHash().values(hashKey).stream().mapToLong(AnalyticsService::toLong).sum();
	}

	private void merge(Map<String, Long> into, String zsetKey) {
		Set<TypedTuple<String>> tuples = redis.opsForZSet().reverseRangeWithScores(zsetKey, 0, 49);
		if (tuples == null) {
			return;
		}
		for (TypedTuple<String> tuple : tuples) {
			if (tuple.getValue() != null && tuple.getScore() != null) {
				into.merge(tuple.getValue(), tuple.getScore().longValue(), Long::sum);
			}
		}
	}

	private static List<Entry> top(Map<String, Long> counts) {
		return counts.entrySet()
			.stream()
			.sorted(Map.Entry.<String, Long>comparingByValue().reversed())
			.limit(10)
			.map(entry -> new Entry(entry.getKey(), entry.getValue()))
			.toList();
	}

	private static long toLong(Object value) {
		if (value == null) {
			return 0;
		}
		try {
			return Long.parseLong(value.toString());
		}
		catch (NumberFormatException ex) {
			return 0;
		}
	}

	private static String key(UUID projectId, LocalDate day) {
		return "mv:an:" + projectId + ":" + day;
	}

	/** Path without query string, capped in length; null for anything that is not a path. */
	static String path(String uri) {
		if (uri == null || !uri.startsWith("/")) {
			return null;
		}
		int query = uri.indexOf('?');
		String path = query >= 0 ? uri.substring(0, query) : uri;
		return path.length() > 200 ? path.substring(0, 200) : path;
	}

	/** A page view is a request for a document, not for a script, style or image. */
	static boolean isPage(String path) {
		String last = path.substring(path.lastIndexOf('/') + 1);
		int dot = last.lastIndexOf('.');
		String extension = dot < 0 ? "" : last.substring(dot + 1).toLowerCase(Locale.ROOT);
		return PAGE_EXTENSIONS.contains(extension);
	}

	/** Referrer hostname, or null when missing, invalid, or the site itself (internal navigation). */
	static String referrerHost(String referrer, String siteHost) {
		if (referrer == null || referrer.isBlank()) {
			return null;
		}
		try {
			String host = URI.create(referrer.trim()).getHost();
			if (host == null) {
				return null;
			}
			host = host.toLowerCase(Locale.ROOT);
			String site = siteHost == null ? "" : siteHost.toLowerCase(Locale.ROOT).replaceAll(":\\d+$", "");
			return host.equals(site) ? null : host;
		}
		catch (IllegalArgumentException ex) {
			return null;
		}
	}

	private String visitor(Hit hit, LocalDate day) {
		String material = salt + "|" + hit.projectId() + "|" + day + "|" + hit.clientIp() + "|" + hit.userAgent();
		try {
			byte[] digest = MessageDigest.getInstance("SHA-256").digest(material.getBytes(StandardCharsets.UTF_8));
			return HexFormat.of().formatHex(digest, 0, 16);
		}
		catch (NoSuchAlgorithmException ex) {
			throw new IllegalStateException(ex);
		}
	}

	@PreDestroy
	void shutdown() {
		executor.shutdown();
	}

}
