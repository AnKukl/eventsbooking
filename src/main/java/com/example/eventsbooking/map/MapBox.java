package com.example.eventsbooking.map;

/** The visible part of the map. Valid when it lies on the Earth and its minimum is not above its maximum. */
record MapBox(double minLat, double minLng, double maxLat, double maxLng) {

    /** What is wrong with the box, or null when it is fine. */
    String problem() {
        if (!within(minLat, 90) || !within(maxLat, 90)) {
            return "minLat and maxLat must be between -90 and 90";
        }
        if (!within(minLng, 180) || !within(maxLng, 180)) {
            return "minLng and maxLng must be between -180 and 180";
        }
        if (minLat > maxLat) {
            return "minLat must not be greater than maxLat";
        }
        if (minLng > maxLng) {
            return "minLng must not be greater than maxLng";
        }
        return null;
    }

    private static boolean within(double value, double limit) {
        return Double.isFinite(value) && value >= -limit && value <= limit;
    }
}
