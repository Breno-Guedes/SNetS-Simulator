package grmlsa.csa;

import network.Link;
import network.Mesh;
import network.Core;
import grmlsa.Route;
import simulationControl.parsers.OthersConfig;

import java.io.Serializable;
import java.util.Locale;
import java.util.Map;

/**
 * Routing, Adaptive Guard-band and Evaluation (REGE).
 *
 * REGE selects a preferred guard-band width from network utilization, ranks
 * candidate routes by congestion, fragmentation and physical impact, and
 * evaluates feasible route/guard-band/spectrum combinations. Complete Sharing
 * remains responsible for the RMLSA allocation flow.
 */
public class REGE implements Serializable {

    private static final long serialVersionUID = 1L;
    /*
     * Thresholds used to be duplicated here by topology. They are now read
     * only from guardBandThresholds in the simulation's others configuration.
     * Keeping the former values commented documents the removed defaults:
     * Cost239: 0.35, 0.30, 0.25, 0.20, 0.15, 0.10, 0.05
     * NSFNet:   0.49, 0.42, 0.35, 0.28, 0.21, 0.14, 0.07
     */

    private final String policy;
    private final String strategy;
    private final String routeSelectionStrategy;
    private final double[] thresholds;
    private final int minimumGuardBand;
    private final int maximumGuardBand;
    private final boolean adaptiveRouteSearch;
    private final int initialRouteCount;
    private final int maximumRouteCount;
    private final int routeExpansionStep;
    private final int fixedGuardBand;
    private final double hysteresisFraction;
    private final double hotspotWeight;
    private final double congestionCostWeight;
    private final double fragmentationCostWeight;
    private final double physicalImpactCostWeight;
    private final long[] histogram = new long[9];
    private long measurements;
    private double utilizationSum;
    private double dataUtilizationSum;
    private double guardBandUtilizationSum;
    private long dataSlotsSum;
    private long guardBandSlotsSum;
    private double lastDecisionUtilization;
    private int lastSelectedGuardBand;

    public REGE(Mesh mesh) {
        OthersConfig config = mesh.getOthersConfig();
        Map<String, String> variables = config == null ? null : config.getVariables();
        policy = value(variables, "guardBandPolicy", "fixed").toLowerCase(Locale.ENGLISH);
        strategy = value(variables, "guardBandStrategy", "thresholds")
                .toLowerCase(Locale.ENGLISH);
        if (!"thresholds".equals(strategy) && !"minimum-feasible".equals(strategy)
                && !"threshold-guided-feasible".equals(strategy)) {
            throw new IllegalArgumentException(
                    "guardBandStrategy must be thresholds, minimum-feasible, "
                            + "or threshold-guided-feasible");
        }
        routeSelectionStrategy = value(variables, "guardBandRouteStrategy", "lowest-spectrum")
                .toLowerCase(Locale.ENGLISH);
        if (!"lowest-spectrum".equals(routeSelectionStrategy)
                && !"congestion-fragmentation".equals(routeSelectionStrategy)) {
            throw new IllegalArgumentException(
                    "guardBandRouteStrategy must be lowest-spectrum or congestion-fragmentation");
        }
        minimumGuardBand = boundedInt(value(variables, "guardBandMinimum", "1"), 1, 8);
        maximumGuardBand = boundedInt(value(variables, "guardBandMaximum", "8"),
                minimumGuardBand, 8);
        adaptiveRouteSearch = Boolean.parseBoolean(
                value(variables, "guardBandAdaptiveRoutes", "false"));
        initialRouteCount = boundedInt(value(variables, "guardBandInitialRoutes", "3"), 1, 15);
        maximumRouteCount = boundedInt(value(variables, "guardBandMaximumRoutes", "7"),
                initialRouteCount, 15);
        routeExpansionStep = boundedInt(value(variables, "guardBandRouteExpansionStep", "2"),
                1, 15);
        fixedGuardBand = optionalInt(variables, "fixedGuardBand", -1, 0, 8);
        hysteresisFraction = boundedFraction(value(variables, "guardBandHysteresis", "0.05"));
        hotspotWeight = boundedFraction(value(variables, "guardBandHotspotWeight", "0.25"));
        congestionCostWeight = boundedUnit(value(variables, "guardBandCongestionWeight", "0.5"));
        fragmentationCostWeight = boundedUnit(value(variables,
                "guardBandFragmentationWeight", "0.5"));
        physicalImpactCostWeight = boundedUnit(value(variables,
                "guardBandPhysicalImpactWeight", "0.0"));
        if (congestionCostWeight + fragmentationCostWeight
                + physicalImpactCostWeight <= 0.0) {
            throw new IllegalArgumentException(
                    "At least one route cost weight must be greater than zero");
        }
        thresholds = isRegePolicy(policy) && usesThresholds()
                ? parseThresholds(variables) : new double[0];
        lastDecisionUtilization = Double.NaN;
        lastSelectedGuardBand = maximumGuardBand;
    }

    public boolean isEnabled() {
        return isRegePolicy(policy);
    }

    private static boolean isRegePolicy(String value) {
        return "rege".equals(value) || "rage".equals(value);
    }

    public boolean usesMinimumFeasible() {
        return isEnabled() && ("minimum-feasible".equals(strategy)
                || "threshold-guided-feasible".equals(strategy));
    }

    public boolean usesThresholdGuidedFeasible() {
        return isEnabled() && "threshold-guided-feasible".equals(strategy);
    }

    public boolean usesCongestionFragmentationRouteSelection() {
        return usesMinimumFeasible()
                && "congestion-fragmentation".equals(routeSelectionStrategy);
    }

    public double getCongestionCostWeight() {
        return congestionCostWeight;
    }

    public double getFragmentationCostWeight() {
        return fragmentationCostWeight;
    }

    public double getPhysicalImpactCostWeight() {
        return physicalImpactCostWeight;
    }

    public double getHotspotWeight() {
        return hotspotWeight;
    }

    public int getMinimumGuardBand() {
        return minimumGuardBand;
    }

    public int getMaximumGuardBand() {
        return maximumGuardBand;
    }

    public boolean usesAdaptiveRouteSearch() {
        return isEnabled() && adaptiveRouteSearch;
    }

    public int getInitialRouteCount() {
        return initialRouteCount;
    }

    public int getMaximumRouteCount() {
        return maximumRouteCount;
    }

    public int getRouteExpansionStep() {
        return routeExpansionStep;
    }

    /**
     * Computes a route-specific choice without updating counters or hysteresis
     * state. This lets RMLSA evaluate several candidate routes fairly.
     */
    public int preview(Mesh mesh, Route route) {
        UtilizationSnapshot snapshot = measureUtilization(route);
        if (!isEnabled()) {
            return fixedGuardBand >= 0 ? fixedGuardBand : mesh.getGuardBand();
        }
        if (usesMinimumFeasible()) {
            return usesThresholdGuidedFeasible()
                    ? selectForUtilization(snapshot.reservedUtilization)
                    : minimumGuardBand;
        }
        return selectForUtilization(snapshot.reservedUtilization);
    }

    /** Selects and records a guard band using only links in the selected route. */
    public int select(Mesh mesh, Route route) {
        UtilizationSnapshot snapshot = measureUtilization(route);
        double utilization = snapshot.reservedUtilization;
        int selected = isEnabled() && usesThresholds()
                ? selectForUtilization(utilization)
                : isEnabled() ? minimumGuardBand
                : fixedGuardBand >= 0 ? fixedGuardBand : mesh.getGuardBand();
        recordMeasurement(snapshot, utilization, selected);
        return selected;
    }

    /** Records the outcome of a route-aware minimum-feasible search. */
    public void recordSelection(Mesh mesh, Route route, int selectedGuardBand) {
        UtilizationSnapshot snapshot = measureUtilization(route);
        double utilization = snapshot.reservedUtilization;
        int selected = clamp(selectedGuardBand, minimumGuardBand, maximumGuardBand);
        recordMeasurement(snapshot, utilization, selected);
    }

    private void recordMeasurement(UtilizationSnapshot snapshot, double utilization,
                                   int selected) {
        lastDecisionUtilization = utilization;
        measurements++;
        utilizationSum += utilization;
        dataUtilizationSum += snapshot.dataUtilization;
        guardBandUtilizationSum += snapshot.guardBandUtilization;
        dataSlotsSum += snapshot.dataSlots;
        guardBandSlotsSum += snapshot.guardBandSlots;

        lastSelectedGuardBand = selected;
        histogram[selected]++;
    }

    /*
     * Former network-wide selector, retained as requested for comparison:
     *
     * public int select(Mesh mesh) {
     *     UtilizationSnapshot snapshot = measureUtilization(mesh);
     *     double utilization = snapshot.reservedUtilization;
     *     lastDecisionUtilization = utilization;
     *     measurements++;
     *     utilizationSum += utilization;
     *     dataUtilizationSum += snapshot.dataUtilization;
     *     guardBandUtilizationSum += snapshot.guardBandUtilization;
     *     dataSlotsSum += snapshot.dataSlots;
     *     guardBandSlotsSum += snapshot.guardBandSlots;
     *
     *     int selected;
     *     if (isEnabled()) {
     *         selected = measurements == 1
     *                 ? selectByThresholds(utilization, thresholds, minimumGuardBand,
     *                         maximumGuardBand)
     *                 : selectWithHysteresis(utilization, thresholds, minimumGuardBand,
     *                         maximumGuardBand, lastSelectedGuardBand, hysteresisFraction);
     *     } else {
     *         selected = fixedGuardBand >= 0 ? fixedGuardBand : mesh.getGuardBand();
     *     }
     *     lastSelectedGuardBand = selected;
     *     histogram[selected]++;
     *     return selected;
     * }
     */

    private int selectForUtilization(double utilization) {
        return measurements == 0
                ? selectByThresholds(utilization, thresholds, minimumGuardBand, maximumGuardBand)
                : selectWithHysteresis(utilization, thresholds, minimumGuardBand,
                        maximumGuardBand, lastSelectedGuardBand, hysteresisFraction);
    }

    public double networkUtilization(Mesh mesh) {
        return measureUtilization(mesh).reservedUtilization;
    }

    private UtilizationSnapshot measureUtilization(Mesh mesh) {
        if (mesh.getLinkList().isEmpty()) {
            return new UtilizationSnapshot(0.0, 0.0, 0.0, 0L, 0L);
        }

        double reservedUtilizationSum = 0.0;
        double dataUtilizationSum = 0.0;
        double guardBandUtilizationSum = 0.0;
        double maxLinkUtilization = 0.0;
        long dataSlots = 0L;
        long guardBandSlots = 0L;
        for (Link link : mesh.getLinkList()) {
            int reservedSlots = 0;
            int usedSlots = 0;
            int totalSlots = 0;
            for (Core core : link.getCores()) {
                reservedSlots += core.getReservedSlots();
                usedSlots += core.getUsedSlots();
                totalSlots += core.getNumOfSlots();
            }
            dataSlots += usedSlots;
            guardBandSlots += reservedSlots - usedSlots;
            if (totalSlots > 0) {
               double linkReservedUtilization = (double) reservedSlots / totalSlots;

               reservedUtilizationSum += linkReservedUtilization;
               maxLinkUtilization = Math.max(maxLinkUtilization, linkReservedUtilization);

               dataUtilizationSum += (double) usedSlots / totalSlots;
               guardBandUtilizationSum += (double) (reservedSlots - usedSlots) / totalSlots;
            }

        }
        int linkCount = mesh.getLinkList().size();

        double meanReservedUtilization = reservedUtilizationSum / linkCount;
        double decisionUtilization =
        (1.0 - hotspotWeight) * meanReservedUtilization
        + hotspotWeight * maxLinkUtilization;

        return new UtilizationSnapshot(decisionUtilization,
           dataUtilizationSum / linkCount, guardBandUtilizationSum / linkCount,
           dataSlots, guardBandSlots);

    }

    private UtilizationSnapshot measureUtilization(Route route) {
        if (route == null || route.getLinkList().isEmpty()) {
            return new UtilizationSnapshot(0.0, 0.0, 0.0, 0L, 0L);
        }

        double reservedUtilizationSum = 0.0;
        double dataUtilizationSum = 0.0;
        double guardBandUtilizationSum = 0.0;
        double maxLinkUtilization = 0.0;
        long dataSlots = 0L;
        long guardBandSlots = 0L;
        int linkCount = 0;
        for (Link link : route.getLinkList()) {
            int reservedSlots = 0;
            int usedSlots = 0;
            int totalSlots = 0;
            for (Core core : link.getCores()) {
                reservedSlots += core.getReservedSlots();
                usedSlots += core.getUsedSlots();
                totalSlots += core.getNumOfSlots();
            }
            if (totalSlots <= 0) {
                continue;
            }

            double linkReservedUtilization = (double) reservedSlots / totalSlots;
            reservedUtilizationSum += linkReservedUtilization;
            maxLinkUtilization = Math.max(maxLinkUtilization, linkReservedUtilization);
            dataUtilizationSum += (double) usedSlots / totalSlots;
            guardBandUtilizationSum += (double) (reservedSlots - usedSlots) / totalSlots;
            dataSlots += usedSlots;
            guardBandSlots += reservedSlots - usedSlots;
            linkCount++;
        }

        if (linkCount == 0) {
            return new UtilizationSnapshot(0.0, 0.0, 0.0, dataSlots, guardBandSlots);
        }
        double meanReservedUtilization = reservedUtilizationSum / linkCount;
        double decisionUtilization = (1.0 - hotspotWeight) * meanReservedUtilization
                + hotspotWeight * maxLinkUtilization;
        return new UtilizationSnapshot(decisionUtilization,
                dataUtilizationSum / linkCount, guardBandUtilizationSum / linkCount,
                dataSlots, guardBandSlots);
    }

    public double getLastDecisionUtilization() {
        return lastDecisionUtilization;
    }

    public String getThresholdsAsString() {
        StringBuilder result = new StringBuilder();
        for (int i = 0; i < thresholds.length; i++) {
            if (i > 0) {
                result.append(',');
            }
            result.append(Double.toString(thresholds[i]));
        }
        return result.toString();
    }

    private boolean usesThresholds() {
        return "thresholds".equals(strategy) || usesThresholdGuidedFeasible();
    }

    public double getHysteresisFraction() {
        return hysteresisFraction;
    }

    public String getStatistics() {
        return policy + "," + measurements + "," + utilizationSum + "," + histogram[0] + ","
                + histogram[1] + "," + histogram[2] + "," + histogram[3] + "," + histogram[4] + ","
                + histogram[5] + "," + histogram[6] + "," + histogram[7] + "," + histogram[8]
                + "," + dataUtilizationSum + "," + guardBandUtilizationSum + ","
                + dataSlotsSum + "," + guardBandSlotsSum;
    }

    private static final class UtilizationSnapshot {
        private final double reservedUtilization;
        private final double dataUtilization;
        private final double guardBandUtilization;
        private final long dataSlots;
        private final long guardBandSlots;

        private UtilizationSnapshot(double reservedUtilization, double dataUtilization,
                                    double guardBandUtilization, long dataSlots,
                                    long guardBandSlots) {
            this.reservedUtilization = reservedUtilization;
            this.dataUtilization = dataUtilization;
            this.guardBandUtilization = guardBandUtilization;
            this.dataSlots = dataSlots;
            this.guardBandSlots = guardBandSlots;
        }
    }

    public static int selectByThresholds(double utilization, double[] thresholds,
                                         int minimumGuardBand, int maximumGuardBand) {
        // Thresholds are strictly descending: crossing higher utilization
        // boundaries maps to progressively smaller guard-band classes.
        for (int i = 0; i < thresholds.length; i++) {
            if (utilization >= thresholds[i]) {
                return clamp(i + 1, minimumGuardBand, maximumGuardBand);
            }
        }
        return maximumGuardBand;
    }

    /**
     * Applies a small dead band around a single class boundary to avoid changing
     * guard-band size in response to tiny utilization fluctuations. Large changes
     * in utilization still take effect immediately.
     */
    public static int selectWithHysteresis(double utilization, double[] thresholds,
                                           int minimumGuardBand, int maximumGuardBand,
                                           int previousGuardBand, double hysteresisFraction) {
        int target = selectByThresholds(utilization, thresholds, minimumGuardBand,
                maximumGuardBand);
        if (previousGuardBand < minimumGuardBand || previousGuardBand > maximumGuardBand
                || Math.abs(target - previousGuardBand) != 1 || hysteresisFraction <= 0.0) {
            return target;
        }

        int boundaryIndex = Math.min(target, previousGuardBand) - 1;
        if (boundaryIndex < 0 || boundaryIndex >= thresholds.length) {
            return target;
        }
        double boundary = thresholds[boundaryIndex];
        double interval = Double.POSITIVE_INFINITY;
        if (boundaryIndex > 0) {
            interval = Math.min(interval, thresholds[boundaryIndex - 1] - boundary);
        }
        if (boundaryIndex + 1 < thresholds.length) {
            interval = Math.min(interval, boundary - thresholds[boundaryIndex + 1]);
        }
        double deadBand = interval * hysteresisFraction;
        return Math.abs(utilization - boundary) <= deadBand ? previousGuardBand : target;
    }

    private static double[] parseThresholds(Map<String, String> variables) {
        /* Previous topology-based defaults were removed to make the simulation
         * configuration the single source of threshold values.
         * String defaults = topology-specific Cost239/NSFNet values;
         */
        String raw = value(variables, "guardBandThresholds", null);
        if (raw == null) {
            throw new IllegalArgumentException(
                    "REGE requires guardBandThresholds in the others configuration");
        }
        String[] parts = raw.split(",");
        if (parts.length != 7) {
            throw new IllegalArgumentException(
                    "guardBandThresholds must contain exactly 7 values");
        }
        double[] result = new double[7];
        for (int i = 0; i < parts.length; i++) {
            result[i] = Double.parseDouble(parts[i].trim());
            if (!Double.isFinite(result[i]) || result[i] < 0.0 || result[i] > 1.0) {
                throw new IllegalArgumentException(
                        "guardBandThresholds must contain fractions between 0 and 1");
            }
            if (i > 0 && result[i] >= result[i - 1]) {
                throw new IllegalArgumentException(
                        "guardBandThresholds must be strictly descending");
            }
        }
        return result;
    }

    private static double boundedFraction(String value) {
        double fraction = Double.parseDouble(value);
        if (!Double.isFinite(fraction) || fraction < 0.0 || fraction >= 0.5) {
            throw new IllegalArgumentException(
                    "guardBandHysteresis must be a fraction in the range [0, 0.5)");
        }
        return fraction;
    }

    private static double boundedUnit(String value) {
        double weight = Double.parseDouble(value);
        if (!Double.isFinite(weight) || weight < 0.0 || weight > 1.0) {
            throw new IllegalArgumentException(
                    "Route cost weights must be finite values in the range [0, 1]");
        }
        return weight;
    }

    private static String value(Map<String, String> variables, String key, String defaultValue) {
        if (variables == null || variables.get(key) == null) {
            return defaultValue;
        }
        return variables.get(key);
    }

    private static int boundedInt(String value, int minimum, int maximum) {
        return clamp(Integer.parseInt(value), minimum, maximum);
    }

    private static int optionalInt(Map<String, String> variables, String key,
                                   int defaultValue, int minimum, int maximum) {
        if (variables == null || variables.get(key) == null) {
            return defaultValue;
        }
        return boundedInt(variables.get(key), minimum, maximum);
    }

    private static int clamp(int value, int minimum, int maximum) {
        return Math.max(minimum, Math.min(maximum, value));
    }
}
