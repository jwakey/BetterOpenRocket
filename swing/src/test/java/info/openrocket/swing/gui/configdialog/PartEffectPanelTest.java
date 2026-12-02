package info.openrocket.swing.gui.configdialog;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;

import info.openrocket.core.aerodynamics.BarrowmanCalculator;
import info.openrocket.core.aerodynamics.FlightConditions;
import info.openrocket.core.rocketcomponent.AxialStage;
import info.openrocket.core.rocketcomponent.FinSet;
import info.openrocket.core.rocketcomponent.FlightConfiguration;
import info.openrocket.core.rocketcomponent.Rocket;
import info.openrocket.core.rocketcomponent.RocketComponent;
import info.openrocket.core.util.TestRockets;
import info.openrocket.swing.gui.scalefigure.ContributionData;
import info.openrocket.swing.util.BaseTestCase;

class PartEffectPanelTest extends BaseTestCase {

	@Test
	void showsTheContributionOfPartsAndSaysWhenAPartHasNone() throws Exception {
		Rocket rocket = TestRockets.makeEstesAlphaIII();
		FlightConfiguration config = rocket.getSelectedConfiguration();
		ContributionData data = ContributionData.compute(config, new FlightConditions(config),
				new BarrowmanCalculator(), Double.NaN, Double.NaN);
		RocketComponent fins = first(rocket, FinSet.class);
		RocketComponent stage = first(rocket, AxialStage.class);

		SwingUtilities.invokeAndWait(() -> {
			PartEffectPanel panel = new PartEffectPanel();
			panel.update(fins, data);
			assertTrue(panel.isShowingContribution(), "Fins have mass, normal force and drag");

			// An assembly's contribution is the sum of its parts, shown on the parts themselves
			panel.update(stage, data);
			assertFalse(panel.isShowingContribution());

			panel.update(fins, null);
			assertFalse(panel.isShowingContribution());
		});
	}

	private static RocketComponent first(Rocket rocket, Class<? extends RocketComponent> type) {
		for (java.util.Iterator<RocketComponent> it = rocket.iterator(false); it.hasNext(); ) {
			RocketComponent c = it.next();
			if (type.isInstance(c)) {
				return c;
			}
		}
		throw new AssertionError("No " + type.getSimpleName());
	}
}
