package info.openrocket.swing.gui.dialogs.motor;

import info.openrocket.core.document.OpenRocketDocumentFactory;
import info.openrocket.core.document.Simulation;
import info.openrocket.core.util.TestRockets;
import info.openrocket.swing.util.BaseTestCase;
import org.junit.jupiter.api.Test;
import org.jfree.chart.ChartPanel;
import info.openrocket.core.simulation.FlightData;
import info.openrocket.core.unit.UnitGroup;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class MotorPickerPanelTest extends BaseTestCase {
	@Test
	void comparisonShowsBothCatalogueCurvesAndOnlyStoredCompletedFlights() {
		var rocket = TestRockets.makeEstesAlphaIII();
		var doc = OpenRocketDocumentFactory.createDocumentFromRocket(rocket);
		rocket.setSelectedConfiguration(TestRockets.TEST_FCID_1);
		var pending = new Simulation(doc, rocket);
		doc.addSimulation(pending);
		var saved = new FlightData(125, 0, 0, 0, 0, 0, 0, 14, 0, 0);
		doc.addSimulation(new Simulation(doc, rocket, Simulation.Status.LOADED, "Saved", pending.getOptions().clone(), List.of(), saved));
		var charts = new MotorCatalogueCharts(doc, TestRockets.generateMotor_A8_18mm(), TestRockets.generateMotor_B4_18mm());
		var curves = ((ChartPanel) charts.getComponent(0)).getChart().getXYPlot().getDataset();
		assertEquals(2, curves.getSeriesCount());
		var scatter = ((ChartPanel) charts.getComponent(1)).getChart().getXYPlot().getDataset();
		assertEquals(1, scatter.getItemCount(0));
		assertEquals(UnitGroup.UNITS_DISTANCE.getDefaultUnit().toUnit(125), scatter.getXValue(0, 0));
		assertEquals(UnitGroup.UNITS_VELOCITY.getDefaultUnit().toUnit(14), scatter.getYValue(0, 0));
		assertNull(pending.getSimulatedData());
	}

	@Test
	void duplicateKeepsSourceAndUndoRestoresOriginalConfiguration() {
		var rocket = TestRockets.makeEstesAlphaIII();
		var doc = OpenRocketDocumentFactory.createDocumentFromRocket(rocket);
		var sourceId = TestRockets.TEST_FCID_1;
		rocket.setSelectedConfiguration(sourceId);
		var source = new Simulation(doc, rocket);
		source.setLaunchSiteName("Field");
		doc.addSimulation(source);
		var mount = rocket.getFlightConfiguration(sourceId).getActiveMotors().iterator().next().getMount();
		var original = mount.getMotorConfig(sourceId).getMotor();
		var chosen = TestRockets.generateMotor_C6_18mm();
		MotorPickerPanel.apply(doc, sourceId, mount, chosen, 3, 0.003, true);
		var newId = rocket.getSelectedConfiguration().getId();
		assertNotEquals(sourceId, newId);
		assertSame(original, mount.getMotorConfig(sourceId).getMotor());
		assertSame(chosen, mount.getMotorConfig(newId).getMotor());
		assertEquals(3, mount.getMotorConfig(newId).getEjectionDelay());
		assertEquals(0.003, mount.getMotorConfig(newId).getNozzleExitDiameter());
		assertEquals("Field", doc.getSimulation(1).getLaunchSiteName());
		assertEquals(newId, doc.getSimulation(1).getId());
		doc.undo();
		assertFalse(rocket.containsFlightConfigurationID(newId));
		assertEquals(1, doc.getSimulationCount());
	}
}
