package dev.routeforge.common.events;

/**
 * A raw location report from a driver's phone.
 *
 * @param accuracyM  the phone's own estimate of its error, in metres
 * @param timestamp  epoch milliseconds when the reading was taken (not when it arrived)
 */
public record GpsPing(String driverId, double lat, double lon, double accuracyM, long timestamp) {}
