package com.tomato.live.core;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.connection.RedisGeoCommands;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.transaction.annotation.Transactional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import java.time.Instant;
import java.util.*;

@Component
@EnableScheduling
public class DispatchWorker {
	private static final Logger log = LoggerFactory.getLogger(DispatchWorker.class);
	private final JdbcTemplate db;
	private final StringRedisTemplate redis;
	@Value("${tomato.dispatch-radius-km:8}")
	private double radiusKm;

	public DispatchWorker(JdbcTemplate db, StringRedisTemplate redis) {
		this.db = db;
		this.redis = redis;
	}

	@Transactional
	@KafkaListener(topics = "order-ready", groupId = "tomato-dispatch-v1")
	public void ready(String orderId) {
		dispatch(orderId);
	}

	@Transactional
	public void dispatch(String id) {
		List<Map<String, Object>> rows = db
				.queryForList("SELECT id,lat,lng,status,rider_id FROM orders_live WHERE id=? FOR UPDATE", id);
		if (rows.isEmpty()) {
			log.warn("Dispatch skipped because order {} does not exist", id);
			return;
		}
		Map<String, Object> o = rows.get(0);
		if (!"READY".equals(o.get("status")) || o.get("rider_id") != null)
			return;
		var near = redis.opsForGeo().search("riders:geo",
				new RedisGeoCommands.GeoReference<>(new RedisGeoCommands.Point(((Number) o.get("lng")).doubleValue(),
						((Number) o.get("lat")).doubleValue())),
				new RedisGeoCommands.Distance(radiusKm, RedisGeoCommands.DistanceUnit.KILOMETERS),
				RedisGeoCommands.GeoSearchCommandArgs.newGeoSearchArgs().includeDistance().sortAscending().limit(100));
		if (near == null)
			return;
		Set<String> tried = new HashSet<>();
		db.query("SELECT rider_id FROM offers WHERE order_id=?", (rs, i) -> rs.getString(1), id).forEach(tried::add);
		for (var candidate : near) {
			String rider = candidate.getContent().getName();
			if (tried.contains(rider))
				continue;
			List<Map<String, Object>> rs = db
					.queryForList("SELECT capacity,last_seen FROM actors WHERE id=? AND role='rider'", rider);
			if (rs.isEmpty() || ((java.sql.Timestamp) rs.get(0).get("last_seen")).toInstant()
					.isBefore(Instant.now().minusSeconds(60)))
				continue;
			Integer count = db.queryForObject(
					"SELECT COUNT(*) FROM orders_live WHERE rider_id=? AND status IN ('READY','PICKED_UP')",
					Integer.class, rider);
			if (count >= ((Number) rs.get(0).get("capacity")).intValue())
				continue;
			db.update(
					"INSERT INTO offers(id,order_id,rider_id,state,expires_at) VALUES(?,?,?,'PENDING',DATE_ADD(NOW(),INTERVAL 30 SECOND))",
					Auth.id(), id, rider);
			log.info("Created 30-second rider offer for order {}", id);
			return;
		}
	}

	@Transactional
	@Scheduled(fixedDelay = 3000)
	public void recoverReady() {
		db.query("SELECT id FROM orders_live WHERE status='READY' AND rider_id IS NULL LIMIT 200",
				(rs, i) -> rs.getString(1)).forEach(this::dispatch);
	}

	@Scheduled(fixedDelay = 2000)
	@Transactional
	public void expire() {
		List<Map<String, Object>> expired = db
				.queryForList("SELECT id,order_id FROM offers WHERE state='PENDING' AND expires_at<=NOW() LIMIT 200");
		for (var offer : expired) {
			log.info("Expired rider offer {} for order {}", offer.get("id"), offer.get("order_id"));
			db.update("UPDATE offers SET state='EXPIRED' WHERE id=? AND state='PENDING'", offer.get("id"));
			dispatch(String.valueOf(offer.get("order_id")));
		}
	}
}
