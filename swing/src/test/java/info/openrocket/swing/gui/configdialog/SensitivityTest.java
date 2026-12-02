package info.openrocket.swing.gui.configdialog;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Iterator;
import java.util.List;

import org.junit.jupiter.api.Test;

import info.openrocket.core.aerodynamics.BarrowmanCalculator;
import info.openrocket.core.aerodynamics.FlightConditions;
import info.openrocket.core.document.OpenRocketDocument;
import info.openrocket.core.document.OpenRocketDocumentFactory;
import info.openrocket.core.document.Simulation;
import info.openrocket.core.logging.WarningSet;
import info.openrocket.core.masscalc.MassCalculator;
import info.openrocket.core.rocketcomponent.BodyTube;
import info.openrocket.core.rocketcomponent.FlightConfiguration;
import info.openrocket.core.rocketcomponent.LaunchLug;
import info.openrocket.core.rocketcomponent.Rocket;
import info.openrocket.core.rocketcomponent.RocketComponent;
import info.openrocket.core.rocketcomponent.TrapezoidFinSet;
import info.openrocket.core.unit.CaliberUnit;
import info.openrocket.core.util.TestRockets;
import info.openrocket.swing.util.BaseTestCase;

class SensitivityTest extends BaseTestCase {

	@Test
	void finHeightChangeMatchesTheCalculatorsAndEveryDimensionHasAnApogeeChange() {
		Rocket rocket = TestRockets.makeEstesAlphaIII();
		OpenRocketDocument document = OpenRocketDocumentFactory.createDocumentFromRocket(rocket);
		Simulation simulation = new Simulation(document, rocket);
		simulation.setFlightConfigurationId(rocket.getSelectedConfiguration().getId());
		document.addSimulation(simulation);
		TrapezoidFinSet fins = first(rocket, TrapezoidFinSet.class);
		double height = fins.getHeight();
		document.setSaved(true);

		Sensitivity.Job job = Sensitivity.prepare(document, fins, 0.3, 0);
		assertNotNull(job);
		List<Sensitivity.Effect> effects = Sensitivity.evaluate(job, () -> false);
		assertNotNull(effects);
		assertEquals(4, effects.size());
		assertEquals(height, fins.getHeight(), 0, "The design itself must not change");
		assertTrue(document.isSaved(), "Running the copies must not mark the design as changed");
		assertEquals(1, document.getSimulations().size());
		assertNull(simulation.getSimulatedData(), "The document's own simulation must not run");

		Sensitivity.Effect taller = effects.stream()
				.filter(e -> e.dimension().property().equals("Height")).findFirst().orElseThrow();
		// Fin height moves both the CP and, through the fins' own mass, the CG, so check the result against the
		// same calculation done by hand rather than assuming a sign
		Rocket copy = rocket.copyWithOriginalID();
		TrapezoidFinSet copyFins = (TrapezoidFinSet) copy.findComponent(fins.getID());
		double before = margin(copy);
		copyFins.setHeight(copyFins.getHeight() + Sensitivity.STEP);
		double after = margin(copy);
		assertEquals(after - before, taller.stability(), 1e-9);
		assertTrue(taller.stability() != 0, "Fin height changes the margin");
		for (Sensitivity.Effect effect : effects) {
			assertTrue(Double.isFinite(effect.apogee()), effect.dimension().property() + " apogee");
		}
	}

	@Test
	void withoutASimulationOnlyStabilityIsKnown() {
		Rocket rocket = TestRockets.makeEstesAlphaIII();
		OpenRocketDocument document = OpenRocketDocumentFactory.createDocumentFromRocket(rocket);
		BodyTube tube = first(rocket, BodyTube.class);

		List<Sensitivity.Effect> effects = Sensitivity.evaluate(Sensitivity.prepare(document, tube, 0.3, 0),
				() -> false);
		assertEquals(2, effects.size());
		for (Sensitivity.Effect effect : effects) {
			assertTrue(Double.isFinite(effect.stability()));
			assertTrue(Double.isNaN(effect.apogee()));
		}
	}

	@Test
	void partsWithoutMainDimensionsAndCancelledRunsGiveNothing() {
		Rocket rocket = TestRockets.makeEstesAlphaIII();
		OpenRocketDocument document = OpenRocketDocumentFactory.createDocumentFromRocket(rocket);
		assertNull(Sensitivity.prepare(document, first(rocket, LaunchLug.class), 0.3, 0));

		Sensitivity.Job job = Sensitivity.prepare(document, first(rocket, BodyTube.class), 0.3, 0);
		assertNull(Sensitivity.evaluate(job, () -> true));
	}

	private static double margin(Rocket rocket) {
		FlightConfiguration config = rocket.getSelectedConfiguration();
		FlightConditions conditions = new FlightConditions(config);
		conditions.setMach(0.3);
		double cp = new BarrowmanCalculator().getCP(config, conditions, new WarningSet()).getX();
		double cg = MassCalculator.calculateLaunch(config).getCM().getX();
		return (cp - cg) / CaliberUnit.calculateCaliber(config);
	}

	private static <T extends RocketComponent> T first(Rocket rocket, Class<T> type) {
		for (Iterator<RocketComponent> it = rocket.iterator(false); it.hasNext(); ) {
			RocketComponent c = it.next();
			if (type.isInstance(c)) {
				return type.cast(c);
			}
		}
		throw new AssertionError("No " + type.getSimpleName());
	}
}
