package com.example.eventsbooking;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Places (PLACE) and free events live in the events table. Existing events stay events; one with price 0 was free all
 * along. A place has no date, capacity or organizer but must have a category, a point and be free.
 */
@Testcontainers
class PlacesMigrationTest {

    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17");

    static JdbcTemplate jdbc;
    static long paid;
    static long zero;
    static long noPrice;

    @BeforeAll
    static void migrateOverExistingEvents() {
        DriverManagerDataSource dataSource = new DriverManagerDataSource(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        Flyway.configure().dataSource(dataSource).target("18").load().migrate();
        jdbc = new JdbcTemplate(dataSource);
        paid = insertEvent("'25.00'");
        zero = insertEvent("'0.00'");
        noPrice = insertEvent("NULL");

        Flyway.configure().dataSource(dataSource).load().migrate();
    }

    private static long insertEvent(String price) {
        jdbc.update("insert into events (title, starts_at, capacity, organizer_id, price) "
                + "values ('Old show', now() + interval '10 days', 5, 1, " + price + ")");
        return jdbc.queryForObject("select max(id) from events", Long.class);
    }

    @Test
    void existingRowsBecomeEventsAndAPriceOfZeroMeansFree() {
        assertThat(row(paid)).containsEntry("kind", "EVENT").containsEntry("is_free", false);
        assertThat(row(zero)).containsEntry("kind", "EVENT").containsEntry("is_free", true);
        assertThat(row(noPrice)).containsEntry("kind", "EVENT").containsEntry("is_free", false);
        assertThat(row(paid).get("category")).isNull();
    }

    @Test
    void aPlaceNeedsNoDateCapacityOrOrganizer() {
        jdbc.update("insert into events (kind, title, category, is_free, latitude, longitude, source_ref) "
                + "values ('PLACE', 'Punkt widokowy', 'VIEWPOINT', true, 54.4, 18.5, 'osm:node/1')");

        assertThat(jdbc.queryForObject("select count(*) from events where source_ref = 'osm:node/1'", Integer.class))
                .isEqualTo(1);
    }

    @Test
    void aPlaceWithoutCategoryPointOrNotFreeIsRefused() {
        assertThatThrownBy(() -> jdbc.update("insert into events (kind, title, is_free, latitude, longitude) "
                + "values ('PLACE', 'No category', true, 54.4, 18.5)"))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update("insert into events (kind, title, category, is_free) "
                + "values ('PLACE', 'No point', 'FAIR', true)"))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update("insert into events (kind, title, category, is_free, latitude, longitude) "
                + "values ('PLACE', 'Paid place', 'FAIR', false, 54.4, 18.5)"))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void anEventStillNeedsDateCapacityAndOrganizer() {
        assertThatThrownBy(() -> jdbc.update("insert into events (title, capacity, organizer_id) values ('No date', 5, 1)"))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update(
                "insert into events (title, starts_at, organizer_id) values ('No capacity', now(), 1)"))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update(
                "insert into events (title, starts_at, capacity) values ('No organizer', now(), 5)"))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void freeWithAPriceAboveZeroAndUnknownKindsOrCategoriesAreRefused() {
        assertThatThrownBy(() -> jdbc.update("insert into events (title, starts_at, capacity, organizer_id, price, is_free) "
                + "values ('Free but paid', now(), 5, 1, 10, true)"))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update("insert into events (kind, title, starts_at, capacity, organizer_id) "
                + "values ('TOUR', 'x', now(), 5, 1)"))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update("insert into events (kind, title, category, is_free, latitude, longitude) "
                + "values ('PLACE', 'x', 'BEACH', true, 54.4, 18.5)"))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    private static Map<String, Object> row(long id) {
        return jdbc.queryForMap("select kind, is_free, category from events where id = ?", id);
    }
}
