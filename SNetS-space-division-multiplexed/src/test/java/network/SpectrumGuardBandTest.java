package network;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class SpectrumGuardBandTest {

    @Test
    public void allocatesAndRejectsBandsAroundGuardSlots() throws Exception {
        Spectrum spectrum = new Spectrum(20, 12.5E9);

        assertTrue(spectrum.useSpectrum(new int[] {1, 5}, 8));
        assertFalse(spectrum.getFreeSpectrumBands(8).isEmpty());
        assertTrue(spectrum.useSpectrum(new int[] {14, 18}, 8));
    }

    @Test
    public void rejectsStaleBandWithoutThrowing() throws Exception {
        Spectrum spectrum = new Spectrum(20, 12.5E9);
        assertTrue(spectrum.useSpectrum(new int[] {1, 5}, 8));
        assertFalse(spectrum.useSpectrum(new int[] {1, 5}, 8));
    }

    @Test
    public void countsDistinctDataAndSharedGuardSlotsAndReleasesThem() throws Exception {
        Spectrum spectrum = new Spectrum(20, 12.5E9);

        assertTrue(spectrum.useSpectrum(new int[] {4, 6}, 1));
        assertEquals(3, spectrum.getUsedSlots());
        assertEquals(5, spectrum.getReservedSlots());
        assertEquals(3.0 / 20.0, spectrum.utilization(), 0.000001);

        // Slot 7 is the upper guard of the first circuit and the lower guard of the second.
        assertTrue(spectrum.useSpectrum(new int[] {8, 10}, 1));
        assertEquals(6, spectrum.getUsedSlots());
        assertEquals(9, spectrum.getReservedSlots());
        assertEquals(6.0 / 20.0, spectrum.utilization(), 0.000001);

        spectrum.freeSpectrum(new int[] {4, 6}, 1);
        assertEquals(3, spectrum.getUsedSlots());
        assertEquals(5, spectrum.getReservedSlots());
        assertEquals(3.0 / 20.0, spectrum.utilization(), 0.000001);

        spectrum.freeSpectrum(new int[] {8, 10}, 1);
        assertEquals(0, spectrum.getUsedSlots());
        assertEquals(0, spectrum.getReservedSlots());
        assertEquals(0.0, spectrum.utilization(), 0.000001);
    }

    @Test
    public void countsOnlyGuardSlotsInsideSpectrumBounds() throws Exception {
        Spectrum spectrum = new Spectrum(20, 12.5E9);

        assertTrue(spectrum.useSpectrum(new int[] {1, 5}, 2));
        // The lower guard is outside the spectrum; only slots 6 and 7 are reserved as guard.
        assertEquals(5, spectrum.getUsedSlots());
        assertEquals(7, spectrum.getReservedSlots());

        spectrum.freeSpectrum(new int[] {1, 5}, 2);
        assertEquals(0, spectrum.getUsedSlots());
        assertEquals(0, spectrum.getReservedSlots());
    }
}
