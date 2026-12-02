package info.openrocket.swing.gui.scalefigure;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Arrays;
import java.util.List;

import javax.swing.JLabel;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;

import info.openrocket.core.simulation.FlightData;
import info.openrocket.core.unit.UnitGroup;
import info.openrocket.swing.util.BaseTestCase;

class FlightResultsStripTest extends BaseTestCase {
	@Test
	void readsSummaryOnlyFlightsAndClearsPreviousValuesWhileCalculating() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			FlightResultsStrip strip = new FlightResultsStrip();
			FlightData summary = new FlightData(160, 42, 85, 0.13, 4, 23, 6, 15, 8, 3);
			strip.showResult("Flight A", "Ready", summary);
			assertEquals(List.of(UnitGroup.UNITS_DISTANCE.toStringUnit(160), UnitGroup.UNITS_VELOCITY.toStringUnit(15),
					UnitGroup.UNITS_VELOCITY.toStringUnit(42), UnitGroup.UNITS_COEFFICIENT.toStringUnit(0.13),
					UnitGroup.UNITS_ACCELERATION.toStringUnit(85), UnitGroup.UNITS_SHORT_TIME.toStringUnit(3),
					UnitGroup.UNITS_VELOCITY.toStringUnit(6)), displayedValues(strip));

			strip.showResult("Flight B", "Calculating", null);
			List<String> missing = displayedValues(strip);
			assertEquals(1, missing.stream().distinct().count());
			assertEquals("Flight B", ((JLabel) strip.getComponent(0)).getText());
			assertEquals("Calculating", ((JLabel) strip.getComponent(1)).getText());
		});
	}

	private static List<String> displayedValues(FlightResultsStrip strip) {
		return Arrays.stream(strip.getComponents()).map(JLabel.class::cast)
				.filter(label -> label.getLabelFor() instanceof JLabel)
				.map(label -> ((JLabel) label.getLabelFor()).getText()).toList();
	}
}
