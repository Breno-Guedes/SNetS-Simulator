package grmlsa.csa;

import network.Core;
import network.Link;
import network.Mesh;
import simulationControl.parsers.OthersConfig;

import java.io.Serializable;
import java.util.Locale;
import java.util.Map;

/**
 * Original GBUN guard-band selector. It uses only the network-wide reserved
 * spectrum utilization and the topology threshold table.
 */
public class GBUN implements Serializable {
    private static final long serialVersionUID = 1L;
    private static final int THRESHOLD_DIVISOR = 7;
    private static final double[] COST239_THRESHOLDS =
            {0.35, 0.30, 0.25, 0.20, 0.15, 0.10, 0.05};
    private static final double[] NSFNET_THRESHOLDS =
            {0.49, 0.42, 0.35, 0.28, 0.21, 0.14, 0.07};

    private final double[] thresholds;
    private final boolean enabled;
    private final int minimumGuardBand;
    private final int maximumGuardBand;
    private final long[] histogram = new long[9];
    private long measurements;
    private double utilizationSum;
    private double dataUtilizationSum;
    private double guardBandUtilizationSum;
    private long dataSlotsSum;
    private long guardBandSlotsSum;
    private double lastDecisionUtilization;

    public GBUN(Mesh mesh) {
        OthersConfig config = mesh.getOthersConfig();
        Map<String, String> variables = config == null ? null : config.getVariables();
        enabled = "gbun".equalsIgnoreCase(value(variables, "guardBandPolicy", ""));
        minimumGuardBand = integer(value(variables, "guardBandMinimum", "1"), 1, 8);
        maximumGuardBand = integer(value(variables, "guardBandMaximum", "8"),
                minimumGuardBand, 8);
        String configured = value(variables, "guardBandThresholds", "");
        thresholds = !enabled ? new double[0] : configured.trim().isEmpty()
                ? topologyThresholds(value(variables, "guardBandTopology", ""))
                : parseThresholds(configured);
        if (enabled) validateThresholds(thresholds);
        lastDecisionUtilization = Double.NaN;
    }

    public boolean isEnabled() {
        return enabled;
    }

    /** Returns the network-wide ratio of reserved spectrum slots to capacity. */
    public double networkUtilization(Mesh mesh) {
        return measureUtilization(mesh).reservedUtilization;
    }

    private UtilizationSnapshot measureUtilization(Mesh mesh) {
        long reservedSlots = 0L;
        long dataSlots = 0L;
        long totalSlots = 0L;
        for (Link link : mesh.getLinkList()) {
            for (Core core : link.getCores()) {
                reservedSlots += core.getReservedSlots();
                dataSlots += core.getUsedSlots();
                totalSlots += core.getNumOfSlots();
            }
        }
        long guardBandSlots = reservedSlots - dataSlots;
        if (totalSlots == 0L) {
            return new UtilizationSnapshot(0.0, 0.0, 0.0, dataSlots, guardBandSlots);
        }
        return new UtilizationSnapshot((double) reservedSlots / totalSlots,
                (double) dataSlots / totalSlots, (double) guardBandSlots / totalSlots,
                dataSlots, guardBandSlots);
    }

    /** Preview does not mutate statistics; CompleteSharing calls it per candidate route. */
    public int preview(Mesh mesh) {
        if (!enabled) return mesh.getGuardBand();
        return selectByUtilization(networkUtilization(mesh));
    }

    /** Selects and records one GBUN decision for the request. */
    public int select(Mesh mesh) {
        if (!enabled) return mesh.getGuardBand();
        UtilizationSnapshot snapshot = measureUtilization(mesh);
        int selected = selectByUtilization(snapshot.reservedUtilization);
        record(snapshot, selected);
        return selected;
    }

    private int selectByUtilization(double utilization) {
        int selected = maximumGuardBand;
        for (int index = 0; index < thresholds.length; index++) {
            if (utilization >= thresholds[index]) {
                selected = minimumGuardBand + index;
                break;
            }
        }
        return Math.max(minimumGuardBand, Math.min(maximumGuardBand, selected));
    }

    public double getLastDecisionUtilization() {
        return lastDecisionUtilization;
    }

    public void recordSelection(Mesh mesh, int selectedGuardBand) {
        if (!enabled) return;
        int selected = Math.max(minimumGuardBand, Math.min(maximumGuardBand, selectedGuardBand));
        record(measureUtilization(mesh), selected);
    }

    private void record(UtilizationSnapshot snapshot, int selected) {
        measurements++;
        utilizationSum += snapshot.reservedUtilization;
        dataUtilizationSum += snapshot.dataUtilization;
        guardBandUtilizationSum += snapshot.guardBandUtilization;
        dataSlotsSum += snapshot.dataSlots;
        guardBandSlotsSum += snapshot.guardBandSlots;
        lastDecisionUtilization = snapshot.reservedUtilization;
        histogram[selected]++;
    }

    public String getThresholdsAsString() {
        StringBuilder value = new StringBuilder();
        for (int index = 0; index < thresholds.length; index++) {
            if (index > 0) value.append(',');
            value.append(Double.toString(thresholds[index]));
        }
        return value.toString();
    }

    public double getHysteresisFraction() {
        return 0.0;
    }

    public String getStatistics() {
        return "gbun," + measurements + "," + utilizationSum + "," + histogram[0] + ","
                + histogram[1] + "," + histogram[2] + "," + histogram[3] + ","
                + histogram[4] + "," + histogram[5] + "," + histogram[6] + ","
                + histogram[7] + "," + histogram[8] + "," + dataUtilizationSum + ","
                + guardBandUtilizationSum + "," + dataSlotsSum + "," + guardBandSlotsSum;
    }

    private static double[] topologyThresholds(String topology) {
        String normalized = topology.toLowerCase(Locale.ENGLISH);
        double[] source;
        if (normalized.contains("cost239") || normalized.equals("cost 239")) {
            source = COST239_THRESHOLDS;
        } else if (normalized.contains("nsfnet") || normalized.contains("nsf net")) {
            source = NSFNET_THRESHOLDS;
        } else {
            throw new IllegalArgumentException(
                    "GBUN requires guardBandTopology to be Cost239 or NSFNet");
        }
        double[] scaled = new double[source.length];
        for (int index = 0; index < source.length; index++) {
            scaled[index] = source[index] / THRESHOLD_DIVISOR;
        }
        return scaled;
    }

    private static double[] parseThresholds(String raw) {
        String[] parts = raw.split(",");
        if (parts.length != 7) {
            throw new IllegalArgumentException("GBUN guardBandThresholds must contain 7 values");
        }
        double[] parsed = new double[parts.length];
        for (int index = 0; index < parts.length; index++) {
            parsed[index] = Double.parseDouble(parts[index].trim());
        }
        return parsed;
    }

    private static void validateThresholds(double[] values) {
        for (int index = 0; index < values.length; index++) {
            if (Double.isNaN(values[index]) || values[index] < 0.0 || values[index] > 1.0
                    || (index > 0 && values[index] >= values[index - 1])) {
                throw new IllegalArgumentException(
                        "GBUN thresholds must be descending fractions between 0 and 1");
            }
        }
    }

    private static int integer(String raw, int minimum, int maximum) {
        int parsed = Integer.parseInt(raw);
        if (parsed < minimum || parsed > maximum) {
            throw new IllegalArgumentException("Invalid GBUN guard-band range");
        }
        return parsed;
    }

    private static String value(Map<String, String> variables, String key, String fallback) {
        if (variables == null) return fallback;
        String result = variables.get(key);
        return result == null ? fallback : result;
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
}
