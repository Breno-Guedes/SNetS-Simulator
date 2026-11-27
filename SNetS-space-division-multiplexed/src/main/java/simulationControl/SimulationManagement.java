package simulationControl;

import measurement.Measurements;
import measurement.BlockingProbability;
import measurement.Measurement;
import network.Mesh;
import network.Pair;
import network.RequestGenerator;
import network.DatasetExporter;
import simulationControl.parsers.*;
import simulationControl.resultManagers.ResultManager;
import simulator.Simulation;
import simulator.Simulator;

import java.util.ArrayList;
import java.util.List;
import java.util.Vector;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * This class is responsible for managing the executions of the simulations
 * 
 * @author Iallen
 */
public class SimulationManagement {

    private SimulationRequest simulationRequest;

    private List<List<Simulation>> simulations;
    private int done;
    private int numOfSimulations;
    /**
     * Stores the results for all points with all replicas
     */
    private List<List<Measurements>> mainMeasuremens;

    /**
     * Creates a new instance of SimulationManagement
     *
     */
    public SimulationManagement(SimulationRequest simulationRequest) {
        this.simulationRequest = simulationRequest;
        //numberOfThreads = simulationRequest.getSimulationConfig().getThreads();
        this.simulations = createAllSimulations(simulationRequest);
        done = 0;
        numOfSimulations = 0;
        mainMeasuremens = new ArrayList<>();
        
        for(List<Simulation> loadPoint : simulations){
            List<Measurements> aux = new ArrayList<>();
            mainMeasuremens.add(aux);
            for(int replication = 0; replication < loadPoint.size(); replication++){
                aux.add(null);
                numOfSimulations++;
            }
        }
    }

    /**
     * This method creates all simulations of an experiment
     *
     */
    public static List<List<Simulation>> createAllSimulations(SimulationRequest sr){
        Util util = new Util();

        NetworkConfig nc = sr.getNetworkConfig();
        SimulationConfig sc = sr.getSimulationConfig();
        TrafficConfig tc = sr.getTrafficConfig();
        PhysicalLayerConfig plc = sr.getPhysicalLayerConfig();
        OthersConfig oc = sr.getOthersConfig();
        copyAlgorithmConfiguration(sc, oc);

        System.out.println("Calculating the modulations transmission ranges");
        Mesh meshTemp = new Mesh(nc, tc, plc, oc, null,util);

        // Create list of simulations
        List<List<Simulation>> allSimulations = new ArrayList<>(); // Each element of this set is a list with 10 replications from the same load point
        int i, j;
        for (i = 0; i < sc.getLoadPoints(); i++) { // Create the simulations for each load point
            List<Simulation> reps = new ArrayList<>();
            for (j = 0; j < sc.getReplications(); j++) { // Create the simulations for each replication
                OthersConfig replicationConfig = copyOthersConfig(oc, j);
                Mesh m = new Mesh(nc, tc, plc, replicationConfig, meshTemp.getModTrDistance(),util);
                incArrivedRate(m.getPairList(), i);
                Simulation s = new Simulation(sc, m, i, j, util);
                reps.add(s);
            }
            allSimulations.add(reps);
        }

        util.pairs.addAll(allSimulations.get(0).get(0).getMesh().getPairList());

        return allSimulations;
    }

    private static OthersConfig copyOthersConfig(OthersConfig source, int replication) {
        OthersConfig copy = new OthersConfig();
        Map<String, String> variables = new HashMap<>();
        if (source != null && source.getVariables() != null) {
            variables.putAll(source.getVariables());
        }
        if (variables.get("seedBase") != null) {
            long seedBase = Long.parseLong(variables.get("seedBase"));
            variables.put("seed", Long.toString(seedBase + replication));
        }
        copy.setVariables(variables);
        return copy;
    }

    private static void copyAlgorithmConfiguration(SimulationConfig simulation,
                                                   OthersConfig others) {
        if (others == null) {
            return;
        }
        Map<String, String> variables = others.getVariables();
        if (simulation.getGuardBandPolicy() != null) {
            variables.put("guardBandPolicy", simulation.getGuardBandPolicy());
        }
        if (simulation.getGuardBandTopology() != null) {
            variables.put("guardBandTopology", simulation.getGuardBandTopology());
        }
        if (simulation.getFixedGuardBand() != null) {
            variables.put("fixedGuardBand", simulation.getFixedGuardBand().toString());
        }
        if (simulation.getGuardBandHotspotWeight() != null) {
            variables.put("guardBandHotspotWeight",
                    simulation.getGuardBandHotspotWeight().toString());
        }
    }

    /**
     * This method sets the loading point of the simulation in each request generator
     *
     * @param pairs Vector<Pair>
     * @param mult int
     */
    private static void incArrivedRate(Vector<Pair> pairs, int mult) {
        for (Pair pair : pairs) {
            for (RequestGenerator rg : pair.getRequestGenerators()) {
                rg.incArrivedRate(mult);
            }
        }
    }

    /**
     * Runs the simulations centrally
     */
    public void startSimulations(SimulationProgressListener simulationProgressListener) {


        ExecutorService executor = Executors.newScheduledThreadPool(simulationRequest.getSimulationConfig().getThreads());
        done = 0;
        for(List<Simulation> loadPoint : simulations){
            for(Simulation replication : loadPoint){
                executor.execute(new Runnable() {
                    @Override
                    public void run() {
                        try {
                            Simulator simulator = new Simulator(replication);
                            mainMeasuremens.get(replication.getLoadPoint()).set(replication.getReplication(), simulator.start());
                            done++;
                            simulationProgressListener.onSimulationProgressUpdate((double) done / numOfSimulations);
                        }catch (Exception ex){
                            ex.printStackTrace();
                            executor.shutdown();
                        }
                    }
                });
            }
        }
        while(done<numOfSimulations){ //wait untill all simulations have done
            try {
                Thread.sleep(200);
            } catch (InterruptedException e) {
                e.printStackTrace();
            }
        }

        executor.shutdown();

        try {
            DatasetExporter.closeAll();
        } catch (java.io.IOException exception) {
            throw new IllegalStateException("Não foi possível finalizar o CSV do dataset", exception);
        }

        ResultManager rm = new ResultManager(mainMeasuremens);
        simulationRequest.setResult(rm.getResults());
        simulationRequest.getResult().guardBandStatistics = guardBandStatistics();
        simulationProgressListener.onSimulationFinished();
    }

    private String guardBandStatistics() {
        StringBuilder result = new StringBuilder();
        result.append("loadPoint,replication,policy,measurements,utilizationSum,gb0,gb1,gb2,gb3,gb4,gb5,gb6,gb7,gb8,dataUtilizationSum,guardBandUtilizationSum,dataSlotsSum,guardBandSlotsSum,generatedRequests,blockedRequests,acceptedRequests\n");
        for (List<Simulation> loadPoint : simulations) {
            for (Simulation simulation : loadPoint) {
                result.append(simulation.getLoadPoint()).append(',')
                        .append(simulation.getReplication()).append(',')
                        .append(simulation.getControlPlane().getGuardBandStatistics())
                        .append(',');
                BlockingProbability blockingProbability = null;
                for (Measurement metric : simulation.getMeasurements().getMetrics()) {
                    if (metric instanceof BlockingProbability) {
                        blockingProbability = (BlockingProbability) metric;
                        break;
                    }
                }
                if (blockingProbability == null) {
                    result.append(",,\n");
                } else {
                    int generated = blockingProbability.getNumGeneralGeneratedReq();
                    int blocked = blockingProbability.getNumGeneralBlockedReq();
                    result.append(generated).append(',').append(blocked).append(',')
                            .append(generated - blocked).append('\n');
                }
            }
        }
        return result.toString();
    }

    public static interface SimulationProgressListener {

        public void onSimulationProgressUpdate(double progress);

        public void onSimulationFinished();
    }

}
