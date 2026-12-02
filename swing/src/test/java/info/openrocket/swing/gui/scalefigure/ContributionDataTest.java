package info.openrocket.swing.gui.scalefigure;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import info.openrocket.core.aerodynamics.AerodynamicForces;
import info.openrocket.core.aerodynamics.BarrowmanCalculator;
import info.openrocket.core.aerodynamics.FlightConditions;
import info.openrocket.core.logging.WarningSet;
import info.openrocket.core.masscalc.MassCalculator;
import info.openrocket.core.rocketcomponent.FinSet;
import info.openrocket.core.rocketcomponent.FlightConfiguration;
import info.openrocket.core.rocketcomponent.Rocket;
import info.openrocket.core.rocketcomponent.RocketComponent;
import info.openrocket.core.util.TestRockets;
import info.openrocket.swing.util.BaseTestCase;

class ContributionDataTest extends BaseTestCase {

	@Test
	void totalsMatchTheMassAndAerodynamicCalculators() {
		for (Rocket rocket : List.of(TestRockets.makeEstesAlphaIII(), TestRockets.makeFalcon9Heavy(),
				TestRockets.makeBigBlue())) {
			FlightConfiguration config = rocket.getSelectedConfiguration();
			FlightConditions conditions = new FlightConditions(config);
			BarrowmanCalculator calculator = new BarrowmanCalculator();
			ContributionData data = ContributionData.compute(config, conditions, calculator, Double.NaN, Double.NaN);

			double launchMass = MassCalculator.calculateLaunch(config).getMass();
			assertEquals(launchMass, data.totalMass, launchMass * 1e-6, rocket.getName() + " mass");

			Map<RocketComponent, AerodynamicForces> forces =
					calculator.getForceAnalysis(config, conditions, new WarningSet());
			double rocketCna = forces.get(rocket).getCP().getWeight();
			assertEquals(rocketCna, data.totalCna, Math.abs(rocketCna) * 1e-6, rocket.getName() + " CNa");

			// Mount tubes may stick out past the aft end, which the bounding box includes; motors may overhang it
			double first = config.getBoundingBox().min.getX();
			double last = config.getBoundingBox().max.getX();
			for (ContributionData.Part part : data.parts) {
				if (part.motor()) {
					continue;
				}
				assertTrue(part.start() >= first - 1e-9 && part.end() <= last + 1e-9,
						part.name() + " lies outside the rocket: " + part.start() + ".." + part.end() + " not in " + first + ".." + last + " (" + rocket.getName() + ")");
			}
		}
	}

	@Test
	void finsCarryMostOfTheNormalForceOfAConventionalRocket() {
		Rocket rocket = TestRockets.makeEstesAlphaIII();
		FlightConfiguration config = rocket.getSelectedConfiguration();
		ContributionData data = ContributionData.compute(config, new FlightConditions(config),
				new BarrowmanCalculator(), Double.NaN, Double.NaN);
		ContributionData.Part largest = data.parts.stream()
				.max((a, b) -> Double.compare(a.cna(), b.cna())).orElseThrow();
		assertTrue(largest.component() instanceof FinSet, "Largest CNa share: " + largest.name());
	}

	@Test
	void massPerLengthIntegratesToTheTotalMass() {
		Rocket rocket = TestRockets.makeEstesAlphaIII();
		FlightConfiguration config = rocket.getSelectedConfiguration();
		ContributionData data = ContributionData.compute(config, new FlightConditions(config),
				new BarrowmanCalculator(), Double.NaN, Double.NaN);
		int samples = 200;
		double[] density = data.massPerLength(samples);
		double step = (data.end - data.start) / samples;
		double integral = 0;
		for (double d : density) {
			integral += d * step;
		}
		assertEquals(data.totalMass, integral, data.totalMass * 1e-9);
	}
}
