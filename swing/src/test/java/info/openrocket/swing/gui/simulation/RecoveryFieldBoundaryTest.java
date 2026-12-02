package info.openrocket.swing.gui.simulation;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;

import org.junit.jupiter.api.Test;

import info.openrocket.core.document.Simulation;
import info.openrocket.core.simulation.montecarlo.LandingPoint;
import info.openrocket.core.util.TestRockets;
import info.openrocket.swing.gui.simulation.RecoveryFieldBoundary.Vertex;
import info.openrocket.swing.util.BaseTestCase;

class RecoveryFieldBoundaryTest extends BaseTestCase {
	@Test
	void countsTheBoundaryAndRespectsAConcaveField() {
		RecoveryFieldBoundary field = new RecoveryFieldBoundary();
		field.replace(List.of(new Vertex(-10, -10), new Vertex(10, -10), new Vertex(10, 10),
				new Vertex(0, 0), new Vertex(-10, 10)));
		List<LandingPoint> points = List.of(point(0, -5), point(5, 5), point(-10, -10), point(0, 5), point(-11, 0));
		assertEquals(3, field.countInside(points));
		field.replace(List.of());
		assertEquals(0, field.countInside(points));
	}

	@Test
	void preventsIncompleteCrossedAndDegenerateOutlines() {
		assertFalse(RecoveryFieldBoundary.canClose(List.of(new Vertex(0, 0), new Vertex(3, 2))));
		assertFalse(RecoveryFieldBoundary.canClose(List.of(new Vertex(0, 0), new Vertex(2, 2), new Vertex(3, 3))));
		assertFalse(RecoveryFieldBoundary.canClose(List.of(new Vertex(0, 0), new Vertex(10, 10),
				new Vertex(0, 10), new Vertex(12, 0))));
	}

	@Test
	void sharesGeometryOnlyWithinTheSameOpenDesignAtTheSamePad() {
		var rocket = TestRockets.makeEstesAlphaIII();
		Simulation first = new Simulation(rocket);
		Simulation second = new Simulation(rocket);
		var field = RecoveryFieldBoundary.forSimulation(first);
		assertSame(field, RecoveryFieldBoundary.forSimulation(second));
		second.getOptions().setLaunchLongitude(12);
		assertNotSame(field, RecoveryFieldBoundary.forSimulation(second));
		assertNotSame(field, RecoveryFieldBoundary.forSimulation(new Simulation(rocket.copyWithOriginalID())));
	}

	private static LandingPoint point(double east, double north) {
		return new LandingPoint(0, "Stage", east, north);
	}
}
