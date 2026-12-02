package info.openrocket.swing.gui.scalefigure;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;

import info.openrocket.core.document.OpenRocketDocumentFactory;
import info.openrocket.core.motor.Motor;
import info.openrocket.core.simulation.FlightData;
import info.openrocket.core.simulation.FlightDataBranch;
import info.openrocket.core.simulation.FlightDataType;
import info.openrocket.core.simulation.FlightEvent;
import info.openrocket.core.unit.UnitGroup;
import info.openrocket.core.util.TestRockets;
import info.openrocket.swing.util.BaseTestCase;

class FlightResultsStripTest extends BaseTestCase {
	@Test
	void readsSummaryOnlyFlightsAndClearsPreviousValuesWhileCalculating() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			FlightResultsStrip strip = new FlightResultsStrip();
			FlightData summary = new FlightData(160, 42, 85, 0.13, 4, 23, 6, 15, 8, 3);
			strip.showResult("Flight A", "Ready", summary);
			// A summary-only flight has no data points for the stability range, drift or delay advice
			String none = displayedValues(strip).get(1);
			assertEquals(List.of(UnitGroup.UNITS_DISTANCE.toStringUnit(160), none, none,
					UnitGroup.UNITS_VELOCITY.toStringUnit(15),
					UnitGroup.UNITS_VELOCITY.toStringUnit(42), UnitGroup.UNITS_COEFFICIENT.toStringUnit(0.13),
					UnitGroup.UNITS_ACCELERATION.toStringUnit(85), UnitGroup.UNITS_SHORT_TIME.toStringUnit(3),
					UnitGroup.UNITS_VELOCITY.toStringUnit(6), none, none), displayedValues(strip));

			strip.showResult("Flight B", "Calculating", null);
			List<String> missing = displayedValues(strip);
			assertEquals(1, missing.stream().distinct().count());
			assertEquals("Flight B", ((JLabel) strip.getComponent(0)).getText());
			assertEquals("Calculating", ((JLabel) strip.getComponent(1)).getText());
		});
	}

	@Test
	void groupsChangesAtUndoBoundariesAndLeavesUnmeasuredApogeesUnavailable() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			var document = OpenRocketDocumentFactory.createDocumentFromRocket(TestRockets.makeEstesAlphaIII());
			var rocket = document.getRocket();
			var strip = new FlightResultsStrip();
			var display = new FlightResultsStrip.DisplayConditions(0.3, 0, 0, Double.NaN);
			strip.observeDesign(document, 1, display);
			strip.showResult("A", "Calculating", null);
			String unavailable = "\u0394 " + displayedValues(strip).get(0);
			strip.showResult("A", "Ready", new FlightData(100, 0, 0, 0, 0, 0, 0, 0, 0, 0));

			document.addUndoPosition("Change finish");
			rocket.setName("First");
			strip.observeDesign(document, 1.5, display);
			rocket.setName("Second");
			strip.observeDesign(document, 2, display);
			var table = strip.historyTable();
			assertEquals(1, table.getRowCount());
			assertEquals("Change finish", table.getValueAt(0, 0));
			assertEquals("\u0394 +" + UnitGroup.UNITS_STABILITY_CALIBERS.toStringUnit(1), table.getValueAt(0, 2));

			document.addUndoPosition("Change tube");
			rocket.setName("Third");
			strip.observeDesign(document, 1.5, display);
			strip.showResult("A", "Ready", new FlightData(135, 0, 0, 0, 0, 0, 0, 0, 0, 0));
			table = strip.historyTable();
			assertEquals(2, table.getRowCount());
			assertEquals("Change tube", table.getValueAt(0, 0));
			assertEquals("\u0394 " + UnitGroup.UNITS_STABILITY_CALIBERS.toStringUnit(-0.5), table.getValueAt(0, 2));
			assertEquals(unavailable, table.getValueAt(0, 3));
			assertEquals(unavailable, table.getValueAt(1, 3));

			document.undo();
			strip.observeDesign(document, 2, display);
			document.redo();
			strip.observeDesign(document, 1.5, display);
			assertEquals(2, strip.historyTable().getRowCount());
		});
	}

	@Test
	void historyReceivesTheCompletedFlightAndKeepsItAfterUndo() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			var document = OpenRocketDocumentFactory.createDocumentFromRocket(TestRockets.makeEstesAlphaIII());
			var strip = new FlightResultsStrip();
			var display = new FlightResultsStrip.DisplayConditions(0.3, 0, 0, Double.NaN);
			strip.observeDesign(document, 1, display);
			strip.showResult("A", "Ready", new FlightData(100, 0, 0, 0, 0, 0, 0, 0, 0, 0));
			document.addUndoPosition("Edit A");
			document.getRocket().setName("A");
			strip.observeDesign(document, 1.5, display);
			var table = strip.historyTable();
			strip.showResult("A", "Ready", new FlightData(120, 0, 0, 0, 0, 0, 0, 0, 0, 0));
			String expected = "\u0394 +" + UnitGroup.UNITS_DISTANCE.toStringUnit(20);
			assertEquals(expected, table.getValueAt(0, 3));

			document.undo();
			strip.observeDesign(document, 1, display);
			document.redo();
			strip.observeDesign(document, 1.5, display);
			strip.showResult("A", "Calculating", null);
			assertEquals(expected, table.getValueAt(0, 3));
		});
	}

	@Test
	void stabilityRangeCoversGuideExitToApogeeAndDriftIsTheLandingDistance() {
		FlightDataBranch branch = new FlightDataBranch("Sustainer", FlightDataType.TYPE_TIME,
				FlightDataType.TYPE_STABILITY, FlightDataType.TYPE_POSITION_XY);
		double[][] points = { { 0, 0.5, 0 }, { 0.5, 1.2, 0 }, { 1, 2.4, 3 }, { 2, 1.8, 10 }, { 3, 0.2, 40 } };
		for (double[] point : points) {
			branch.addPoint();
			branch.setValue(FlightDataType.TYPE_TIME, point[0]);
			branch.setValue(FlightDataType.TYPE_STABILITY, point[1]);
			branch.setValue(FlightDataType.TYPE_POSITION_XY, point[2]);
		}
		branch.addEvent(new FlightEvent(FlightEvent.Type.LAUNCHROD, 0.4));
		branch.addEvent(new FlightEvent(FlightEvent.Type.APOGEE, 2.5));
		FlightData data = new FlightData(branch);

		// Values on the guide (0.5 cal) and after apogee (0.2 cal) are left out
		assertEquals(1.2, FlightResultsStrip.stabilityInFlight(data, true), 1e-9);
		assertEquals(2.4, FlightResultsStrip.stabilityInFlight(data, false), 1e-9);
		assertEquals(40, FlightResultsStrip.landingDrift(data), 1e-9);
	}

	@Test
	void stabilityRangeLeavesOutTheSlowArcBeforeApogee() {
		FlightDataBranch branch = new FlightDataBranch("Sustainer", FlightDataType.TYPE_TIME,
				FlightDataType.TYPE_STABILITY, FlightDataType.TYPE_VELOCITY_TOTAL, FlightDataType.TYPE_ALTITUDE);
		double[][] points = { { 0.5, 1.2, 15 }, { 1, 2.4, 60 }, { 2, 1.8, 20 }, { 2.4, -9, 3 } };
		double altitude = 0;
		for (double[] point : points) {
			branch.addPoint();
			branch.setValue(FlightDataType.TYPE_TIME, point[0]);
			branch.setValue(FlightDataType.TYPE_STABILITY, point[1]);
			branch.setValue(FlightDataType.TYPE_VELOCITY_TOTAL, point[2]);
			altitude += point[2];
			branch.setValue(FlightDataType.TYPE_ALTITUDE, altitude);
		}
		// Leaves the guide at 15 m/s; the last point is at 3 m/s just before apogee
		branch.addEvent(new FlightEvent(FlightEvent.Type.LAUNCHROD, 0.5));
		branch.addEvent(new FlightEvent(FlightEvent.Type.APOGEE, 2.5));
		FlightData data = new FlightData(branch);

		assertEquals(15, data.getLaunchRodVelocity(), 1e-9);
		assertEquals(1.2, FlightResultsStrip.stabilityInFlight(data, true), 1e-9);
	}

	@Test
	void ejectionDelayIsComparedWithTheOptimum() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			FlightResultsStrip strip = new FlightResultsStrip();
			strip.setEjectionDelay(5);
			strip.showResult("A", "Ready", new FlightData(100, 0, 0, 0, 0, 0, 0, 0, 0, 7));
			List<String> texts = labelTexts(strip);
			assertTrue(texts.contains(UnitGroup.UNITS_SHORT_TIME.toStringUnit(5)), texts.toString());
			// The test translator shows the key instead of "2 s before optimum"
			assertTrue(texts.stream().anyMatch(FlightResultsStripTest::isEarlyAdvice), "No early advice in " + texts);

			strip.setEjectionDelay(9);
			assertTrue(labelTexts(strip).stream().anyMatch(t -> t.contains("DelayLate") || t.contains("after")));

			strip.setEjectionDelay(Motor.PLUGGED_DELAY);
			assertFalse(labelTexts(strip).stream().anyMatch(FlightResultsStripTest::isEarlyAdvice));
		});
	}

	@Test
	void brokenLimitsBecomeWarningsThatShowTheirSource() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			FlightResultsStrip strip = new FlightResultsStrip();
			List<FlightResultsStrip.Limit> clicked = new java.util.ArrayList<>();
			strip.setLimitAction(clicked::add);
			strip.setLimits(Map.of(FlightResultsStrip.Limit.RAIL_EXIT, 15.0, FlightResultsStrip.Limit.LANDING, 5.0,
					FlightResultsStrip.Limit.CEILING, 0.0));
			// Apogee 160 m, landing at 6 m/s, leaving the guide at 12 m/s
			strip.showResult("A", "Ready", new FlightData(160, 42, 85, 0.13, 4, 23, 6, 12, 8, 3));

			assertEquals(List.of(FlightResultsStrip.Limit.RAIL_EXIT, FlightResultsStrip.Limit.LANDING),
					strip.brokenLimits());
			List<JButton> chips = warningChips(strip);
			assertEquals(2, chips.size());
			chips.get(0).doClick();
			assertEquals(List.of(FlightResultsStrip.Limit.RAIL_EXIT), clicked);

			// A good flight clears the warnings
			strip.showResult("A", "Ready", new FlightData(160, 42, 85, 0.13, 4, 23, 4, 20, 8, 3));
			assertTrue(strip.brokenLimits().isEmpty());
			assertTrue(warningChips(strip).isEmpty());

			// Unknown values never break a limit
			strip.showResult("A", "Calculating", null);
			assertTrue(strip.brokenLimits().isEmpty());
		});
	}

	@Test
	void valuesShownEqualToTheLimitPass() {
		FlightResultsStrip.Limit railExit = FlightResultsStrip.Limit.RAIL_EXIT;
		assertFalse(railExit.isBrokenBy(14.9999, 15));
		assertTrue(railExit.isBrokenBy(10, 15));
		assertFalse(railExit.isBrokenBy(10, 0), "Zero turns a limit off");
		assertTrue(FlightResultsStrip.Limit.CEILING.isBrokenBy(1600, 1500));
		assertFalse(FlightResultsStrip.Limit.CEILING.isBrokenBy(1400, 1500));
	}

	private static List<JButton> warningChips(FlightResultsStrip strip) {
		List<JButton> chips = new java.util.ArrayList<>();
		for (java.awt.Component c : strip.getComponents()) {
			if (c instanceof javax.swing.JPanel panel && panel.isVisible()) {
				for (java.awt.Component child : panel.getComponents()) {
					if (child instanceof JButton button) {
						chips.add(button);
					}
				}
			}
		}
		return chips;
	}

	private static boolean isEarlyAdvice(String text) {
		return text.contains("DelayEarly") || text.contains(UnitGroup.UNITS_SHORT_TIME.toStringUnit(2) + " before");
	}

	private static List<String> labelTexts(FlightResultsStrip strip) {
		return Arrays.stream(strip.getComponents()).filter(JLabel.class::isInstance)
				.map(label -> ((JLabel) label).getText()).toList();
	}

	private static List<String> displayedValues(FlightResultsStrip strip) {
		return Arrays.stream(strip.getComponents()).filter(JLabel.class::isInstance).map(JLabel.class::cast)
				.filter(label -> label.getLabelFor() instanceof JLabel)
				.map(label -> ((JLabel) label.getLabelFor()).getText()).toList();
	}
}
