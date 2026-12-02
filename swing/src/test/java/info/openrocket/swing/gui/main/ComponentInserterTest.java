package info.openrocket.swing.gui.main;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import info.openrocket.core.document.OpenRocketDocument;
import info.openrocket.core.document.OpenRocketDocumentFactory;
import info.openrocket.core.preferences.ApplicationPreferences;
import info.openrocket.core.rocketcomponent.AxialStage;
import info.openrocket.core.rocketcomponent.BodyTube;
import info.openrocket.core.rocketcomponent.FreeformFinSet;
import info.openrocket.core.rocketcomponent.InnerTube;
import info.openrocket.core.rocketcomponent.NoseCone;
import info.openrocket.core.rocketcomponent.Parachute;
import info.openrocket.core.rocketcomponent.Rocket;
import info.openrocket.core.rocketcomponent.RocketComponent;
import info.openrocket.core.rocketcomponent.TrapezoidFinSet;
import info.openrocket.core.rocketcomponent.position.AxialMethod;
import info.openrocket.core.startup.Application;
import info.openrocket.core.util.Pair;
import info.openrocket.swing.gui.main.ComponentInserter.PartType;
import info.openrocket.swing.util.BaseTestCase;

/**
 * Tests where new parts go, why some parts do not fit, and which alternative is offered instead.
 */
class ComponentInserterTest extends BaseTestCase {

	private Rocket rocket;
	private AxialStage stage;
	private NoseCone nose;
	private BodyTube upper;
	private BodyTube lower;
	private InnerTube motorMount;
	private TrapezoidFinSet fins;
	private OpenRocketDocument document;

	private static PartType part(Class<? extends RocketComponent> type) {
		return ComponentInserter.getPart(type);
	}

	@BeforeEach
	void createRocket() {
		rocket = new Rocket();
		stage = new AxialStage();
		rocket.addChild(stage);
		nose = new NoseCone();
		stage.addChild(nose);
		upper = new BodyTube();
		stage.addChild(upper);
		lower = new BodyTube();
		stage.addChild(lower);
		motorMount = new InnerTube();
		lower.addChild(motorMount);
		fins = new TrapezoidFinSet();
		lower.addChild(fins);
		document = OpenRocketDocumentFactory.createDocumentFromRocket(rocket);
	}

	@Test
	void everyAddButtonHasAPartType() {
		assertEquals(21, ComponentInserter.PARTS.size());
		for (PartType p : ComponentInserter.PARTS) {
			assertSame(p, ComponentInserter.getPart(p.getComponentClass()));
		}
	}

	@Test
	void addableFollowsTheAddButtons() {
		// Only freeform fins go on a nose cone
		assertFalse(ComponentInserter.isAddable(part(TrapezoidFinSet.class), nose));
		assertTrue(ComponentInserter.isAddable(part(FreeformFinSet.class), nose));
		// Body parts go next to a body component, but not into the rocket itself
		assertTrue(ComponentInserter.isAddable(part(NoseCone.class), lower));
		assertFalse(ComponentInserter.isAddable(part(BodyTube.class), rocket));
		assertTrue(ComponentInserter.isAddable(part(BodyTube.class), stage));
		// A stage can always be added
		assertTrue(ComponentInserter.isAddable(part(AxialStage.class), fins));
		assertTrue(ComponentInserter.isAddable(part(AxialStage.class), null));
		// Nothing goes inside a fin set
		assertFalse(ComponentInserter.isAddable(part(Parachute.class), fins));
	}

	@Test
	void bodyPartAfterTheLastBodyComponentGoesAtTheEndOfTheStage() {
		Pair<RocketComponent, Integer> position = ComponentInserter.getAdditionPosition(document,
				part(BodyTube.class), lower);
		assertSame(stage, position.getU());
		assertNull(position.getV());
	}

	@Test
	void bodyPartFollowsTheInsertPositionPreference() {
		ApplicationPreferences preferences = Application.getPreferences();
		try {
			preferences.putInt(ApplicationPreferences.BODY_COMPONENT_INSERT_POSITION_KEY, 1);
			Pair<RocketComponent, Integer> position = ComponentInserter.getAdditionPosition(document,
					part(BodyTube.class), upper);
			assertSame(stage, position.getU());
			assertEquals(stage.getChildPosition(upper) + 1, position.getV());
		} finally {
			preferences.putInt(ApplicationPreferences.BODY_COMPONENT_INSERT_POSITION_KEY, 0);
		}
	}

	@Test
	void addComponentIsOneUndoStep() {
		UUID lowerId = lower.getID();
		RocketComponent added = ComponentInserter.addComponent(document, FreeformFinSet.class, lower, null);

		assertTrue(added instanceof FreeformFinSet);
		assertSame(lower, added.getParent());
		assertEquals(3, lower.getChildCount());

		document.undo();
		assertEquals(2, document.getRocket().findComponent(lowerId).getChildCount());
	}

	@Test
	void drawingDropPlacesTheFrontAtTheChosenStationInOneUndoStep() {
		double station = lower.getAxialOffset(AxialMethod.ABSOLUTE)
				+ lower.getLength() / 2;
		var target = PartDrop.targetAt(part(TrapezoidFinSet.class), station, new RocketComponent[] { lower });
		var added = target.insert(document);
		assertSame(lower, added.getParent());
		assertEquals(station, added.getAxialOffset(AxialMethod.ABSOLUTE),
				1.0e-9);
		UUID id = added.getID();
		UUID parentId = lower.getID();
		document.undo();
		assertEquals(2, rocket.findComponent(parentId).getChildCount());
		document.redo();
		assertEquals(station, rocket.findComponent(id).getAxialOffset(
				AxialMethod.ABSOLUTE), 1.0e-9);
	}

	@Test
	void inlineDrawingDropUsesTheNearestJointAndInvalidDropsHaveNoTarget() {
		double start = upper.getAxialOffset(AxialMethod.ABSOLUTE);
		var hits = new RocketComponent[] { upper };
		assertEquals(stage.getChildPosition(upper), PartDrop.targetAt(part(BodyTube.class), start, hits).index());
		assertEquals(stage.getChildPosition(upper) + 1,
				PartDrop.targetAt(part(BodyTube.class), start + upper.getLength(), hits).index());
		assertNull(PartDrop.targetAt(part(TrapezoidFinSet.class), 0, new RocketComponent[] { nose }));
		assertNull(PartDrop.targetAt(part(BodyTube.class), 0, new RocketComponent[0]));
	}

	@Test
	void finsOnANoseConeSuggestFreeformFinsThere() {
		assertEquals("CommandBar.why.TransitionFins",
				InsertionAdvice.getReasonKey(part(TrapezoidFinSet.class), nose));
		InsertionAdvice.Alternative alternative = InsertionAdvice.findAlternative(part(TrapezoidFinSet.class), nose);
		assertSame(part(FreeformFinSet.class), alternative.part());
		assertSame(nose, alternative.target());
	}

	@Test
	void finsInAMotorMountSuggestTheTubeAroundIt() {
		assertEquals("CommandBar.why.Internal",
				InsertionAdvice.getReasonKey(part(TrapezoidFinSet.class), motorMount));
		InsertionAdvice.Alternative alternative = InsertionAdvice.findAlternative(part(TrapezoidFinSet.class),
				motorMount);
		assertSame(part(TrapezoidFinSet.class), alternative.part());
		assertSame(lower, alternative.target());
		assertEquals("CommandBar.alt.Into", alternative.labelKey());
	}

	@Test
	void partsInALeafSuggestItsParent() {
		assertEquals("CommandBar.why.Holdsnothing", InsertionAdvice.getReasonKey(part(Parachute.class), fins));
		assertSame(lower, InsertionAdvice.findAlternative(part(Parachute.class), fins).target());

		// Body parts go next to the body component around the selection
		InsertionAdvice.Alternative alternative = InsertionAdvice.findAlternative(part(BodyTube.class), fins);
		assertSame(lower, alternative.target());
		assertEquals("CommandBar.alt.NextTo", alternative.labelKey());
	}

	@Test
	void partsInTheRocketOrAStageSuggestTheLastTubeThatTakesThem() {
		assertEquals("CommandBar.why.Rocket", InsertionAdvice.getReasonKey(part(TrapezoidFinSet.class), rocket));
		assertSame(lower, InsertionAdvice.findAlternative(part(TrapezoidFinSet.class), rocket).target());
		assertEquals("CommandBar.why.Assembly", InsertionAdvice.getReasonKey(part(Parachute.class), stage));
		assertSame(lower, InsertionAdvice.findAlternative(part(Parachute.class), stage).target());
		// A body tube with the rocket selected goes into its last stage
		assertSame(stage, InsertionAdvice.findAlternative(part(BodyTube.class), rocket).target());
	}

	@Test
	void addablePartsHaveNoAlternative() {
		assertNull(InsertionAdvice.findAlternative(part(TrapezoidFinSet.class), lower));
	}
}
