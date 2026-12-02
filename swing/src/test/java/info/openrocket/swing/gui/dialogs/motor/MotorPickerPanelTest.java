package info.openrocket.swing.gui.dialogs.motor;

import info.openrocket.core.document.OpenRocketDocumentFactory;
import info.openrocket.core.document.Simulation;
import info.openrocket.core.util.TestRockets;
import info.openrocket.swing.util.BaseTestCase;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class MotorPickerPanelTest extends BaseTestCase {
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
