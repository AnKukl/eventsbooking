package com.example.eventsbooking.map;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestConstructor;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.util.concurrent.atomic.AtomicInteger;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * GET /api/map/points: places and upcoming published events with a point inside the box, for anyone. Every test uses
 * its own box, so the data of one test never shows in another.
 */
@SpringBootTest(properties = {
        "spring.flyway.enabled=true",
        "spring.jpa.hibernate.ddl-auto=validate",
        "spring.jpa.properties.hibernate.boot.allow_jdbc_metadata_access=true"
})
@AutoConfigureMockMvc
@Testcontainers
@TestConstructor(autowireMode = TestConstructor.AutowireMode.ALL)
class MapPointsIntegrationTest {

    @Container
    @ServiceConnection
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17");

    /** each test gets its own one-degree box: latitude 10, 11, 12 ... */
    private static final AtomicInteger NEXT_BOX = new AtomicInteger(10);

    private final MockMvc mockMvc;
    private final JdbcTemplate jdbc;
    private final FreePlacesSeeder seeder;

    MapPointsIntegrationTest(MockMvc mockMvc, JdbcTemplate jdbc, FreePlacesSeeder seeder) {
        this.mockMvc = mockMvc;
        this.jdbc = jdbc;
        this.seeder = seeder;
    }

    @Test
    void theSeedOfFreePlacesLoadsEveryPlaceOnceHoweverOftenItRuns() throws Exception {
        int inSeed = tools.jackson.databind.json.JsonMapper.builder().build()
                .readTree(getClass().getResourceAsStream("/seed/free-places-trojmiasto.json")).get("places").size();

        seeder.seed();
        seeder.seed();

        org.assertj.core.api.Assertions.assertThat(jdbc.queryForObject(
                "select count(*) from events where kind = 'PLACE' and source_ref like 'osm:%'", Integer.class))
                .isEqualTo(inSeed)
                .isGreaterThan(100);
        // Sopot pier area: the seeded places are on the map like any other
        mockMvc.perform(get("/api/map/points").param("minLat", "54.27").param("minLng", "18.43")
                        .param("maxLat", "54.62").param("maxLng", "18.80").param("freeOnly", "true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].kind").value(hasItem("PLACE")))
                .andExpect(jsonPath("$[*].category").value(hasItem("VIEWPOINT")));
    }

    @Test
    void placesAndUpcomingPublishedEventsInsideTheBoxAreShownToAnyone() throws Exception {
        int box = NEXT_BOX.getAndIncrement();
        long place = place(box, "Punkt widokowy", "VIEWPOINT");
        long free = event(box, "Лекция", "0.00", true, "now() + interval '2 days'", "PUBLISHED");
        long paid = event(box, "Концерт", "40.00", false, "now() + interval '2 days'", "PUBLISHED");
        long past = event(box, "Вчерашнее", "0.00", true, "now() - interval '1 day'", "PUBLISHED");
        long draft = event(box, "Черновик", "0.00", true, "now() + interval '2 days'", "DRAFT");
        long outside = event(box + 50, "Далеко", "0.00", true, "now() + interval '2 days'", "PUBLISHED");

        mockMvc.perform(points(box))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", containsString("max-age=300")))
                .andExpect(header().string("Cache-Control", containsString("public")))
                .andExpect(jsonPath("$[*].id").value(hasItem((int) place)))
                .andExpect(jsonPath("$[*].id").value(hasItem((int) free)))
                .andExpect(jsonPath("$[*].id").value(hasItem((int) paid)))
                .andExpect(jsonPath("$[*].id").value(not(hasItem((int) past))))
                .andExpect(jsonPath("$[*].id").value(not(hasItem((int) draft))))
                .andExpect(jsonPath("$[*].id").value(not(hasItem((int) outside))))
                .andExpect(jsonPath("$[?(@.id == " + paid + ")].kind").value(hasItem("EVENT")))
                .andExpect(jsonPath("$[?(@.id == " + paid + ")].isFree").value(hasItem(false)))
                .andExpect(jsonPath("$[?(@.id == " + free + ")].isFree").value(hasItem(true)))
                .andExpect(jsonPath("$[?(@.id == " + free + ")].date").isNotEmpty())
                .andExpect(jsonPath("$[?(@.id == " + free + ")].title").value(hasItem("Лекция")));
    }

    @Test
    void freeOnlyLeavesPlacesAndFreeEvents() throws Exception {
        int box = NEXT_BOX.getAndIncrement();
        long place = place(box, "Rynek", "FAIR");
        long free = event(box, "Лекция", "0.00", true, "now() + interval '2 days'", "PUBLISHED");
        long paid = event(box, "Концерт", "40.00", false, "now() + interval '2 days'", "PUBLISHED");

        mockMvc.perform(points(box).param("freeOnly", "true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].id").value(hasItem((int) place)))
                .andExpect(jsonPath("$[*].id").value(hasItem((int) free)))
                .andExpect(jsonPath("$[*].id").value(not(hasItem((int) paid))));
    }

    @Test
    void aPlaceCarriesItsCategoryAndDescriptionButNothingAboutBookingOrDates() throws Exception {
        int box = NEXT_BOX.getAndIncrement();
        long place = place(box, "Brama Wyżynna", "ARCHITECTURE");
        long event = event(box, "Выставка", "0.00", true, "now() + interval '2 days'", "PUBLISHED");
        jdbc.update("insert into event_media (event_id, position, url) values (?, 0, '/api/media/cover.png')", event);

        mockMvc.perform(points(box))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.id == " + place + ")].kind").value(hasItem("PLACE")))
                .andExpect(jsonPath("$[?(@.id == " + place + ")].category").value(hasItem("ARCHITECTURE")))
                .andExpect(jsonPath("$[?(@.id == " + place + ")].isFree").value(hasItem(true)))
                .andExpect(jsonPath("$[?(@.id == " + place + ")].shortDescription").value(hasItem("Описание места")))
                .andExpect(jsonPath("$[?(@.id == " + place + ")].latitude").isNotEmpty())
                .andExpect(jsonPath("$[?(@.id == " + place + ")].date").isEmpty())
                .andExpect(jsonPath("$[?(@.id == " + place + ")].imageUrl").value(hasItem(nullValue())))
                .andExpect(jsonPath("$[?(@.id == " + place + ")].seatStatus").isEmpty())
                .andExpect(jsonPath("$[?(@.id == " + place + ")].capacity").isEmpty())
                .andExpect(jsonPath("$[?(@.id == " + place + ")].bookedCount").isEmpty())
                .andExpect(jsonPath("$[?(@.id == " + place + ")].price").isEmpty())
                .andExpect(jsonPath("$[?(@.id == " + event + ")].imageUrl").value(hasItem("/api/media/cover.png")));
    }

    @Test
    void aBoxOutsideTheEarthOrTurnedInsideOutIsABadRequest() throws Exception {
        mockMvc.perform(get("/api/map/points").param("minLat", "-91").param("minLng", "0")
                        .param("maxLat", "10").param("maxLng", "10"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.detail").value(containsString("minLat")));
        mockMvc.perform(get("/api/map/points").param("minLat", "0").param("minLng", "0")
                        .param("maxLat", "10").param("maxLng", "181"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
        mockMvc.perform(get("/api/map/points").param("minLat", "20").param("minLng", "0")
                        .param("maxLat", "10").param("maxLng", "10"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.detail").value(containsString("minLat")));
        mockMvc.perform(get("/api/map/points").param("minLat", "0").param("minLng", "20")
                        .param("maxLat", "10").param("maxLng", "10"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/map/points").param("minLat", "0").param("minLng", "0").param("maxLat", "10"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
        mockMvc.perform(get("/api/map/points").param("minLat", "north").param("minLng", "0")
                        .param("maxLat", "10").param("maxLng", "10"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
    }

    @Test
    void aPlaceCannotBeBookedOrWaitedFor() throws Exception {
        long place = place(NEXT_BOX.getAndIncrement(), "Molo", "VIEWPOINT");

        mockMvc.perform(post("/api/bookings").with(user("7").roles("USER"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"eventId\":" + place + ",\"seats\":1}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("PLACE_NOT_BOOKABLE"));
        mockMvc.perform(post("/api/events/" + place + "/waitlist").with(user("7").roles("USER"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"channel\":\"EMAIL\"}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("PLACE_NOT_BOOKABLE"));
        assertNoBookings(place);
    }

    @Test
    void theCatalogueHasNoPlacesButAPlaceHasItsOwnPage() throws Exception {
        long place = place(NEXT_BOX.getAndIncrement(), "Żuraw", "ARCHITECTURE");

        mockMvc.perform(get("/api/events").param("size", "1000"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[?(@.id == " + place + ")]").isEmpty());
        mockMvc.perform(get("/api/events").param("q", "Żuraw").param("size", "1000"))
                .andExpect(jsonPath("$.content[?(@.id == " + place + ")]").isEmpty());
        mockMvc.perform(get("/api/events/" + place))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.kind").value("PLACE"))
                .andExpect(jsonPath("$.isFree").value(true))
                .andExpect(jsonPath("$.category").value("ARCHITECTURE"))
                .andExpect(jsonPath("$.seatStatus").doesNotExist())
                .andExpect(jsonPath("$.startsAt").doesNotExist());
        mockMvc.perform(post("/api/favorites/" + place).with(user("7").roles("USER")))
                .andExpect(status().isNotFound());
    }

    @Test
    void anOrganizerEventMarkedFreeCostsZeroAndFreeWithAPriceIsABadRequest() throws Exception {
        String startsAt = java.time.Instant.now().plus(java.time.Duration.ofDays(5)).toString();

        mockMvc.perform(post("/api/organizer/events").with(user("42").roles("ORGANIZER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"Лекция\",\"startsAt\":\"" + startsAt + "\",\"capacity\":10,\"isFree\":true}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.isFree").value(true))
                .andExpect(jsonPath("$.price").value(0.0));
        mockMvc.perform(post("/api/organizer/events").with(user("42").roles("ORGANIZER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"Концерт\",\"startsAt\":\"" + startsAt
                                + "\",\"capacity\":10,\"isFree\":true,\"price\":25}"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("FREE_EVENT_PRICE"));
    }

    private MockHttpServletRequestBuilder points(int box) {
        return get("/api/map/points").param("minLat", Integer.toString(box)).param("minLng", "0")
                .param("maxLat", Integer.toString(box + 1)).param("maxLng", "1");
    }

    private long place(int box, String title, String category) {
        jdbc.update("insert into events (kind, title, short_description, category, is_free, latitude, longitude) "
                + "values ('PLACE', ?, 'Описание места', ?, true, ?, 0.5)", title, category, box + 0.5);
        return jdbc.queryForObject("select max(id) from events", Long.class);
    }

    private long event(int box, String title, String price, boolean free, String startsAt, String status) {
        jdbc.update("insert into events (title, starts_at, capacity, organizer_id, status, price, is_free, latitude, longitude) "
                + "values (?, " + startsAt + ", 10, 1, ?, ?::numeric, ?, ?, 0.5)", title, status, price, free, box + 0.5);
        return jdbc.queryForObject("select max(id) from events", Long.class);
    }

    private void assertNoBookings(long eventId) {
        org.assertj.core.api.Assertions.assertThat(
                jdbc.queryForObject("select count(*) from bookings where event_id = ?", Integer.class, eventId))
                .isZero();
    }
}
