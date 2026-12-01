package com.example.eventsbooking.map;

import com.example.eventsbooking.event.Event;
import com.example.eventsbooking.event.EventRepository;
import com.example.eventsbooking.event.PlaceCategory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Loads the free places of src/main/resources/seed/free-places-trojmiasto.json (made by
 * scripts/import-free-places.py from OpenStreetMap). Idempotent: a place is found again by its source_ref and updated,
 * so a restart or a new seed never duplicates it. Places that left the seed stay (they may have been linked to).
 */
@Component
public class FreePlacesSeeder implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(FreePlacesSeeder.class);
    static final String SEED = "seed/free-places-trojmiasto.json";

    private final EventRepository events;
    private final TransactionTemplate transaction;
    private final boolean enabled;

    public FreePlacesSeeder(EventRepository events, TransactionTemplate transaction,
            @Value("${app.seed.free-places.enabled:true}") boolean enabled) {
        this.events = events;
        this.transaction = transaction;
        this.enabled = enabled;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (enabled) {
            seed();
        }
    }

    /** Adds the places that are new and updates the ones already there; returns how many places the seed has. */
    public int seed() {
        JsonNode seed = read();
        List<JsonNode> places = new ArrayList<>();
        seed.get("places").forEach(places::add);
        transaction.executeWithoutResult(status -> {
            Map<String, Event> existing = events.findBySourceRefIn(
                            places.stream().map(place -> place.get("ref").asString()).toList()).stream()
                    .collect(Collectors.toMap(Event::getSourceRef, Function.identity()));
            for (JsonNode place : places) {
                String ref = place.get("ref").asString();
                String title = place.get("title").asString();
                PlaceCategory category = PlaceCategory.valueOf(place.get("category").asString());
                BigDecimal latitude = place.get("latitude").decimalValue();
                BigDecimal longitude = place.get("longitude").decimalValue();
                String description = place.get("shortDescription").asString();
                Event found = existing.get(ref);
                if (found == null) {
                    events.save(Event.place(ref, title, category, latitude, longitude, description));
                } else {
                    found.updatePlace(title, category, latitude, longitude, description);
                }
            }
        });
        log.info("Free places seed: {} places, OpenStreetMap data of {}", places.size(), seed.get("osmDataAt").asString());
        return places.size();
    }

    private static JsonNode read() {
        try (InputStream in = new ClassPathResource(SEED).getInputStream()) {
            return JsonMapper.builder().build().readTree(in);
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read " + SEED, e);
        }
    }
}
