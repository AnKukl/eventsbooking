-- Free places (PLACE) and free events on the map. A place is a row of events with kind = 'PLACE': a point with a
-- category that anyone may visit for free. It has no date, capacity or organizer and is never booked.

ALTER TABLE events ADD COLUMN kind VARCHAR(16) NOT NULL DEFAULT 'EVENT';
ALTER TABLE events ADD CONSTRAINT ck_events_kind CHECK (kind IN ('EVENT', 'PLACE'));

-- "Free" means a price of 0. Existing events with price 0 were free all along.
ALTER TABLE events ADD COLUMN is_free BOOLEAN NOT NULL DEFAULT FALSE;
UPDATE events SET is_free = TRUE WHERE price = 0;
ALTER TABLE events ADD CONSTRAINT ck_events_free_price CHECK (NOT is_free OR price IS NULL OR price = 0);

ALTER TABLE events ADD COLUMN category VARCHAR(32);
ALTER TABLE events ADD CONSTRAINT ck_events_category
    CHECK (category IS NULL OR category IN ('VIEWPOINT', 'FAIR', 'ARCHITECTURE', 'CULTURE', 'OTHER'));

-- Where a seeded place came from ("osm:node/123"): the seed updates its own rows instead of adding them again.
ALTER TABLE events ADD COLUMN source_ref VARCHAR(64);
ALTER TABLE events ADD CONSTRAINT uq_events_source_ref UNIQUE (source_ref);

-- An event keeps needing a date, a capacity and an organizer; a place needs none of them, but a category, a point and
-- to be free. Latitude and longitude already exist (V18) with their range check.
ALTER TABLE events ALTER COLUMN starts_at DROP NOT NULL;
ALTER TABLE events ALTER COLUMN capacity DROP NOT NULL;
ALTER TABLE events ALTER COLUMN organizer_id DROP NOT NULL;
ALTER TABLE events ADD CONSTRAINT ck_events_event_fields CHECK (
    kind <> 'EVENT' OR (starts_at IS NOT NULL AND capacity IS NOT NULL AND organizer_id IS NOT NULL));
ALTER TABLE events ADD CONSTRAINT ck_events_place_fields CHECK (
    kind <> 'PLACE' OR (category IS NOT NULL AND latitude IS NOT NULL AND is_free AND price IS NULL));

-- the map asks for published points inside a box
CREATE INDEX idx_events_map ON events (latitude, longitude) WHERE latitude IS NOT NULL AND status = 'PUBLISHED';
