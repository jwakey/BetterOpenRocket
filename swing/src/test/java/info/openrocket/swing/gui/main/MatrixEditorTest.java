package info.openrocket.swing.gui.main;

import org.junit.jupiter.api.Test;
import info.openrocket.core.document.OpenRocketDocumentFactory;
import info.openrocket.core.document.Simulation;
import info.openrocket.core.util.TestRockets;
import info.openrocket.swing.util.BaseTestCase;

import static org.junit.jupiter.api.Assertions.assertEquals;

class MatrixEditorTest extends BaseTestCase {
	@Test
	void sharedSiteChangesBothFlightsInOneUndoAndPreservesIntegrationSettings() {
		var rocket = TestRockets.makeEstesAlphaIII();
		var document = OpenRocketDocumentFactory.createDocumentFromRocket(rocket);
		var first = new Simulation(document, rocket);
		first.setFlightConfigurationId(TestRockets.TEST_FCID_0);
		first.setLaunchSiteName("Field");
		document.addSimulation(first);
		var second = new Simulation(document, rocket);
		second.setFlightConfigurationId(TestRockets.TEST_FCID_1);
		second.getOptions().setTimeStep(0.02);
		document.addSimulation(second);
		var variant = new Simulation(document, rocket);
		variant.setFlightConfigurationId(second.getId());
		variant.setLaunchSiteName("Coast");
		variant.getOptions().setLaunchAltitude(10);
		document.addSimulation(variant);
		var draft = first.getOptions().clone();
		double initial = first.getOptions().getLaunchAltitude();
		draft.setLaunchAltitude(initial + 120);
		document.startUndo("Use shared site");
		try {
			MatrixEditor.applySite(document, second.getId(), "Field", draft);
		} finally {
			document.stopUndo();
		}
		assertEquals(initial + 120, first.getOptions().getLaunchAltitude());
		assertEquals(initial + 120, second.getOptions().getLaunchAltitude());
		assertEquals(0.02, second.getOptions().getTimeStep());
		assertEquals("Coast", variant.getLaunchSiteName());
		assertEquals(10, variant.getOptions().getLaunchAltitude());
		document.undo();
		assertEquals(initial, document.getSimulation(0).getOptions().getLaunchAltitude());
		assertEquals("", document.getSimulation(1).getLaunchSiteName());
	}
}
