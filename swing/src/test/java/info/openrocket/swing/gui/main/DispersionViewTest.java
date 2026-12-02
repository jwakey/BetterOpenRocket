package info.openrocket.swing.gui.main;

import org.junit.jupiter.api.Test;

import info.openrocket.swing.util.BaseTestCase;

import static org.junit.jupiter.api.Assertions.assertEquals;

class DispersionViewTest extends BaseTestCase {
	@Test
	void niceStepRoundsToOneTwoOrFive() {
		assertEquals(1, DispersionView.niceStep(1.2), 1e-9);
		assertEquals(2, DispersionView.niceStep(2.9), 1e-9);
		assertEquals(50, DispersionView.niceStep(61), 1e-9);
		assertEquals(100, DispersionView.niceStep(80), 1e-9);
		assertEquals(1, DispersionView.niceStep(0), 1e-9);
	}

	@Test
	void quantileInterpolatesBetweenSortedValues() {
		double[] sorted = { 10, 20, 30, 40, 50 };
		assertEquals(10, DispersionView.Histogram.quantile(sorted, 0), 1e-9);
		assertEquals(30, DispersionView.Histogram.quantile(sorted, 0.5), 1e-9);
		assertEquals(48, DispersionView.Histogram.quantile(sorted, 0.95), 1e-9);
		assertEquals(Double.NaN, DispersionView.Histogram.quantile(new double[0], 0.5));
	}
}
