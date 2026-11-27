package network;

import org.junit.Test;
import simulationControl.Util;
import simulationControl.parsers.NetworkConfig;
import simulationControl.parsers.OthersConfig;
import simulationControl.parsers.PhysicalLayerConfig;
import simulationControl.parsers.TrafficConfig;

import java.util.Arrays;

import grmlsa.csa.REGE;
import grmlsa.Route;
import request.RequestForConnection;
import simulator.Event;
import simulator.EventMachine;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Vector;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class REGETest {

    private static final double[] COST239 = {
            0.05, 0.04285714285714286, 0.03571428571428571,
            0.02857142857142857, 0.02142857142857143,
            0.014285714285714285, 0.007142857142857143};
    private static final double[] NSFNET = {0.07, 0.06, 0.05, 0.04, 0.03, 0.02, 0.01};
    private static final double[] CALIBRATED = {0.70, 0.60, 0.50, 0.40, 0.30, 0.20, 0.10};

    @Test
    public void selectsCost239Boundaries() {
        assertEquals(1, REGE.selectByThresholds(COST239[0], COST239, 1, 8));
        assertEquals(2, REGE.selectByThresholds(COST239[0] - 0.0001, COST239, 1, 8));
        assertEquals(7, REGE.selectByThresholds(COST239[6], COST239, 1, 8));
        assertEquals(8, REGE.selectByThresholds(COST239[6] - 0.0001, COST239, 1, 8));
        assertEquals(5, REGE.selectByThresholds(0.025, COST239, 1, 8));
    }

    @Test
    public void selectsNsfnetBoundaries() {
        assertEquals(1, REGE.selectByThresholds(NSFNET[0], NSFNET, 1, 8));
        assertEquals(2, REGE.selectByThresholds(NSFNET[0] - 0.0001, NSFNET, 1, 8));
        assertEquals(7, REGE.selectByThresholds(NSFNET[6], NSFNET, 1, 8));
        assertEquals(8, REGE.selectByThresholds(NSFNET[6] - 0.0001, NSFNET, 1, 8));
    }

    @Test
    public void calibratedThresholdsMakeAllEightGuardBandsReachable() {
        for (int index = 0; index < CALIBRATED.length; index++) {
            double utilization = index == 0 ? CALIBRATED[0]
                    : (CALIBRATED[index - 1] + CALIBRATED[index]) / 2.0;
            assertEquals(index + 1,
                    REGE.selectByThresholds(utilization, CALIBRATED, 1, 8));
        }
        assertEquals(8, REGE.selectByThresholds(0.05, CALIBRATED, 1, 8));
    }

    @Test
    public void hysteresisSuppressesAdjacentClassFlappingAtBoundary() {
        double[] thresholds = {0.70, 0.60, 0.50, 0.40, 0.30, 0.20, 0.10};

        assertEquals(5, REGE.selectWithHysteresis(0.402, thresholds, 1, 8, 5, 0.05));
        assertEquals(4, REGE.selectWithHysteresis(0.406, thresholds, 1, 8, 5, 0.05));
        assertEquals(4, REGE.selectWithHysteresis(0.398, thresholds, 1, 8, 4, 0.05));
        assertEquals(5, REGE.selectWithHysteresis(0.394, thresholds, 1, 8, 4, 0.05));
    }

    @Test
    public void largeUtilizationChangeIsNotDelayedByHysteresis() {
        assertEquals(1, REGE.selectWithHysteresis(0.95, CALIBRATED, 1, 8, 8, 0.05));
        assertEquals(8, REGE.selectWithHysteresis(0.0, CALIBRATED, 1, 8, 1, 0.05));
    }

    @Test
    public void selectionAlwaysHonorsConfiguredGuardBandRange() {
        assertEquals(6, REGE.selectByThresholds(0.0, CALIBRATED, 3, 6));
        assertEquals(3, REGE.selectByThresholds(1.0, CALIBRATED, 3, 6));
    }

    @Test
    public void firstDecisionUsesItsThresholdClassWithoutStartupHysteresis() throws Exception {
        Mesh mesh = smallMesh(200);
        configureRege(mesh);
        mesh.getOthersConfig().getVariables().put("guardBandThresholds",
                "0.70,0.60,0.50,0.40,0.30,0.20,0.10");
        mesh.getOthersConfig().getVariables().put("guardBandHysteresis", "0.05");
        Link link = mesh.getLinkList().get(0);
        for (int core = 0; core < 7; core++) {
            int end = core == 0 ? 42 : 40;
            link.getCore(core).useSpectrum(new int[] {1, end}, 0);
        }

        // On the two-link route U=282/(2 * 7 * 200)=0.1007. The first
        // decision uses its threshold class without applying startup hysteresis.
        assertEquals(7, new REGE(mesh).select(mesh, fullRoute(mesh)));
    }

    @Test
    public void routeDecisionIgnoresCongestionOutsideCandidateRoute() throws Exception {
        Mesh mesh = smallMesh(10);
        configureRege(mesh);
        mesh.getLinkList().get(0).getCore(0).useSpectrum(new int[] {1, 5}, 0);

        REGE policy = new REGE(mesh);
        assertEquals(8, policy.select(mesh, routeForLink(mesh, 1)));
        assertEquals(0.0, policy.getLastDecisionUtilization(), 0.000001);
        assertEquals(1, policy.select(mesh, routeForLink(mesh, 0)));
        assertEquals(5.0 / 70.0, policy.getLastDecisionUtilization(), 0.000001);
    }

    @Test
    public void requestGuardBandSurvivesModulationAndIsUsedForReservation() throws Exception {
        Mesh mesh = smallMesh(20);
        Circuit circuit = new Circuit();
        circuit.setRequestGuardBand(2);
        circuit.setModulation(mesh.getAvaliableModulations().get(0));
        assertEquals(2, circuit.getGuardBand());

        Core core = mesh.getLinkList().get(0).getCore(0);
        assertTrue(core.useSpectrum(new int[] {10, 12}, circuit.getGuardBand()));
        assertEquals(3, core.getUsedSlots());
        assertEquals(7, core.getReservedSlots());
    }

    @Test
    public void computesMeanUtilizationAcrossLinks() throws Exception {
        Mesh mesh = smallMesh(10);
        mesh.getLinkList().get(0).getCore(0).useSpectrum(new int[] {1, 2}, 0);
        configureRege(mesh);
        REGE policy = new REGE(mesh);
        assertEquals(2.0 / 140.0, policy.networkUtilization(mesh), 0.000001);
    }

    @Test
    public void weightedUtilizationUsesSeventyFivePercentMeanAndTwentyFivePercentHotspot()
            throws Exception {
        Mesh mesh = smallMesh(10);
        mesh.getLinkList().get(0).getCore(0).useSpectrum(new int[] {1, 2}, 0);
        mesh.getOthersConfig().getVariables().put("guardBandPolicy", "rege");
        mesh.getOthersConfig().getVariables().put("guardBandTopology", "Cost239");
        mesh.getOthersConfig().getVariables().put("guardBandThresholds",
                "0.05,0.04285714285714286,0.03571428571428571,0.02857142857142857,"
                        + "0.02142857142857143,0.014285714285714285,0.007142857142857143");
        mesh.getOthersConfig().getVariables().put("guardBandHotspotWeight", "0.25");

        assertEquals(0.017857142857142856,
                new REGE(mesh).networkUtilization(mesh), 0.000001);
    }

    @Test
    public void loadsConfigurablePhysicalImpactRouteWeight() throws Exception {
        Mesh mesh = smallMesh(10);
        configureRege(mesh);
        mesh.getOthersConfig().getVariables().put("guardBandPhysicalImpactWeight", "0.25");

        assertEquals(0.25, new REGE(mesh).getPhysicalImpactCostWeight(), 0.000001);
    }

    @Test
    public void computesMeanAcrossLinksAndThreeCores() throws Exception {
        Mesh mesh = smallMesh(10);
        for (Link link : mesh.getLinkList()) {
            link.getCores().subList(3, link.getCores().size()).clear();
        }
        occupy(mesh.getLinkList().get(0), new int[] {2, 4, 6});
        occupy(mesh.getLinkList().get(1), new int[] {1, 3, 5});
        configureRege(mesh);

        REGE policy = new REGE(mesh);
        // Link utilizations are 12/30 and 9/30; the network metric is their mean.
        assertEquals(0.35, policy.networkUtilization(mesh), 0.000001);
    }

    @Test
    public void computesMeanReservedUtilizationAcrossLinksAndCores() throws Exception {
        Mesh mesh = smallMesh(20);
        Link firstLink = mesh.getLinkList().get(0);
        Link secondLink = mesh.getLinkList().get(1);

        firstLink.getCore(0).useSpectrum(new int[] {4, 6}, 1);
        firstLink.getCore(0).useSpectrum(new int[] {8, 10}, 1);
        firstLink.getCore(1).useSpectrum(new int[] {1, 2}, 1);
        secondLink.getCore(2).useSpectrum(new int[] {1, 1}, 0);
        configureRege(mesh);

        // First link: 9 distinct slots on core 0 (the shared guard at slot 7 counts once),
        // plus 3 on core 1. Second link: one data slot. Each link has 7 * 20 slots.
        assertEquals(13.0 / 280.0, new REGE(mesh).networkUtilization(mesh), 0.000001);
    }

    @Test
    public void includesReservationsFromAllSevenCores() throws Exception {
        Mesh mesh = smallMesh(10);
        Link link = mesh.getLinkList().get(0);
        assertEquals(7, link.getCores().size());
        for (Core core : link.getCores()) {
            assertTrue(core.useSpectrum(new int[] {1, 1}, 0));
        }
        configureRege(mesh);

        // Seven slots are reserved on one of two directed links, across all seven cores.
        assertEquals(7.0 / 140.0, new REGE(mesh).networkUtilization(mesh), 0.000001);
    }

    @Test(expected = IllegalArgumentException.class)
    public void rejectsPercentageThresholdsInsteadOfMisreadingThemAsFractions() throws Exception {
        Mesh mesh = smallMesh(10);
        configureRege(mesh);
        mesh.getOthersConfig().getVariables().put("guardBandThresholds",
                "35,30,25,20,15,10,5");
        new REGE(mesh);
    }

    @Test
    public void fixedPolicyDoesNotRequireGbunTopologyOrThresholds() throws Exception {
        Mesh mesh = smallMesh(10);
        new REGE(mesh);
    }

    @Test
    public void oneCoreMatchesPreviousMeanAcrossLinks() throws Exception {
        Mesh mesh = smallMesh(10);
        for (Link link : mesh.getLinkList()) {
            link.getCores().subList(1, link.getCores().size()).clear();
        }
        mesh.getLinkList().get(0).getCore(0).useSpectrum(new int[] {1, 2}, 0);
        mesh.getLinkList().get(1).getCore(0).useSpectrum(new int[] {1, 4}, 0);
        configureRege(mesh);

        double oldMean = 0.0;
        for (Link link : mesh.getLinkList()) {
            oldMean += link.getCore(0).getUtilization();
        }
        oldMean /= mesh.getLinkList().size();
        assertEquals(oldMean, new REGE(mesh).networkUtilization(mesh), 0.000001);
    }

    @Test
    public void fixedGuardBandCampaignAccumulatesUtilizationForRecalibration() throws Exception {
        Mesh mesh = smallMesh(10);
        mesh.getLinkList().get(0).getCore(1).useSpectrum(new int[] {1, 2}, 0);
        mesh.getOthersConfig().getVariables().put("guardBandPolicy", "fixed");
        mesh.getOthersConfig().getVariables().put("guardBandTopology", "Cost239");
        mesh.getOthersConfig().getVariables().put("fixedGuardBand", "8");
        mesh.getOthersConfig().getVariables().put("guardBandHotspotWeight", "0.0");

        REGE policy = new REGE(mesh);
        assertEquals(8, policy.select(mesh, fullRoute(mesh)));
        // Route metric is the mean of the per-link utilizations: 2/70 and 0.
        assertEquals(2.0 / 140.0, policy.getLastDecisionUtilization(), 0.000001);
        assertEquals("fixed,1," + policy.getLastDecisionUtilization()
                + ",0,0,0,0,0,0,0,0,1," + policy.getLastDecisionUtilization()
                + ",0.0,2,0", policy.getStatistics());
    }

    @Test
    public void measuringNetworkUtilizationDoesNotChangeGeneratedTraffic() throws Exception {
        assertEquals(trafficTrace(false), trafficTrace(true));
    }

    @SuppressWarnings("unchecked")
    private static java.util.List<String> trafficTrace(boolean selectGuardBand)
            throws Exception {
        Mesh mesh = smallMesh(10, 7341L);
        configureRege(mesh);
        REGE policy = new REGE(mesh);
        RequestGenerator generator = mesh.getPairList().get(0).getRequestGenerators().get(0);
        EventMachine machine = new EventMachine();
        generator.scheduleNextRequest(machine, null);
        Field field = EventMachine.class.getDeclaredField("eventList");
        field.setAccessible(true);
        Vector<Event> events = (Vector<Event>) field.get(machine);
        java.util.List<String> trace = new ArrayList<>();
        for (int index = 0; index < 100; index++) {
            Event event = events.remove(0);
            RequestForConnection request = (RequestForConnection) event.getObject();
            trace.add(Double.toHexString(request.getTimeOfRequestHours()) + ","
                    + Double.toHexString(request.getTimeOfFinalizeHours()) + ","
                    + request.getPair().getSource().getName() + ","
                    + request.getPair().getDestination().getName() + ","
                    + Double.toHexString(request.getRequiredBandwidth()));
            request.getRequestGenerator().scheduleNextRequest(machine, null);
            if (selectGuardBand) {
                policy.select(mesh, fullRoute(mesh));
            }
        }
        return trace;
    }

    private static void occupy(Link link, int[] dataSlotsByCore) throws Exception {
        for (int i = 0; i < dataSlotsByCore.length; i++) {
            link.getCore(i).useSpectrum(new int[] {1, dataSlotsByCore[i]}, 0);
        }
    }

    private static void configureRege(Mesh mesh) {
        mesh.getOthersConfig().getVariables().put("guardBandPolicy", "rege");
        mesh.getOthersConfig().getVariables().put("guardBandTopology", "Cost239");
        mesh.getOthersConfig().getVariables().put("guardBandThresholds",
                "0.05,0.04285714285714286,0.03571428571428571,0.02857142857142857,"
                        + "0.02142857142857143,0.014285714285714285,0.007142857142857143");
        mesh.getOthersConfig().getVariables().put("guardBandHotspotWeight", "0.0");
    }

    private static Route fullRoute(Mesh mesh) {
        return new Route(new Vector<>(Arrays.asList(
                mesh.getNodeList().get(0), mesh.getNodeList().get(1),
                mesh.getNodeList().get(2))));
    }

    private static Route routeForLink(Mesh mesh, int linkIndex) {
        return new Route(new Vector<>(Arrays.asList(
                mesh.getNodeList().get(linkIndex), mesh.getNodeList().get(linkIndex + 1))));
    }

    private static Mesh smallMesh(int slots) throws Exception {
        return smallMesh(slots, null);
    }

    private static Mesh smallMesh(int slots, Long seed) throws Exception {
        NetworkConfig network = new NetworkConfig();
        network.setNodes(Arrays.asList(
                new NetworkConfig.NodeConfig("1", 1, 1, 0),
                new NetworkConfig.NodeConfig("2", 1, 1, 0),
                new NetworkConfig.NodeConfig("3", 1, 1, 0)));
        network.setLinks(Arrays.asList(
                new NetworkConfig.LinkConfig("1", "2", slots, 1.0, 100.0),
                new NetworkConfig.LinkConfig("2", "3", slots, 1.0, 100.0)));
        network.setModulations(Arrays.asList(
                new NetworkConfig.ModulationConfig("QPSK", 4.0, 1000.0, 1.0)));

        TrafficConfig traffic = new TrafficConfig();
        traffic.setRequestGenerators(Arrays.asList(
                new TrafficConfig.RequestGeneratorConfig("1", "2", 1.0, 1.0, 1.0, 0.0)));
        OthersConfig others = new OthersConfig();
        if (seed != null) {
            others.getVariables().put("seed", seed.toString());
        }
        return new Mesh(network, traffic, new PhysicalLayerConfig(), others,
                null, new Util());
    }
}
