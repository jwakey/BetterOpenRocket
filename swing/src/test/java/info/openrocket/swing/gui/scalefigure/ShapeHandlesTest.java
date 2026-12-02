package info.openrocket.swing.gui.scalefigure;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Graphics2D;
import java.awt.geom.AffineTransform;
import java.awt.geom.Point2D;
import java.awt.image.BufferedImage;
import java.util.Iterator;
import java.util.Set;
import java.util.stream.Collectors;

import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;

import info.openrocket.core.document.OpenRocketDocument;
import info.openrocket.core.document.OpenRocketDocumentFactory;
import info.openrocket.core.rocketcomponent.BodyTube;
import info.openrocket.core.rocketcomponent.LaunchLug;
import info.openrocket.core.rocketcomponent.Rocket;
import info.openrocket.core.rocketcomponent.RocketComponent;
import info.openrocket.core.rocketcomponent.TrapezoidFinSet;
import info.openrocket.core.unit.Unit;
import info.openrocket.core.unit.UnitGroup;
import info.openrocket.core.util.TestRockets;
import info.openrocket.swing.util.BaseTestCase;

class ShapeHandlesTest extends BaseTestCase {

	@Test
	void finHandlesFollowTheMouseAndOneDragIsOneUndoStep() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			Rocket rocket = TestRockets.makeEstesAlphaIII();
			OpenRocketDocument document = OpenRocketDocumentFactory.createDocumentFromRocket(rocket);
			RocketFigure figure = paintedFigure(rocket);
			TrapezoidFinSet fins = first(rocket, TrapezoidFinSet.class);
			ShapeHandles handles = new ShapeHandles(figure, document);
			handles.setComponent(fins);

			Set<String> properties = handles.getPlaced().stream().map(p -> p.handle().property())
					.collect(Collectors.toSet());
			assertEquals(Set.of("Height", "Sweep", "TipChord", "RootChord"), properties);

			ShapeHandles.Placed height = placed(handles, "Height");
			double before = fins.getHeight();
			Point2D at = handles.figurePosition(height);
			AffineTransform toModel = figure.getFigureToModelTransform();
			Point2D handleModel = toModel.transform(at, null);

			drag(handles, at, 0, -20);
			assertNotEquals(before, fins.getHeight(), "Dragging the tip outward makes the fins taller");
			assertTrue(fins.getHeight() > before);
			assertRounded(fins.getHeight());

			// The handle ends up where the mouse let go, to within the rounding of the shown value
			paint(figure);
			Point2D moved = figure.getFigureToModelTransform().transform(handles.figurePosition(height), null);
			Point2D mouse = toModel.transform(new Point2D.Double(at.getX(), at.getY() - 20), null);
			double pixel = Math.abs(toModel.getScaleY());
			assertEquals(mouse.getY() - handleModel.getY(), moved.getY() - handleModel.getY(), pixel);

			double after = fins.getHeight();
			document.undo();
			TrapezoidFinSet undone = (TrapezoidFinSet) document.getRocket().findComponent(fins.getID());
			assertEquals(before, undone.getHeight(), 0, "One undo restores the height from before the drag");
			document.redo();
			undone = (TrapezoidFinSet) document.getRocket().findComponent(fins.getID());
			assertEquals(after, undone.getHeight(), 0);
		});
	}

	@Test
	void fitZoomKeepsTheMovingHandleAtThePointerUntilRelease() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			Rocket rocket = TestRockets.makeEstesAlphaIII();
			var document = OpenRocketDocumentFactory.createDocumentFromRocket(rocket);
			RocketFigure figure = paintedFigure(rocket);
			figure.scaleTo(figure.getSize());
			paint(figure);
			var handles = new ShapeHandles(figure, document);
			handles.setComponent(first(rocket, TrapezoidFinSet.class));
			var handle = placed(handles, "Height");
			Point2D tip = handles.figurePosition(handle);
			int x = (int) Math.round(tip.getX());
			int y = (int) Math.round(tip.getY());
			assertTrue(handles.press(x, y));
			for (int pixels = 20; pixels <= 80; pixels += 20) {
				handles.drag(x, y - pixels, true);
				figure.updateFigure();
				figure.scaleTo(figure.getSize());
				paint(figure);
				assertEquals(y - pixels, handles.figurePosition(handle).getY(), 1.5);
			}
			double dragScale = figure.getUserScale();
			handles.release();
			figure.scaleTo(figure.getSize());
			assertTrue(figure.getUserScale() < dragScale);
		});
	}

	@Test
	void draggingTheSelectedPartMovesItAndAPressWithoutMovingChangesNothing() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			Rocket rocket = TestRockets.makeEstesAlphaIII();
			OpenRocketDocument document = OpenRocketDocumentFactory.createDocumentFromRocket(rocket);
			RocketFigure figure = paintedFigure(rocket);
			TrapezoidFinSet fins = first(rocket, TrapezoidFinSet.class);
			ShapeHandles handles = new ShapeHandles(figure, document);
			handles.setComponent(fins);
			assertNotNull(handles.getMove());

			// Inside the fin, below the handle at the middle of the tip
			Point2D tip = handles.figurePosition(placed(handles, "Height"));
			Point2D inside = new Point2D.Double(tip.getX(), tip.getY() + 15);

			double offset = fins.getAxialOffset();
			double height = fins.getHeight();
			assertTrue(handles.press((int) inside.getX(), (int) inside.getY()));
			handles.drag((int) inside.getX() + 1, (int) inside.getY(), true);
			assertFalse(handles.release(), "A press that barely moves is a click, not a drag");
			assertEquals(offset, fins.getAxialOffset(), 0);

			drag(handles, inside, -30, 0);
			assertTrue(fins.getAxialOffset() < offset, "Dragging the fins forward moves them forward");
			assertEquals(height, fins.getHeight(), 0, "Moving the fins does not change their shape");
			assertRounded(fins.getAxialOffset());
		});
	}

	@Test
	void tubesGetLengthAndDiameterHandlesAndOtherPartsOnlyMove() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			Rocket rocket = TestRockets.makeEstesAlphaIII();
			OpenRocketDocument document = OpenRocketDocumentFactory.createDocumentFromRocket(rocket);
			RocketFigure figure = paintedFigure(rocket);
			BodyTube tube = first(rocket, BodyTube.class);
			ShapeHandles handles = new ShapeHandles(figure, document);
			handles.setComponent(tube);

			// The front of a tube in a stack stays where the part before it ends, so only its aft end has a handle
			assertEquals(2, handles.getPlaced().size());
			ShapeHandles.Placed length = placed(handles, "Length");
			double before = tube.getLength();
			drag(handles, handles.figurePosition(length), 40, 0);
			assertTrue(tube.getLength() > before);
			assertRounded(tube.getLength());

			handles.setComponent(first(rocket, LaunchLug.class));
			assertTrue(handles.getPlaced().isEmpty());

			figure.setType(RocketPanel.VIEW_TYPE.BackView);
			handles.setComponent(tube);
			assertTrue(handles.getPlaced().isEmpty(), "No handles in the back view");
			assertNull(handles.cursorAt(0, 0));
		});
	}

	@Test
	void edgesSnapToOtherPartsUnlessDraggedFreely() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			Rocket rocket = TestRockets.makeEstesAlphaIII();
			OpenRocketDocument document = OpenRocketDocumentFactory.createDocumentFromRocket(rocket);
			RocketFigure figure = paintedFigure(rocket);
			TrapezoidFinSet fins = first(rocket, TrapezoidFinSet.class);
			ShapeHandles handles = new ShapeHandles(figure, document);
			handles.setComponent(fins);
			Point2D tip = handles.figurePosition(placed(handles, "Height"));
			int x = (int) tip.getX();
			int y = (int) tip.getY() + 15;
			double offset = fins.getAxialOffset();

			// The fins start flush with the end of their tube, so a small move snaps back onto it
			assertTrue(handles.press(x, y));
			handles.drag(x + 4, y, false);
			assertNotNull(handles.snappedTo(), "A guide is within reach");
			assertEquals(offset, fins.getAxialOffset(), 1e-12);
			handles.drag(x + 4, y, true);
			assertNull(handles.snappedTo());
			assertNotEquals(offset, fins.getAxialOffset());
			handles.release();
		});
	}

	@Test
	void valuesAreRoundedToAStepNoFinerThanAPixel() {
		Unit unit = UnitGroup.UNITS_LENGTH.getDefaultUnit();
		double step = ShapeHandles.stepFor(0.0003);
		assertTrue(unit.fromUnit(step) <= 0.0003 && unit.fromUnit(step) > 0.00003, "step " + step);

		double value = ShapeHandles.valueFor(0.05, 0.0123456, 1, 1, step);
		assertRounded(value);
		assertEquals(0.0623456, value, unit.fromUnit(step));
		// A radius shown as a diameter is rounded as the diameter is shown
		assertRounded(2 * ShapeHandles.valueFor(0.01, 0.0001234, 1, 2, step));
		// A handle that moves half as far as its value changes needs twice the value change
		assertEquals(0.012, ShapeHandles.valueFor(0.01, 0.001, 0.5, 1, 0), 1e-12);
	}

	private static void drag(ShapeHandles handles, Point2D from, int dx, int dy) {
		int x = (int) Math.round(from.getX());
		int y = (int) Math.round(from.getY());
		assertTrue(handles.press(x, y), "The press reaches the handle");
		for (int i = 1; i <= 5; i++) {
			handles.drag(x + dx * i / 5, y + dy * i / 5, true);
		}
		assertTrue(handles.release());
	}

	/** A value that could be typed: at most four decimals in the length unit shown */
	private static void assertRounded(double value) {
		double shown = UnitGroup.UNITS_LENGTH.getDefaultUnit().toUnit(value) * 10000;
		assertEquals(Math.rint(shown), shown, 1e-6, "Shown value " + value);
	}

	private static ShapeHandles.Placed placed(ShapeHandles handles, String property) {
		return handles.getPlaced().stream().filter(p -> p.handle().property().equals(property)).findFirst()
				.orElseThrow();
	}

	private static RocketFigure paintedFigure(Rocket rocket) {
		RocketFigure figure = new RocketFigure(rocket);
		figure.setSize(1200, 400);
		paint(figure);
		return figure;
	}

	private static void paint(RocketFigure figure) {
		BufferedImage image = new BufferedImage(1200, 400, BufferedImage.TYPE_INT_ARGB);
		Graphics2D g = image.createGraphics();
		figure.paintComponent(g);
		g.dispose();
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
