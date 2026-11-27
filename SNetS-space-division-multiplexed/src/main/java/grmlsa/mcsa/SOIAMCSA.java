package grmlsa.mcsa;

import java.io.FileWriter;
import java.io.IOException;
import java.io.PrintWriter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Random;

import grmlsa.Route;
import grmlsa.csa.CoreAndSpectrumAssignmentAlgorithmInterface;
import grmlsa.modulation.Modulation;
import network.Circuit;
import network.ControlPlane;
import network.Core;
import network.Crosstalk;
import network.Link;
import network.Mesh;
import network.PhysicalLayer;
import util.IntersectionFreeSpectrum;

// Atualização 22h52 28/08/23
// CIA-MCSA with OSNR AND XT increment
public class SOIAMCSA implements ModulationCoreAndSpectrumAssignmentAlgorithmInterface{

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
//	private double xtCandidate;
//	private double xtBestCandidate;
	private Circuit circuitCandidate;
	private Circuit circuitBestCandidate;
	private Crosstalk crosstalk;
	private int[] ordemCores;
	
	private double sigma; //OSNR increment
	private double delta; //XT increment
	
	private List<Modulation> avaliableModulations;
	
	private double folgaOSNR; // folga de OSNR no proprio lightpath
	private double folgaOSNRoutros; // Média das folgas de OSNR nos outros
	private int contFolgaOSNRoutros; // contador de lightpaths afetados
	private double parametroOSNR; // MÉDIA simples do folgaOSNR + folgaOSNRoutros
	private double melhorParametroOSNR; // Melhor simples do folgaOSNR + folgaOSNRoutros até agora
	private double melhorOSNR;
	
	private int blockTotal;
	private int blockOSNR;
//	private int blockOSNRO;
	private int blockXTN;
	private int blockXTO;
	private int blockAA;
	private int blockXTNEXTO;
	
	private int requestCont;
		
	public SOIAMCSA() {
		this.crosstalk = new Crosstalk();
		this.sigma = 0.5;
		this.delta = 0.0;
		coreOfTheTime = 6;
		this.ordemCores = new int[6];
//		this.ordemCores[0] = 1;
//		this.ordemCores[1] = 3;
//		this.ordemCores[2] = 5;
//		this.ordemCores[3] = 2;
//		this.ordemCores[4] = 4;
//		this.ordemCores[5] = 6;
		
		this.ordemCores[0] = 1;
		this.ordemCores[1] = 2;
		this.ordemCores[2] = 3;
		this.ordemCores[3] = 4;
		this.ordemCores[4] = 5;
		this.ordemCores[5] = 6;
		
		this.blockTotal = 0;
		this.blockOSNR = 0;
//		this.blockOSNRO = 0;
		this.blockXTN = 0;
		this.blockXTO = 0;
		this.blockAA = 0;
		this.blockXTNEXTO = 0;
		
		this.requestCont=0;
		
		this.folgaOSNR = 0.0;
		this.folgaOSNRoutros = 0.0;
		this.contFolgaOSNRoutros = 0;
		this.parametroOSNR = 0.0;
		this.melhorParametroOSNR = 0.0;
		this.melhorOSNR = 0.0;
		
	}
	
	
	public boolean assignSpectrum(Circuit circuit, ControlPlane cp) {
		//System.out.println("------------------oi");
//		coreAssignment();
//		circuit.setIndexCore(coreOfTheTime);
		
//		atualizaOrdemCores(circuit.getRoute());
		requestCont++;

		
		if(avaliableModulations == null) {
			avaliableModulations = cp.getMesh().getAvaliableModulations();
		}
		
		boolean flagQoT = false; // Assuming that the circuit QoT starts as not acceptable
		
		// Modulation and spectrum selected
		Modulation chosenMod = null;
		int chosenBand[] = null;
		int chosenCore = 10;
		
		// Modulation which at least allocates spectrum, used to avoid error in metrics
		Modulation alternativeMod = null;
		int alternativeBand[] = null;
		int alternativeCore = 6;
		
		for (int m = (avaliableModulations.size()-1); m >= 0; m--) {
			Modulation mod = avaliableModulations.get(m);
			circuit.setModulation(mod);
			int numberOfSlots = mod.requiredSlots(circuit.getRequiredBandwidth());
			
//			System.out.println(mod.getName());
			
			if(assignSpectrum2(numberOfSlots, circuit, cp)){
				int band[] = circuit.getSpectrumAssigned();
				
				if(alternativeMod == null){
					alternativeMod = mod; // The first modulation that was able to allocate spectrum
					alternativeBand = band;
					alternativeCore = circuit.getIndexCore();
				}
				
				if(cp.getMesh().getPhysicalLayer().isAdmissibleModultion(circuit, circuit.getRoute(), mod, band, null, false)){
					chosenMod = mod; // Save the modulation that has admissible QoT
					chosenBand = band;
					chosenCore = circuit.getIndexCore();
						
					flagQoT = true;
					break;
				}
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
//		circuit.setQoT(flagQoT);
		
//		return chosenMod;
		//---------------------
							
//		circuit.setSpectrumAssigned(policy(numberOfSlots, null, circuit, cp));
		        
		        
		if (circuit.getSpectrumAssigned() == null) {
			
			// Verificação da causa de bloqueio
			//if (chosen == null) {
/*				this.blockTotal++;
				int spectrum[] = null;
				
				this.circuitCandidate = new Circuit();
				
				Modulation modulation = avaliableModulations.get(0);
				int numberOfSlotsAnalise = modulation.requiredSlots(circuit.getRequiredBandwidth());
				

				
				for (int i: ordemCores) {
					coreOfTheTime = i;
					//System.out.println(coreOfTheTime);
					
					List<int[]> composition = IntersectionFreeSpectrum.merge(circuit.getRoute(), circuit.getGuardBand(), coreOfTheTime);
						
				    		
				    if(coreOfTheTime%2 == 0) {
				    		//System.out.println("Last Fit escolhido");
				   		spectrum = policyParAnalise(numberOfSlotsAnalise, composition, circuit, cp);
				    }
				    	
				    if(coreOfTheTime%2 == 1) {
				    		//System.out.println("First Fit escolhido");
				    	spectrum = policyImparAnalise(numberOfSlotsAnalise, composition, circuit, cp);	    		
				    }
				    	
				    if(spectrum != null) {
			            circuitCandidate.setRoute(circuit.getRoute());
			    		circuitCandidate.setModulation(cp.getMesh().getAvaliableModulations().get(0));
			    		circuitCandidate.setGuardBand(circuit.getGuardBand());
			            
			            circuitCandidate.setSpectrumAssigned(spectrum);
			            circuitCandidate.setIndexCore(coreOfTheTime);
			            circuitCandidate.setXt(crosstalk.calculaCrosstalk(circuitCandidate));
			            
			            circuitCandidate.setQoT(true);
			            circuitCandidate.setQoTForOther(true);
			            circuitCandidate.setSNR(999999.9);
				    	break;
				    }
					
				}
				
				//Ultima tentativa: Core central
				if (spectrum == null) {
					coreOfTheTime = 0;
				    circuit.setIndexCore(0);
				    List<int[]> composition = IntersectionFreeSpectrum.merge(circuit.getRoute(), circuit.getGuardBand(), 0);
			    	spectrum = policyParAnalise(numberOfSlotsAnalise, composition, circuit, cp);
			    	
		            circuitCandidate.setRoute(circuit.getRoute());
		    		circuitCandidate.setModulation(cp.getMesh().getAvaliableModulations().get(0));
		    		circuitCandidate.setGuardBand(circuit.getGuardBand());
		            
		            circuitCandidate.setSpectrumAssigned(spectrum);
		            circuitCandidate.setIndexCore(coreOfTheTime);
		            circuitCandidate.setXt(crosstalk.calculaCrosstalk(circuitCandidate));
		            
		            circuitCandidate.setQoT(true);
		            circuitCandidate.setQoTForOther(true);
		            circuitCandidate.setSNR(999999.9);
				}
				
				//Analise
	            if(!isAdmissibleQualityOfTransmission(circuitCandidate, cp.getMesh())){ //Check QOTN QOTO
	            	this.blockOSNR++;
	            }else if((circuitCandidate.getXt() > crosstalk.xtThreshold(circuitCandidate.getModulation())) && (!crosstalk.isAdmissibleInOthers(circuitCandidate))) {//XTN e XTO
	            	this.blockXTNEXTO++;
	            }else if(circuitCandidate.getXt() > crosstalk.xtThreshold(circuitCandidate.getModulation())) {//XTN
	            	this.blockXTN++;
	            }else if(!crosstalk.isAdmissibleInOthers(circuitCandidate)) {
	            	this.blockXTO++;
	            }else if(spectrum==null) {
	            	this.blockAA++;
	            }
	            
	            System.out.println("Ocorreu um bloqueio! (v1)");
				System.out.println("Bloqueio por ausência de recursos = "+blockAA+" de "+blockTotal);
				System.out.println("Bloqueio por XTN = "+blockXTN+" de "+blockTotal);
				System.out.println("Bloqueio por XTO = "+blockXTO+" de "+blockTotal);
				System.out.println("Bloqueio por OSNR = "+blockOSNR+" de "+blockTotal);
				System.out.println("Bloqueio por XTN E TXO = "+blockXTNEXTO+" de "+blockTotal);
//				System.out.println("Bloqueio por OSNRO = "+contOSNRO+" de "+blockTotal);
//				System.out.println("Bloqueio causa desconhecida = "+contErro+" de "+blockTotal);
				System.out.println(" ");
				
			//}

				//Avaliação do estado dos slots
				if (requestCont != 10000) {
					try {
						imprimeLogUti(cp);
					} catch (IOException e) {
						// TODO Auto-generated catch block
						e.printStackTrace();
					}
					
					System.out.println("route "+circuit.getRoute().getRouteInString());
				}*/
			
			return false;
		}
		        
		//circuit.setIndexCore(circuitBestCandidate.getIndexCore());
//		if(circuit.getIndexCore()%2==0) {
//			System.out.println("core escolhido: "+circuit.getIndexCore());
//		}
		

		return true;

	}
	
	
	public boolean assignSpectrum2(int numberOfSlots, Circuit circuit, ControlPlane cp) {
				
//		this.circuitCandidate = new Circuit();
//		this.circuitBestCandidate = new Circuit();
//		this.xtCandidate = 0.0;
//		this.xtBestCandidate = 0.0; 
		this.coreOfTheTime = 6;
		

							
		circuit.setSpectrumAssigned(policy(numberOfSlots, null, circuit, cp));
		        
		        
		if (circuit.getSpectrumAssigned() == null) {
			return false;
		}
		        
		//circuit.setIndexCore(circuitBestCandidate.getIndexCore());
		circuit.setIndexCore(coreOfTheTime);

		return true;

	}

	@Override
	public int coreAssignment() {
		int temp = this.coreOfTheTime;
		this.coreOfTheTime--;
		return temp;
	}
	
	
	private void atualizaOrdemCores (Route route) {
		double[] notaCore1 = {1, 1};
		double[] notaCore2 = {2, 1};
		double[] notaCore3 = {3, 1};
		double[] notaCore4 = {4, 1};
		double[] notaCore5 = {5, 1};
		double[] notaCore6 = {6, 1};
		
		boolean[] flags = {true, true, true, true, true, true};
		
		notaCore1[1] = coreUtilization (route, (int) notaCore1[0]);
		notaCore2[1] = coreUtilization (route, (int) notaCore2[0]);
		notaCore3[1] = coreUtilization (route, (int) notaCore3[0]);
		notaCore4[1] = coreUtilization (route, (int) notaCore4[0]);
		notaCore5[1] = coreUtilization (route, (int) notaCore5[0]);
		notaCore6[1] = coreUtilization (route, (int) notaCore6[0]);
		
		
		
		for(int i=0; i<6; i++) {
			double menor = 2.0;
			
			if(flags[0] && (menor > notaCore1[1])) {
				menor=notaCore1[1];
				ordemCores[i] = (int) notaCore1[0];
			}
			
			if(flags[1] && (menor > notaCore2[1])) {
				menor=notaCore2[1];
				ordemCores[i] = (int) notaCore2[0];
			}
			
			if(flags[2] && (menor > notaCore3[1])) {
				menor=notaCore3[1];
				ordemCores[i] = (int) notaCore3[0];
			}
			
			if(flags[3] && (menor > notaCore4[1])) {
				menor=notaCore4[1];
				ordemCores[i] = (int) notaCore4[0];
			}
			
			if(flags[4] && (menor > notaCore5[1])) {
				menor=notaCore5[1];
				ordemCores[i] = (int) notaCore5[0];
			}
			
			if(flags[5] && (menor > notaCore6[1])) {
				menor=notaCore6[1];
				ordemCores[i] = (int) notaCore6[0];
			}
			
			flags[ordemCores[i]-1] = false;
		}
		
//		System.out.println("Core "+notaCore1[0]+" = "+notaCore1[1]);
//		System.out.println("Core "+notaCore2[0]+" = "+notaCore2[1]);
//		System.out.println("Core "+notaCore3[0]+" = "+notaCore3[1]);
//		System.out.println("Core "+notaCore4[0]+" = "+notaCore4[1]);
//		System.out.println("Core "+notaCore5[0]+" = "+notaCore5[1]);
//		System.out.println("Core "+notaCore6[0]+" = "+notaCore6[1]);
//		System.out.println("Ordem: "+ordemCores[0]+", "+ordemCores[1]+", "+ordemCores[2]+", "+ordemCores[3]+", "+ordemCores[4]+", "+ordemCores[5]+".");
//		System.out.println("------------------");
	}
	
	
	public double coreUtilization(Route route, int core) {
		double coreUtilization = 0.0;
		
		for(Link link: route.getLinkList()) {
			coreUtilization = coreUtilization + link.getCore(core).getUtilization();
		}
		
		//System.out.println(coreUtilization);
		return (coreUtilization/route.getLinkList().size());
	}
	
/*	
	public int coreLessUtilizated (Route route) {
		int chosenCore = 6;
		double menorUtilization = 2.0;
		
		
		for(int i = 1; i <=6; i++) {
			double coreUtilization = coreUtilization(route, i);
			if(coreUtilization < menorUtilization) {
				menorUtilization = coreUtilization;
				chosenCore = i;
			}
			
		}
				
		return chosenCore;
	}
*/
	@Override
	public int[] policy(int numberOfSlots, List<int[]> freeSpectrumBands, Circuit circuit, ControlPlane cp) {

		//this.circuitCandidate = new Circuit();
		//this.circuitBestCandidate = new Circuit();
		int chosen[] = null;
//		ArrayList<Integer> listaCoresOrdenadas = coreListUtilization(circuit.getRoute());
//		int chosenCore = coreLessUtilizated(circuit.getRoute());
//		circuit.setIndexCore(chosenCore);
		
//		System.out.println("core: "+coreOfTheTime);
		
//		while (coreOfTheTime > 0) {
		for (int i: ordemCores) {
			coreOfTheTime = i;
			//System.out.println(coreOfTheTime);
			
			List<int[]> composition = IntersectionFreeSpectrum.merge(circuit.getRoute(), circuit.getGuardBand(), coreOfTheTime);
				
		    		
		    if(coreOfTheTime%2 == 0) {
		    		//System.out.println("Last Fit escolhido");
		   		chosen = policyPar(numberOfSlots, composition, circuit, cp);
		    }
		    	
		    if(coreOfTheTime%2 == 1) {
		    		//System.out.println("First Fit escolhido");
		    	chosen = policyImpar(numberOfSlots, composition, circuit, cp);	    		
		    }
		    	
		    if(chosen != null) {
		    	return chosen;
		    }
			
//		    coreAssignment();
		}
		
		//Ultima tentativa: Core central
		if (chosen == null) {
			coreOfTheTime = 0;
		    circuit.setIndexCore(0);
		    List<int[]> composition = IntersectionFreeSpectrum.merge(circuit.getRoute(), circuit.getGuardBand(), 0);
	    	chosen = policyCentral(numberOfSlots, composition, circuit, cp);
		}
		

    	return chosen;
		//return null;
    	
	}
	
	//"medium fit
	//policy for central core
	public int[] policyCentral(int numberOfSlots, List<int[]> freeSpectrumBands, Circuit circuit, ControlPlane cp) {
		this.circuitCandidate = new Circuit();
		this.circuitBestCandidate = new Circuit();
		double xtCandidate = 0.0;
		double xtBestCandidate = 0.0; 
		
		int reference = circuit.getRoute().getLink(0).getCore(0).getNumOfSlots()/2;
		int maxAmplitude = circuit.getPair().getSource().getTxs().getMaxSpectralAmplitude();
        if(numberOfSlots> maxAmplitude) return null;
//    	int chosen[] = null;

    	
		for (int[] band : freeSpectrumBands) {
	    	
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
        
    	
        
        return circuitBestCandidate.getSpectrumAssigned();
	}
	
	
	
	//Last Fit
	//policy for 2,4,6 core
	public int[] policyPar(int numberOfSlots, List<int[]> freeSpectrumBands, Circuit circuit, ControlPlane cp) {
		resetOSNRValues();
		
		this.circuitCandidate = new Circuit();
//		this.circuitBestCandidate = new Circuit(); 
//		System.out.println("oi\n\n");
		int maxAmplitude = circuit.getPair().getSource().getTxs().getMaxSpectralAmplitude();
	        if(numberOfSlots>maxAmplitude) return null;
	    	int chosen[] = null;
	        int band[] = null;
	        int alternativechosen[] = null;
	        
	        
	        for (int i = freeSpectrumBands.size() - 1; i >= 0; i--) {
	            band = freeSpectrumBands.get(i);
	            for (int j = band[1]; j >= band[0]; j--) {
		            if (j - band[0] + 1 >= numberOfSlots) {
		                chosen = band.clone();
		                chosen[0] = j - numberOfSlots + 1;//It is not necessary to allocate the entire band, just the amount of slots required
		                chosen[1] = j;
		                
		            	circuitCandidate.setRoute(circuit.getRoute());
		         		circuitCandidate.setModulation(circuit.getModulation());
		         		circuitCandidate.setGuardBand(circuit.getGuardBand());
		                 
		                circuitCandidate.setSpectrumAssigned(chosen);
		                circuitCandidate.setIndexCore(coreOfTheTime);
		                circuitCandidate.setXt(crosstalk.calculaCrosstalk(circuitCandidate));
		                 
		                circuitCandidate.setQoT(true);
		                circuitCandidate.setQoTForOther(true);
		                circuitCandidate.setSNR(999999.9);
		                
		                partialResetOSNRValues();
		                
		                if(isAdmissibleQualityOfTransmission(circuitCandidate, cp.getMesh())){ //Check QOTN QOTO
			                if((circuitCandidate.getXt() + delta) <= crosstalk.xtThreshold(circuitCandidate.getModulation())) { //XTN
			                	if(crosstalk.isAdmissibleInOthers(circuitCandidate)) { //XTO
			                		if(((parametroOSNR >= melhorParametroOSNR) || (parametroOSNR >= this.sigma)) || ((folgaOSNR >= melhorOSNR) || (folgaOSNR >= this.sigma))) {
				                		circuit.setSpectrumAssigned(circuitCandidate.getSpectrumAssigned());
				                		circuit.setIndexCore(circuitCandidate.getIndexCore());
				                		circuit.setModulation(circuitCandidate.getModulation());
				                		melhorParametroOSNR=parametroOSNR;
				                		melhorOSNR=folgaOSNR;
				                		return chosen;
			                		}
			                	}
			                }	                
		                }	               	                
		            }
	            }
	        }

	        //return alternativechosen;
	        return null;
	}
	
	public int[] policyParAnalise(int numberOfSlots, List<int[]> freeSpectrumBands, Circuit circuit, ControlPlane cp) {
		this.circuitCandidate = new Circuit();
//		this.circuitBestCandidate = new Circuit(); 
//		System.out.println("oi\n\n");
		int maxAmplitude = circuit.getPair().getSource().getTxs().getMaxSpectralAmplitude();
	        if(numberOfSlots>maxAmplitude) return null;
	    	int chosen[] = null;
	        int band[] = null;
	        int alternativechosen[] = null;
	        
//	        for (int i = freeSpectrumBands.size() - 1; i >= 0; i--) {
//	            band = freeSpectrumBands.get(i);
//	            for (int j = band[1]; j <= band[0]; j--) {
//		            if (j - band[0] + 1 >= numberOfSlots) {
//		                chosen = band.clone();
//		                chosen[0] = j - numberOfSlots + 1;//It is not necessary to allocate the entire band, just the amount of slots required
//		                chosen[1] = j;
		                
//		            	alternativechosen = chosen;
//		            	break;
//		            }
//	            }
//	        }
	        
	        for (int i = freeSpectrumBands.size() - 1; i >= 0; i--) {
	            band = freeSpectrumBands.get(i);
	            for (int j = band[1]; j >= band[0]; j--) {
		            if (j - band[0] + 1 >= numberOfSlots) {
		                chosen = band.clone();
		                chosen[0] = j - numberOfSlots + 1;//It is not necessary to allocate the entire band, just the amount of slots required
		                chosen[1] = j;
		                

//			            circuit.setSpectrumAssigned(circuitCandidate.getSpectrumAssigned());
//			            circuit.setIndexCore(circuitCandidate.getIndexCore());
//			            circuit.setModulation(circuitCandidate.getModulation());	
			            return chosen;
			                	
			                	                		          	               	                
		            }
	            }
	        }

	        //return alternativechosen;
	        return null;
	}
	
	//First Fit
	//policy for 1,3,5 core
	public int[] policyImpar(int numberOfSlots, List<int[]> freeSpectrumBands, Circuit circuit, ControlPlane cp) {
		resetOSNRValues();
		
		this.circuitCandidate = new Circuit();
		this.circuitBestCandidate = new Circuit();
		
		int maxAmplitude = circuit.getPair().getSource().getTxs().getMaxSpectralAmplitude();
        if(numberOfSlots> maxAmplitude) return null;
//    	int chosen[] = null;
        int alternativechosen[] = null;
        
        
        for (int[] band : freeSpectrumBands) {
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
	                
	                partialResetOSNRValues();
	                
	                if(isAdmissibleQualityOfTransmission(circuitCandidate, cp.getMesh())){ //Check QOTN QOTO
		                if((circuitCandidate.getXt() + delta) <= crosstalk.xtThreshold(circuitCandidate.getModulation())) { //XTN
		                	if(crosstalk.isAdmissibleInOthers(circuitCandidate)) { //XTO
		                		if(((parametroOSNR >= melhorParametroOSNR) || (parametroOSNR >= this.sigma)) || ((folgaOSNR >= melhorOSNR) || (folgaOSNR >= this.sigma))) {
			                		circuit.setSpectrumAssigned(circuitCandidate.getSpectrumAssigned());
			                		circuit.setIndexCore(circuitCandidate.getIndexCore());
			                		circuit.setModulation(circuitCandidate.getModulation());
			                		melhorParametroOSNR=parametroOSNR;
			                		melhorOSNR=folgaOSNR;
			                		return chosen;
		                		}
		                	}
		                }	                
	                }
        		}
        	}	
        }
        
        //System.out.println(chosen[0]+" "+chosen[1]);
//        return alternativechosen;
        return null;
	}
	
	
	public int[] policyImparAnalise(int numberOfSlots, List<int[]> freeSpectrumBands, Circuit circuit, ControlPlane cp) {
		this.circuitCandidate = new Circuit();
		this.circuitBestCandidate = new Circuit();
		
		int maxAmplitude = circuit.getPair().getSource().getTxs().getMaxSpectralAmplitude();
        if(numberOfSlots> maxAmplitude) return null;
//    	int chosen[] = null;
        int alternativechosen[] = null;
        

        
        
        for (int[] band : freeSpectrumBands) {
        	for (int i = band[0]; i <= band[1]; i++) {
        		int chosen[] = null;
	            if (band[1] - i + 1 >= numberOfSlots) {
	                chosen = band.clone();
	                chosen[0] = i;
	                chosen[1] = chosen[0] + numberOfSlots - 1;//It is not necessary to allocate the entire band, just the amount of slots required
	

//		            circuit.setSpectrumAssigned(circuitCandidate.getSpectrumAssigned());
//		            circuit.setIndexCore(circuitCandidate.getIndexCore());
//		            circuit.setModulation(circuitCandidate.getModulation());
		            return chosen;
		                	
		                	                
	                
        		}
        	}	
        }
        
        //System.out.println(chosen[0]+" "+chosen[1]);
//        return alternativechosen;
        return null;
	}
	

	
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
    			
    			if(this.contFolgaOSNRoutros != 0) {
   // 			if(this.folgaOSNRoutros != 0) {
  //  	  			this.folgaOSNRoutros = (this.folgaOSNRoutros/this.contFolgaOSNRoutros) * 0.5;
  //  	  			this.parametroOSNR = (this.folgaOSNR + this.folgaOSNRoutros)/2;
    	  			this.parametroOSNR = this.folgaOSNRoutros;
    			}else {
    				this.parametroOSNR = 9999.9;
    			}
    			

    			
    			return QoTForOther;
    		}
    		
    		return false; // Circuit can not be established
    	//}
    	
		// If it does not check the QoT then it returns acceptable
		//return true;
    }
	
	// lightpath
	   public boolean computeQualityOfTransmissionsigma(Circuit circuit, Circuit testCircuit, boolean addTestCircuit, Mesh mesh){
	    	//double sigma = 2.0; //SIGMA
	    
	    	double SNR = mesh.getPhysicalLayer().computeSNRSegment(circuit, circuit.getRoute(), 0, circuit.getRoute().getNodeList().size() - 1, circuit.getModulation(), circuit.getSpectrumAssigned(), testCircuit, addTestCircuit);
			//double SNRdB = PhysicalLayer.ratioForDB(SNR)-this.sigma;
	    	double SNRdB = PhysicalLayer.ratioForDB(SNR);
			circuit.setSNR(SNRdB);
			this.folgaOSNR = SNRdB - circuit.getModulation().getSNRthreshold();
			
//			if(folgaOSNR>0)System.out.println(SNRdB+" "+circuit.getModulation().getSNRthreshold()+" "+folgaOSNR);
			
			boolean QoT = mesh.getPhysicalLayer().isAdmissible(circuit.getModulation(), SNRdB, SNR);
			circuit.setQoT(QoT);
			
			//System.out.println("--------\n A OSNR é: "+SNRdB+"\n\n----------");
			
			return QoT;
	    }
	 //other lightpaths   
	    public boolean computeQualityOfTransmission(Circuit circuit, Circuit testCircuit, boolean addTestCircuit, Mesh mesh){
	    	//double sigma = 1.0;
	    	double SNR = mesh.getPhysicalLayer().computeSNRSegment(circuit, circuit.getRoute(), 0, circuit.getRoute().getNodeList().size() - 1, circuit.getModulation(), circuit.getSpectrumAssigned(), testCircuit, addTestCircuit);
			double SNRdB = PhysicalLayer.ratioForDB(SNR);
			circuit.setSNR(SNRdB);
			
			if(this.folgaOSNRoutros==0.0){
				this.folgaOSNRoutros = SNRdB - circuit.getModulation().getSNRthreshold();
			}
			
			if(((SNRdB - circuit.getModulation().getSNRthreshold()) < this.folgaOSNRoutros) && ((SNRdB - circuit.getModulation().getSNRthreshold()) > 0.0)){
				this.folgaOSNRoutros = SNRdB - circuit.getModulation().getSNRthreshold();
			}
			
			//this.folgaOSNRoutros = this.folgaOSNRoutros + (SNRdB - circuit.getModulation().getSNRthreshold());
			this.contFolgaOSNRoutros ++;
			
			boolean QoT = mesh.getPhysicalLayer().isAdmissible(circuit.getModulation(), SNRdB, SNR);
			circuit.setQoT(QoT);
			
			//System.out.println("--------\n A OSNR é: "+SNRdB+"\n\n----------");
			
			return QoT;
	    }
	    
	    public boolean computeQoTForOther(Circuit circuit, Mesh mesh){
	    	this.folgaOSNRoutros = 0.0;
			this.contFolgaOSNRoutros = 0;
	    	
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
	    
	    private void imprimeLogUti (ControlPlane cp) throws IOException {
	    	FileWriter arq = new FileWriter("logOcupacao.txt");
	    	PrintWriter gravarArq = new PrintWriter(arq);
	    	
	    	for (Link link: cp.getMesh().getLinkList()) {
	    		for (Core core: link.getCores()) {
	    			List<int[]> composition = link.getCore(core.getId()).getSpectrum().getFreeSpectrumBands(1);
	    			int[] estadoSpectrum = new int[320];
	    			
	    			for(int i=0; i<320; i++) {
	    				if(contemSlot(composition, i)) {
	    					estadoSpectrum[i] = 0;
	    				}else {
	    					estadoSpectrum[i] = 1;
	    				}
	    			}
	    			
	    			//System.out.print("Link "+link.getName()+", core "+core.getId()+", estado do espectro: ");
	    			gravarArq.print("Link "+link.getName()+", core "+core.getId()+", estado do espectro: ");
	    			for(int i=0; i<320; i++) {
	    				//System.out.print(estadoSpectrum[i]+" ");
	    				gravarArq.print(estadoSpectrum[i]+" ");
	    			}
	    			
	    			
	    			//System.out.println("");
	    			gravarArq.println("");
	    		}
	    		
	    		//System.out.println("");
	    		gravarArq.println("");
	    		
	    	}
	    	arq.close();
	    }
	    
	    private boolean contemSlot (List<int[]> composition, int slot) {
	    	for (int[] band : composition) {
	    		if ((slot >= (band[0]-1)) && (slot <= (band[1]-1))) {
	    			return true;
	    		}
	    	}
	    	
	    	return false;
	    }
	    
	    private void resetOSNRValues() {
			this.folgaOSNR = 0.0;
			this.folgaOSNRoutros = 0.0;
			this.contFolgaOSNRoutros = 0;
			this.parametroOSNR = 0.0;
			this.melhorParametroOSNR = 0.0;
			this.melhorOSNR = 0.0;
	    }
	    
	    private void partialResetOSNRValues() {
			this.folgaOSNR = 0.0;
			this.folgaOSNRoutros = 0.0;
			this.contFolgaOSNRoutros = 0;
			this.parametroOSNR = 0.0;
//			this.melhorParametroOSNR = 0.0;
	    }
		
	
}
