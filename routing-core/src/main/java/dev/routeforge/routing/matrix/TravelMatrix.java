package dev.routeforge.routing.matrix;

/**
 * Pairwise travel costs between n points. Index 0 is always the depot (hub).
 * Integers because OR-Tools' routing solver works on whole numbers.
 *
 * @param distanceM  distanceM[i][j] = metres from point i to point j
 * @param durationS  durationS[i][j] = seconds from point i to point j
 */
public record TravelMatrix(long[][] distanceM, long[][] durationS) {
    public int size() { return distanceM.length; }
}
