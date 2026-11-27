package grmlsa.integrated;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class CompleteSharingRouteCostTest {

    @Test
    public void zeroPhysicalWeightPreservesPreviousCongestionFragmentationScore() {
        assertEquals(0.4, CompleteSharing.combineRouteCosts(
                0.2, 0.6, 1.0, 0.5, 0.5, 0.0), 0.000001);
    }

    @Test
    public void physicalImpactParticipatesAlongsideExistingRouteCosts() {
        double saferRoute = CompleteSharing.combineRouteCosts(
                0.3, 0.3, 0.1, 0.5, 0.5, 0.25);
        double riskierRoute = CompleteSharing.combineRouteCosts(
                0.3, 0.3, 0.9, 0.5, 0.5, 0.25);

        assertTrue(saferRoute < riskierRoute);
    }

    @Test
    public void largerQotOrCrosstalkMarginReducesPhysicalRisk() {
        assertTrue(CompleteSharing.marginRisk(5.0)
                < CompleteSharing.marginRisk(0.5));
        assertEquals(1.0, CompleteSharing.marginRisk(-1.0), 0.000001);
    }

    @Test
    public void largerImpactProducesLargerNormalizedPenalty() {
        assertEquals(0.0, CompleteSharing.normalizedImpact(0.0), 0.000001);
        assertTrue(CompleteSharing.normalizedImpact(2.0)
                > CompleteSharing.normalizedImpact(0.2));
    }
}
