package com.tomato.live.api;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tomato.live.core.Auth;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.connection.RedisGeoCommands;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import org.springframework.http.ResponseEntity;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.transaction.annotation.Transactional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.*;
import java.math.BigDecimal;
import java.util.concurrent.CopyOnWriteArrayList;

@RestController
@RequestMapping("/api")
public class Api {
	private static final Logger log = LoggerFactory.getLogger(Api.class);
	private final JdbcTemplate db;
	private final Auth auth;
	private final StringRedisTemplate redis;
	private final KafkaTemplate<String, String> kafka;
	private final ObjectMapper json;
	private final Map<String, CopyOnWriteArrayList<SseEmitter>> streams = new java.util.concurrent.ConcurrentHashMap<>();
	@Value("${tomato.eval-enabled:false}")
	boolean evalEnabled;
	@Value("${tomato.webhook-secret}")
	String webhookSecret;
	@Value("${tomato.dispatch-radius-km:8}")
	double radius;

	public Api(JdbcTemplate db, Auth auth, StringRedisTemplate redis, KafkaTemplate<String, String> kafka,
			ObjectMapper json) {
		this.db = db;
		this.auth = auth;
		this.redis = redis;
		this.kafka = kafka;
		this.json = json;
	}

	record ErrorBody(String error, String message) {
	}

	record CreateOrder(@NotBlank String restaurant_id, @NotNull @DecimalMin("0.01") BigDecimal total,
			@NotNull @DecimalMin("-90") @DecimalMax("90") Double lat,
			@NotNull @DecimalMin("-180") @DecimalMax("180") Double lng) {
	}

	record Location(@NotNull @DecimalMin("-90") @DecimalMax("90") Double lat,
			@NotNull @DecimalMin("-180") @DecimalMax("180") Double lng) {
	}

	private String[] actor(HttpServletRequest req, String role) {
		String h = req.getHeader("Authorization");
		String[] a = h != null && h.startsWith("Bearer ") ? auth.verify(h.substring(7)) : null;
		if (a == null || (role != null && !role.equals(a[1]) && !"admin".equals(a[1])))
			throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Valid bearer token required");
		return a;

	}

	private Map<String, Object> order(String id) {
		return db.queryForMap(
				"SELECT id,status,total,customer_id,restaurant_id,rider_id,lat,lng FROM orders_live WHERE id=?", id);

	}

	@PostMapping("/eval/actors")
	public Map<String, Object> actors(@RequestBody Map<String, Object> body) {
		if (!evalEnabled)
			throw new ResponseStatusException(HttpStatus.NOT_FOUND);
		double lat = ((Number) ((Map<?, ?>) body.get("near")).get("lat")).doubleValue(),
				lng = ((Number) ((Map<?, ?>) body.get("near")).get("lng")).doubleValue();
		int cap = ((Number) body.getOrDefault("rider_capacity", 2)).intValue();
		List<Map<String, Object>> riders = makeActors("rider", ((Number) body.get("riders")).intValue(), cap, lat, lng),
				restaurants = makeActors("restaurant", ((Number) body.get("restaurants")).intValue(), 1, lat, lng),
				customers = makeActors("customer", ((Number) body.get("customers")).intValue(), 1, lat, lng);
		return Map.of("riders", riders, "restaurants", restaurants, "customers", customers);

	}

	private List<Map<String, Object>> makeActors(String role, int n, int cap, double lat, double lng) {
		List<Map<String, Object>> out = new ArrayList<>();
		for (int i = 0; i < n; i++) {
			String id = Auth.id();
			db.update("INSERT INTO actors(id,role,capacity,lat,lng,last_seen) VALUES(?,?,?,?,?,NOW())", id, role, cap,
					lat, lng);
			if (role.equals("rider"))
				redis.opsForGeo().add("riders:geo",
						new org.springframework.data.redis.connection.RedisGeoCommands.GeoLocation<>(id,
								new org.springframework.data.redis.connection.RedisGeoCommands.Point(lng, lat)));
			out.add(Map.of("id", id, "token", auth.issue(id, role), "capacity", cap));
		}
		return out;
	}

	@PostMapping("/orders")
	@Transactional
	public ResponseEntity<?> create(@RequestHeader("Idempotency-Key") String key, @Valid @RequestBody CreateOrder in,
			HttpServletRequest req) {
		String[] a = actor(req, "customer");
		List<String> existing = db.query("SELECT order_id FROM idempotency_keys WHERE idem_key=?",
				(rs, i) -> rs.getString(1), key);
		if (!existing.isEmpty()) {
			log.info("Replayed idempotent order creation for order {}", existing.get(0));
			return ResponseEntity.ok(order(existing.get(0)));
		}
		String id = Auth.id();
		db.update(
				"INSERT INTO orders_live(id,customer_id,restaurant_id,status,total,lat,lng) VALUES(?,?,?,'PLACED',?,?,?)",
				id, a[0], in.restaurant_id(), in.total(), in.lat(), in.lng());
		db.update("INSERT INTO order_events(order_id,status) VALUES(?,'PLACED')", id);
		db.update("INSERT INTO idempotency_keys(idem_key,order_id) VALUES(?,?)", key, id);
		log.info("Created order {} for customer {}", id, a[0]);
		return ResponseEntity.status(201).body(order(id));
	}

	@PostMapping("/orders/{id}/status")
	public Map<String, Object> status(@PathVariable String id, @RequestBody Map<String, String> body,
			HttpServletRequest req) {
		String[] a = actor(req, null);
		String target = body.get("status");
		Map<String, Object> o = order(id);
		boolean allowed = (a[1].equals("restaurant") && ((String) o.get("restaurant_id")).equals(a[0])
				&& Set.of("ACCEPTED", "READY").contains(target))
				|| (a[1].equals("rider") && Objects.equals(o.get("rider_id"), a[0])
						&& Set.of("PICKED_UP", "DELIVERED").contains(target))
				|| (a[1].equals("admin") && "CANCELLED".equals(target));
		Set<String> next = Map
				.of("PLACED", Set.of("ACCEPTED", "CANCELLED"), "ACCEPTED", Set.of("READY", "CANCELLED"), "READY",
						Set.of("PICKED_UP", "CANCELLED"), "PICKED_UP", Set.of("DELIVERED"))
				.getOrDefault(o.get("status"), Set.of());
		if (!allowed || !next.contains(target))
			throw new ResponseStatusException(HttpStatus.CONFLICT, "Illegal order transition");
		if ("ACCEPTED".equals(target) && !Boolean.TRUE
				.equals(db.queryForObject("SELECT paid FROM orders_live WHERE id=?", Boolean.class, id)))
			throw new ResponseStatusException(HttpStatus.CONFLICT, "Payment must succeed before order acceptance");
		db.update("UPDATE orders_live SET status=? WHERE id=? AND status=?", target, id, o.get("status"));
		db.update("INSERT INTO order_events(order_id,status) VALUES(?,?)", id, target);
		log.info("Order {} transitioned from {} to {}", id, o.get("status"), target);
		if ("READY".equals(target))
			publish(id);
		notifyOrder(id);
		return order(id);
	}

	@PostMapping("/riders/{id}/location")
	public Map<String, Object> location(@PathVariable String id, @Valid @RequestBody Location loc,
			HttpServletRequest req) {
		String[] a = actor(req, "rider");
		if (!id.equals(a[0]))
			throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Rider mismatch");
		redis.opsForGeo().add("riders:geo", new RedisGeoCommands.Point(loc.lng(), loc.lat()), id);
		db.update("UPDATE actors SET lat=?,lng=?,last_seen=NOW() WHERE id=?", loc.lat(), loc.lng(), id);
		List<String> orders = db.query(
				"SELECT id FROM orders_live WHERE rider_id=? AND status IN ('READY','PICKED_UP')",
				(rs, i) -> rs.getString(1), id);
		orders.forEach(this::notifyOrder);
		log.debug("Updated location for rider {}", id);
		return Map.of("ok", true);
	}

	@GetMapping("/riders/{id}/offers")
	public Map<String, Object> offers(@PathVariable String id, HttpServletRequest req) {
		String[] a = actor(req, "rider");
		if (!a[0].equals(id))
			throw new ResponseStatusException(HttpStatus.FORBIDDEN);
		return Map.of("offers", db.query(
				"SELECT id offer_id,order_id FROM offers WHERE rider_id=? AND state='PENDING' AND expires_at>NOW()",
				(rs, i) -> Map.of("offer_id", rs.getString(1), "order_id", rs.getString(2)), id));
	}

	@PostMapping("/riders/{id}/offers/{offerId}/accept")
	@Transactional
	public Map<String, Object> accept(@PathVariable String id, @PathVariable String offerId, HttpServletRequest req) {
		String[] a = actor(req, "rider");
		if (!id.equals(a[0]))
			throw new ResponseStatusException(HttpStatus.FORBIDDEN);
		db.queryForMap("SELECT id FROM actors WHERE id=? FOR UPDATE", id);
		List<String> order = db.query(
				"SELECT order_id FROM offers WHERE id=? AND rider_id=? AND state='PENDING' AND expires_at>NOW() FOR UPDATE",
				(rs, i) -> rs.getString(1), offerId, id);
		if (order.isEmpty())
			throw new ResponseStatusException(HttpStatus.CONFLICT, "Offer expired or already claimed");
		int assigned = db.update("UPDATE orders_live SET rider_id=? WHERE id=? AND status='READY' AND rider_id IS NULL",
				id, order.get(0));
		int used = db.queryForObject(
				"SELECT COUNT(*) FROM orders_live WHERE rider_id=? AND status IN ('READY','PICKED_UP')", Integer.class,
				id);
		int cap = db.queryForObject("SELECT capacity FROM actors WHERE id=?", Integer.class, id);
		if (assigned != 1 || used > cap)
			throw new ResponseStatusException(HttpStatus.CONFLICT, "Order or rider capacity unavailable");
		db.update("UPDATE offers SET state='ACCEPTED' WHERE id=?", offerId);
		db.update("UPDATE offers SET state='EXPIRED' WHERE order_id=? AND id<>? AND state='PENDING'", order.get(0),
				offerId);
		notifyOrder(order.get(0));
		log.info("Rider {} accepted offer {} for order {}", id, offerId, order.get(0));
		return order(order.get(0));
	}

	@GetMapping("/orders/{id}")
	public Map<String, Object> get(@PathVariable String id, HttpServletRequest req) {
		String[] a = actor(req, null);
		Map<String, Object> o = order(id);
		if (!a[1].equals("admin") && !a[0].equals(o.get("customer_id")) && !a[0].equals(o.get("restaurant_id"))
				&& !a[0].equals(o.get("rider_id")))
			throw new ResponseStatusException(HttpStatus.FORBIDDEN);
		return o;
	}

	@GetMapping(value = "/orders/{id}/track", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
	public SseEmitter track(@PathVariable String id, HttpServletRequest req) {
		String[] a = actor(req, "customer");
		Map<String, Object> o = order(id);
		if (!a[0].equals(o.get("customer_id")))
			throw new ResponseStatusException(HttpStatus.FORBIDDEN);
		SseEmitter e = new SseEmitter(0L);
		streams.computeIfAbsent(id, k -> new CopyOnWriteArrayList<>()).add(e);
		e.onCompletion(() -> streams.getOrDefault(id, new CopyOnWriteArrayList<>()).remove(e));
		send(e, tracking(id));
		return e;
	}

	@PostMapping("/payments/webhook")
	@Transactional
	public Map<String, Object> payment(@RequestHeader("X-Signature") String signature, @RequestBody byte[] raw) {
		try {
			String[] parts = signature.split(",");
			String t = parts[0].substring(2), v = parts[1].substring(3);
			if (Math.abs(Instant.now().getEpochSecond() - Long.parseLong(t)) > 300)
				throw new Exception();
			Mac mac = Mac.getInstance("HmacSHA256");
			mac.init(new SecretKeySpec(webhookSecret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
			String expected = HexFormat.of().formatHex(
					mac.doFinal((t + "." + new String(raw, StandardCharsets.UTF_8)).getBytes(StandardCharsets.UTF_8)));
			if (!java.security.MessageDigest.isEqual(expected.getBytes(), v.getBytes()))
				throw new Exception();
			Map<?, ?> payload = json.readValue(raw, Map.class);
			if (!"payment.succeeded".equals(payload.get("type")))
				throw new Exception();
			Map<?, ?> data = (Map<?, ?>) payload.get("data");
			String orderId = (String) data.get("order_id"), event = (String) payload.get("id");
			BigDecimal amount = new BigDecimal(data.get("amount").toString());
			Map<String, Object> o = order(orderId);
			if (amount.compareTo((BigDecimal) o.get("total")) != 0)
				throw new Exception();
			if (db.update("INSERT IGNORE INTO payments(event_id,order_id,amount) VALUES(?,?,?)", event, orderId,
					amount) == 1)
				db.update("UPDATE orders_live SET paid=TRUE WHERE id=? AND status='PLACED'", orderId);
			return Map.of("ok", true);
		} catch (Exception e) {
			log.warn("Rejected payment webhook ({})", e.getClass().getSimpleName());
			throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid webhook or payment");
		}
	}

	@PostMapping("/support/ask")
	public Map<String, Object> support(@RequestBody Map<String, String> body, HttpServletRequest req) {
		String[] a = actor(req, "customer");
		String q = body.getOrDefault("question", body.getOrDefault("message", "")).toLowerCase();
		List<Map<String, Object>> rows = db.queryForList(
				"SELECT id,status,total,rider_id,updated_at FROM orders_live WHERE customer_id=? ORDER BY created_at DESC LIMIT 1",
				a[0]);
		if (rows.isEmpty())
			return Map.of("answer", "I couldn't find an order on your account.");
		Map<String, Object> o = rows.get(0);
		String answer = q.contains("late")
				? "Your order is " + o.get("status") + ". The latest recorded update was " + o.get("updated_at")
						+ ". The system has no confirmed delay reason."
				: "Your latest order " + o.get("id") + " is " + o.get("status") + ".";
		return Map.of("answer", answer, "order", o);
	}

	@GetMapping("/support/delays")
	public Map<String, Object> delays(HttpServletRequest req) {
		actor(req, "admin");
		List<Map<String, Object>> rows = db.queryForList(
				"SELECT o.id,o.status,o.rider_id,o.created_at,o.updated_at,TIMESTAMPDIFF(MINUTE,o.updated_at,NOW()) idle_minutes,TIMESTAMPDIFF(MINUTE,o.created_at,NOW()) age_minutes FROM orders_live o WHERE o.status NOT IN ('DELIVERED','CANCELLED') ORDER BY o.created_at LIMIT 500");
		List<Map<String, Object>> classified = new ArrayList<>();
		for (Map<String, Object> row : rows) {
			int age = ((Number) row.get("age_minutes")).intValue(),
					idle = ((Number) row.get("idle_minutes")).intValue();
			String reason = "WITHIN_EXPECTED_WINDOW";
			if (age > 45) {
				if ("READY".equals(row.get("status")) && row.get("rider_id") == null)
					reason = "WAITING_FOR_RIDER";
				else if ("PICKED_UP".equals(row.get("status")))
					reason = "DELIVERY_IN_PROGRESS";
				else if ("PLACED".equals(row.get("status")))
					reason = "WAITING_FOR_RESTAURANT_OR_PAYMENT";
				else if (idle > 20)
					reason = "NO_RECENT_ORDER_PROGRESS";
			}
			Map<String, Object> item = new HashMap<>(row);
			item.put("delay_reason", reason);
			classified.add(item);
		}
		return Map.of("orders", classified);
	}

	private void publish(String id) {
		try {
			kafka.send("order-ready", id, id);
		} catch (Exception ignored) {
		}
	}

	private void notifyOrder(String id) {
		for (SseEmitter e : streams.getOrDefault(id, new CopyOnWriteArrayList<>()))
			send(e, tracking(id));
	}

	private Map<String, Object> tracking(String id) {
		Map<String, Object> o = order(id);
		Map<String, Object> result = new HashMap<>(o);
		result.put("eta_minutes", null);
		if (o.get("rider_id") != null) {
			List<Map<String, Object>> p = db.queryForList("SELECT lat,lng,last_seen FROM actors WHERE id=?",
					o.get("rider_id"));
			if (!p.isEmpty()) {
				Map<String, Object> rider = p.get(0);
				result.put("rider_location", rider);
				if (rider.get("lat") != null && rider.get("lng") != null) {
					double km = distance(((Number) rider.get("lat")).doubleValue(),
							((Number) rider.get("lng")).doubleValue(), ((Number) o.get("lat")).doubleValue(),
							((Number) o.get("lng")).doubleValue());
					result.put("eta_minutes", Math.max(1, (int) Math.ceil(km / 20.0 * 60)));
				}
			}
		}
		return result;
	}

	private double distance(double lat1, double lon1, double lat2, double lon2) {
		double p = Math.toRadians(lat2 - lat1), q = Math.toRadians(lon2 - lon1);
		double a = Math.sin(p / 2) * Math.sin(p / 2)
				+ Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2)) * Math.sin(q / 2) * Math.sin(q / 2);
		return 6371 * 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
	}

	private void send(SseEmitter e, Object body) {
		try {
			e.send(SseEmitter.event().name("tracking").data(body));
		} catch (Exception ex) {
			e.complete();
		}
	}
}
