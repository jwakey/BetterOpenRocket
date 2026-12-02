package info.openrocket.swing.gui.plot.analysis;

import java.util.List;

import org.junit.jupiter.api.Test;

import info.openrocket.core.document.OpenRocketDocument;
import info.openrocket.core.document.OpenRocketDocumentFactory;
import info.openrocket.core.document.Simulation;
import info.openrocket.core.simulation.FlightData;
import info.openrocket.core.simulation.FlightDataBranch;
import info.openrocket.core.simulation.FlightDataType;
import info.openrocket.core.simulation.FlightEvent;
import info.openrocket.core.simulation.SimulationOptions;
import info.openrocket.core.util.TestRockets;
import info.openrocket.swing.util.BaseTestCase;

import static org.junit.jupiter.api.Assertions.*;

class FlightAnalysisModelTest extends BaseTestCase {
	private static FlightDataBranch trace(double... heights) {
		var branch = new FlightDataBranch("Flight", FlightDataType.TYPE_TIME, FlightDataType.TYPE_ALTITUDE);
		for (int i = 0; i < heights.length; i++) {
			branch.addPoint();
			branch.setValue(FlightDataType.TYPE_TIME, 2.0 * i);
			branch.setValue(FlightDataType.TYPE_ALTITUDE, heights[i]);
		}
		return branch;
	}

	private static Simulation simulation(OpenRocketDocument doc, String name, FlightDataBranch branch) {
		FlightData data = new FlightData();
		data.addBranch(branch);
		return new Simulation(doc, doc.getRocket(), Simulation.Status.LOADED, name,
				new SimulationOptions(), List.of(), data);
	}

	@Test
	void readingsInterpolateBetweenSamplesAndRespectMissingData() {
		var branch = trace(0, 100, Double.NaN, 60);
		assertEquals(50, FlightAnalysisModel.valueAt(branch, FlightDataType.TYPE_ALTITUDE, 1));
		assertEquals(100, FlightAnalysisModel.valueAt(branch, FlightDataType.TYPE_ALTITUDE, 2));
		assertEquals(60, FlightAnalysisModel.valueAt(branch, FlightDataType.TYPE_ALTITUDE, 6));
		for (double time : new double[] { -1, 3, 7 }) {
			assertTrue(Double.isNaN(FlightAnalysisModel.valueAt(branch, FlightDataType.TYPE_ALTITUDE, time)));
		}
		assertTrue(Double.isNaN(FlightAnalysisModel.valueAt(branch, FlightDataType.TYPE_THRUST_FORCE, 0)));
	}

	@Test
	void snapshotRetainsTheOriginalTraceWhenLiveResultsChangeOrAreRemoved() {
		var doc = OpenRocketDocumentFactory.createDocumentFromRocket(TestRockets.makeEstesAlphaIII());
		var model = new FlightAnalysisModel();
		var branch = trace(0, 100);
		var sim = simulation(doc, "Original", branch);
		var live = model.pin(sim);
		var frozen = model.freeze(live, "Snapshot 1");
		assertSame(live, model.pin(sim));
		assertEquals(2, model.getRuns().size());
		branch.setValue(FlightDataType.TYPE_ALTITUDE, 130);
		assertEquals(130, FlightAnalysisModel.valueAt(live.getBranch(), FlightDataType.TYPE_ALTITUDE, 2));
		assertEquals(100, FlightAnalysisModel.valueAt(frozen.getBranch(), FlightDataType.TYPE_ALTITUDE, 2));
		model.retainSimulations(List.of());
		assertEquals(List.of(frozen), model.getRuns());
	}

	@Test
	void presetAndNewPlotsShareTheVisibleTimeRangeAndOrderedEvents() {
		var doc = OpenRocketDocumentFactory.createDocumentFromRocket(TestRockets.makeEstesAlphaIII());
		var model = new FlightAnalysisModel();
		var main = trace(0, 100, 80, 50);
		main.addEvent(new FlightEvent(FlightEvent.Type.APOGEE, 2));
		main.addEvent(new FlightEvent(FlightEvent.Type.SIMULATION_END, 6));
		var second = trace(0, 45, 0);
		second.addEvent(new FlightEvent(FlightEvent.Type.APOGEE, 1));
		model.pin(simulation(doc, "Main", main));
		model.pin(simulation(doc, "Second", second));
		assertEquals(2.16, model.getViewRange()[1], 1e-9);
		assertEquals(List.of(1.0, 2.0), model.events(model.getViewRange()[1]).stream()
				.map(e -> e.event().getTime()).toList());
		model.applyPreset(FlightAnalysisModel.Preset.WHOLE_FLIGHT);
		assertEquals(6, model.getViewRange()[1]);
		int size = model.getPlots().size();
		model.addVariable(-1, FlightDataType.TYPE_TIME);
		model.addVariable(size, FlightDataType.TYPE_ALTITUDE);
		model.addVariable(size, FlightDataType.TYPE_ALTITUDE);
		assertNull(model.getPreset());
		assertEquals(List.of(FlightDataType.TYPE_TIME, FlightDataType.TYPE_ALTITUDE), model.getPlots().get(size));
		assertEquals(6, model.getViewRange()[1]);
	}
}
