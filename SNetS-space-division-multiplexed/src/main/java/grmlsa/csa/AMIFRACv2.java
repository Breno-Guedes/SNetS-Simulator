package grmlsa.csa;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Random;

import grmlsa.Route;
import network.Circuit;
import network.ControlPlane;
import network.Crosstalk;
import network.Link;
import network.Mesh;
import network.PhysicalLayer;
import util.IntersectionFreeSpectrum;
//Esta versão do algoritmo AMIFRAC implementa um mecanismo de escolher um segundo núcleo caso o primeiro não dê certo. Além disso, realiza uma verificação de QoT e XT.
public class AMIFRACv2 implements CoreAndSpectrumAssignmentAlgorithmInterface{
	private int coreOfTheTime;
	Crosstalk crosstalk;
	
	public AMIFRACv2() {
		crosstalk = new Crosstalk();
		this.coreOfTheTime = 0;
		System.out.println("Iniciando algoritmo AMIFRAC versão 2...");
	}
	@Override
	public boolean assignSpectrum(int numberOfSlots, Circuit circuit, ControlPlane cp) {
		int chosenCore = coreAssignment(numberOfSlots);
		circuit.setIndexCore(chosenCore);
		int chosen[] = null;
    	List<int[]> composition = IntersectionFreeSpectrum.merge(circuit.getRoute(), circuit.getGuardBand(), chosenCore);
        
    	//System.out.println("\n\n Testes");
    	
    	if(chosenCore == 0) {
    		//System.out.println("Medium Fit escolhido");
    		chosen = policy(numberOfSlots, composition, circuit, cp);
    	}else if(chosenCore%2 == 0) {
    		//System.out.println("Last Fit escolhido");
    		chosen = policy1(numberOfSlots, composition, circuit, cp);
    	}else if(chosenCore%2 == 1) {
    		//System.out.println("First Fit escolhido");
    		chosen = policy2(numberOfSlots, composition, circuit, cp);
    		
    	}
    	
    	//Mecanismo de segunda tentativa.
    	if(chosen==null) {
  //  		System.out.println("entrou");
    		chosenCore = 6; //Núcleo para demais casos
    		List<int[]> composition2 = IntersectionFreeSpectrum.merge(circuit.getRoute(), circuit.getGuardBand(), chosenCore);
    		chosen = policy1(numberOfSlots, composition2, circuit, cp);
    	}
    	
 
    	//System.out.println("Núcleo: "+chosenCore);
    	//System.out.println("spectrum: "+chosen[0]+"-"+chosen[1]);
        circuit.setSpectrumAssigned(chosen);
        circuit.setIndexCore(chosenCore);
        
        
        if (chosen == null) {
        	return false;
        }

//        System.out.println("alocado no nucleo "+circuit.getIndexCore());	
        return true;
	}


	public int coreAssignment() {
		System.out.println("Não era para estar aqui...");
		return 1;
	}
	
	public int coreAssignment(int numberOfSlots) {
		switch (numberOfSlots) {
		case 5: //1º mais usado
			return 1;
		case 3: //2º mais usado
			return 3;
		case 4: //3º mais usado
			return 5;
		case 8: //4º mais usado
			return 2;
		case 2: //5º mais usado
			return 4;
		case 1: //menos usado
			return 0;
		default: //outros casos
			return 6;
		}
	}

	//"medium fit
	//policy for central core
	@Override
	public int[] policy(int numberOfSlots, List<int[]> freeSpectrumBands, Circuit circuit, ControlPlane cp) {
		int reference = circuit.getRoute().getLink(0).getCore(0).getNumOfSlots()/2;
		int maxAmplitude = circuit.getPair().getSource().getTxs().getMaxSpectralAmplitude();
        if(numberOfSlots> maxAmplitude) return null;
    	int chosen[] = null;
    	
    	for (int[] band : freeSpectrumBands) {
        	if(chosen == null) {
        		if (band[1] - band[0] + 1 >= numberOfSlots) {
                    chosen = band.clone();
                    chosen[1] = chosen[0] + numberOfSlots - 1;//It is not necessary to allocate the entire band, just the amount of slots required
                    break;
                }       		
        	}
    	}
    	
    	
    	if(chosen != null) {
	    	for (int[] band : freeSpectrumBands) {	
	        	//if(chosen != null) {
	        	
		        	for(int i = band[0]; i<=band[1]; i++) {
		        		if(Math.abs(reference-i) < Math.abs(reference-chosen[0])) {
		        			if((band[1]-i+1) >= numberOfSlots) {
		        				chosen[0] = i;
		        				chosen[1] = i + numberOfSlots - 1;
		        			}
		        		}
		        		
		        	}	
		        		
		        		
		      }
        	
    	}
        
    	
        
        Circuit circuitCandidate = circuit;
        
        //teste de qot e xt
        circuitCandidate.setRoute(circuit.getRoute());
		circuitCandidate.setModulation(circuit.getModulation());
		circuitCandidate.setGuardBand(circuit.getGuardBand());

        
        circuitCandidate.setSpectrumAssigned(chosen);
        circuitCandidate.setIndexCore(circuit.getIndexCore());
        circuitCandidate.setXt(crosstalk.calculaCrosstalk(circuitCandidate));
        
        circuitCandidate.setQoT(true);
        circuitCandidate.setQoTForOther(true);
        circuitCandidate.setSNR(999999.9);
        
        if(isAdmissibleQualityOfTransmission(circuitCandidate, cp.getMesh())){ //Check QOTN QOTO
        	if(circuitCandidate.getXt() <= crosstalk.xtThreshold(circuitCandidate.getModulation())) {//XTN
            	if(crosstalk.isAdmissibleInOthers(circuitCandidate)) { //XTO
            		return chosen;
            			
            	}
            }
        }

        return null;
	}
	
	//Last Fit
	//policy for 2,4,6 core
	public int[] policy1(int numberOfSlots, List<int[]> freeSpectrumBands, Circuit circuit, ControlPlane cp) {
		 	
			
			int maxAmplitude = circuit.getPair().getSource().getTxs().getMaxSpectralAmplitude();
	        if(numberOfSlots>maxAmplitude) return null;
	    	int chosen[] = null;
	        int band[] = null;
	        
	        for (int i = freeSpectrumBands.size() - 1; i >= 0; i--) {
	            band = freeSpectrumBands.get(i);
	            
	            if (band[1] - band[0] + 1 >= numberOfSlots) {
	                chosen = band.clone();
	                chosen[0] = chosen[1] - numberOfSlots + 1;//It is not necessary to allocate the entire band, just the amount of slots required
	                break;
	            }
	        }
	        
	        Circuit circuitCandidate = circuit;
	        
	        //teste de qot e xt
            circuitCandidate.setRoute(circuit.getRoute());
    		circuitCandidate.setModulation(circuit.getModulation());
    		circuitCandidate.setGuardBand(circuit.getGuardBand());

            
            circuitCandidate.setSpectrumAssigned(chosen);
            circuitCandidate.setIndexCore(circuit.getIndexCore());
            circuitCandidate.setXt(crosstalk.calculaCrosstalk(circuitCandidate));
            
            circuitCandidate.setQoT(true);
            circuitCandidate.setQoTForOther(true);
            circuitCandidate.setSNR(999999.9);
            
            if(isAdmissibleQualityOfTransmission(circuitCandidate, cp.getMesh())){ //Check QOTN QOTO
            	if(circuitCandidate.getXt() <= crosstalk.xtThreshold(circuitCandidate.getModulation())) {//XTN
                	if(crosstalk.isAdmissibleInOthers(circuitCandidate)) { //XTO
                		return chosen;
                			
                	}
                }
            }

	        return null;
	}
	
	//First Fit
	//policy for 1,3,5 core
	public int[] policy2(int numberOfSlots, List<int[]> freeSpectrumBands, Circuit circuit, ControlPlane cp) {
		int maxAmplitude = circuit.getPair().getSource().getTxs().getMaxSpectralAmplitude();
        if(numberOfSlots> maxAmplitude) return null;
    	int chosen[] = null;
    	
        for (int[] band : freeSpectrumBands) {
        	
            if (band[1] - band[0] + 1 >= numberOfSlots) {
                chosen = band.clone();
                chosen[1] = chosen[0] + numberOfSlots - 1;//It is not necessary to allocate the entire band, just the amount of slots required
                break;
            }
        }
        
        Circuit circuitCandidate = circuit;
        
        //teste de qot e xt
        circuitCandidate.setRoute(circuit.getRoute());
		circuitCandidate.setModulation(circuit.getModulation());
		circuitCandidate.setGuardBand(circuit.getGuardBand());

        
        circuitCandidate.setSpectrumAssigned(chosen);
        circuitCandidate.setIndexCore(circuit.getIndexCore());
        circuitCandidate.setXt(crosstalk.calculaCrosstalk(circuitCandidate));
        
        circuitCandidate.setQoT(true);
        circuitCandidate.setQoTForOther(true);
        circuitCandidate.setSNR(999999.9);
        
        if(isAdmissibleQualityOfTransmission(circuitCandidate, cp.getMesh())){ //Check QOTN QOTO
        	if(circuitCandidate.getXt() <= crosstalk.xtThreshold(circuitCandidate.getModulation())) {//XTN
            	if(crosstalk.isAdmissibleInOthers(circuitCandidate)) { //XTO
            		return chosen;
            			
            	}
            }
        }

        return null;
	}
	
	protected boolean isAdmissibleQualityOfTransmission(Circuit circuit, Mesh mesh) {
    	
    	// Check if it is to test the QoT
    	//if(mesh.getPhysicalLayer().isActiveQoT()){
    		
    		// Verifies the QoT of the current circuit
    		if(computeQualityOfTransmission(circuit, null, false, mesh)){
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

