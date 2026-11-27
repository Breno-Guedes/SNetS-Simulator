package network;

import grmlsa.Route;
import grmlsa.csa.GBUN;
import grmlsa.csa.REGE;
import request.RequestForConnection;
import simulationControl.parsers.OthersConfig;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.zip.GZIPOutputStream;

/**
 * Optional exporter for one complete GUARDIAN dataset per topology.
 *
 * All simulations for a topology share one output stream. The load and
 * replication columns identify the source simulation for each row.
 */
public final class DatasetExporter implements AutoCloseable {
    private static final String INPUT_AND_LABEL_HEADER =
            "max_link_slots_used,max_link_util,max_link_active_circuits,route_hops,"
                    + "route_free_slots,network_util,modulation,modulation_bits,snr_db,"
                    + "guard_band";
    private static final String DIAGNOSTIC_HEADER =
            ",topology,load_erlangs,replication,seed,request_id,arrival_time,src,dst,"
                    + "bitrate_gbps,route_nodes,route_km,data_slots,first_slot,"
                    + "gbun_decision_util,snr_db_selection,is_transient,max_link_total_slots";

    private static final Map<String, SharedOutput> OUTPUTS = new HashMap<>();
    private static boolean shutdownHookInstalled;

    private final boolean enabled;
    private final boolean includeTransient;
    private final String format;
    private final String captureState;
    private final double samplingRate;
    private final Random random;
    private final String topology;
    private final int loadPoint;
    private final int replication;
    private final long seed;
    private final REGE rege;
    private final GBUN gbun;
    private final SharedOutput sharedOutput;
    private long rows;
    private final long[] histogram = new long[9];

    public DatasetExporter(Mesh mesh, int loadPoint, int replication) {
        OthersConfig config = mesh.getOthersConfig();
        Map<String, String> variables = config == null ? null : config.getVariables();
        boolean configuredEnabled = bool(variables, "datasetExport.enabled", false);
        includeTransient = bool(variables, "datasetExport.includeTransient", true);
        boolean writeDiagnostics = bool(variables, "datasetExport.writeDiagnostics", true);
        format = value(variables, "datasetExport.format", "csv").toLowerCase(Locale.ENGLISH);
        captureState = value(variables, "datasetExport.captureState", "BEFORE_ALLOCATION")
                .toUpperCase(Locale.ENGLISH);
        samplingRate = boundedDouble(value(variables, "datasetExport.samplingRate", "1.0"), 0.0, 1.0);
        seed = longValue(value(variables, "datasetExport.seed", "0"));
        random = new Random(seed);
        topology = value(variables, "guardBandTopology", "unknown");
        this.loadPoint = loadPoint;
        this.replication = replication;
        String guardBandPolicy = value(variables, "guardBandPolicy", "");
        boolean regeConfigured = "rege".equalsIgnoreCase(guardBandPolicy)
                || "rage".equalsIgnoreCase(guardBandPolicy);
        boolean gbunConfigured = "gbun".equalsIgnoreCase(guardBandPolicy);
        rege = configuredEnabled && regeConfigured ? new REGE(mesh) : null;
        gbun = configuredEnabled && gbunConfigured ? new GBUN(mesh) : null;
        enabled = (rege != null && rege.isEnabled()) || (gbun != null && gbun.isEnabled());
        String defaultOutput = gbun != null
                ? "simulations" + java.io.File.separator + "GBUN" + java.io.File.separator + "datasets"
                : "simulations" + java.io.File.separator + "REGE" + java.io.File.separator + "datasets";
        Path outputDirectory = Paths.get(value(variables, "datasetExport.outputDir", defaultOutput));
        NetworkShape networkShape = networkShape(mesh);
        String thresholds = gbun != null ? gbun.getThresholdsAsString()
                : rege != null ? rege.getThresholdsAsString() : "";
        double hysteresis = gbun != null ? gbun.getHysteresisFraction()
                : rege != null ? rege.getHysteresisFraction() : 0.0;
        sharedOutput = enabled
                ? getSharedOutput(outputDirectory, topology, format, writeDiagnostics,
                        networkShape.coresPerLink, networkShape.slotsPerCore,
                        networkShape.maxSlotsPerLink, thresholds, hysteresis)
                : null;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public boolean capturesBeforeAllocation() {
        return "BEFORE_ALLOCATION".equals(captureState);
    }

    public boolean capturesAfterAllocation() {
        return "AFTER_ALLOCATION".equals(captureState);
    }

    public void record(RequestForConnection request, Circuit circuit, Mesh mesh, boolean transientState)
            throws IOException {
        if (!enabled || (transientState && !includeTransient) || random.nextDouble() > samplingRate) {
            return;
        }
        RouteStats stats = routeStats(circuit, mesh);
        double networkUtil = gbun != null
                ? gbun.networkUtilization(mesh) : rege.networkUtilization(mesh);
        String modulation = circuit.getModulation() == null ? "" : circuit.getModulation().getName();
        double bits = circuit.getModulation() == null ? Double.NaN
                : circuit.getModulation().getBitsPerSymbol();
        int[] spectrum = circuit.getSpectrumAssigned();
        int dataSlots = spectrum == null ? 0 : spectrum[1] - spectrum[0] + 1;
        StringBuilder line = new StringBuilder();
        append(line, stats.maxUsed);
        append(line, stats.maxUtil);
        append(line, stats.maxCircuits);
        append(line, circuit.getRoute().getHops());
        append(line, stats.freeSlots);
        append(line, networkUtil);
        append(line, modulation);
        append(line, bits);
        append(line, circuit.getSNR());
        append(line, circuit.getGuardBand());
        if (sharedOutput.diagnostics) {
            append(line, topology);
            append(line, loadPoint);
            append(line, replication);
            append(line, seed);
            append(line, circuit.getId());
            append(line, request.getTimeOfRequestHours());
            append(line, request.getPair().getSource().getName());
            append(line, request.getPair().getDestination().getName());
            append(line, request.getRequiredBandwidth() / 1_000_000_000.0);
            append(line, routeNodes(circuit));
            append(line, circuit.getRoute().getDistanceAllLinks());
            append(line, dataSlots);
            append(line, spectrum == null ? "" : spectrum[0]);
            append(line, circuit.getGbunDecisionUtil());
            append(line, "");
            append(line, transientState);
            append(line, stats.maxLinkTotalSlots);
        }
        sharedOutput.write(line.toString(), circuit.getGuardBand());
        rows++;
        if (circuit.getGuardBand() >= 1 && circuit.getGuardBand() <= 8) {
            histogram[circuit.getGuardBand()]++;
        }
    }

    private RouteStats routeStats(Circuit circuit, Mesh mesh) {
        RouteStats result = new RouteStats();
        result.maxUtil = -1.0;
        int maxLinkOrdinal = Integer.MAX_VALUE;
        for (Link link : circuit.getRoute().getLinkList()) {
            int used = 0;
            int total = 0;
            Set<Circuit> activeCircuits = new HashSet<>();
            for (Core core : link.getCores()) {
                used += core.getUsedSlots();
                total += core.getNumOfSlots();
                activeCircuits.addAll(core.getCircuitList());
            }
            int free = total - used;
            double utilization = total == 0 ? 0.0 : (double) used / total;
            int linkOrdinal = mesh.getLinkList().indexOf(link);
            if (utilization > result.maxUtil
                    || (Double.compare(utilization, result.maxUtil) == 0
                    && linkOrdinal < maxLinkOrdinal)) {
                result.maxUsed = used;
                result.maxUtil = utilization;
                result.maxCircuits = activeCircuits.size();
                result.maxLinkTotalSlots = total;
                maxLinkOrdinal = linkOrdinal;
            }
            result.freeSlots += free;
        }
        return result;
    }

    private String routeNodes(Circuit circuit) {
        StringBuilder result = new StringBuilder();
        for (int i = 0; i < circuit.getRoute().getNodeList().size(); i++) {
            if (i > 0) {
                result.append('-');
            }
            result.append(circuit.getRoute().getNode(i).getName());
        }
        return result.toString();
    }

    private static synchronized SharedOutput getSharedOutput(Path root, String topology,
            String format, boolean diagnostics, int coresPerLink, int slotsPerCore,
            int maxSlotsPerLink, String guardBandThresholds, double guardBandHysteresis) {
        String topologyDirectory = topology.toLowerCase(Locale.ENGLISH);
        Path topologyRoot = root.resolve(topologyDirectory);
        String key = topologyRoot.toAbsolutePath().normalize().toString()
                + "|" + format + "|" + diagnostics + "|" + coresPerLink
                + "|" + slotsPerCore + "|" + maxSlotsPerLink + "|"
                + guardBandThresholds + "|" + guardBandHysteresis;
        SharedOutput output = OUTPUTS.get(key);
        if (output == null) {
            try {
                output = new SharedOutput(topologyRoot.resolve("dataset"),
                        format, diagnostics, coresPerLink, slotsPerCore, maxSlotsPerLink,
                        guardBandThresholds, guardBandHysteresis);
            } catch (IOException exception) {
                throw new IllegalStateException("Não foi possível abrir o CSV do dataset", exception);
            }
            OUTPUTS.put(key, output);
            installShutdownHook();
        }
        return output;
    }

    private static synchronized void installShutdownHook() {
        if (shutdownHookInstalled) {
            return;
        }
        Runtime.getRuntime().addShutdownHook(new Thread(new Runnable() {
            @Override
            public void run() {
                synchronized (DatasetExporter.class) {
                    for (SharedOutput output : OUTPUTS.values()) {
                        try {
                            output.close();
                        } catch (IOException exception) {
                            exception.printStackTrace();
                        }
                    }
                }
            }
        }, "dataset-exporter-close"));
        shutdownHookInstalled = true;
    }

    public static synchronized void closeAll() throws IOException {
        IOException failure = null;
        for (SharedOutput output : OUTPUTS.values()) {
            try {
                output.close();
            } catch (IOException exception) {
                failure = exception;
            }
        }
        OUTPUTS.clear();
        if (failure != null) {
            throw failure;
        }
    }

    @Override
    public void close() {
        // The shared stream must remain open until all loads and replications finish.
    }

    private static final class SharedOutput {
        private final Path metadata;
        private final boolean diagnostics;
        private final Writer output;
        private long rows;
        private final long[] histogram = new long[9];
        private boolean closed;

        private final int coresPerLink;
        private final int slotsPerCore;
        private final int maxSlotsPerLink;
        private final String guardBandThresholds;
        private final double guardBandHysteresis;

        private SharedOutput(Path directory, String format, boolean diagnostics,
                int coresPerLink, int slotsPerCore, int maxSlotsPerLink,
                String guardBandThresholds, double guardBandHysteresis) throws IOException {
            Files.createDirectories(directory);
            String suffix = format.equals("csv.gz") ? ".csv.gz" : ".csv";
            Path csv = directory.resolve("dataset" + suffix);
            metadata = directory.resolve("metadata.txt");
            Writer target = Files.newBufferedWriter(csv, StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);
            if (format.equals("csv.gz")) {
                target.close();
                target = new OutputStreamWriter(new GZIPOutputStream(Files.newOutputStream(csv,
                        StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING)),
                        StandardCharsets.UTF_8);
            }
            output = new BufferedWriter(target);
            this.diagnostics = diagnostics;
            this.coresPerLink = coresPerLink;
            this.slotsPerCore = slotsPerCore;
            this.maxSlotsPerLink = maxSlotsPerLink;
            this.guardBandThresholds = guardBandThresholds;
            this.guardBandHysteresis = guardBandHysteresis;
            output.write(INPUT_AND_LABEL_HEADER + (diagnostics ? DIAGNOSTIC_HEADER : ""));
            output.write(System.lineSeparator());
        }

        private synchronized void write(String line, int guardBand) throws IOException {
            output.write(line);
            output.write(System.lineSeparator());
            rows++;
            if (guardBand >= 1 && guardBand <= 8) {
                histogram[guardBand]++;
            }
        }

        private synchronized void close() throws IOException {
            if (closed) {
                return;
            }
            output.flush();
            output.close();
            closed = true;
            String metadataContent = "rows=" + rows + "\n"
                    + "guardBandClasses=1..8\n"
                    + "histogram=" + histogram[1] + "," + histogram[2] + ","
                    + histogram[3] + "," + histogram[4] + "," + histogram[5] + ","
                    + histogram[6] + "," + histogram[7] + "," + histogram[8] + "\n"
                    + "format=single_file_per_topology\n"
                    + "utilizationDefinition=mean_directed_link(sum_union_data_and_guard_slots_all_cores/sum_total_slots_all_cores)\n"
                    + "coresPerLink=" + coresPerLink + "\n"
                    + "slotsPerCore=" + slotsPerCore + "\n"
                    + "maxSlotsPerLink=" + maxSlotsPerLink + "\n"
                    + "guardBandThresholds=" + guardBandThresholds + "\n"
                    + "guardBandHysteresis=" + guardBandHysteresis + "\n";
            Files.write(metadata, metadataContent.getBytes(StandardCharsets.UTF_8),
                    StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);
        }
    }

    private static String value(Map<String, String> variables, String key, String fallback) {
        return variables == null || variables.get(key) == null ? fallback : variables.get(key);
    }

    private static boolean bool(Map<String, String> variables, String key, boolean fallback) {
        return Boolean.parseBoolean(value(variables, key, Boolean.toString(fallback)));
    }

    private static long longValue(String value) {
        return Long.parseLong(value);
    }

    private static double boundedDouble(String value, double minimum, double maximum) {
        return Math.max(minimum, Math.min(maximum, Double.parseDouble(value)));
    }

    private static void append(StringBuilder line, Object value) {
        if (line.length() > 0) {
            line.append(',');
        }
        String text = value == null ? "" : value.toString();
        line.append('"').append(text.replace("\"", "\"\"")).append('"');
    }

    private static final class RouteStats {
        private int maxUsed;
        private double maxUtil;
        private int maxCircuits;
        private int maxLinkTotalSlots;
        private int freeSlots;
    }

    private static NetworkShape networkShape(Mesh mesh) {
        int coresPerLink = -1;
        int slotsPerCore = -1;
        int maxSlotsPerLink = 0;
        boolean uniformCoreCount = true;
        boolean uniformSlotsPerCore = true;
        for (Link link : mesh.getLinkList()) {
            int linkCoreCount = link.getCores().size();
            if (coresPerLink < 0) {
                coresPerLink = linkCoreCount;
            } else if (coresPerLink != linkCoreCount) {
                uniformCoreCount = false;
            }
            int totalSlots = 0;
            for (Core core : link.getCores()) {
                int coreSlots = core.getNumOfSlots();
                totalSlots += coreSlots;
                if (slotsPerCore < 0) {
                    slotsPerCore = coreSlots;
                } else if (slotsPerCore != coreSlots) {
                    uniformSlotsPerCore = false;
                }
            }
            maxSlotsPerLink = Math.max(maxSlotsPerLink, totalSlots);
        }
        if (!uniformCoreCount) {
            coresPerLink = -1;
        }
        if (!uniformSlotsPerCore) {
            slotsPerCore = -1;
        }
        return new NetworkShape(coresPerLink, slotsPerCore, maxSlotsPerLink);
    }

    private static final class NetworkShape {
        private final int coresPerLink;
        private final int slotsPerCore;
        private final int maxSlotsPerLink;

        private NetworkShape(int coresPerLink, int slotsPerCore, int maxSlotsPerLink) {
            this.coresPerLink = coresPerLink;
            this.slotsPerCore = slotsPerCore;
            this.maxSlotsPerLink = maxSlotsPerLink;
        }
    }
}
