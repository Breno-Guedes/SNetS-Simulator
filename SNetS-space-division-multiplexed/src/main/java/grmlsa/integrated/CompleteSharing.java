package grmlsa.integrated;

import java.util.List;

import grmlsa.KRoutingAlgorithmInterface;
import grmlsa.NewKShortestPaths;
import grmlsa.Route;
import grmlsa.modulation.Modulation;
import grmlsa.modulation.ModulationSelectionAlgorithmInterface;
import grmlsa.spectrumAssignment.FirstFit;
import grmlsa.spectrumAssignment.SpectrumAssignmentAlgorithmInterface;
import network.Circuit;
import network.Core;
import network.ControlPlane;
import network.Link;
import util.IntersectionFreeSpectrum;

/**
 * This class represents the implementation of the Complete Sharing algorithm presented in the article:
 *  - Spectrum management in heterogeneous bandwidth optical networks (2014)
 *  
 * In the Complete Sharing the route and the frequency slots are selected in order to allocate a range of 
 * spectrum closer to the beginning of the optical spectrum.
 * 
 * @author Iallen
 */
public class CompleteSharing implements IntegratedRMLSAAlgorithmInterface {

	private int k = 3; //This algorithm uses 3 alternative paths
    private KRoutingAlgorithmInterface kShortestsPaths;
    private ModulationSelectionAlgorithmInterface modulationSelection;
    private SpectrumAssignmentAlgorithmInterface spectrumAssignment;

    @Override
    public boolean rsa(Circuit circuit, ControlPlane cp) {
        if (kShortestsPaths == null){
	        int routeCount = cp.getREGE().usesThresholdGuidedFeasible()
	                && cp.getREGE().usesAdaptiveRouteSearch()
	                ? cp.getREGE().getMaximumRouteCount() : k;
	    	kShortestsPaths = new NewKShortestPaths(cp.getMesh(), routeCount);
        }
        if (modulationSelection == null){
        	modulationSelection = cp.getModulationSelection();
        }
        if(spectrumAssignment == null){
			spectrumAssignment = new FirstFit();
		}

        List<Route> allCandidateRoutes = kShortestsPaths.getRoutes(
                circuit.getSource(), circuit.getDestination());
        int initialRouteCount = cp.getREGE().usesThresholdGuidedFeasible()
                && cp.getREGE().usesAdaptiveRouteSearch()
                ? cp.getREGE().getInitialRouteCount() : k;
        List<Route> candidateRoutes = allCandidateRoutes.subList(0,
                Math.min(initialRouteCount, allCandidateRoutes.size()));
        if (cp.getREGE().usesThresholdGuidedFeasible()) {
            if (cp.getREGE().usesAdaptiveRouteSearch()) {
                return rsaThresholdGuidedAdaptiveRoutes(circuit, cp, allCandidateRoutes);
            }
            return rsaThresholdGuidedFeasible(circuit, cp, candidateRoutes);
        }
        if (cp.getREGE().usesMinimumFeasible()) {
            return rsaMinimumFeasible(circuit, cp, candidateRoutes);
        }

        Route chosenRoute = null;
        Modulation chosenMod = null;
        int chosenBand[] = {999999, 999999}; // Value never reached

        for (Route route : candidateRoutes) {
            circuit.setRoute(route);
            // Preview the route's GB without advancing hysteresis/statistics;
            // candidate order must not count as separate request decisions.
            circuit.setRequestGuardBand(cp.previewGuardBand(route));
            
            Modulation mod = modulationSelection.selectModulation(circuit, route, spectrumAssignment, cp);
            circuit.setModulation(mod);
            
            if(mod != null){
	            List<int[]> merge = IntersectionFreeSpectrum.merge(route, circuit.getGuardBand(), circuit.getIndexCore());
	            
	            // Calculate how many slots are needed for this route
	            int ff[] = spectrumAssignment.policy(mod.requiredSlots(circuit.getRequiredBandwidth()), merge, circuit, cp);
	
	            if (ff != null && ff[0] < chosenBand[0]) {
	                chosenBand = ff;
	                chosenRoute = route;
	                chosenMod = mod;
	            }
            }
        }

        if (chosenRoute != null) { //If there is no route chosen is why no available resource was found on any of the candidate routes
            circuit.setRoute(chosenRoute);
            cp.configureGuardBand(circuit, chosenRoute);
            circuit.setModulation(chosenMod);
            circuit.setSpectrumAssigned(chosenBand);

            return true;

        } else {
            circuit.setRoute(candidateRoutes.get(0));
            cp.configureGuardBand(circuit, candidateRoutes.get(0));
            circuit.setModulation(cp.getMesh().getAvaliableModulations().get(0));
            circuit.setSpectrumAssigned(null);
            circuit.setBlockCause(Circuit.BY_NO_FEASIBLE_SPECTRUM);
            return false;
        }

    }

    /**
     * Starts each route at its threshold-derived guard-band target and only
     * increases it when spectrum, QoT or crosstalk makes that target infeasible.
     */
    private boolean rsaThresholdGuidedFeasible(Circuit circuit, ControlPlane cp,
                                               List<Route> candidateRoutes) {
        int maximumGuardBand = cp.getREGE().getMaximumGuardBand();
        boolean useRouteCost = cp.getREGE().usesCongestionFragmentationRouteSelection();
        Route fallbackRoute = candidateRoutes.get(0);
        Modulation fallbackModulation = cp.getMesh().getAvaliableModulations().get(0);
        int[] fallbackSpectrum = null;
        int fallbackGuardBand = maximumGuardBand;

        Route chosenRoute = null;
        Modulation chosenModulation = null;
        int[] chosenSpectrum = null;
        int chosenGuardBand = maximumGuardBand;
        int chosenFallbackSteps = Integer.MAX_VALUE;
        double chosenCost = Double.POSITIVE_INFINITY;

        for (Route route : candidateRoutes) {
            int preferredGuardBand = cp.previewGuardBand(route);
            for (int guardBand = preferredGuardBand;
                 guardBand <= maximumGuardBand; guardBand++) {
                circuit.setRoute(route);
                circuit.setRequestGuardBand(guardBand);

                Modulation modulation = modulationSelection.selectModulation(
                        circuit, route, spectrumAssignment, cp);
                int[] spectrum = circuit.getSpectrumAssigned();
                if (spectrum != null && fallbackSpectrum == null) {
                    fallbackRoute = route;
                    fallbackModulation = modulation;
                    fallbackSpectrum = spectrum.clone();
                    fallbackGuardBand = guardBand;
                }

                if (modulation == null || spectrum == null || !circuit.isQoT()) {
                    continue;
                }
                try {
                    if (!cp.isFeasibleRmlsaCandidate(circuit)) {
                        continue;
                    }
                } catch (Exception exception) {
                    // A failed physical-layer evaluation cannot establish feasibility.
                    continue;
                }

                int fallbackSteps = guardBand - preferredGuardBand;
                double candidateCost = useRouteCost
                        ? routeCost(circuit, cp, route, guardBand, spectrum)
                        : spectrum[0];
                if (chosenRoute == null || fallbackSteps < chosenFallbackSteps
                        || (fallbackSteps == chosenFallbackSteps
                        && candidateCost < chosenCost - 1.0e-12)
                        || (fallbackSteps == chosenFallbackSteps
                        && Math.abs(candidateCost - chosenCost) <= 1.0e-12
                        && spectrum[0] < chosenSpectrum[0])) {
                    chosenRoute = route;
                    chosenModulation = modulation;
                    chosenSpectrum = spectrum.clone();
                    chosenGuardBand = guardBand;
                    chosenFallbackSteps = fallbackSteps;
                    chosenCost = candidateCost;
                }
                // The first feasible class at or above this route's target is enough.
                break;
            }
        }

        if (chosenRoute != null) {
            circuit.setRoute(chosenRoute);
            circuit.setModulation(chosenModulation);
            circuit.setRequestGuardBand(chosenGuardBand);
            circuit.setSpectrumAssigned(chosenSpectrum);
            cp.configureGuardBand(circuit, chosenRoute, chosenGuardBand);
            return true;
        }

        circuit.setRoute(fallbackRoute);
        circuit.setModulation(fallbackModulation);
        circuit.setRequestGuardBand(fallbackGuardBand);
        circuit.setSpectrumAssigned(fallbackSpectrum);
        cp.configureGuardBand(circuit, fallbackRoute, fallbackGuardBand);
        if (fallbackSpectrum == null) {
            circuit.setBlockCause(Circuit.BY_NO_FEASIBLE_SPECTRUM);
        }
        return false;
    }

    /**
     * Grows the route set in stages at the preferred guard band before using
     * a larger band. This lets an alternative physical path satisfy the
     * threshold target before guard-band escalation is considered.
     */
    private boolean rsaThresholdGuidedAdaptiveRoutes(Circuit circuit, ControlPlane cp,
                                                     List<Route> allCandidateRoutes) {
        int initialRouteCount = Math.min(cp.getREGE().getInitialRouteCount(),
                allCandidateRoutes.size());
        int maximumGuardBand = cp.getREGE().getMaximumGuardBand();
        int maximumRouteCount = Math.min(cp.getREGE().getMaximumRouteCount(),
                allCandidateRoutes.size());
        int expansionStep = cp.getREGE().getRouteExpansionStep();
        boolean useRouteCost = cp.getREGE().usesCongestionFragmentationRouteSelection();

        int previousRouteCount = 0;
        int currentRouteCount = initialRouteCount;
        while (previousRouteCount < maximumRouteCount) {
            RouteCandidate bestPreferredCandidate = null;
            for (int routeIndex = previousRouteCount;
                 routeIndex < currentRouteCount; routeIndex++) {
                Route route = allCandidateRoutes.get(routeIndex);
                int preferredGuardBand = cp.previewGuardBand(route);
                RouteCandidate candidate = evaluateRouteCandidate(circuit, cp, route,
                        preferredGuardBand, preferredGuardBand, useRouteCost);
                if (candidate != null && (bestPreferredCandidate == null
                        || candidate.cost < bestPreferredCandidate.cost - 1.0e-12
                        || (Math.abs(candidate.cost - bestPreferredCandidate.cost) <= 1.0e-12
                        && candidate.spectrum[0] < bestPreferredCandidate.spectrum[0]))) {
                    bestPreferredCandidate = candidate;
                }
            }

            if (bestPreferredCandidate != null) {
                commitRouteCandidate(circuit, cp, bestPreferredCandidate);
                return true;
            }

            previousRouteCount = currentRouteCount;
            currentRouteCount = Math.min(maximumRouteCount,
                    currentRouteCount + expansionStep);
        }

        RouteCandidate bestFallbackCandidate = null;
        int bestFallbackSteps = Integer.MAX_VALUE;
        for (Route route : allCandidateRoutes.subList(0, maximumRouteCount)) {
            int preferredGuardBand = cp.previewGuardBand(route);
            for (int guardBand = preferredGuardBand + 1;
                 guardBand <= maximumGuardBand; guardBand++) {
                RouteCandidate candidate = evaluateRouteCandidate(circuit, cp, route,
                        preferredGuardBand, guardBand, useRouteCost);
                if (candidate == null) {
                    continue;
                }
                int fallbackSteps = guardBand - preferredGuardBand;
                if (bestFallbackCandidate == null || fallbackSteps < bestFallbackSteps
                        || (fallbackSteps == bestFallbackSteps
                        && candidate.cost < bestFallbackCandidate.cost - 1.0e-12)
                        || (fallbackSteps == bestFallbackSteps
                        && Math.abs(candidate.cost - bestFallbackCandidate.cost) <= 1.0e-12
                        && candidate.spectrum[0] < bestFallbackCandidate.spectrum[0])) {
                    bestFallbackCandidate = candidate;
                    bestFallbackSteps = fallbackSteps;
                }
                // Only the first feasible guard-band fallback on this route matters.
                break;
            }
        }

        if (bestFallbackCandidate != null) {
            commitRouteCandidate(circuit, cp, bestFallbackCandidate);
            return true;
        }

        Route fallbackRoute = allCandidateRoutes.get(0);
        int preferredGuardBand = cp.previewGuardBand(fallbackRoute);
        Modulation fallbackModulation = cp.getMesh().getAvaliableModulations().get(0);
        int[] fallbackSpectrum = null;
        int fallbackGuardBand = preferredGuardBand;
        for (int guardBand = preferredGuardBand;
             guardBand <= maximumGuardBand; guardBand++) {
            circuit.setRoute(fallbackRoute);
            circuit.setRequestGuardBand(guardBand);
            Modulation modulation = modulationSelection.selectModulation(
                    circuit, fallbackRoute, spectrumAssignment, cp);
            if (circuit.getSpectrumAssigned() != null) {
                fallbackModulation = modulation;
                fallbackSpectrum = circuit.getSpectrumAssigned().clone();
                fallbackGuardBand = guardBand;
                break;
            }
        }
        circuit.setRoute(fallbackRoute);
        circuit.setModulation(fallbackModulation);
        circuit.setRequestGuardBand(fallbackGuardBand);
        circuit.setSpectrumAssigned(fallbackSpectrum);
        cp.configureGuardBand(circuit, fallbackRoute, fallbackGuardBand);
        if (fallbackSpectrum == null) {
            circuit.setBlockCause(Circuit.BY_NO_FEASIBLE_SPECTRUM);
        }
        return false;
    }

    private RouteCandidate evaluateRouteCandidate(Circuit circuit, ControlPlane cp,
                                                 Route route, int preferredGuardBand,
                                                 int guardBand, boolean useRouteCost) {
        circuit.setRoute(route);
        circuit.setRequestGuardBand(guardBand);
        Modulation modulation = modulationSelection.selectModulation(
                circuit, route, spectrumAssignment, cp);
        int[] spectrum = circuit.getSpectrumAssigned();
        if (modulation == null || spectrum == null || !circuit.isQoT()) {
            return null;
        }
        try {
            if (!cp.isFeasibleRmlsaCandidate(circuit)) {
                return null;
            }
        } catch (Exception exception) {
            // A failed physical-layer evaluation cannot establish feasibility.
            return null;
        }

        double cost = useRouteCost
                ? routeCost(circuit, cp, route, guardBand, spectrum)
                : spectrum[0];
        return new RouteCandidate(route, modulation, spectrum.clone(), guardBand, cost);
    }

    private void commitRouteCandidate(Circuit circuit, ControlPlane cp,
                                      RouteCandidate candidate) {
        circuit.setRoute(candidate.route);
        circuit.setModulation(candidate.modulation);
        circuit.setRequestGuardBand(candidate.guardBand);
        circuit.setSpectrumAssigned(candidate.spectrum);
        cp.configureGuardBand(circuit, candidate.route, candidate.guardBand);
    }

    private static final class RouteCandidate {
        private final Route route;
        private final Modulation modulation;
        private final int[] spectrum;
        private final int guardBand;
        private final double cost;

        private RouteCandidate(Route route, Modulation modulation, int[] spectrum,
                               int guardBand, double cost) {
            this.route = route;
            this.modulation = modulation;
            this.spectrum = spectrum;
            this.guardBand = guardBand;
            this.cost = cost;
        }
    }

    /**
     * Tries guard bands from smallest to largest and accepts the first class
     * for which some candidate route passes spectrum, QoT and crosstalk checks.
     */
    private boolean rsaMinimumFeasible(Circuit circuit, ControlPlane cp,
                                       List<Route> candidateRoutes) {
        int minimumGuardBand = cp.getREGE().getMinimumGuardBand();
        int maximumGuardBand = cp.getREGE().getMaximumGuardBand();
        boolean useRouteCost = cp.getREGE().usesCongestionFragmentationRouteSelection();
        Route fallbackRoute = candidateRoutes.get(0);
        Modulation fallbackModulation = cp.getMesh().getAvaliableModulations().get(0);
        int[] fallbackSpectrum = null;
        int fallbackGuardBand = minimumGuardBand;

        for (int guardBand = minimumGuardBand; guardBand <= maximumGuardBand; guardBand++) {
            Route feasibleRoute = null;
            Modulation feasibleModulation = null;
            int[] feasibleSpectrum = null;
            double feasibleCost = Double.POSITIVE_INFINITY;

            for (Route route : candidateRoutes) {
                circuit.setRoute(route);
                circuit.setRequestGuardBand(guardBand);

                Modulation modulation = modulationSelection.selectModulation(
                        circuit, route, spectrumAssignment, cp);
                int[] spectrum = circuit.getSpectrumAssigned();
                if (spectrum != null && fallbackSpectrum == null) {
                    fallbackRoute = route;
                    fallbackModulation = modulation;
                    fallbackSpectrum = spectrum.clone();
                    fallbackGuardBand = guardBand;
                }

                if (modulation == null || spectrum == null || !circuit.isQoT()) {
                    continue;
                }
                try {
                    if (!cp.isFeasibleRmlsaCandidate(circuit)) {
                        continue;
                    }
                } catch (Exception exception) {
                    // A candidate whose physical-layer evaluation fails cannot
                    // be treated as feasible; keep searching the remaining routes.
                    continue;
                }

                double candidateCost = useRouteCost
                        ? routeCost(circuit, cp, route, guardBand, spectrum)
                        : spectrum[0];
                if (feasibleSpectrum == null || candidateCost < feasibleCost - 1.0e-12
                        || (Math.abs(candidateCost - feasibleCost) <= 1.0e-12
                        && spectrum[0] < feasibleSpectrum[0])) {
                    feasibleRoute = route;
                    feasibleModulation = modulation;
                    feasibleSpectrum = spectrum.clone();
                    feasibleCost = candidateCost;
                }
            }

            if (feasibleRoute != null) {
                circuit.setRoute(feasibleRoute);
                circuit.setModulation(feasibleModulation);
                circuit.setRequestGuardBand(guardBand);
                circuit.setSpectrumAssigned(feasibleSpectrum);
                cp.configureGuardBand(circuit, feasibleRoute, guardBand);
                return true;
            }
        }

        circuit.setRoute(fallbackRoute);
        circuit.setModulation(fallbackModulation);
        circuit.setRequestGuardBand(fallbackGuardBand);
        circuit.setSpectrumAssigned(fallbackSpectrum);
        cp.configureGuardBand(circuit, fallbackRoute, fallbackGuardBand);
        if (fallbackSpectrum == null) {
            circuit.setBlockCause(Circuit.BY_NO_FEASIBLE_SPECTRUM);
        }
        return false;
    }

    /**
     * Scores a feasible route without changing network state. Congestion is
     * measured after the candidate's data and newly required guard slots are
     * reserved. Fragmentation is estimated from the remaining usable blocks on
     * the selected core, with the candidate interval removed.
     */
    private double routeCost(Circuit circuit, ControlPlane cp, Route route,
                             int guardBand, int[] spectrum) {
        double congestionSum = 0.0;
        double maximumCongestion = 0.0;
        double fragmentationSum = 0.0;
        int measuredLinks = 0;

        int coreIndex = circuit.getIndexCore();
        for (Link link : route.getLinkList()) {
            Core core = link.getCore(coreIndex);
            if (core == null) {
                continue;
            }
            int totalSlots = core.getNumOfSlots();
            if (totalSlots <= 0) {
                continue;
            }

            int firstReservedSlot = Math.max(1, spectrum[0] - guardBand);
            int lastReservedSlot = Math.min(totalSlots, spectrum[1] + guardBand);
            int additionalReservedSlots = 0;
            for (int slot = firstReservedSlot; slot <= lastReservedSlot; slot++) {
                if (!core.isReservedSlot(slot)) {
                    additionalReservedSlots++;
                }
            }
            double projectedCongestion = (double) (core.getReservedSlots()
                    + additionalReservedSlots) / totalSlots;
            congestionSum += projectedCongestion;
            maximumCongestion = Math.max(maximumCongestion, projectedCongestion);
            fragmentationSum += projectedFragmentation(core, spectrum, guardBand);
            measuredLinks++;
        }

        if (measuredLinks == 0) {
            return Double.POSITIVE_INFINITY;
        }

        double meanCongestion = congestionSum / measuredLinks;
        double hotspotWeight = cp.getREGE().getHotspotWeight();
        double congestionCost = (1.0 - hotspotWeight) * meanCongestion
                + hotspotWeight * maximumCongestion;
        double fragmentationCost = fragmentationSum / measuredLinks;

        double congestionWeight = cp.getREGE().getCongestionCostWeight();
        double fragmentationWeight = cp.getREGE().getFragmentationCostWeight();
        double physicalImpactWeight = cp.getREGE().getPhysicalImpactCostWeight();
        double physicalImpactCost = 0.0;
        if (physicalImpactWeight > 0.0) {
            double qotImpact = cp.getLastQoTImpactOnOther();
            double crosstalkImpact = cp.getMesh().getCrosstalk()
                    .estimateImpactOnOthers(circuit);
            double qotMargin = circuit.getSNR()
                    - circuit.getModulation().getSNRthreshold();
            double crosstalkMargin = cp.getMesh().getCrosstalk()
                    .xtThreshold(circuit.getModulation()) - circuit.getXt();
            physicalImpactCost = (marginRisk(qotMargin) + marginRisk(crosstalkMargin)
                    + normalizedImpact(qotImpact) + normalizedImpact(crosstalkImpact)) / 4.0;
        }
        return combineRouteCosts(congestionCost, fragmentationCost, physicalImpactCost,
                congestionWeight, fragmentationWeight, physicalImpactWeight);
    }

    static double combineRouteCosts(double congestionCost, double fragmentationCost,
                                    double physicalImpactCost, double congestionWeight,
                                    double fragmentationWeight, double physicalImpactWeight) {
        double totalWeight = congestionWeight + fragmentationWeight + physicalImpactWeight;
        if (totalWeight <= 0.0) {
            return Double.POSITIVE_INFINITY;
        }
        return (congestionWeight * congestionCost
                + fragmentationWeight * fragmentationCost
                + physicalImpactWeight * physicalImpactCost) / totalWeight;
    }

    static double marginRisk(double marginDb) {
        if (!Double.isFinite(marginDb)) {
            return marginDb > 0.0 ? 0.0 : 1.0;
        }
        return 1.0 / (1.0 + Math.max(0.0, marginDb));
    }

    static double normalizedImpact(double impactDb) {
        if (!Double.isFinite(impactDb)) {
            return 1.0;
        }
        double nonNegativeImpact = Math.max(0.0, impactDb);
        return nonNegativeImpact / (1.0 + nonNegativeImpact);
    }

    private double projectedFragmentation(Core core, int[] assignedSpectrum, int guardBand) {
        List<int[]> usableBands = core.getFreeSpectrumBands(guardBand);
        int totalRemainingSlots = 0;
        int largestRemainingBand = 0;
        boolean intervalFound = false;

        for (int[] band : usableBands) {
            int bandSlots = band[1] - band[0] + 1;
            if (assignedSpectrum[0] >= band[0] && assignedSpectrum[1] <= band[1]) {
                intervalFound = true;
                int leftGuard = assignedSpectrum[0] > 1 ? guardBand : 0;
                int rightGuard = assignedSpectrum[1] < core.getNumOfSlots() ? guardBand : 0;
                int leftSlots = Math.max(0,
                        assignedSpectrum[0] - leftGuard - band[0]);
                int rightSlots = Math.max(0,
                        band[1] - assignedSpectrum[1] - rightGuard);
                totalRemainingSlots += leftSlots + rightSlots;
                largestRemainingBand = Math.max(largestRemainingBand,
                        Math.max(leftSlots, rightSlots));
            } else {
                totalRemainingSlots += bandSlots;
                largestRemainingBand = Math.max(largestRemainingBand, bandSlots);
            }
        }

        if (!intervalFound) {
            return 1.0;
        }
        if (totalRemainingSlots == 0) {
            return 0.0;
        }
        return 1.0 - (double) largestRemainingBand / totalRemainingSlots;
    }

    /**
	 * Returns the routing algorithm
	 * 
	 * @return KRoutingAlgorithmInterface
	 */
    public KRoutingAlgorithmInterface getRoutingAlgorithm(){
    	return kShortestsPaths;
    }
}
