package com.example.eventsbooking.map;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.time.Clock;
import java.util.List;
import java.util.concurrent.TimeUnit;

/** The points of the map inside the visible box. Public and the same for everyone, like the catalogue. */
@RestController
@RequestMapping("/api/map")
class MapController {

    /** A dense box (all of Trójmiasto zoomed out) stays well under this; the map asks again after zooming in. */
    static final int MAX_POINTS = 500;

    private final MapPointRepository points;
    private final Clock clock;

    MapController(MapPointRepository points, Clock clock) {
        this.points = points;
        this.clock = clock;
    }

    /**
     * Places and upcoming published events with a point inside [minLat, maxLat] × [minLng, maxLng]. {@code freeOnly}
     * leaves out events that cost money (places are always free). A box outside the Earth or turned inside out is a 400.
     */
    @GetMapping("/points")
    ResponseEntity<List<MapPointResponse>> points(@RequestParam double minLat, @RequestParam double minLng,
            @RequestParam double maxLat, @RequestParam double maxLng,
            @RequestParam(defaultValue = "false") boolean freeOnly) {
        MapBox box = new MapBox(minLat, minLng, maxLat, maxLng);
        String problem = box.problem();
        if (problem != null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, problem);
        }
        return ResponseEntity.ok()
                .cacheControl(CacheControl.maxAge(5, TimeUnit.MINUTES).cachePublic())
                .body(points.find(box, freeOnly, clock.instant(), MAX_POINTS));
    }
}
