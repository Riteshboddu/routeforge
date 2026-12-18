package dev.routeforge.common.events;

/** A Kalman-smoothed position published by the telemetry service. */
public record DriverLocation(String driverId, double lat, double lon, double speedMps, long timestamp) {}
