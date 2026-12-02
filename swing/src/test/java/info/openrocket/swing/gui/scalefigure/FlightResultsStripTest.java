package info.openrocket.swing.gui.scalefigure;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Arrays;
import java.util.List;

import javax.swing.JLabel;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;

import info.openrocket.core.document.OpenRocketDocumentFactory;
import info.openrocket.core.simulation.FlightData;
import info.openrocket.core.unit.UnitGroup;
import info.openrocket.core.startup.Application;
import info.openrocket.core.util.TestRockets;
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

	@Test
	void groupsChangesAtUndoBoundariesAndLeavesUnmeasuredApogeesUnavailable() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			var document = OpenRocketDocumentFactory.createDocumentFromRocket(TestRockets.makeEstesAlphaIII());
			var rocket = document.getRocket();
			var strip = new FlightResultsStrip();
			var display = new FlightResultsStrip.DisplayConditions(0.3, 0, 0, Double.NaN);
			strip.observeDesign(document, 1, display);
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
			String unavailable = "\u0394 " + Application.getTranslator().get("RocketInfo.apogeeValue");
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

	private static List<String> displayedValues(FlightResultsStrip strip) {
		return Arrays.stream(strip.getComponents()).filter(JLabel.class::isInstance).map(JLabel.class::cast)
				.filter(label -> label.getLabelFor() instanceof JLabel)
				.map(label -> ((JLabel) label.getLabelFor()).getText()).toList();
	}
}
