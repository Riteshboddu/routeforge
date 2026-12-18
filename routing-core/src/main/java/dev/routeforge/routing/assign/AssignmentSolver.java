package dev.routeforge.routing.assign;

import com.google.ortools.Loader;
import com.google.ortools.linearsolver.MPConstraint;
import com.google.ortools.linearsolver.MPObjective;
import com.google.ortools.linearsolver.MPSolver;
import com.google.ortools.linearsolver.MPVariable;
import dev.routeforge.common.geo.GeoMath;
import java.util.HashMap;
import java.util.Map;

/**
 * Driver-to-route assignment as an integer linear program (ILP).
 *
 * <h2>Formulation</h2>
 * <pre>
 * Variables   x[d][r] in {0,1}   1 if driver d takes route r
 *             u[r]    in {0,1}   1 if route r stays unassigned this round
 *
 * Minimize    sum_{d,r} pickup(d,r) * x[d][r]  +  M * sum_r u[r]
 *
 * Subject to  sum_d x[d][r] + u[r] = 1    for every route r   (each route covered once, or skipped)
 *             sum_r x[d][r]       <= 1    for every driver d  (one route per driver at a time)
 *             x[d][r] = 0  if capacity(d) < load(r)
 *                          or shiftRemaining(d) < duration(r)
 *                          or pickup(d,r) > maxPickup             (we simply never create those variables)
 * </pre>
 * pickup(d, r) is the distance from the driver to the start of the route. M is larger than
 * any possible pickup distance, so the solver assigns as many routes as it can first, and
 * only then minimizes driving.
 *
 * <h2>Interview notes</h2>
 * <ul>
 *   <li>Without the side constraints this is the classic assignment problem, which the
 *       Hungarian algorithm solves in O(n^3). Its constraint matrix is "totally unimodular",
 *       so even the LP relaxation has an integer optimum. Writing it as an ILP lets us add
 *       business rules (shift, capacity, max distance) by adding lines, not new algorithms.</li>
 *   <li>The solver is SCIP (bundled with OR-Tools); CBC is the fallback.</li>
 *   <li>The "u" slack variables keep the model feasible when there are more routes than
 *       drivers: leftover routes wait for the next round.</li>
 * </ul>
 */
public final class AssignmentSolver {
    static {
        Loader.loadNativeLibraries();
    }

    private final double detourFactor;

    public AssignmentSolver(double detourFactor) {
        this.detourFactor = detourFactor;
    }

    /** @return routeId to driverId, for every route that could be assigned */
    public Map<String, String> solve(AssignmentProblem p) {
        Map<String, String> result = new HashMap<>();
        if (p.drivers().isEmpty() || p.routes().isEmpty()) return result;

        MPSolver solver = MPSolver.createSolver("SCIP");
        if (solver == null) solver = MPSolver.createSolver("CBC");
        if (solver == null) throw new IllegalStateException("No MIP solver available in OR-Tools");
        try {
            int nd = p.drivers().size(), nr = p.routes().size();
            double bigM = p.maxPickupM() * 10 + 1;
            MPVariable[][] x = new MPVariable[nd][nr];
            MPObjective objective = solver.objective();

            MPConstraint[] routeCovered = new MPConstraint[nr];
            for (int r = 0; r < nr; r++) {
                routeCovered[r] = solver.makeConstraint(1, 1, "cover_" + r);
                MPVariable u = solver.makeBoolVar("u_" + r);
                routeCovered[r].setCoefficient(u, 1);
                objective.setCoefficient(u, bigM);
            }
            for (int d = 0; d < nd; d++) {
                var drv = p.drivers().get(d);
                MPConstraint oneRoute = solver.makeConstraint(0, 1, "driver_" + d);
                for (int r = 0; r < nr; r++) {
                    var route = p.routes().get(r);
                    double pickup = GeoMath.haversineMeters(drv.position(), route.start()) * detourFactor;
                    boolean feasible = drv.capacity() >= route.load()
                            && drv.shiftRemainingS() >= route.durationS()
                            && pickup <= p.maxPickupM();
                    if (!feasible) continue; // x[d][r] fixed to 0 by not existing
                    x[d][r] = solver.makeBoolVar("x_" + d + "_" + r);
                    objective.setCoefficient(x[d][r], pickup);
                    oneRoute.setCoefficient(x[d][r], 1);
                    routeCovered[r].setCoefficient(x[d][r], 1);
                }
            }
            objective.setMinimization();

            MPSolver.ResultStatus status = solver.solve();
            if (status != MPSolver.ResultStatus.OPTIMAL && status != MPSolver.ResultStatus.FEASIBLE) {
                return result; // cannot happen thanks to the u slacks, but be defensive
            }
            for (int d = 0; d < nd; d++) {
                for (int r = 0; r < nr; r++) {
                    if (x[d][r] != null && x[d][r].solutionValue() > 0.5) {
                        result.put(p.routes().get(r).routeId(), p.drivers().get(d).driverId());
                    }
                }
            }
            return result;
        } finally {
            solver.delete(); // free native memory right away
        }
    }
}
