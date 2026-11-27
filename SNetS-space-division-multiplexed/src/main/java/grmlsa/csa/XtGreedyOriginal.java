package grmlsa.csa;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;

import grmlsa.Route;
import network.Circuit;
import network.ControlPlane;
import network.Crosstalk;
import network.Link;
import network.Mesh;
import network.PhysicalLayer;
import util.IntersectionFreeSpectrum;

// Algoritmo proposto em: "Inter-core crosstalk aware greedy algorithm for spectrum and core assignment in space division multiplexed elastic optical networks" 
// Autores: Fabricio R.L. Lobato, Antonio Jacob, Jhonatan Rodrigues, Adolfo V.T. Cartaxo, J.C.W.A. Costa.
// Revista: Optical Switching and Networking
// Ano: 2019
//

public class XtGreedyOriginal implements CoreAndSpectrumAssignmentAlgorithmInterface{
	private int coreOfTheTime;
	private double deltaXtCandidate;
	private double deltaXtBestCandidate;
	private Circuit circuitCandidate;
	private Circuit circuitBestCandidate;
	private Crosstalk crosstalk;
		
	public XtGreedyOriginal() {
		this.crosstalk = new Crosstalk();
	}
	
	@Override
	public boolean assignSpectrum(int numberOfSlots, Circuit circuit, ControlPlane cp) {
		this.circuitCandidate = new Circuit();
		this.circuitBestCandidate = new Circuit();
		this.deltaXtCandidate = 0.0;
		this.deltaXtBestCandidate = -999999999.0; //The smallest value
		this.coreOfTheTime = 0;
					
		circuit.setSpectrumAssigned(policy(numberOfSlots, null, circuit, cp));
        circuit.setIndexCore(circuitBestCandidate.getIndexCore());
        
        if (circuit.getSpectrumAssigned() == null) {
 	       return false;
 		}
        

        return true;

	}
	
	

	@Override
	public int coreAssignment() {
		int temp = this.coreOfTheTime;
		this.coreOfTheTime++;
		return temp;
	}

	
	
	
	@Override
	public int[] policy(int numberOfSlots, List<int[]> freeSpectrumBands, Circuit circuit, ControlPlane cp) {
		this.circuitCandidate = new Circuit();
		this.circuitBestCandidate = new Circuit();
		
		while (coreOfTheTime < cp.getMesh().getLinkList().get(0).NUMBEROFCORES) {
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
		                
		                //circuitCandidate = circuit;		                
		                
		                circuitCandidate.setRoute(circuit.getRoute());
		        		circuitCandidate.setModulation(circuit.getModulation());
		        		circuitCandidate.setGuardBand(circuit.getGuardBand());
		                
		                circuitCandidate.setSpectrumAssigned(chosen);
		                circuitCandidate.setIndexCore(coreOfTheTime);
		                circuitCandidate.setXt(crosstalk.calculaCrosstalk(circuitCandidate));
		                
		                circuitCandidate.setQoT(true);
		                circuitCandidate.setQoTForOther(true);
		                circuitCandidate.setSNR(999999.9);
		                
		                

			                
		                	if (circuitCandidate.getXt() != -120) {
			                	if(circuitCandidate.getXt() <= crosstalk.xtThreshold(circuitCandidate.getModulation())) {//XTN 
			                		//if(crosstalk.isAdmissibleInOthers(circuitCandidate)) {
			                			
				                			deltaXtCandidate = cp.getMesh().getCrosstalk().xtThreshold(circuitCandidate.getModulation()) - circuitCandidate.getXt();
				                			if(deltaXtCandidate > deltaXtBestCandidate) {
				                				circuitBestCandidate.setSpectrumAssigned(circuitCandidate.getSpectrumAssigned());
				                				circuitBestCandidate.setIndexCore(coreOfTheTime);
				                				deltaXtBestCandidate = deltaXtCandidate;		                				
				                			}
			                			
			                		//}
			                	}
			                }else {
			                	circuitBestCandidate.setSpectrumAssigned(circuitCandidate.getSpectrumAssigned());
			                	circuitBestCandidate.setIndexCore(coreOfTheTime);
			                	return circuitBestCandidate.getSpectrumAssigned();		                	 
			                }
		               
		                
		            }
				}	            
	        }
			
			coreAssignment();
		}	
		
		return circuitBestCandidate.getSpectrumAssigned();
	}
		
	
//	private boolean xtNeighborIsAdmissible(Circuit circuitCandidate) {
//		ArrayList<Core> adjacentsCores = circuitCandidate.getRoute().getLink(0).coresAdjacents(circuitCandidate.getIndexCore());
//		
//		for(Core neighbor : adjacentsCores) {
//			Circuit circuitJ = new Circuit();
//			circuitJ.setIndexCore(neighbor.getId());
//			circuitJ.setRoute(circuitCandidate.getRoute());
//			circuitJ.sets
//					
//		}
//		
//		return true;
//	}
	


}
