package info.openrocket.swing.gui.dialogs.motor;

import java.awt.Component;
import java.awt.Container;
import java.awt.GraphicsEnvironment;
import java.awt.Rectangle;
import java.util.ArrayList;
import java.util.List;

import javax.swing.JComponent;
import javax.swing.JTable;
import javax.swing.ListSelectionModel;
import javax.swing.RepaintManager;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;

import com.google.inject.AbstractModule;
import com.google.inject.Guice;
import com.google.inject.Injector;
import com.google.inject.util.Modules;

import info.openrocket.core.database.motor.ThrustCurveMotorSetDatabase;
import info.openrocket.core.document.OpenRocketDocumentFactory;
import info.openrocket.core.l10n.DebugTranslator;
import info.openrocket.core.l10n.Translator;
import info.openrocket.core.motor.ThrustCurveMotor;
import info.openrocket.core.plugin.PluginModule;
import info.openrocket.core.rocketcomponent.InnerTube;
import info.openrocket.core.startup.Application;
import info.openrocket.core.util.TestRockets;
import info.openrocket.swing.ServicesForTesting;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class MotorCandidatesPanelRepaintTest {

	/**
	 * A mouse click selects a row while the selection is adjusting, and JTable skips its repaint when the
	 * adjusting ends. The picker only changes the previewed motor at that point, so it must repaint the
	 * table itself, or the row it previewed before keeps its outline.
	 */
	@Test
	void clickingAnotherMotorRepaintsThePreviouslyPreviewedRow() throws Exception {
		assumeFalse(GraphicsEnvironment.isHeadless());
		// A motor database with four 18 mm motors, so the picker has candidates to choose between
		ThrustCurveMotorSetDatabase motors = new ThrustCurveMotorSetDatabase();
		motors.addMotor((ThrustCurveMotor) TestRockets.generateMotor_A8_18mm());
		motors.addMotor((ThrustCurveMotor) TestRockets.generateMotor_B4_18mm());
		motors.addMotor((ThrustCurveMotor) TestRockets.generateMotor_C6_18mm());
		motors.addMotor((ThrustCurveMotor) TestRockets.generateMotor_D21_18mm());
		Injector previous = Application.getInjector();
		Application.setInjector(Guice.createInjector(Modules.override(new ServicesForTesting()).with(new AbstractModule() {
			@Override
			protected void configure() {
				bind(Translator.class).toInstance(new DebugTranslator(null));
				bind(ThrustCurveMotorSetDatabase.class).toInstance(motors);
			}
		}), new PluginModule()));
		try {
			checkRepaint();
		} finally {
			Application.setInjector(previous);
		}
	}

	private static void checkRepaint() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			var rocket = TestRockets.makeEstesAlphaIII();
			var doc = OpenRocketDocumentFactory.createDocumentFromRocket(rocket);
			var id = TestRockets.TEST_FCID_1;
			rocket.setSelectedConfiguration(id);
			var mount = rocket.getFlightConfiguration(id).getActiveMotors().iterator().next().getMount();
			((InnerTube) mount).setInnerRadius(0.009);
			var panel = new MotorCandidatesPanel(doc, id, mount, () -> { }, sim -> { });
			JTable table = find(panel, JTable.class);
			assumeTrue(table != null && table.getRowCount() >= 2, "needs two candidate motors");
			table.setSize(800, table.getRowHeight() * table.getRowCount());

			int before = table.getSelectedRow();
			assumeTrue(before >= 0, "a motor is previewed when the picker opens");
			int clicked = before == 0 ? 1 : 0;
			Rectangle oldRow = table.getCellRect(before, 0, true);

			List<Rectangle> dirty = new ArrayList<>();
			RepaintManager original = RepaintManager.currentManager(table);
			RepaintManager.setCurrentManager(new RepaintManager() {
				@Override
				public void addDirtyRegion(JComponent c, int x, int y, int w, int h) {
					if (c == table) {
						dirty.add(new Rectangle(x, y, w, h));
					}
					super.addDirtyRegion(c, x, y, w, h);
				}
			});
			try {
				// What BasicTableUI does for a mouse press and release on another row
				ListSelectionModel selection = table.getSelectionModel();
				selection.setValueIsAdjusting(true);
				selection.setSelectionInterval(clicked, clicked);
				dirty.clear();
				selection.setValueIsAdjusting(false);
			} finally {
				RepaintManager.setCurrentManager(original);
			}
			assertTrue(dirty.stream().anyMatch(r -> r.intersects(oldRow)),
					"the previously previewed row is repainted, dirty regions: " + dirty);
		});
	}

	private static <T> T find(Container root, Class<T> type) {
		for (Component child : root.getComponents()) {
			if (type.isInstance(child)) {
				return type.cast(child);
			}
			if (child instanceof Container container) {
				T found = find(container, type);
				if (found != null) {
					return found;
				}
			}
		}
		return null;
	}
}
