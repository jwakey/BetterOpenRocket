package info.openrocket.swing.gui.configdialog;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import java.awt.Component;
import java.awt.Container;
import java.awt.GraphicsEnvironment;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JFrame;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JTabbedPane;
import javax.swing.SwingUtilities;
import javax.swing.tree.DefaultTreeSelectionModel;
import javax.swing.tree.TreePath;
import javax.swing.tree.TreeSelectionModel;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.google.inject.AbstractModule;
import com.google.inject.Guice;
import com.google.inject.util.Modules;

import info.openrocket.core.database.ComponentPresetDao;
import info.openrocket.core.database.ComponentPresetDatabase;
import info.openrocket.core.document.OpenRocketDocument;
import info.openrocket.core.document.OpenRocketDocumentFactory;
import info.openrocket.core.rocketcomponent.AxialStage;
import info.openrocket.core.rocketcomponent.BodyTube;
import info.openrocket.core.rocketcomponent.EllipticalFinSet;
import info.openrocket.core.rocketcomponent.FinSet;
import info.openrocket.core.rocketcomponent.NoseCone;
import info.openrocket.core.rocketcomponent.ParallelStage;
import info.openrocket.core.rocketcomponent.PodSet;
import info.openrocket.core.rocketcomponent.RailButton;
import info.openrocket.core.rocketcomponent.Rocket;
import info.openrocket.core.rocketcomponent.RocketComponent;
import info.openrocket.core.rocketcomponent.Streamer;
import info.openrocket.core.rocketcomponent.TrapezoidFinSet;
import info.openrocket.core.rocketcomponent.TubeFinSet;
import info.openrocket.core.rocketcomponent.position.AxialMethod;
import info.openrocket.core.l10n.DebugTranslator;
import info.openrocket.core.l10n.Translator;
import info.openrocket.core.plugin.PluginModule;
import info.openrocket.core.startup.Application;
import info.openrocket.core.unit.UnitGroup;
import info.openrocket.core.util.TestRockets;
import info.openrocket.swing.ServicesForTesting;
import info.openrocket.swing.gui.components.CollapsiblePanel;
import info.openrocket.swing.gui.components.StyledLabel;
import info.openrocket.swing.gui.main.componenttree.ComponentTreeModel;
import info.openrocket.swing.gui.watcher.WatchService;
import info.openrocket.swing.gui.watcher.WatchServiceImpl;
import info.openrocket.swing.util.BaseTestCase;

/**
 * Tests the docked component inspector: which panel it shows, undo per field, and multi-component edits.
 * The inspector runs on the event dispatch thread, so each test drives it there.
 */
class ComponentInspectorPanelTest extends BaseTestCase {

	private final List<ComponentInspectorPanel> inspectors = new ArrayList<>();
	private final List<JFrame> frames = new ArrayList<>();

	@BeforeAll
	static void bindEmptyPartsLibrary() {
		// The panels list parts library presets and can watch decal files, so they need these services
		Application.setInjector(Guice.createInjector(Modules.override(new ServicesForTesting()).with(new AbstractModule() {
			@Override
			protected void configure() {
				bind(Translator.class).toInstance(new DebugTranslator(null));
				bind(ComponentPresetDao.class).toInstance(new ComponentPresetDatabase());
				bind(WatchService.class).to(WatchServiceImpl.class);
			}
		}), new PluginModule()));
	}

	@BeforeEach
	void requireDisplay() {
		// The configuration panels are Swing components that need a display
		assumeFalse(GraphicsEnvironment.isHeadless());
	}

	@AfterEach
	void disposeInspectors() throws Exception {
		onEdt(() -> {
			inspectors.forEach(ComponentInspectorPanel::dispose);
			frames.forEach(JFrame::dispose);
		});
	}

	@Test
	void showsTheDedicatedPanelForEveryComponentType() throws Exception {
		List<Rocket> rockets = List.of(TestRockets.makeEstesAlphaIII(), TestRockets.makeFalcon9Heavy(),
				TestRockets.makeBigBlue(), TestRockets.makeIsoHaisu(), TestRockets.makeClusterPods(),
				makeRocketWithRemainingTypes());

		for (Rocket rocket : rockets) {
			OpenRocketDocument document = documentFor(rocket);
			TreeSelectionModel selection = new DefaultTreeSelectionModel();
			ComponentInspectorPanel inspector = createInspector(document, selection);

			Iterator<RocketComponent> iterator = rocket.iterator(true);
			while (iterator.hasNext()) {
				RocketComponent c = iterator.next();
				onEdt(() -> selection.setSelectionPath(ComponentTreeModel.makeTreePath(c)));
				flushEdt();
				onEdt(() -> {
					RocketComponentConfig configurator = inspector.getConfigurator();
					assertNotNull(configurator, c.getComponentName());
					assertSame(c, inspector.getComponent());
					assertNotSame(RocketComponentConfig.class, configurator.getClass(),
							"No dedicated panel for " + c.getClass().getSimpleName());
					assertTrue(configurator.isDocked());
					assertFalse(configurator.okButton.isVisible(), "OK button shown when docked");
					assertFalse(configurator.cancelButton.isVisible(), "Cancel button shown when docked");
				});
			}
		}
	}

	@Test
	void wrappingTextKeepsTheInspectorWidthAfterALiveEdit() throws Exception {
		Rocket rocket = TestRockets.makeEstesAlphaIII();
		TrapezoidFinSet fins = first(rocket, TrapezoidFinSet.class);
		OpenRocketDocument document = documentFor(rocket);
		TreeSelectionModel selection = new DefaultTreeSelectionModel();
		ComponentInspectorPanel inspector = createInspector(document, selection);
		onEdt(() -> {
			JFrame frame = new JFrame();
			frames.add(frame);
			frame.add(inspector);
			frame.setSize(720, 768);
			frame.setVisible(true);
			selection.setSelectionPath(ComponentTreeModel.makeTreePath(fins));
		});
		flushEdt();
		JScrollPane scroll = (JScrollPane) inspector.getComponent(0);
		int[] initial = new int[1];
		onEdt(() -> {
			initial[0] = scroll.getViewport().getView().getPreferredSize().width;
			fins.setComment("A long comment that should wrap within the inspector. ".repeat(50));
			fins.setHeight(fins.getHeight() + 0.01);
		});
		flushEdt();
		onEdt(() -> assertTrue(scroll.getViewport().getView().getPreferredSize().width
				<= Math.max(initial[0], scroll.getViewport().getWidth()),
				"Wrapping text expanded the inspector after a live edit"));
	}

	@Test
	void showsNothingWithoutSelection() throws Exception {
		OpenRocketDocument document = documentFor(TestRockets.makeEstesAlphaIII());
		ComponentInspectorPanel inspector = createInspector(document, new DefaultTreeSelectionModel());
		flushEdt();
		onEdt(() -> {
			assertNull(inspector.getConfigurator());
			assertNull(inspector.getComponent());
		});
	}

	@Test
	void eachFieldVisitIsOneUndoStepAndUndoKeepsTheComponentShown() throws Exception {
		Rocket rocket = TestRockets.makeEstesAlphaIII();
		OpenRocketDocument document = documentFor(rocket);
		BodyTube tube = first(rocket, BodyTube.class);
		double length = tube.getLength();
		double radius = tube.getOuterRadius();

		TreeSelectionModel selection = new DefaultTreeSelectionModel();
		ComponentInspectorPanel inspector = createInspector(document, selection);
		onEdt(() -> selection.setSelectionPath(ComponentTreeModel.makeTreePath(tube)));
		flushEdt();

		// Edit two fields, as if the user moved from the length field to the radius field
		onEdt(() -> {
			inspector.markUndoBoundary();
			tube.setLength(length + 0.1);
			inspector.markUndoBoundary();
			tube.setOuterRadius(radius + 0.01);
		});

		onEdt(document::undo);
		flushEdt();
		onEdt(() -> {
			BodyTube restored = (BodyTube) document.getRocket().findComponent(tube.getID());
			assertEquals(length + 0.1, restored.getLength(), 1e-9, "First undo should keep the length edit");
			assertEquals(radius, restored.getOuterRadius(), 1e-9, "First undo should revert the radius edit");
			assertSame(restored, inspector.getComponent(), "Inspector should show the restored component");
		});

		onEdt(document::undo);
		flushEdt();
		onEdt(() -> {
			BodyTube restored = (BodyTube) document.getRocket().findComponent(tube.getID());
			assertEquals(length, restored.getLength(), 1e-9, "Second undo should revert the length edit");
			assertSame(restored, inspector.getComponent());
		});
	}

	@Test
	void sameTypeSelectionIsEditedTogetherOnlyWhileWorkingInTheInspector() throws Exception {
		Rocket rocket = makeRocketWithTwoBodyTubes();
		OpenRocketDocument document = documentFor(rocket);
		List<BodyTube> tubes = all(rocket, BodyTube.class);
		BodyTube first = tubes.get(0);
		BodyTube second = tubes.get(1);

		TreeSelectionModel selection = new DefaultTreeSelectionModel();
		ComponentInspectorPanel inspector = createInspector(document, selection);
		JButton outside = new JButton();
		JFrame frame = new JFrame();
		frames.add(frame);
		onEdt(() -> {
			JPanel content = new JPanel();
			content.add(outside);
			content.add(inspector);
			frame.setContentPane(content);
			selection.setSelectionPaths(new TreePath[] {
					ComponentTreeModel.makeTreePath(first), ComponentTreeModel.makeTreePath(second) });
		});
		flushEdt();

		onEdt(() -> {
			assertEquals(BodyTubeConfig.class, inspector.getConfigurator().getClass());
			assertSame(first, inspector.getComponent());
			assertFalse(inspector.isConfigListenersAttached(), "Not working in the inspector yet");

			// Working in the inspector edits both tubes
			press(inspector.getConfigurator());
			assertTrue(inspector.isConfigListenersAttached());
			first.setLength(0.5);
			assertEquals(0.5, second.getLength(), 1e-9);

			// An action started elsewhere in the window must not be repeated on the other tube
			press(outside);
			assertFalse(inspector.isConfigListenersAttached());
			first.setLength(0.4);
			assertEquals(0.5, second.getLength(), 1e-9);
		});
	}

	@Test
	void mixedLengthsCommitTogetherAndUndoSeparately() throws Exception {
		Rocket rocket = makeRocketWithTwoBodyTubes();
		List<BodyTube> tubes = all(rocket, BodyTube.class);
		tubes.get(0).setLength(0.1);
		tubes.get(1).setLength(0.2);
		OpenRocketDocument document = documentFor(rocket);
		TreeSelectionModel selection = new DefaultTreeSelectionModel();
		ComponentInspectorPanel inspector = createInspector(document, selection);
		onEdt(() -> selection.setSelectionPaths(tubes.stream().map(ComponentTreeModel::makeTreePath)
				.toArray(TreePath[]::new)));
		flushEdt();
		onEdt(() -> {
			JSpinner length = (JSpinner) inspector.getConfigurator().focusElement;
			var field = ((JSpinner.DefaultEditor) length.getEditor()).getTextField();
			assertTrue(field.getText().contains("Mixed"));
			press(length);
			inspector.markUndoBoundary();
			field.setText("invalid");
			field.commitEdit();
			assertEquals(0.2, tubes.get(1).getLength());
			field.setText("30");
			field.commitEdit();
			assertEquals(UnitGroup.UNITS_LENGTH.getDefaultUnit().fromUnit(30), tubes.get(0).getLength(), 1e-9);
			assertEquals(tubes.get(0).getLength(), tubes.get(1).getLength());
			assertFalse(field.getText().contains("Mixed"));
			document.undo();
		});
		flushEdt();
		onEdt(() -> {
			List<BodyTube> restored = all(document.getRocket(), BodyTube.class);
			assertEquals(0.1, restored.get(0).getLength());
			assertEquals(0.2, restored.get(1).getLength());
			assertTrue(((JSpinner) inspector.getConfigurator().focusElement).getValue().toString().contains("Mixed"));
		});
		onEdt(document::redo);
		flushEdt();
		onEdt(() -> {
			for (BodyTube tube : all(document.getRocket(), BodyTube.class)) {
				assertEquals(UnitGroup.UNITS_LENGTH.getDefaultUnit().fromUnit(30), tube.getLength(), 1e-9);
			}
		});
	}

	@Test
	void differentFinShapesCanShareTheFirstFinsCrossSection() throws Exception {
		Rocket rocket = TestRockets.makeEstesAlphaIII();
		FinSet firstFin = first(rocket, FinSet.class);
		FinSet secondFin = new EllipticalFinSet();
		firstFin.getParent().addChild(secondFin);
		firstFin.setCrossSection(FinSet.CrossSection.SQUARE);
		secondFin.setCrossSection(FinSet.CrossSection.ROUNDED);
		TreeSelectionModel selection = new DefaultTreeSelectionModel();
		OpenRocketDocument document = documentFor(rocket);
		ComponentInspectorPanel inspector = createInspector(document, selection);
		onEdt(() -> selection.setSelectionPaths(new TreePath[] {
				ComponentTreeModel.makeTreePath(firstFin), ComponentTreeModel.makeTreePath(secondFin) }));
		flushEdt();
		onEdt(() -> {
			assertEquals(SharedFinSetConfig.class, inspector.getConfigurator().getClass());
			JComboBox<?> section = descendants(inspector.getConfigurator(), JComboBox.class).stream()
					.filter(box -> box.getItemAt(0) instanceof FinSet.CrossSection).findFirst().orElseThrow();
			assertNull(section.getSelectedItem());
			press(section);
			inspector.markUndoBoundary();
			section.setSelectedItem(FinSet.CrossSection.SQUARE);
			assertEquals(FinSet.CrossSection.SQUARE, secondFin.getCrossSection());
			assertEquals(FinSet.CrossSection.SQUARE, section.getSelectedItem());
			assertTrue(document.isUndoAvailable());
			document.undo();
			FinSet restored = (FinSet) document.getRocket().findComponent(secondFin.getID());
			assertEquals(FinSet.CrossSection.ROUNDED, restored.getCrossSection());
		});
	}

	@Test
	void mixedTypeSelectionShowsTheCommonPanel() throws Exception {
		Rocket rocket = TestRockets.makeEstesAlphaIII();
		OpenRocketDocument document = documentFor(rocket);
		TreeSelectionModel selection = new DefaultTreeSelectionModel();
		ComponentInspectorPanel inspector = createInspector(document, selection);
		onEdt(() -> selection.setSelectionPaths(new TreePath[] {
				ComponentTreeModel.makeTreePath(first(rocket, NoseCone.class)),
				ComponentTreeModel.makeTreePath(first(rocket, BodyTube.class)) }));
		flushEdt();

		onEdt(() -> assertEquals(RocketComponentConfig.class, inspector.getConfigurator().getClass()));
	}

	@Test
	void tabsAreShownAsSectionsWithPlacementAfterTheFirst() throws Exception {
		Rocket rocket = TestRockets.makeEstesAlphaIII();
		ComponentInspectorPanel inspector = inspect(rocket, first(rocket, FinSet.class));
		onEdt(() -> {
			RocketComponentConfig configurator = inspector.getConfigurator();
			assertTrue(configurator.isShowingSections());
			assertNull(configurator.getSelectedTabName());

			List<CollapsiblePanel> sections = descendants(configurator, CollapsiblePanel.class);
			assertTrue(sections.size() > 3, "Expected a section per tab plus placement, got " + sections.size());
			assertTrue(descendants(sections.get(0), PlacementPanel.class).isEmpty(),
					"Placement should leave the first section");
			assertEquals(1, descendants(sections.get(1), PlacementPanel.class).size(),
					"Placement should be the second section");
			assertTrue(descendants(configurator, JTabbedPane.class).stream().allMatch(t -> t.getTabCount() == 0),
					"No tabs should be left");
		});
	}

	@Test
	void parallelStageHasAPlacementSectionAfterSeparation() throws Exception {
		Rocket rocket = TestRockets.makeFalcon9Heavy();
		ComponentInspectorPanel inspector = inspect(rocket, first(rocket, ParallelStage.class));
		onEdt(() -> {
			List<CollapsiblePanel> sections = descendants(inspector.getConfigurator(), CollapsiblePanel.class);
			PlacementPanel placement = descendants(sections.get(1), PlacementPanel.class).get(0);
			assertNotNull(placement.getSentence());
		});
	}

	@Test
	void sectionExpandedStateIsRemembered() throws Exception {
		Rocket rocket = makeRocketWithTwoBodyTubes();
		List<BodyTube> tubes = all(rocket, BodyTube.class);
		OpenRocketDocument document = documentFor(rocket);
		TreeSelectionModel selection = new DefaultTreeSelectionModel();
		ComponentInspectorPanel inspector = createInspector(document, selection);

		onEdt(() -> selection.setSelectionPath(ComponentTreeModel.makeTreePath(tubes.get(0))));
		flushEdt();
		onEdt(() -> {
			CollapsiblePanel last = lastSection(inspector);
			assertTrue(last.isExpanded());
			last.getHeaderButton().doClick();
			assertFalse(last.isExpanded());
		});

		onEdt(() -> selection.setSelectionPath(ComponentTreeModel.makeTreePath(tubes.get(1))));
		flushEdt();
		onEdt(() -> {
			assertSame(tubes.get(1), inspector.getComponent());
			CollapsiblePanel last = lastSection(inspector);
			assertFalse(last.isExpanded(), "Collapsed section should stay collapsed for the next component");
			last.getHeaderButton().doClick();
			assertTrue(last.isExpanded());
		});
	}

	@Test
	void placementSentenceFollowsTheComponent() throws Exception {
		Rocket rocket = TestRockets.makeEstesAlphaIII();
		FinSet fins = first(rocket, FinSet.class);
		ComponentInspectorPanel inspector = inspect(rocket, fins);
		onEdt(() -> {
			PlacementPanel placement = descendants(inspector.getConfigurator(), PlacementPanel.class).get(0);
			assertEquals(2, descendants(placement, JSpinner.class).size(),
					"Fin rotation should stay beside the offset");

			JComboBox<?> reference = descendants(placement, JComboBox.class).get(0);
			reference.setSelectedItem(AxialMethod.TOP);
			fins.setAxialOffset(0);
			assertEquals("PlacementPanel.sentence.LinesUp", placement.getSentenceKey());
			fins.setAxialOffset(0.01);
			assertEquals("PlacementPanel.sentence.Aft", placement.getSentenceKey());
			fins.setAxialOffset(-0.01);
			assertEquals("PlacementPanel.sentence.Forward", placement.getSentenceKey());
			reference.setSelectedItem(AxialMethod.ABSOLUTE);
			assertEquals("PlacementPanel.sentence.Absolute", placement.getSentenceKey());

			assertNotNull(placement.getSentence());
			assertFalse(placement.getStation().isBlank());
		});
	}

	@Test
	void computedMassAndCGAreShownBesideTheOverrides() throws Exception {
		Rocket rocket = TestRockets.makeEstesAlphaIII();
		ComponentInspectorPanel inspector = inspect(rocket, first(rocket, BodyTube.class));
		onEdt(() -> {
			long computed = descendants(inspector.getConfigurator(), StyledLabel.class).stream()
					.filter(l -> l.getText() != null && l.getText().contains("Computed")).count();
			assertEquals(2, computed, "Expected computed mass and CG labels");
		});
	}

	private ComponentInspectorPanel inspect(Rocket rocket, RocketComponent component) throws Exception {
		TreeSelectionModel selection = new DefaultTreeSelectionModel();
		ComponentInspectorPanel inspector = createInspector(documentFor(rocket), selection);
		onEdt(() -> selection.setSelectionPath(ComponentTreeModel.makeTreePath(component)));
		flushEdt();
		return inspector;
	}

	private static CollapsiblePanel lastSection(ComponentInspectorPanel inspector) {
		List<CollapsiblePanel> sections = descendants(inspector.getConfigurator(), CollapsiblePanel.class);
		return sections.get(sections.size() - 1);
	}

	private static <T extends Component> List<T> descendants(Component root, Class<T> type) {
		List<T> result = new ArrayList<>();
		if (type.isInstance(root)) {
			result.add(type.cast(root));
		}
		if (root instanceof Container container) {
			for (Component child : container.getComponents()) {
				result.addAll(descendants(child, type));
			}
		}
		return result;
	}

	private ComponentInspectorPanel createInspector(OpenRocketDocument document, TreeSelectionModel selection)
			throws Exception {
		ComponentInspectorPanel[] result = new ComponentInspectorPanel[1];
		onEdt(() -> result[0] = new ComponentInspectorPanel(document, selection));
		inspectors.add(result[0]);
		return result[0];
	}

	private static OpenRocketDocument documentFor(Rocket rocket) {
		OpenRocketDocument document = OpenRocketDocumentFactory.createDocumentFromRocket(rocket);
		document.clearUndo();
		return document;
	}

	/** A rocket with the component types that the test rockets lack */
	private static Rocket makeRocketWithRemainingTypes() {
		Rocket rocket = TestRockets.makeEstesAlphaIII();
		BodyTube tube = first(rocket, BodyTube.class);
		tube.addChild(new TubeFinSet());
		tube.addChild(new EllipticalFinSet());
		tube.addChild(new RailButton());
		tube.addChild(new PodSet());
		tube.addChild(new Streamer());
		return rocket;
	}

	private static Rocket makeRocketWithTwoBodyTubes() {
		Rocket rocket = new Rocket();
		AxialStage stage = new AxialStage();
		rocket.addChild(stage);
		stage.addChild(new NoseCone());
		stage.addChild(new BodyTube());
		stage.addChild(new BodyTube());
		return rocket;
	}

	private static <T extends RocketComponent> T first(Rocket rocket, Class<T> type) {
		return all(rocket, type).get(0);
	}

	private static <T extends RocketComponent> List<T> all(Rocket rocket, Class<T> type) {
		List<T> result = new ArrayList<>();
		Iterator<RocketComponent> iterator = rocket.iterator(false);
		while (iterator.hasNext()) {
			RocketComponent c = iterator.next();
			if (type.isInstance(c)) {
				result.add(type.cast(c));
			}
		}
		return result;
	}

	private static void press(Component c) {
		c.dispatchEvent(new MouseEvent(c, MouseEvent.MOUSE_PRESSED, System.currentTimeMillis(), 0, 1, 1, 1, false,
				MouseEvent.BUTTON1));
	}

	private interface EdtTask {
		void run() throws Exception;
	}

	private static void onEdt(EdtTask task) throws Exception {
		Exception[] failure = new Exception[1];
		Error[] error = new Error[1];
		SwingUtilities.invokeAndWait(() -> {
			try {
				task.run();
			} catch (Exception e) {
				failure[0] = e;
			} catch (Error e) {
				error[0] = e;
			}
		});
		if (failure[0] != null) {
			throw failure[0];
		}
		if (error[0] != null) {
			throw error[0];
		}
	}

	/** Let the rebuilds and undo steps that the inspector scheduled on the event queue run */
	private static void flushEdt() throws Exception {
		onEdt(() -> { });
		onEdt(() -> { });
	}
}
