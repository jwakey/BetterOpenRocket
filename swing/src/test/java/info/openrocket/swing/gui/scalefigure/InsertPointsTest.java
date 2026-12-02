package info.openrocket.swing.gui.scalefigure;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Graphics2D;
import java.awt.geom.Point2D;
import java.awt.image.BufferedImage;
import java.util.List;

import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;

import info.openrocket.core.document.OpenRocketDocument;
import info.openrocket.core.document.OpenRocketDocumentFactory;
import info.openrocket.core.rocketcomponent.position.AxialMethod;
import info.openrocket.core.rocketcomponent.AxialStage;
import info.openrocket.core.rocketcomponent.BodyTube;
import info.openrocket.core.rocketcomponent.Bulkhead;
import info.openrocket.core.rocketcomponent.NoseCone;
import info.openrocket.core.rocketcomponent.Rocket;
import info.openrocket.core.rocketcomponent.RocketComponent;
import info.openrocket.core.util.TestRockets;
import info.openrocket.swing.util.BaseTestCase;

class InsertPointsTest extends BaseTestCase {

	@Test
	void jointsSitWhereBodyPartsMeet() {
		Rocket rocket = TestRockets.makeEstesAlphaIII();
		List<InsertPoints.Joint> joints = InsertPoints.joints(rocket);
		AxialStage stage = (AxialStage) rocket.getChild(0);
		NoseCone nose = (NoseCone) stage.getChild(0);
		BodyTube tube = (BodyTube) stage.getChild(1);

		assertEquals(2, joints.size(), "After the nose cone and after the body tube");
		assertSame(nose, joints.get(0).before());
		assertEquals(nose.getLength(), joints.get(0).station(), 1e-9);
		assertEquals(1, joints.get(0).index());
		assertSame(tube, joints.get(1).before());
		assertEquals(nose.getLength() + tube.getLength(), joints.get(1).station(), 1e-9);
	}

	@Test
	void insertingATubeOrBulkheadIsOneUndoStep() {
		Rocket rocket = TestRockets.makeEstesAlphaIII();
		OpenRocketDocument document = OpenRocketDocumentFactory.createDocumentFromRocket(rocket);
		AxialStage stage = (AxialStage) rocket.getChild(0);
		int count = stage.getChildCount();
		InsertPoints.Joint afterNose = InsertPoints.joints(rocket).get(0);

		InsertPoints.Choice tube = choice(afterNose, BodyTube.class);
		RocketComponent inserted = InsertPoints.insert(document, afterNose, tube);
		assertSame(inserted, stage.getChild(1), "The new tube goes between the nose cone and the old tube");
		assertEquals(count + 1, stage.getChildCount());
		document.undo();
		assertEquals(count, ((AxialStage) document.getRocket().getChild(0)).getChildCount());

		InsertPoints.Joint afterTube = InsertPoints.joints(document.getRocket()).get(1);
		RocketComponent bulkhead = InsertPoints.insert(document, afterTube, choice(afterTube, Bulkhead.class));
		assertSame(afterTube.before(), bulkhead.getParent());
		assertEquals(AxialMethod.BOTTOM, bulkhead.getAxialMethod());
		assertEquals(0, bulkhead.getAxialOffset(), 0);
	}

	@Test
	void marksAreFoundAboveTheirJointsAndHiddenWhileDragging() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			Rocket rocket = TestRockets.makeEstesAlphaIII();
			OpenRocketDocument document = OpenRocketDocumentFactory.createDocumentFromRocket(rocket);
			RocketFigure figure = new RocketFigure(rocket);
			figure.setSize(1200, 400);
			BufferedImage image = new BufferedImage(1200, 400, BufferedImage.TYPE_INT_ARGB);
			Graphics2D g = image.createGraphics();
			figure.paintComponent(g);
			g.dispose();

			InsertPoints points = new InsertPoints(figure, document, c -> { });
			InsertPoints.Joint joint = InsertPoints.joints(rocket).get(0);
			Point2D mark = points.markPosition(joint);
			assertNotNull(mark);
			InsertPoints.Joint found = points.jointAt((int) mark.getX(), (int) mark.getY());
			assertNotNull(found);
			assertSame(joint.before(), found.before());
			assertTrue(points.menuFor(found).getComponentCount() > 1);

			InsertPoints.Joint end = InsertPoints.joints(rocket).get(1);
			Point2D aft = figure.modelToFigure(new Point2D.Double(end.station(), 0));
			Point2D endMark = points.markPosition(end);
			assertTrue(endMark.getX() > aft.getX());
			assertEquals(aft.getY(), endMark.getY(), 0.01);
			assertEquals(end, points.jointAt((int) endMark.getX(), (int) endMark.getY()));

			points.setHidden(() -> true);
			assertNull(points.jointAt((int) mark.getX(), (int) mark.getY()));

			figure.setType(RocketPanel.VIEW_TYPE.BackView);
			points.setHidden(() -> false);
			assertNull(points.jointAt((int) mark.getX(), (int) mark.getY()), "No marks in the back view");
			assertFalse(InsertPoints.choicesAt(joint).isEmpty());
		});
	}

	private static InsertPoints.Choice choice(InsertPoints.Joint joint, Class<?> type) {
		return InsertPoints.choicesAt(joint).stream().filter(c -> c.type() == type).findFirst().orElseThrow();
	}
}
