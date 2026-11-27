package grmlsa.mcsa;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Random;

import grmlsa.Route;
import grmlsa.csa.CoreAndSpectrumAssignmentAlgorithmInterface;
import grmlsa.modulation.Modulation;
import network.Circuit;
import network.ControlPlane;
import network.Crosstalk;
import network.Link;
import network.Mesh;
import network.PhysicalLayer;
import util.IntersectionFreeSpectrum;

public class CIAMCSA implements ModulationCoreAndSpectrumAssignmentAlgorithmInterface{

	public static final int BREAKPOINT1 = 107;
	public static final int BREAKPOINT2 = 214;
	
	public static final int WEIGHT1 = 6;
	public static final int WEIGHT2 = 3;
	public static final int WEIGHT3 = 1;
	public static final int WEIGHT4 = 2;
	
	public static final int WEIGHTABS = 1;
	public static final int WEIGHTWEI = 1;
	public static final int WEIGHTROUT = 8;
	
	private int coreOfTheTime;
	private double xtCandidate;
	private double xtBestCandidate;
	private Circuit circuitCandidate;
	private Circuit circuitBestCandidate;
	private Crosstalk crosstalk;
	
	private List<Modulation> avaliableModulations;
		
	public CIAMCSA() {
		this.crosstalk = new Crosstalk();
	}
	
	
	public boolean assignSpectrum(Circuit circuit, ControlPlane cp) {
		//System.out.println("------------------oi");
		
		if(avaliableModulations == null) {
			avaliableModulations = cp.getMesh().getAvaliableModulations();
		}
		
		boolean flagQoT = false; // Assuming that the circuit QoT starts as not acceptable
		
		// Modulation and spectrum selected
		Modulation chosenMod = null;
		int chosenBand[] = null;
		int chosenCore = 6;
		
		// Modulation which at least allocates spectrum, used to avoid error in metrics
		Modulation alternativeMod = null;
		int alternativeBand[] = null;
		int alternativeCore = 6;
		
		for (int m = 0; m < avaliableModulations.size(); m++) {
			Modulation mod = avaliableModulations.get(m);
			circuit.setModulation(mod);
			int numberOfSlots = mod.requiredSlots(circuit.getRequiredBandwidth());
			
			if(assignSpectrum2(numberOfSlots, circuit, cp)){
				int band[] = circuit.getSpectrumAssigned();
				
				if(alternativeMod == null){
					alternativeMod = mod; // The first modulation that was able to allocate spectrum
					alternativeBand = band;
					alternativeCore = circuit.getIndexCore();
				}
				
				//if(cp.getMesh().getPhysicalLayer().isAdmissibleModultion(circuit, route, mod, band, null, false)){
					chosenMod = mod; // Save the modulation that has admissible QoT
					chosenBand = band;
					chosenCore = circuit.getIndexCore();
					
					flagQoT = true;
				//}
			}
		}
		
		if(chosenMod == null){ // QoT is not enough for all modulations
			chosenMod = avaliableModulations.get(0); // To avoid metric error
			chosenBand = null;
			
			if(alternativeMod != null){ // Allocated spectrum using some modulation, but the QoT was inadmissible 
				chosenMod = alternativeMod;
				chosenBand = alternativeBand;
				chosenCore = alternativeCore;
			}
		}
		
		// Configures the circuit information. They can be used by the method that requested the modulation selection
		circuit.setModulation(chosenMod);
		circuit.setIndexCore(chosenCore);
		circuit.setSpectrumAssigned(chosenBand);
		circuit.setQoT(flagQoT);
		
//		return chosenMod;
		//---------------------
							
//		circuit.setSpectrumAssigned(policy(numberOfSlots, null, circuit, cp));
		        
		        
		if (circuit.getSpectrumAssigned() == null) {
			return false;
		}
		        
		//circuit.setIndexCore(circuitBestCandidate.getIndexCore());

		return true;

	}
	
	
	public boolean assignSpectrum2(int numberOfSlots, Circuit circuit, ControlPlane cp) {
				
		this.circuitCandidate = new Circuit();
		this.circuitBestCandidate = new Circuit();
		this.xtCandidate = 0.0;
		this.xtBestCandidate = 0.0; 
		this.coreOfTheTime = 6;

							
		circuit.setSpectrumAssigned(policy(numberOfSlots, null, circuit, cp));
		        
		        
		if (circuit.getSpectrumAssigned() == null) {
			return false;
		}
		        
		circuit.setIndexCore(circuitBestCandidate.getIndexCore());

		return true;

	}

	@Override
	public int coreAssignment() {
		int temp = this.coreOfTheTime;
		this.coreOfTheTime--;
		return temp;
	}

	@Override
	public int[] policy(int numberOfSlots, List<int[]> freeSpectrumBands, Circuit circuit, ControlPlane cp) {
		Random rand = new Random();
		this.circuitCandidate = new Circuit();
		this.circuitBestCandidate = new Circuit();
		
		while (coreOfTheTime >= 0) {
						
			
			//Core impar
			if(coreOfTheTime%2 == 1) {
				List<int[]> composition = IntersectionFreeSpectrum.merge(circuit.getRoute(), circuit.getGuardBand(), coreOfTheTime);
				
				int maxAmplitude = circuit.getPair().getSource().getTxs().getMaxSpectralAmplitude();
		        if(numberOfSlots> maxAmplitude) return null;
				
				for (int[] band : composition) {
			    	
					for (int i = band[0]; i <= band[1]; i++) {
						int chosen[] = null;
			            if (band[1] - i + 1 >= numberOfSlots) {
			                chosen = band.clone();
			                chosen[0] = i;
			                chosen[1] = chosen[0] + numberOfSlots - 1;//It is not necessary to allocate the entire band, just the amount of slots required
			                  
			                
			                circuitCandidate.setRoute(circuit.getRoute());
			        		circuitCandidate.setModulation(circuit.getModulation());
			        		circuitCandidate.setGuardBand(circuit.getGuardBand());

			                
			                circuitCandidate.setSpectrumAssigned(chosen);
			                circuitCandidate.setIndexCore(coreOfTheTime);
			                circuitCandidate.setXt(crosstalk.calculaCrosstalk(circuitCandidate));
			                
			                circuitCandidate.setQoT(true);
			                circuitCandidate.setQoTForOther(true);
			                circuitCandidate.setSNR(999999.9);
			                
			                if(isAdmissibleQualityOfTransmission(circuitCandidate, cp.getMesh())){ //Check QOTN QOTO
			                	if(circuitCandidate.getXt() <= crosstalk.xtThreshold(circuitCandidate.getModulation())) {//XTN
				                	if(crosstalk.isAdmissibleInOthers(circuitCandidate)) { //XTO
				                		xtCandidate = circuitCandidate.getXt(); 	
				                			if(xtCandidate < xtBestCandidate) {
				                				circuitBestCandidate.setSpectrumAssigned(circuitCandidate.getSpectrumAssigned());
				                				circuitBestCandidate.setIndexCore(circuitCandidate.getIndexCore());
				                				xtBestCandidate = xtCandidate;		                				
				                			}
				                			
				                		}
				                	}
			                	}
			            	}
					}	            
		        }
			}
			
			
			
				
			//Core par
			if(coreOfTheTime>0 && coreOfTheTime%2 == 0) {
				List<int[]> composition = IntersectionFreeSpectrum.merge(circuit.getRoute(), circuit.getGuardBand(), coreOfTheTime);
				
				int maxAmplitude = circuit.getPair().getSource().getTxs().getMaxSpectralAmplitude();
		        if(numberOfSlots> maxAmplitude) return null;
				
				for (int[] band : composition) {
			    	
					for (int i = band[0]; i <= band[1]; i++) {
						int chosen[] = null;
			            if (band[1] - i + 1 >= numberOfSlots) {
			                chosen = band.clone();
			                chosen[0] = i;
			                chosen[1] = chosen[0] + numberOfSlots - 1;//It is not necessary to allocate the entire band, just the amount of slots required
			                	
			                
			                circuitCandidate.setRoute(circuit.getRoute());
			        		circuitCandidate.setModulation(circuit.getModulation());
			        		circuitCandidate.setGuardBand(circuit.getGuardBand());
			                
			                circuitCandidate.setSpectrumAssigned(chosen);
			                circuitCandidate.setIndexCore(coreOfTheTime);
			                circuitCandidate.setXt(crosstalk.calculaCrosstalk(circuitCandidate));
			                
			                circuitCandidate.setQoT(true);
			                circuitCandidate.setQoTForOther(true);
			                circuitCandidate.setSNR(999999.9);
			                
			                if(isAdmissibleQualityOfTransmission(circuitCandidate, cp.getMesh())){ //Check QOTN QOTO
				                if(circuitCandidate.getXt() <= crosstalk.xtThreshold(circuitCandidate.getModulation())) {//XTN
				                	if(crosstalk.isAdmissibleInOthers(circuitCandidate)) { //XTO
				                		xtCandidate = circuitCandidate.getXt();	
				                		if(xtCandidate <= xtBestCandidate) {
				                			circuitBestCandidate.setSpectrumAssigned(circuitCandidate.getSpectrumAssigned());
				                			circuitBestCandidate.setIndexCore(circuitCandidate.getIndexCore());
				                			xtBestCandidate = xtCandidate;		                				
				                		}
				                				
				                	}
				                }
			                
			                }
			            }
					}	            
		        }
			}
			
			
			
						
			//Central Core
			if (coreOfTheTime == 0 && circuitBestCandidate.getSpectrumAssigned()==null) {
				List<int[]> composition = IntersectionFreeSpectrum.merge(circuit.getRoute(), circuit.getGuardBand(), coreOfTheTime);
				
				int maxAmplitude = circuit.getPair().getSource().getTxs().getMaxSpectralAmplitude();
		        if(numberOfSlots> maxAmplitude) return null;
				
				for (int[] band : composition) {
			    	
					for (int i = band[0]; i <= band[1]; i++) {
						int chosen[] = null;
			            if (band[1] - i + 1 >= numberOfSlots) {
			                chosen = band.clone();
			                chosen[0] = i;
			                chosen[1] = chosen[0] + numberOfSlots - 1;//It is not necessary to allocate the entire band, just the amount of slots required
			                

			                circuitCandidate.setRoute(circuit.getRoute());
			        		circuitCandidate.setModulation(circuit.getModulation());
			        		circuitCandidate.setGuardBand(circuit.getGuardBand());
			                
			                circuitCandidate.setSpectrumAssigned(chosen);
			                circuitCandidate.setIndexCore(coreOfTheTime);
			                circuitCandidate.setXt(crosstalk.calculaCrosstalk(circuitCandidate));
			                
			                circuitCandidate.setQoT(true);
			                circuitCandidate.setQoTForOther(true);
			                circuitCandidate.setSNR(999999.9);
			                
			                if(isAdmissibleQualityOfTransmission(circuitCandidate, cp.getMesh())){ //Check QOTN QOTO
				                if(circuitCandidate.getXt() <= crosstalk.xtThreshold(circuitCandidate.getModulation())) { //XTN
				                	if(crosstalk.isAdmissibleInOthers(circuitCandidate)) { //XTO
				                		xtCandidate = circuitCandidate.getXt();	
//				                		if((xtCandidate <= xtBestCandidate) && (rand.nextBoolean())) {
				                		if((xtCandidate < xtBestCandidate)) {	
				                			circuitBestCandidate.setSpectrumAssigned(circuitCandidate.getSpectrumAssigned());
				                			circuitBestCandidate.setIndexCore(circuitCandidate.getIndexCore());
				                			xtBestCandidate = xtCandidate;		                				
				                		}
				                			
				                	}
				                }
				                
			                }
			            }
					}	            
		        }
				
			}
					
			coreAssignment();
		}	
		
		return circuitBestCandidate.getSpectrumAssigned();
	}
	
	
/*	public Modulation selectModulation(Circuit circuit, Route route, CoreAndSpectrumAssignmentAlgorithmInterface coreandspectrumAssignment, ControlPlane cp) {
		if(avaliableModulations == null) {
			avaliableModulations = cp.getMesh().getAvaliableModulations();
		}
		
		boolean flagQoT = false; // Assuming that the circuit QoT starts as not acceptable
		
		// Modulation and spectrum selected
		Modulation chosenMod = null;
		int chosenBand[] = null;
		
		// Modulation which at least allocates spectrum, used to avoid error in metrics
		Modulation alternativeMod = null;
		int alternativeBand[] = null;
		
		for (int m = 0; m < avaliableModulations.size(); m++) {
			Modulation mod = avaliableModulations.get(m);
			circuit.setModulation(mod);
			int numberOfSlots = mod.requiredSlots(circuit.getRequiredBandwidth());
			
			if(coreandspectrumAssignment.assignSpectrum(numberOfSlots, circuit, cp)){
				int band[] = circuit.getSpectrumAssigned();
				
				if(alternativeMod == null){
					alternativeMod = mod; // The first modulation that was able to allocate spectrum
					alternativeBand = band;
				}
				
				if(cp.getMesh().getPhysicalLayer().isAdmissibleModultion(circuit, route, mod, band, null, false)){
					chosenMod = mod; // Save the modulation that has admissible QoT
					chosenBand = band;
					
					flagQoT = true;
				}
			}
		}
		
		if(chosenMod == null){ // QoT is not enough for all modulations
			chosenMod = avaliableModulations.get(0); // To avoid metric error
			chosenBand = null;
			
			if(alternativeMod != null){ // Allocated spectrum using some modulation, but the QoT was inadmissible 
				chosenMod = alternativeMod;
				chosenBand = alternativeBand;
			}
		}
		
		// Configures the circuit information. They can be used by the method that requested the modulation selection
		circuit.setModulation(chosenMod);
		circuit.setSpectrumAssigned(chosenBand);
		circuit.setQoT(flagQoT);
		
		return chosenMod;
	}
	
	*/
	
	protected boolean isAdmissibleQualityOfTransmission(Circuit circuit, Mesh mesh) {
    	
    	// Check if it is to test the QoT
    	//if(mesh.getPhysicalLayer().isActiveQoT()){
    		
    		// Verifies the QoT of the current circuit
    		if(computeQualityOfTransmissionsigma(circuit, null, false, mesh)){
    			boolean QoTForOther = true;
    			
    			// Check if it is to test the QoT of other already active circuits
    			//if(mesh.getPhysicalLayer().isActiveQoTForOther()){
    				
    				// Calculates the QoT of the other circuits
    			QoTForOther = computeQoTForOther(circuit, mesh);
    			circuit.setQoTForOther(QoTForOther);
    			//}
    			
    			return QoTForOther;
    		}
    		
    		return false; // Circuit can not be established
    	//}
    	
		// If it does not check the QoT then it returns acceptable
		//return true;
    }
	
	
	   public boolean computeQualityOfTransmissionsigma(Circuit circuit, Circuit testCircuit, boolean addTestCircuit, Mesh mesh){
	    	double sigma = 0.5; //SIGMA
	    
	    	double SNR = mesh.getPhysicalLayer().computeSNRSegment(circuit, circuit.getRoute(), 0, circuit.getRoute().getNodeList().size() - 1, circuit.getModulation(), circuit.getSpectrumAssigned(), testCircuit, addTestCircuit);
			double SNRdB = PhysicalLayer.ratioForDB(SNR)-sigma;
			circuit.setSNR(SNRdB);
			
			boolean QoT = mesh.getPhysicalLayer().isAdmissible(circuit.getModulation(), SNRdB, SNR);
			circuit.setQoT(QoT);
			
			//System.out.println("--------\n A OSNR é: "+SNRdB+"\n\n----------");
			
			return QoT;
	    }
	    
	    public boolean computeQualityOfTransmission(Circuit circuit, Circuit testCircuit, boolean addTestCircuit, Mesh mesh){
	    	//double sigma = 1.0;
	    	double SNR = mesh.getPhysicalLayer().computeSNRSegment(circuit, circuit.getRoute(), 0, circuit.getRoute().getNodeList().size() - 1, circuit.getModulation(), circuit.getSpectrumAssigned(), testCircuit, addTestCircuit);
			double SNRdB = PhysicalLayer.ratioForDB(SNR);
			circuit.setSNR(SNRdB);
			
			boolean QoT = mesh.getPhysicalLayer().isAdmissible(circuit.getModulation(), SNRdB, SNR);
			circuit.setQoT(QoT);
			
			//System.out.println("--------\n A OSNR é: "+SNRdB+"\n\n----------");
			
			return QoT;
	    }
	    
	    public boolean computeQoTForOther(Circuit circuit, Mesh mesh){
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
			
			// Tests the QoT of circuits
	        for (Circuit circuitTemp : circuits) {
	        	
	        	// Stores the SNR and QoT values
	        	circuitsSNR.put(circuitTemp, circuitTemp.getSNR());
	            circuitsQoT.put(circuitTemp, circuitTemp.isQoT());
	            
	        	// Recalculates the QoT and SNR of the circuit
	            //boolean QoT = computeQualityOfTransmission(circuitTemp, null, true, mesh);
	            
	            boolean QoT = computeQualityOfTransmission(circuitTemp, circuit, true, mesh);
	            
	            // Returns the SNR and QoT values of circuits before the establishment of the circuit in evaluation
	        	//for (Circuit circuitAux : circuitsSNR.keySet()) {
	        		//circuitAux.setSNR(circuitsSNR.get(circuitAux));
	        		//circuitAux.setQoT(circuitsQoT.get(circuitAux));
	        	//}
	            
	            if (!QoT) {
	            	
	            	// Returns the SNR and QoT values of circuits before the establishment of the circuit in evaluation
	            	for (Circuit circuitAux : circuitsSNR.keySet()) {
	            		circuitAux.setSNR(circuitsSNR.get(circuitAux));
	            		circuitAux.setQoT(circuitsQoT.get(circuitAux));
	            	}
	            	
	                return false;
	            }
	            
	            
	        }
	        
	        // Returns the SNR and QoT values of circuits before the establishment of the circuit in evaluation
	    	for (Circuit circuitAux : circuitsSNR.keySet()) {
	    		circuitAux.setSNR(circuitsSNR.get(circuitAux));
	    		circuitAux.setQoT(circuitsQoT.get(circuitAux));
	    	}
	        
			return true;
	    }
		
	
}
