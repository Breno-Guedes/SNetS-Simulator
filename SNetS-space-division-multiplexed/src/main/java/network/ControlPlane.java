package network;

import java.io.IOException;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Paths;
import com.opencsv.CSVWriter;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;

import grmlsa.GRMLSA;
import grmlsa.Route;
import network.Crosstalk;
import grmlsa.csa.CoreAndSpectrumAssignmentAlgorithmInterface;
import grmlsa.csa.REGE;
import grmlsa.csa.GBUN;
import grmlsa.integrated.IntegratedRMLSAAlgorithmInterface;
import grmlsa.integrated.CompleteSharing;
import grmlsa.mcsa.ModulationCoreAndSpectrumAssignmentAlgorithmInterface;
import grmlsa.modulation.Modulation;
import grmlsa.modulation.ModulationSelectionAlgorithmInterface;
import grmlsa.modulation.ModulationSelectionByDistanceAndBandwidth;
import grmlsa.routing.RoutingAlgorithmInterface;
import grmlsa.spectrumAssignment.SpectrumAssignmentAlgorithmInterface;
import grmlsa.trafficGrooming.TrafficGroomingAlgorithmInterface;
import request.RequestForConnection;
import util.IntersectionFreeSpectrum;

/**
 * Class that represents the control plane for a Transparent Elastic Optical Network.
 * This class should make calls to RMLSA algorithms, store routes in case of fixed routing, 
 * provide information about the state of the network, etc.
 *
 * @author Iallen
 */
public class ControlPlane implements Serializable {
	
	
	/*para base MLP*/
	//public static String[] cabecalho = {"slotsUsadosEnlace", "slotsTotalEnlace", "utilizacaoEnlace", "circuitosAtivosNoEnlace", "quantidadeSaltosRota", "quantidadeSlotsLivresRota", "utilizacaoRede", "modulacao", "circuitoSNR", "tipoBloqueio", "bandaDeGuarda"};
/*	public static String[] cabecalho = {"NdeSaltos",
										"QtdAdjacentes", 
										"SUA0", 
										"SUA1", 
										"SUA2", 
										"SUA3", 
										"SUA4", 
										"SUA5",
										"SUA6",
										"SUP0", 
										"SUP1", 
										"SUP2", 
										"SUP3", 
										"SUP4", 
										"SUP5",
										"SUP6",
										"Modulacao1",
										"Modulacao2",
										"Modulacao3", 
										"Core"};
*/	
	/*para base MLP2*/
	public static String[] cabecalho = {"saltos", "núcleo", "modulação", "comprimento", "primeiro slot", "ultimo slot", "XT", "OSNR", "banda", "consumo energia", "peso", "resultado"};
	
	
	


    private static final boolean NEURAL_DATASET_EXPORT_ENABLED =
            Boolean.getBoolean("snets.exportNeuralDataset");
    public static List<String[]> linhas = Collections.synchronizedList(new ArrayList<>());
    public static Link link = null;

    public static boolean isNeuralDatasetExportEnabled() {
        return NEURAL_DATASET_EXPORT_ENABLED;
    }

    private static void recordNeuralDatasetRow(String[] row) {
        if (NEURAL_DATASET_EXPORT_ENABLED) {
            linhas.add(row);
        }
    }
	
    protected int rsaType;
    protected RoutingAlgorithmInterface routing;
    protected SpectrumAssignmentAlgorithmInterface spectrumAssignment;
    protected CoreAndSpectrumAssignmentAlgorithmInterface coreandspectrumAssignment;
    protected ModulationCoreAndSpectrumAssignmentAlgorithmInterface modulationCoreAndSpectrumAssignment;
    protected IntegratedRMLSAAlgorithmInterface integrated;
    protected ModulationSelectionAlgorithmInterface modulationSelection;
    protected TrafficGroomingAlgorithmInterface grooming;
    
    protected ModulationSelectionAlgorithmInterface modSelectByDistForEvaluation; // used to check the blocking types
    
    protected Mesh mesh;
    protected REGE rege;
    protected GBUN gbun;
    private double lastQoTImpactOnOther;
    protected DatasetExporter datasetExporter;
    protected boolean transientState;
    
    /**
     * The first key represents the source node.
     * The second key represents the destination node.
     */
    protected HashMap<String, HashMap<String, List<Circuit>>> activeCircuits;
    
    private HashSet<Circuit> connectionList;

    /**
     * Instance the control plane with the list of active circuits in empty
     * 
     * @param mesh Mesh
     * @param rmlsaType int
     * @param trafficGroomingAlgorithm TrafficGroomingAlgorithmInterface
     * @param integratedRMLSAAlgorithm IntegratedRMLSAAlgorithmInterface
     * @param routingAlgorithm RoutingAlgorithmInterface
     * @param spectrumAssignmentAlgorithm SpectrumAssignmentAlgorithmInterface
     * @param modulationSelection ModulationSelectionAlgorithmInterface
     */
    public ControlPlane(Mesh mesh, int rmlsaType, TrafficGroomingAlgorithmInterface trafficGroomingAlgorithm, IntegratedRMLSAAlgorithmInterface integratedRMLSAAlgorithm, RoutingAlgorithmInterface routingAlgorithm, SpectrumAssignmentAlgorithmInterface spectrumAssignmentAlgorithm, ModulationSelectionAlgorithmInterface modulationSelection, CoreAndSpectrumAssignmentAlgorithmInterface coreandspectrumAssignment, ModulationCoreAndSpectrumAssignmentAlgorithmInterface modulationCoreAndSpectrumAssignment) {
        this.activeCircuits = new HashMap<>();
        this.connectionList = new HashSet<>();
        
        this.rsaType = rmlsaType;
        this.grooming = trafficGroomingAlgorithm;
        this.integrated = integratedRMLSAAlgorithm;
        this.routing = routingAlgorithm;
        this.spectrumAssignment = spectrumAssignmentAlgorithm;
        this.coreandspectrumAssignment = coreandspectrumAssignment;
        this.modulationCoreAndSpectrumAssignment = modulationCoreAndSpectrumAssignment;
        this.modulationSelection = modulationSelection;
        
        this.modSelectByDistForEvaluation = new ModulationSelectionByDistanceAndBandwidth();
        
        setMesh(mesh);
    }
    
    /**
     * This method creates a new transparent circuit.
     * 
     * @param rfc RequestForConnection
     * @return Circuit
     */
    public Circuit createNewCircuit(RequestForConnection rfc){
    	Circuit circuit = new Circuit();
		circuit.setPair(rfc.getPair());
		circuit.addRequest(rfc);
        // The guard band is selected after RMLSA has produced a candidate route.
		ArrayList<Circuit> circs = new ArrayList<>();
		circs.add(circuit);
		rfc.setCircuit(circs);
		return circuit;
    }
    
    /**
     * This method creates a new transparent circuit.
     * 
     * @param rfc RequestForConnection
     * @param p Pair
     * @return Circuit
     */
    public Circuit createNewCircuit(RequestForConnection rfc, Pair p) {
        Circuit circuit = new Circuit();
        circuit.setPair(p);
        circuit.addRequest(rfc);
        // The guard band is selected after RMLSA has produced a candidate route.
        if (rfc.getCircuits() == null) {
            rfc.setCircuit(new ArrayList<>());
        }
        rfc.getCircuits().add(circuit);
        return circuit;
    }

    /**
     * Configures the network mesh
     * 
     * @param mesh the mesh to set
     */
    public void setMesh(Mesh mesh) {
        this.mesh = mesh;
        this.rege = new REGE(mesh);
        this.gbun = new GBUN(mesh);
        
        mesh.computesPowerConsmption(this);
        
        // Initialize the active circuit list
        for (Node node1 : mesh.getNodeList()) {
            HashMap<String, List<Circuit>> hmAux = new HashMap<>();
            
            for (Node node2 : mesh.getNodeList()) {
            	if(!node1.equals(node2)){
	                hmAux.put(node2.getName(), new ArrayList<>());
            	}
            }
            activeCircuits.put(node1.getName(), hmAux);
        }
    }

    /**
     * Returns the network mesh
     * 
     * @return the mesh
     */
    public Mesh getMesh() {
        return mesh;
    }
    
    /**
     * Returns the modulation selection
     * 
     * @return ModulationSelection
     */
    public ModulationSelectionAlgorithmInterface getModulationSelection(){
    	return modulationSelection;
    }

    /**
     * Returns the spectrum assignment
     * 
     * @return SpectrumAssignmentAlgorithmInterface
     */
    public SpectrumAssignmentAlgorithmInterface getSpectrumAssignment(){
    	return spectrumAssignment;
    }
    
    /**
     * Returns the routing algorithm
     * 
     * @return RoutingAlgorithmInterface
     */
    public RoutingAlgorithmInterface getRouting(){
    	return routing;
    }
    
    /**
     * Returns the integrated RMLSA algorithm
     * 
     * @return IntegratedRMLSAAlgorithmInterface
     */
    public IntegratedRMLSAAlgorithmInterface getIntegrated(){
    	return integrated;
    }
    
    /**
     * This method tries to satisfy a certain request by checking if there are available resources for the establishment of the circuit.
     * This method verifies the possibility of satisfying a circuit request.
     *
     * @param rfc RequestForConnection
     * @return boolean
     */
    public boolean handleRequisition(RequestForConnection rfc) throws Exception {
        return grooming.searchCircuitsForGrooming(rfc, this);
    }

    /** Applies the active guard-band policy to the request. */
    public void configureGuardBand(Circuit circuit, Route route) {
        circuit.setRoute(route);
        if (gbun.isEnabled()) {
            circuit.setRequestGuardBand(gbun.select(mesh));
            circuit.setGbunDecisionUtil(gbun.getLastDecisionUtilization());
        } else {
            circuit.setRequestGuardBand(rege.select(mesh, route));
            circuit.setGbunDecisionUtil(rege.getLastDecisionUtilization());
        }
    }

    /** Records a guard band found by the minimum-feasible route search. */
    public void configureGuardBand(Circuit circuit, Route route, int selectedGuardBand) {
        circuit.setRoute(route);
        circuit.setRequestGuardBand(selectedGuardBand);
        if (gbun.isEnabled()) {
            gbun.recordSelection(mesh, selectedGuardBand);
            circuit.setGbunDecisionUtil(gbun.getLastDecisionUtilization());
        } else {
            rege.recordSelection(mesh, route, selectedGuardBand);
            circuit.setGbunDecisionUtil(rege.getLastDecisionUtilization());
        }
    }

    /** Previews the active policy without updating per-request statistics. */
    public int previewGuardBand(Route route) {
        return gbun.isEnabled() ? gbun.preview(mesh) : rege.preview(mesh, route);
    }

    /** Checks a candidate without reserving spectrum or changing network state. */
    public boolean isFeasibleRmlsaCandidate(Circuit circuit) throws Exception {
        lastQoTImpactOnOther = 0.0;
        return canAllocateSpectrum(circuit)
                && isAdmissibleQualityOfTransmission(circuit)
                && isAdmissibleCrostalk(circuit)
                && isAdmissibleCrostalkInOther(circuit);
    }

    public double getLastQoTImpactOnOther() {
        return lastQoTImpactOnOther;
    }

    public GBUN getGBUN() {
        return gbun;
    }

    public String getGuardBandStatistics() {
        return gbun.isEnabled() ? gbun.getStatistics() : rege.getStatistics();
    }

    /** @deprecated Use getREGE(). */
    @Deprecated
    public REGE getRAGE() {
        return rege;
    }

    public REGE getREGE() {
        return rege;
    }

    public void configureDatasetExporter(int loadPoint, int replication) {
        datasetExporter = new DatasetExporter(mesh, loadPoint, replication);
    }

    public void setTransientState(boolean transientState) {
        this.transientState = transientState;
    }

    public void closeDatasetExporter() throws IOException {
        if (datasetExporter != null) {
            datasetExporter.close();
        }
    }

    /**
     * This method ends a connection
     *
     * @param rfc RequestForConnection
     */
    public void finalizeConnection(RequestForConnection rfc) throws Exception {
        this.grooming.finishConnection(rfc, this);
    }

    
    //CLASSE ALTERADA
    //
    //
    //
    /**
     * This method is called after executing RMLSA algorithms to allocate resources in the network
     *
     * @param circuit Circuit
     */
    public void allocateCircuit(Circuit circuit) throws Exception {
        
    	//computeCrosstalk(circuit);
    	
        if(!allocateSpectrum(circuit, circuit.getSpectrumAssigned(), circuit.getRoute().getLinkList(), circuit.getGuardBand())){
            throw new Exception("Bad RMLSA choice. Spectrum cant be allocated.");
        }

        // Allocates transmitter and receiver
        circuit.getSource().getTxs().allocatesTransmitters();
        circuit.getDestination().getRxs().allocatesReceivers();
        
        addConnection(circuit);
        
        updateNetworkPowerConsumption();
        
        
    }
    
    //CLASSE ALTERADA
    //
    //
    //
    /**
     * This method allocates the spectrum band selected for the circuit in the route links
     * 
     * @param circuit Circuit
     * @param band int[]
     * @param links List<Link>
     */
    protected boolean allocateSpectrum(Circuit circuit, int band[], List<Link> links, int guardBand) throws Exception {
        for (int i = 0; i < links.size(); i++) {
            Link link = links.get(i);
            
            if(!link.getCore(circuit.getIndexCore()).useSpectrum(band, guardBand)){ //spectrum already in use
                i--;
                for(;i>=0;i--){
                    links.get(i).getCore(circuit.getIndexCore()).liberateSpectrum(band, guardBand);
                }
                return false;
            }
        }
        return true;
    }

    private boolean canAllocateSpectrum(Circuit circuit) {
        int[] band = circuit.getSpectrumAssigned();
        if (band == null || band.length != 2 || band[0] > band[1]) {
            return false;
        }

        for (Link link : circuit.getRoute().getLinkList()) {
            List<int[]> available = link.getCore(circuit.getIndexCore())
                    .getFreeSpectrumBands(circuit.getGuardBand());
            boolean contained = false;
            for (int[] candidate : available) {
                if (band[0] >= candidate[0] && band[1] <= candidate[1]) {
                    contained = true;
                    break;
                }
            }
            if (!contained) {
                return false;
            }
        }
        return true;
    }
    
    
    //CLASSE ALTERADA
    //
    //
    //
    /**
     * Releases the resources being used by a given circuit
     *
     * @param circuit
     */
    public void releaseCircuit(Circuit circuit) throws Exception {
        
        releaseSpectrum(circuit, circuit.getSpectrumAssigned(), circuit.getRoute().getLinkList(), circuit.getGuardBand());

        // Release transmitter and receiver
        circuit.getSource().getTxs().releasesTransmitters();
        circuit.getDestination().getRxs().releasesReceivers();

        removeConnection(circuit);

        updateNetworkPowerConsumption();
    }
    
    
    //CLASSE ALTERADA
    //
    //
    //
    /**
     * This method releases the allocated spectrum for the circuit
     * 
     * @param circuit Circuit
     * @param band int[]
     * @param links List<Link>
     */
    protected void releaseSpectrum(Circuit circuit, int band[], List<Link> links, int guardBand) throws Exception {
        for (int i = 0; i < links.size(); i++) {
        	Link link = links.get(i);
        	
//            link.liberateSpectrum(band, guardBand);
            link.getCore(circuit.getIndexCore()).liberateSpectrum(band, guardBand);
        }
    }
    
    
    //CLASSE ALTERADA
    //
    //
    //
    /**
     * This method tries to establish a new circuit in the network
     *
     * @param circuit Circuit
     * @return true if the circuit has been successfully allocated, false if the circuit can not be allocated.
     */
    public boolean establishCircuit(Circuit circuit) throws Exception {

    	
    	
    	// Check if there are free transmitters
        if(circuit.getSource().getTxs().hasFreeTransmitters()){
        	// Check if there are free receivers
            if(circuit.getDestination().getRxs().hasFreeRecivers()){
            	//System.out.println("001");
                // Can allocate spectrum
                if (tryEstablishNewCircuit(circuit)) {
                	               	
                    // QoT verification
                    if(isAdmissibleQualityOfTransmission(circuit)){
              
                    	if(isAdmissibleCrostalk(circuit)) {

                    		if(isAdmissibleCrostalkInOther(circuit)) { // COM XTO
 
                    			
                    			if (datasetExporter.capturesBeforeAllocation()) {
                    			    datasetExporter.record(circuit.getRequests().get(0), circuit, mesh,
                                                transientState);
                    			}
                    			if (!canAllocateSpectrum(circuit)) {
                    circuit.setBlockCause(Circuit.BY_SPECTRUM_RESERVATION_MISMATCH);
                    			    circuit.setWasBlocked(true);
                    			    return false;
                    			}
                    			allocateCircuit(circuit);
                    			if (datasetExporter.capturesAfterAllocation()) {
                    			    datasetExporter.record(circuit.getRequests().get(0), circuit, mesh,
                                                transientState);
                    			}
                    			
                    			
                    			mesh.getCrosstalk().atualizaXTnosOutros(circuit);
                    			
                    			//
                        		// NOva grava��o ML
                        		//
 /*                       		int[] modML = circuit.getModulationML();
                    			
                    			recordNeuralDatasetRow(new String[]{Integer.toString(circuit.getRoute().getHops()), //n�mero de saltos
										Integer.toString(circuit.getRoute().getLink(0).quantAdjacentsCores(circuit.indexCore)), //quantidade de cores adjacentes
										Integer.toString(circuit.getSpectrumUtilizationAbsolut()[0]), //SUA do core 0
										Integer.toString(circuit.getSpectrumUtilizationAbsolut()[1]), //SUA do core 1
										Integer.toString(circuit.getSpectrumUtilizationAbsolut()[2]), //SUA do core 2
										Integer.toString(circuit.getSpectrumUtilizationAbsolut()[3]), //SUA do core 3
										Integer.toString(circuit.getSpectrumUtilizationAbsolut()[4]), //SUA do core 4
										Integer.toString(circuit.getSpectrumUtilizationAbsolut()[5]), //SUA do core 5
										Integer.toString(circuit.getSpectrumUtilizationAbsolut()[6]), //SUA do core 6
										Integer.toString(circuit.getSpectrumUtilizationWeighted()[0]), //SUP do core 0
										Integer.toString(circuit.getSpectrumUtilizationWeighted()[1]), //SUP do core 1
										Integer.toString(circuit.getSpectrumUtilizationWeighted()[2]), //SUP do core 2
										Integer.toString(circuit.getSpectrumUtilizationWeighted()[3]), //SUP do core 3
										Integer.toString(circuit.getSpectrumUtilizationWeighted()[4]), //SUP do core 4
										Integer.toString(circuit.getSpectrumUtilizationWeighted()[5]), //SUP do core 5
										Integer.toString(circuit.getSpectrumUtilizationWeighted()[6]), //SUP do core 6
										Integer.toString(modML[0]), //Modula��o 0
										Integer.toString(modML[1]), //Modula��o 1
										Integer.toString(modML[2]), //Modula��o 2
										Integer.toString(circuit.indexCore)}); 	//Core
 */                   			
                    			//
                        		// NOva grava��o ML2
                        		//
                    			
                    			recordNeuralDatasetRow(new String[]{Integer.toString(circuit.getRoute().getHops()), //n�mero de saltos
										Integer.toString(circuit.getIndexCore()),
										Double.toString(circuit.getModulation().getM()),
										Double.toString(circuit.getRoute().getDistanceAllLinks()),
										Integer.toString(circuit.getSpectrumAssigned()[0]),
										Integer.toString(circuit.getSpectrumAssigned()[1]),
										Double.toString(circuit.getXt()),
										Double.toString(circuit.getSNR()),
										Double.toString(circuit.getRequiredBandwidth()),
										Double.toString(circuit.getPowerConsumption()), //Consumo de energia -- Breno
									    Double.toString(circuit.getPeso()), //Peso -- Breno
										Integer.toString(1)
                    					}); 	
                    			
                    	
                        
                    		return true; // Admits the circuit
                    		}
                    	}
                    }
                }
                
                if (circuit.getBlockCause() == Circuit.BY_NO_FEASIBLE_SPECTRUM) {
                    // CompleteSharing found no spectrum interval on any tested
                    // candidate. Preserve this diagnostic instead of masking it
                    // as a residual QoT or "other" failure.
                } else if(isBlockingByQoTN(circuit)) {
                	
 	                	circuit.setBlockCause(Circuit.BY_QOTN);
 	                	//imprimeLogBloqueado(circuit);
 	                	
 	                	//
                		// NOva grava��o ML2
                		//
            			
            			recordNeuralDatasetRow(new String[]{Integer.toString(circuit.getRoute().getHops()), //n�mero de saltos
								Integer.toString(circuit.getIndexCore()),
								Double.toString(circuit.getModulation().getM()),
								Double.toString(circuit.getRoute().getDistanceAllLinks()),
								Integer.toString(circuit.getSpectrumAssigned()[0]),
								Integer.toString(circuit.getSpectrumAssigned()[1]),
								Double.toString(circuit.getXt()),
								Double.toString(circuit.getSNR()),
								Double.toString(circuit.getRequiredBandwidth()),
								Double.toString(circuit.getPowerConsumption()), //Consumo de energia -- Breno
							    Double.toString(circuit.getPeso()), //Peso -- Breno
								Integer.toString(2)
            					}); 	
 	                	

 	                //}
            	}else if(!circuit.isQoTForOther()) {
            		//System.out.println("block");
            		circuit.setBlockCause(Circuit.BY_QOTO);
            		
            		//
            		// NOva grava��o ML2
            		//
        			
        			recordNeuralDatasetRow(new String[]{Integer.toString(circuit.getRoute().getHops()), //n�mero de saltos
							Integer.toString(circuit.getIndexCore()),
							Double.toString(circuit.getModulation().getM()),
							Double.toString(circuit.getRoute().getDistanceAllLinks()),
							Integer.toString(circuit.getSpectrumAssigned()[0]),
							Integer.toString(circuit.getSpectrumAssigned()[1]),
							Double.toString(circuit.getXt()),
							Double.toString(circuit.getSNR()),
							Double.toString(circuit.getRequiredBandwidth()),
							Double.toString(circuit.getPowerConsumption()), //Consumo de energia -- Breno
						    Double.toString(circuit.getPeso()), //Peso -- Breno
							Integer.toString(3)
        					}); 	
            		//imprimeLogBloqueado(circuit);
            	}else if(!circuit.getXtAdmissible()) {
            		circuit.setBlockCause(Circuit.BY_CROSSTALK);
            		
            		//
            		// NOva grava��o ML2
            		//
        			
        			recordNeuralDatasetRow(new String[]{Integer.toString(circuit.getRoute().getHops()), //n�mero de saltos
							Integer.toString(circuit.getIndexCore()),
							Double.toString(circuit.getModulation().getM()),
							Double.toString(circuit.getRoute().getDistanceAllLinks()),
							Integer.toString(circuit.getSpectrumAssigned()[0]),
							Integer.toString(circuit.getSpectrumAssigned()[1]),
							Double.toString(circuit.getXt()),
							Double.toString(circuit.getSNR()),
							Double.toString(circuit.getRequiredBandwidth()),
							Double.toString(circuit.getPowerConsumption()), //Consumo de energia -- Breno
						    Double.toString(circuit.getPeso()), //Peso -- Breno
							Integer.toString(4)
        					}); 	
            		//imprimeLogBloqueado(circuit);
            	}
            	else if(!circuit.getXtAdmissibleInOther()) { //COM XTO
            	//}else if(false) { //SEM XTO
            		//System.out.println(circuit.getPeso());
             		circuit.setBlockCause(Circuit.BY_CROSSTALKINOTHER);
             		
             		//
            		// NOva grava��o ML2
            		//
        			
        			recordNeuralDatasetRow(new String[]{Integer.toString(circuit.getRoute().getHops()), //n�mero de saltos
							Integer.toString(circuit.getIndexCore()),
							Double.toString(circuit.getModulation().getM()),
							Double.toString(circuit.getRoute().getDistanceAllLinks()),
							Integer.toString(circuit.getSpectrumAssigned()[0]),
							Integer.toString(circuit.getSpectrumAssigned()[1]),
							Double.toString(circuit.getXt()),
							Double.toString(circuit.getSNR()),
							Double.toString(circuit.getRequiredBandwidth()),
							Double.toString(circuit.getPowerConsumption()), //Consumo de energia -- Breno
						    Double.toString(circuit.getPeso()), //Peso -- Breno
							Integer.toString(5)
        					}); 	
            		//imprimeLogBloqueado(circuit);
            	}
            	else{
				if (circuit.getBlockCause() != Circuit.BY_NO_FEASIBLE_SPECTRUM) {
					circuit.setBlockCause(Circuit.BY_OTHER);
				}
            		
            		//
            		// NOva grava��o ML2
            		//
        			
  	
            		//imprimeLogBloqueado(circuit);
            	}
                
            }else{
                circuit.setBlockCause(Circuit.BY_LACK_RX);
            }
        }else{
            circuit.setBlockCause(Circuit.BY_LACK_TX);
        }
        
        circuit.setWasBlocked(true);
        
        
        return false; // Rejects the circuit
    }

    /**
     * This method verify that it is to test whether the blocking was by fragmentation
     *
     * @param circuit Circuit
     * @return boolean
     */
    private boolean shouldTestFragmentation(Circuit circuit) {
        Modulation modBD = modSelectByDistForEvaluation.selectModulation(circuit, circuit.getRoute(), spectrumAssignment, this);
        Modulation modCirc = circuit.getModulation();
        return !(modBD.getSNRthreshold() >= modCirc.getSNRthreshold());
    }
    
    /**
     * This method tries to answer a given request by allocating the necessary resources to the same one
     *
     * @param circuit Circuit
     * @return boolean
     */
    protected boolean tryEstablishNewCircuit(Circuit circuit) {

        switch (this.rsaType) {
            case GRMLSA.RSA_INTEGRATED:
                // CompleteSharing previews each candidate route and records
                // exactly one decision after choosing its final route.
                if (!(integrated instanceof CompleteSharing) && circuit.getRoute() != null) {
                    configureGuardBand(circuit, circuit.getRoute());
                }
                return integrated.rsa(circuit, this);

            case GRMLSA.RSA_SEQUENCIAL:
                if (routing.findRoute(circuit, this.getMesh())) {
                    configureGuardBand(circuit, circuit.getRoute());
                    //Modulation mod = modulationSelection.selectModulation(circuit, circuit.getRoute(), coreandspectrumAssignment, this);
                    Modulation mod = modulationSelection.selectModulation(circuit, circuit.getRoute(), spectrumAssignment, this);
                    circuit.setModulation(mod);
                    if(mod != null){
	                    //return coreandspectrumAssignment.assignSpectrum(mod.requiredSlots(circuit.getRequiredBandwidth()), circuit, this);
	                    return spectrumAssignment.assignSpectrum(mod.requiredSlots(circuit.getRequiredBandwidth()), circuit, this);
                    }
                }
            case GRMLSA.R_M_CSA:
                if (routing.findRoute(circuit, this.getMesh())) {
                    configureGuardBand(circuit, circuit.getRoute());
                    //Modulation mod = modulationSelection.selectModulation(circuit, circuit.getRoute(), coreandspectrumAssignment, this);
                    Modulation mod = modulationSelection.selectModulation(circuit, circuit.getRoute(), coreandspectrumAssignment, this);
                    circuit.setModulation(mod);
                    if(mod != null){
	                    //return coreandspectrumAssignment.assignSpectrum(mod.requiredSlots(circuit.getRequiredBandwidth()), circuit, this);
	                    return coreandspectrumAssignment.assignSpectrum(mod.requiredSlots(circuit.getRequiredBandwidth()), circuit, this);
                    }
                }
            case GRMLSA.R_MCSA:
                if (routing.findRoute(circuit, this.getMesh())) {
                    configureGuardBand(circuit, circuit.getRoute());
                    //Modulation mod = modulationSelection.selectModulation(circuit, circuit.getRoute(), coreandspectrumAssignment, this);
                    //Modulation mod = modulationSelection.selectModulation(circuit, circuit.getRoute(), coreandspectrumAssignment, this);
                    //circuit.setModulation(mod);
                    //if(mod != null){
	                    //return coreandspectrumAssignment.assignSpectrum(mod.requiredSlots(circuit.getRequiredBandwidth()), circuit, this);
	                return modulationCoreAndSpectrumAssignment.assignSpectrum(circuit, this);
                    //}
                }

        }

        return false;
    }


    /**
     * Increases the number of slots used by a given circuit
     * 
     * @param circuit Circuit
     * @param numSlotsUp int
     * @param numSlotsDown int
     * @return boolean
     * @throws Exception
     */
/*    public boolean expandCircuit(Circuit circuit, int numSlotsDown, int numSlotsUp) throws Exception {
        int currentSlots = circuit.getSpectrumAssigned()[1] - circuit.getSpectrumAssigned()[0] + 1;
        int maxAmplitude = circuit.getPair().getSource().getTxs().getMaxSpectralAmplitude();
        if(currentSlots + numSlotsDown + numSlotsUp > maxAmplitude) return false;
        
        // Calculates the spectrum band at top
        int upperBand[] = new int[2];
        upperBand[0] = circuit.getSpectrumAssigned()[1] + 1;
        upperBand[1] = upperBand[0] + numSlotsUp - 1;
        
        // Calculates the spectrum band at bottom
        int bottomBand[] = new int[2];
        bottomBand[1] = circuit.getSpectrumAssigned()[0] - 1;
        bottomBand[0] = bottomBand[1] - numSlotsDown + 1;
        
        // Saves the allocated spectrum band without the expansion
        int specAssigAt[] = circuit.getSpectrumAssigned();
        
        // New spectrum band with expansion
        int newSpecAssigAt[] = specAssigAt.clone();
        newSpecAssigAt[0] = bottomBand[0];
        newSpecAssigAt[1] = upperBand[1];
        
        // Releasing the spectrum and guard bands already allocated
        releaseSpectrum(circuit, specAssigAt, circuit.getRoute().getLinkList(), circuit.getGuardBand());
        
        // Try to expand circuit
        circuit.setSpectrumAssigned(newSpecAssigAt);
        if(!allocateSpectrum(circuit, newSpecAssigAt, circuit.getRoute().getLinkList(), circuit.getGuardBand())){
            throw new Exception("Bad RMLSA. Spectrum cant be allocated.");
        }
        
        // Verifies if the expansion did not affect the QoT of the circuit or other already active circuits
        boolean QoT = isAdmissibleQualityOfTransmission(circuit);
        
        if(!QoT){
        	
        	// QoT was not acceptable after expansion, releasing the spectrum
        	releaseSpectrum(circuit, newSpecAssigAt, circuit.getRoute().getLinkList(), circuit.getGuardBand());
        	
        	// Reallocating the spectrum and guard bands without the expansion
        	circuit.setSpectrumAssigned(specAssigAt);
        	if(!allocateSpectrum(circuit, specAssigAt, circuit.getRoute().getLinkList(), circuit.getGuardBand())){
                throw new Exception("Bad RMLSA. Spectrum cant be allocated.");
            }
        	
        	// Recalculates the QoT and OSNR of the circuit
            computeQualityOfTransmission(circuit, null, false);
            
        }else{
            this.updateNetworkPowerConsumption();
        }
        
        return QoT;
    }*/

    /**
     * Decreases the number of slots used by a given circuit
     * 
     * @param circuit Circuit
     * @param numSlotsDown int
     * @param numSlotsUp int
     * @throws Exception
     */
/*    public void retractCircuit(Circuit circuit, int numSlotsDown, int numSlotsUp) throws Exception {
    	
        // Calculates the spectrum band at top
        int upperBand[] = new int[2];
        upperBand[1] = circuit.getSpectrumAssigned()[1];
        upperBand[0] = upperBand[1] - numSlotsUp + 1;
        
        // Calculates the spectrum band at bottom
        int bottomBand[] = new int[2];
        bottomBand[0] = circuit.getSpectrumAssigned()[0];
        bottomBand[1] = bottomBand[0] + numSlotsDown - 1;
        
        // New spectrum band after retraction
        int newSpecAssign[] = circuit.getSpectrumAssigned().clone();
        newSpecAssign[0] = bottomBand[1] + 1;
        newSpecAssign[1] = upperBand[0] - 1;
        
        // Releasing the spectrum and guard bands already allocated
        releaseSpectrum(circuit, circuit.getSpectrumAssigned(), circuit.getRoute().getLinkList(), circuit.getGuardBand());
        
        // Reallocates the spectrum and guard bands after retraction
        circuit.setSpectrumAssigned(newSpecAssign);
        if(!allocateSpectrum(circuit, newSpecAssign, circuit.getRoute().getLinkList(), circuit.getGuardBand())){
            throw new Exception("Bad RMLSA. Spectrum cant be allocated.");
        }
        
        // Recalculates the QoT and OSNR of the circuit
        computeQualityOfTransmission(circuit, null, false);
        
        this.updateNetworkPowerConsumption();
    }*/

    /**
     * To find active circuits on the network with specified source and destination
     *
     * @param source String
     * @param destination String
     * @return List<Circuit>
     */
    public List<Circuit> searchForActiveCircuits(String source, String destination) {
        return this.activeCircuits.get(source).get(destination);
    }
    
    /**
     * To find active circuits on the network with specified source
     * 
     * @param source String
     * @return List<Circuit>
     */
    public List<Circuit> searchForActiveCircuits(String source){
        List<Circuit> res = new ArrayList<>();
        for(List<Circuit> lc : activeCircuits.get(source).values()){
            res.addAll(lc);
        }
        return res;
    }
    
    /**
     * To find active circuits on the network
     * 
     * @return List<Circuit>
     */
    public List<Circuit> searchForActiveCircuits(){
        List<Circuit> res = new ArrayList<>();
        for(HashMap<String, List<Circuit>> hA : activeCircuits.values()){
            for(List<Circuit> lc : hA.values()){
                res.addAll(lc);
            }
        }
        return res;
    }
    
    /**
     * This method verifies the transmission quality of the circuit in the establishment 
     * and also verifies the transmission quality of the other already active circuits
     * 
     * @param circuit Circuit
     * @return boolean
     */
    protected boolean isAdmissibleQualityOfTransmission(Circuit circuit) throws Exception {
    	
    	// Check if it is to test the QoT
    	if(mesh.getPhysicalLayer().isActiveQoT()){
    		
    		// Verifies the QoT of the current circuit
    		if(computeQualityOfTransmission(circuit, null, false)){
    			boolean QoTForOther = true;
    			
    			// Check if it is to test the QoT of other already active circuits
    			if(mesh.getPhysicalLayer().isActiveQoTForOther()){
    				
    				// Calculates the QoT of the other circuits
    				QoTForOther = computeQoTForOther(circuit);
    				circuit.setQoTForOther(QoTForOther);
    			}
    			
    			return QoTForOther;
    		}
    		
    		return false; // Circuit can not be established
    	}
    	
		// If it does not check the QoT then it returns acceptable
		return true;
    }
    
    public boolean isAdmissibleCrostalk(Circuit circuit) {
    	double xt = mesh.getCrosstalk().calculaCrosstalk(circuit);
    	boolean isAdm = mesh.getCrosstalk().isAdmissible(circuit, xt);
    	
    	//System.out.println("Modulacao escolhida: "+circuit.getModulation().getName()+" O limiar �: "+mesh.getCrosstalk().xtThreshold(circuit.getModulation()));
    	//System.out.println(xt);
    	//System.out.println(isAdm);
    	
    	
    	circuit.setXt(xt);
    	circuit.setXtAdmissible(isAdm);
    	
    	if(isAdm) {  
    		//System.out.println("deu certo");
    		//System.out.println("--");
    		return true;
    	}else {
    		//System.out.println("bloqueio por xt");
    		//System.out.println("--");
    		//circuit.setBlockCause(Circuit.BY_CROSSTALK);
    		return false;
    	}
    }
    
    public boolean isAdmissibleCrostalkInOther(Circuit circuit) {
    	//double xt = mesh.getCrosstalk().calculaCrosstalk(circuit);
    	boolean isAdm = mesh.getCrosstalk().isAdmissibleInOthers(circuit);
    	
    	//System.out.println("Modulacao escolhida: "+circuit.getModulation().getName()+" O limiar �: "+mesh.getCrosstalk().xtThreshold(circuit.getModulation()));
    	//System.out.println(xt);
    	//System.out.println(isAdm);
    	
    	
    	//circuit.setXt(xt);
    	circuit.setXtAdmissibleInOther(isAdm);
    	
    	if(isAdm) {  
    		//System.out.println("deu certo");
    		//System.out.println("--");
    		return true;
    	}else {
    		//System.out.println("bloqueio por xt");
    		//System.out.println("--");
    		//circuit.setBlockCause(Circuit.BY_CROSSTALKINOTHER);
    		return false;
    	}
    }
    
    
    public boolean isAdmissibleCrostalkInOtherImprimirLog(Circuit circuit) {
    	//double xt = mesh.getCrosstalk().calculaCrosstalk(circuit);
    	//boolean isAdm = mesh.getCrosstalk().isAdmissibleInOthersImprimirLog(circuit);
    	boolean isAdm = mesh.getCrosstalk().isAdmissibleInOthersImprimirLog(circuit);
    	
    	//System.out.println("Modulacao escolhida: "+circuit.getModulation().getName()+" O limiar �: "+mesh.getCrosstalk().xtThreshold(circuit.getModulation()));
    	//System.out.println(xt);
    	//System.out.println(isAdm);
    	
    	
    	//circuit.setXt(xt);
    	//circuit.setXtAdmissibleInOther(isAdm);
    	
    	if(isAdm) {  
    		//System.out.println("deu certo");
    		//System.out.println("--");
    		return true;
    	}else {
    		//System.out.println("bloqueio por xt");
    		//System.out.println("--");
    		//circuit.setBlockCause(Circuit.BY_CROSSTALKINOTHER);
    		return false;
    	}
    }
    
    /**
     * This method verifies the quality of the transmission of the circuit
     * The circuit in question has already allocated the network resources
     * 
     * @param circuit Circuit
     * @param addTestCircuit boolean - To add the test circuit to the circuit list
     * @return boolean - True, if QoT is acceptable, or false, otherwise
     */
    public boolean computeQualityOfTransmission(Circuit circuit, Circuit testCircuit, boolean addTestCircuit){
    	double SNR = mesh.getPhysicalLayer().computeSNRSegment(circuit, circuit.getRoute(), 0, circuit.getRoute().getNodeList().size() - 1, circuit.getModulation(), circuit.getSpectrumAssigned(), testCircuit, addTestCircuit);
    	double SNRdB = PhysicalLayer.ratioForDB(SNR);
		circuit.setSNR(SNRdB);

		
		boolean QoT = mesh.getPhysicalLayer().isAdmissible(circuit.getModulation(), SNRdB, SNR);
		circuit.setQoT(QoT);
		
		//System.out.println("--------\n A OSNR �: "+SNRdB+"\n\n----------");
		
		return QoT;
    }
    
    /**
     * This method verifies the crosstalk of the circuit
     * The circuit in question has already allocated the network resources
     * 
     * @param circuit Circuit
     * @param addTestCircuit boolean - To add the test circuit to the circuit list
     * @return boolean - True, if QoT is acceptable, or false, otherwise
     */
    public boolean computeCrosstalk(Circuit circuit){
    	double xt = mesh.getCrosstalk().calculaCrosstalk(circuit);
    	boolean xtAdmissible = mesh.getCrosstalk().isAdmissible(circuit, xt);
    	
    	circuit.setXt(xt);
    	circuit.setXtAdmissible(xtAdmissible);
    	
    	return xtAdmissible;
    }
    
    /**
     * This method verifies the transmission quality of the other already active circuits
     * 
     * @param circuit Circuit
     * @return boolean - True, if it did not affect another circuit, or false otherwise
     */
    public boolean computeQoTForOther(Circuit circuit){
        lastQoTImpactOnOther = 0.0;
    	HashSet<Circuit> circuits = new HashSet<Circuit>(); // Circuit list for test
    	HashMap<Circuit, Double> circuitsSNR = new HashMap<Circuit, Double>(); // To guard the SNR of the test list circuits
    	HashMap<Circuit, Boolean> circuitsQoT = new HashMap<Circuit, Boolean>(); // To guard the QoT of the test list circuits
		
    	// Search for all circuits that have links in common with the circuit under evaluation
		Route route = circuit.getRoute();
		for (Link link : route.getLinkList()) {
			
			// Picks up the active circuits that use the link
			HashSet<Circuit> circuitsTemp = link.getCore(circuit.getIndexCore()).getCircuitList();
            for (Circuit circuitTemp : circuitsTemp) {
            	
            	// If the circuit is different from the circuit under evaluation and is not in the circuit list for test
                if (!circuit.equals(circuitTemp) && !circuits.contains(circuitTemp)) {
                    circuits.add(circuitTemp);
                }
            }
		}
		
		double totalSnrLoss = 0.0;
		int measuredCircuits = 0;
		// Tests the QoT of circuits
        for (Circuit circuitTemp : circuits) {
        	
        	// Stores the SNR and QoT values
        	circuitsSNR.put(circuitTemp, circuitTemp.getSNR());
            circuitsQoT.put(circuitTemp, circuitTemp.isQoT());
            
            // Recompute the baseline because cached SNR can predate the most
            // recently admitted circuits, then measure the projected candidate.
            computeQualityOfTransmission(circuitTemp, null, false);
            double baselineSNR = circuitTemp.getSNR();
            boolean QoT = computeQualityOfTransmission(circuitTemp, circuit, true);
            totalSnrLoss += Math.max(0.0, baselineSNR - circuitTemp.getSNR());
            measuredCircuits++;
            
            if (!QoT) {
				lastQoTImpactOnOther = totalSnrLoss / measuredCircuits;
            	
            	// Returns the SNR and QoT values of circuits before the establishment of the circuit in evaluation
            	for (Circuit circuitAux : circuitsSNR.keySet()) {
            		circuitAux.setSNR(circuitsSNR.get(circuitAux));
            		circuitAux.setQoT(circuitsQoT.get(circuitAux));
            	}
            	
                return false;
            }
        }

        // This routine is an admission probe. The accepted circuit is allocated
        // afterward, so candidate evaluation must not leave projected SNR/QoT
        // values behind on active circuits.
        for (Circuit circuitAux : circuitsSNR.keySet()) {
            circuitAux.setSNR(circuitsSNR.get(circuitAux));
            circuitAux.setQoT(circuitsQoT.get(circuitAux));
        }
        lastQoTImpactOnOther = measuredCircuits == 0
                ? 0.0 : totalSnrLoss / measuredCircuits;
        
		return true;
    }
    
    /**
     * Calculates the amount of SNR impacted by a circuit in other circuits
     * 
     * @param circuit Circuit
     * @return double - SNR impact
     */
    public double computesImpactOnSNROther(Circuit circuit){
    	HashSet<Circuit> circuits = new HashSet<Circuit>(); // Circuit list for test
    	//TreeSet<Circuit> circuits = new TreeSet<Circuit>(); // Circuit list for test
    	HashMap<Circuit, Double> circuitsSNR = new HashMap<Circuit, Double>(); // To guard the SNR of the test list circuits
    	HashMap<Circuit, Boolean> circuitsQoT = new HashMap<Circuit, Boolean>(); // To guard the QoT of the test list circuits

    	// Search for all circuits that have links in common with the circuit under evaluation
		Route route = circuit.getRoute();
		for (Link link : route.getLinkList()) {
			
			// Picks up the active circuits that use the link
			HashSet<Circuit> circuitsTemp = link.getCore(circuit.getIndexCore()).getCircuitList();
            for (Circuit circuitTemp : circuitsTemp) {
            	
            	// If the circuit is different from the circuit under evaluation and is not in the circuit list for test
                if (!circuit.equals(circuitTemp) && !circuits.contains(circuitTemp)) {
                    circuits.add(circuitTemp);
                }
            }
		}
		
		double SNRimpact = 0.0;
		double SNRtemp = 0.0;
		double SNRtemp2 = 0.0;
		double SNRdif = 0.0;
		
        for (Circuit circuitTemp : circuits) {
        	
        	// Stores the SNR and QoT values
        	circuitsSNR.put(circuitTemp, circuitTemp.getSNR());
            circuitsQoT.put(circuitTemp, circuitTemp.isQoT());
            SNRtemp2 = circuitTemp.getSNR();
            
        	// Computes the SNR of the circuitTemp without considering the circuit
            computeQualityOfTransmission(circuitTemp, circuit, false);
            SNRtemp = circuitTemp.getSNR();
            
            // Computes the SNR of the circuitTemp considering the circuit
        	//computeQualityOfTransmission(circuitTemp, circuit, true);
        	//double SNRtemp3 = circuitTemp.getSNR();
            
            circuitTemp.setSNR(circuitsSNR.get(circuitTemp));
            circuitTemp.setQoT(circuitsQoT.get(circuitTemp));
            
        	SNRdif = SNRtemp - SNRtemp2;
        	if(SNRdif < 0.0) {
        		SNRdif = -1.0 * SNRdif;
        	}
        	
        	SNRimpact += SNRdif;
        }
        
		return SNRimpact;
    }
    
    /**
	 * This method returns the power consumption of a given circuit.
	 * 
	 * @return double - power consumption (W)
	 */
	public double getPowerConsumption(Circuit circuit){
		double powerConsumption = EnergyConsumption.computePowerConsumptionBySegment(this, circuit, circuit.getRoute(), 0, circuit.getRoute().getNodeList().size() - 1, circuit.getModulation(), circuit.getSpectrumAssigned());
		circuit.setPowerConsumption(powerConsumption);
		return powerConsumption;
	}
	
	/**
	 * This method returns the list of active circuits
	 * 
	 * @return Circuit
	 */
	public HashSet<Circuit> getConnections(){
		return connectionList;
	}
	
	/**
	 * This method adds a circuit to the list of active circuits
	 * 
	 * @param circuit Circuit
	 */
	public void addConnection(Circuit circuit){
		activeCircuits.get(circuit.getSource().getName()).get(circuit.getDestination().getName()).add(circuit);
		
		if(!connectionList.contains(circuit)){
			connectionList.add(circuit);
		}
		
	    for (int i = 0; i < circuit.getRoute().getLinkList().size(); i++) {
	    	circuit.getRoute().getLinkList().get(i).getCore(circuit.getIndexCore()).addCircuit(circuit);
	    }
	}
	
	/**
	 * This method removes a circuit from the active circuit list
	 * 
	 * @param circuit Circuit
	 */
	public void removeConnection(Circuit circuit){
		activeCircuits.get(circuit.getSource().getName()).get(circuit.getDestination().getName()).remove(circuit);
		
		if(connectionList.contains(circuit)){
			mesh.getCrosstalk().atualizaXTnosOutrosRemocao(circuit);
			connectionList.remove(circuit);
			//System.out.println("\nCaminho �ptico "+circuit.getId()+" removido!!\n");
		}
		
	    for (int i = 0; i < circuit.getRoute().getLinkList().size(); i++) {
	    	circuit.getRoute().getLinkList().get(i).getCore(circuit.getIndexCore()).removeCircuit(circuit);
	    }
	}
	
	/**
	 * This method checks whether the circuit blocking was by QoTN
	 * Returns true if the blocking was by QoTN and false otherwise
	 *
	 * @return boolean
	 */
	public boolean isBlockingByQoTN(Circuit circuit){
		// Check if it is to test the QoT
        if(mesh.getPhysicalLayer().isActiveQoT()){
            // Check if it is possible to compute the circuit QoT
            if(circuit.getRoute() != null && circuit.getModulation() != null && circuit.getSpectrumAssigned() != null){
                // Check if the QoT is acceptable
                if(!computeQualityOfTransmission(circuit, null, false)){
                    return true;
                }
            }
	    }
		return false;
	}
	
	/**
	 * This method checks whether the circuit blocking was by fragmentation
	 * Returns true if the blocking was by fragmentation and false otherwise
	 *
	 * @return boolean
	 */
	public boolean isBlockingByFragmentation(Circuit circuit){
		
        if (circuit.getRoute() == null) return false;
        
        // For fragmentation verification
        Modulation modBD = modSelectByDistForEvaluation.selectModulation(circuit, circuit.getRoute(), spectrumAssignment, this);
        //Modulation modBD = modSelectByDistForEvaluation.selectModulation(circuit, circuit.getRoute(), coreandspectrumAssignment, this);
        
        List<int[]> merge = IntersectionFreeSpectrum.merge(circuit.getRoute(), circuit.getGuardBand(), circuit.getIndexCore());
        
        int totalFree = 0;
        for (int[] band : merge) {
            totalFree += (band[1] - band[0] + 1);
        }
        
        int numSlotsRequired = modBD.requiredSlots(circuit.getRequiredBandwidth());
        if (totalFree >= numSlotsRequired) {
            return true;
        }
        
        return false;
	}
	
	/**
	 * Returns the list of modulation used by the circuit
	 * 
	 * @param circuit
	 * @return List<Modulation>
	 */
	public List<Modulation> getModulationsUsedByCircuit(Circuit circuit){
		List<Modulation> modList = new ArrayList<>();
		modList.add(circuit.getModulation());
		return modList;
	}
	
	/**
	 * This method returns the circuit SNR delta
	 * Can change according to the type of circuit
	 * 
	 * @return double - delta SNR (dB)
	 */
	public double getDeltaSNR(Circuit circuit){
		double SNR = mesh.getPhysicalLayer().computeSNRSegment(circuit, circuit.getRoute(), 0, circuit.getRoute().getNodeList().size() - 1, circuit.getModulation(), circuit.getSpectrumAssigned(), null, false);
		double SNRdB = PhysicalLayer.ratioForDB(SNR);
		
		double modulationSNRthreshold = circuit.getModulation().getSNRthreshold();
		double deltaSNR = SNRdB - modulationSNRthreshold;
		
		return deltaSNR;
	}
	
	/**
	 * Updates the network's power consumption
	 */
    private void updateNetworkPowerConsumption(){
        this.mesh.computesPowerConsmption(this);
    }

    /**
     * Returns the data transmitted
     * 
     * @return double
     */
    public double getDataTransmitted() {
    	double dataTransmitted = 0.0;
    	
    	HashSet<Circuit> circuitList = this.getConnections();
		for(Circuit circuit : circuitList){
			dataTransmitted += circuit.getRequiredBandwidth();
		}
		
		return dataTransmitted;
    }
    
    public static void SalvarCSV() {
	if (!NEURAL_DATASET_EXPORT_ENABLED) {
	    return;
	}
	
// Para criar base de ML
//
	Writer writer = null;
    try {
    	writer = Files.newBufferedWriter(Paths.get("baseMLJurandir.csv"));
	} catch (IOException e) {
		e.printStackTrace();
	}
    
    CSVWriter csvWriter = new CSVWriter(writer);            
    csvWriter.writeNext(cabecalho);
    csvWriter.writeAll(linhas);
    try {
		csvWriter.flush();
		writer.close();
	} catch (IOException e) {
		// TODO Auto-generated catch block
		e.printStackTrace();
	}
    
	}
    
    private void imprimeLogAceito(Circuit circuit) {
    	System.out.println("\n");
		
		System.out.println("ID do caminho �ptico: "+circuit.getId());
		System.out.println("Rota do caminho �ptico "+circuit.getId()+": "+circuit.getRoute().getRouteInString());
		System.out.println("Comprimento total da rota do caminho �ptico "+circuit.getId()+": "+circuit.getRoute().getDistanceAllLinks());
		System.out.println("Formato de modul��o do caminho �ptico "+circuit.getId()+": "+circuit.getModulation().getName()+" (limiar: "+mesh.getCrosstalk().xtThreshold(circuit.getModulation())+")");
		
		if(circuit.getSpectrumAssigned()==null) {
			System.out.println("Quantidade de Slots usados pelo caminho �ptico "+circuit.getId()+" �: --");
			System.out.println("Slots usados pelo caminho �ptico "+circuit.getId()+" s�o: --");
		}else {
			System.out.println("Quantidade de Slots usados pelo caminho �ptico "+circuit.getId()+" �: "+(circuit.getSpectrumAssigned()[1] - circuit.getSpectrumAssigned()[0] + 1));
			System.out.println("Slots usados pelo caminho �ptico "+circuit.getId()+" �: "+circuit.getSpectrumAssigned()[0]+"-"+circuit.getSpectrumAssigned()[1]);
		}
			
		System.out.println("N�cleo usado pelo caminho �ptico "+circuit.getId()+" �: "+circuit.getIndexCore());
		//System.out.println("Crosstalk neste caminho �ptico: "+circuit.getXt());
		
		System.out.println("Crosstalk do caminho �ptico "+circuit.getId()+" �: "+circuit.getXt());
		isAdmissibleCrostalkInOtherImprimirLog(circuit);
		System.out.println("Caminho �ptico "+circuit.getId()+" alocado! ");
	}
    
    private void imprimeLogBloqueado(Circuit circuit) {
		System.out.println("\n");
		
		System.out.println("ID do caminho �ptico: "+circuit.getId());
		System.out.println("Rota do caminho �ptico "+circuit.getId()+": "+circuit.getRoute().getRouteInString());
		System.out.println("Comprimento total da rota do caminho �ptico "+circuit.getId()+": "+circuit.getRoute().getDistanceAllLinks());
		System.out.println("Formato de modul��o do caminho �ptico "+circuit.getId()+": "+circuit.getModulation().getName()+" (limiar: "+mesh.getCrosstalk().xtThreshold(circuit.getModulation())+")");
		
		if(circuit.getSpectrumAssigned()==null) {
			System.out.println("Quantidade de Slots usados pelo caminho �ptico "+circuit.getId()+" �: --");
			System.out.println("Slots usados pelo caminho �ptico "+circuit.getId()+" s�o: --");
		}else {
			System.out.println("Quantidade de Slots usados pelo caminho �ptico "+circuit.getId()+" �: "+(circuit.getSpectrumAssigned()[1] - circuit.getSpectrumAssigned()[0] + 1));
			System.out.println("Slots usados pelo caminho �ptico "+circuit.getId()+" �: "+circuit.getSpectrumAssigned()[0]+"-"+circuit.getSpectrumAssigned()[1]);
		}
			
		System.out.println("N�cleo usado pelo caminho �ptico "+circuit.getId()+" �: "+circuit.getIndexCore());
		//System.out.println("Crosstalk neste caminho �ptico: "+circuit.getXt());
		
		System.out.println("Crosstalk do caminho �ptico "+circuit.getId()+" �: "+circuit.getXt());
		isAdmissibleCrostalkInOtherImprimirLog(circuit);
		System.out.println("Caminho �ptico "+circuit.getId()+" bloqueado por: "+circuit.getBlockCause());
	}

}
