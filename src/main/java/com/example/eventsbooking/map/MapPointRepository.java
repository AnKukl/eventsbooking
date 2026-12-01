package com.example.eventsbooking.map;

import com.example.eventsbooking.event.EventKind;
import com.example.eventsbooking.event.PlaceCategory;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;

/** Reads map points with one query: no entities, no lazy lists, only what a marker and its preview need. */
@Repository
class MapPointRepository {

    private final NamedParameterJdbcTemplate jdbc;

    MapPointRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Published places and published events that have not started, with a point inside the box. Events come first by
     * date, then places by title; at most {@code limit} points.
     */
    List<MapPointResponse> find(MapBox box, boolean freeOnly, Instant now, int limit) {
        String sql = """
                SELECT e.id, e.kind, e.title, e.category, e.is_free, e.latitude, e.longitude, e.short_description,
                       e.starts_at, m.url AS image_url
                FROM events e
                LEFT JOIN event_media m ON m.event_id = e.id AND m.position = 0
                WHERE e.status = 'PUBLISHED'
                  AND e.latitude BETWEEN :minLat AND :maxLat
                  AND e.longitude BETWEEN :minLng AND :maxLng
                  AND (e.kind = 'PLACE' OR e.starts_at > :now)
                  AND (:freeOnly = FALSE OR e.is_free)
                ORDER BY e.kind, e.starts_at, e.title, e.id
                LIMIT :limit
                """;
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("minLat", box.minLat()).addValue("maxLat", box.maxLat())
                .addValue("minLng", box.minLng()).addValue("maxLng", box.maxLng())
                .addValue("now", Timestamp.from(now))
                .addValue("freeOnly", freeOnly)
                .addValue("limit", limit);
        return jdbc.query(sql, params, (rs, row) -> {
            Timestamp startsAt = rs.getTimestamp("starts_at");
            String category = rs.getString("category");
            return new MapPointResponse(rs.getLong("id"), EventKind.valueOf(rs.getString("kind")),
                    rs.getString("title"), category == null ? null : PlaceCategory.valueOf(category),
                    rs.getBoolean("is_free"), rs.getDouble("latitude"), rs.getDouble("longitude"),
                    rs.getString("short_description"), rs.getString("image_url"),
                    startsAt == null ? null : startsAt.toInstant());
        });
    }
}
