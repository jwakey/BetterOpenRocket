package info.openrocket.swing.gui.main;

import java.awt.Component;
import java.awt.Window;
import java.lang.reflect.InvocationTargetException;
import java.util.List;

import javax.swing.JCheckBox;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import javax.swing.tree.TreeSelectionModel;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import info.openrocket.core.document.OpenRocketDocument;
import info.openrocket.core.l10n.Translator;
import info.openrocket.core.preferences.ApplicationPreferences;
import info.openrocket.core.rocketcomponent.AxialStage;
import info.openrocket.core.rocketcomponent.BodyComponent;
import info.openrocket.core.rocketcomponent.BodyTube;
import info.openrocket.core.rocketcomponent.Bulkhead;
import info.openrocket.core.rocketcomponent.CenteringRing;
import info.openrocket.core.rocketcomponent.EllipticalFinSet;
import info.openrocket.core.rocketcomponent.EngineBlock;
import info.openrocket.core.rocketcomponent.FreeformFinSet;
import info.openrocket.core.rocketcomponent.InnerTube;
import info.openrocket.core.rocketcomponent.LaunchLug;
import info.openrocket.core.rocketcomponent.MassComponent;
import info.openrocket.core.rocketcomponent.NoseCone;
import info.openrocket.core.rocketcomponent.Parachute;
import info.openrocket.core.rocketcomponent.ParallelStage;
import info.openrocket.core.rocketcomponent.PodSet;
import info.openrocket.core.rocketcomponent.RailButton;
import info.openrocket.core.rocketcomponent.Rocket;
import info.openrocket.core.rocketcomponent.RocketComponent;
import info.openrocket.core.rocketcomponent.ShockCord;
import info.openrocket.core.rocketcomponent.Streamer;
import info.openrocket.core.rocketcomponent.Transition;
import info.openrocket.core.rocketcomponent.TrapezoidFinSet;
import info.openrocket.core.rocketcomponent.TubeCoupler;
import info.openrocket.core.rocketcomponent.TubeFinSet;
import info.openrocket.core.startup.Application;
import info.openrocket.core.util.BugException;
import info.openrocket.core.util.Pair;
import info.openrocket.core.util.Reflection;
import info.openrocket.swing.gui.components.StyledLabel;
import info.openrocket.swing.gui.configdialog.ComponentConfigDialog;
import info.openrocket.swing.gui.main.componenttree.ComponentTreeModel;
import net.miginfocom.swing.MigLayout;

/**
 * Adds new parts to a rocket. The component add buttons, the add list and the command bar all insert through this
 * class, so undo, naming, positioning, selection and the editor that opens behave the same everywhere.
 */
public final class ComponentInserter {
	private static final Logger log = LoggerFactory.getLogger(ComponentInserter.class);
	private static final Translator trans = Application.getTranslator();

	/** How a part type finds its place relative to the selected component. */
	public enum Placement {
		/** Inside the selection, if the selection accepts it. */
		INSIDE,
		/** Inside the selection, or next to a selected body component. */
		BODY,
		/** A stage: after the selected stage, or at the end of the rocket. */
		STAGE
	}

	/** A type of part that can be added, with its labels and placement rule. */
	public static final class PartType {
		private final Class<? extends RocketComponent> componentClass;
		private final String buttonKey;
		private final String nameKey;
		private final Placement placement;

		private PartType(Class<? extends RocketComponent> componentClass, String buttonKey, String nameKey,
						 Placement placement) {
			this.componentClass = componentClass;
			this.buttonKey = buttonKey;
			this.nameKey = nameKey;
			this.placement = placement;
		}

		public Class<? extends RocketComponent> getComponentClass() {
			return componentClass;
		}

		public Placement getPlacement() {
			return placement;
		}

		/** The l10n key of the label on the component add buttons. */
		public String getButtonKey() {
			return buttonKey;
		}

		/** The name of the component type, for example "Trapezoidal fin set". */
		public String getName() {
			return trans.get(nameKey);
		}

		@Override
		public String toString() {
			return componentClass.getSimpleName();
		}
	}

	/** Every part type that can be added, in the order of the component add buttons. */
	public static final List<PartType> PARTS = List.of(
			new PartType(AxialStage.class, "compaddbuttons.AxialStage", "Stage.Stage", Placement.STAGE),
			new PartType(ParallelStage.class, "compaddbuttons.ParallelStage", "BoosterSet.BoosterSet", Placement.INSIDE),
			new PartType(PodSet.class, "compaddbuttons.Pods", "PodSet.PodSet", Placement.INSIDE),
			new PartType(NoseCone.class, "compaddbuttons.Nosecone", "NoseCone.NoseCone", Placement.BODY),
			new PartType(BodyTube.class, "compaddbuttons.Bodytube", "BodyTube.BodyTube", Placement.BODY),
			new PartType(Transition.class, "compaddbuttons.Transition", "Transition.Transition", Placement.BODY),
			new PartType(TrapezoidFinSet.class, "compaddbuttons.Trapezoidal", "TrapezoidFinSet.TrapezoidFinSet",
					Placement.INSIDE),
			new PartType(EllipticalFinSet.class, "compaddbuttons.Elliptical", "EllipticalFinSet.Ellipticalfinset",
					Placement.INSIDE),
			new PartType(FreeformFinSet.class, "compaddbuttons.Freeform", "FreeformFinSet.FreeformFinSet",
					Placement.INSIDE),
			new PartType(TubeFinSet.class, "compaddbuttons.Tubefin", "TubeFinSet.TubeFinSet", Placement.INSIDE),
			new PartType(RailButton.class, "compaddbuttons.RailButton", "RailButton.RailButton", Placement.INSIDE),
			new PartType(LaunchLug.class, "compaddbuttons.Launchlug", "LaunchLug.Launchlug", Placement.INSIDE),
			new PartType(InnerTube.class, "compaddbuttons.Innertube", "InnerTube.InnerTube", Placement.INSIDE),
			new PartType(TubeCoupler.class, "compaddbuttons.Coupler", "TubeCoupler.TubeCoupler", Placement.INSIDE),
			new PartType(CenteringRing.class, "compaddbuttons.Centeringring", "CenteringRing.CenteringRing",
					Placement.INSIDE),
			new PartType(Bulkhead.class, "compaddbuttons.Bulkhead", "Bulkhead.Bulkhead", Placement.INSIDE),
			new PartType(EngineBlock.class, "compaddbuttons.Engineblock", "EngineBlock.EngineBlock", Placement.INSIDE),
			new PartType(Parachute.class, "compaddbuttons.Parachute", "Parachute.Parachute", Placement.INSIDE),
			new PartType(Streamer.class, "compaddbuttons.Streamer", "Streamer.Streamer", Placement.INSIDE),
			new PartType(ShockCord.class, "compaddbuttons.Shockcord", "ShockCord.ShockCord", Placement.INSIDE),
			new PartType(MassComponent.class, "compaddbuttons.MassComponent", "MassComponent.MassComponent",
					Placement.INSIDE));

	private ComponentInserter() {
	}

	/**
	 * Returns the part type that creates components of the given class.
	 */
	public static PartType getPart(Class<? extends RocketComponent> componentClass) {
		for (PartType part : PARTS) {
			if (part.getComponentClass() == componentClass) {
				return part;
			}
		}
		throw new IllegalArgumentException("No part type for " + componentClass);
	}

	/**
	 * Returns whether a component of the given class can go inside the target, as the target's
	 * {@link RocketComponent#isCompatible(Class)} decides.
	 */
	public static boolean fitsInside(Class<? extends RocketComponent> componentClass, RocketComponent target) {
		return target != null && target.isCompatible(componentClass);
	}

	/**
	 * Returns whether the part can be added while the given component is selected.
	 *
	 * @param selected the selected component, or null if nothing is selected
	 */
	public static boolean isAddable(PartType part, RocketComponent selected) {
		return isAddable(part.getComponentClass(), part.getPlacement(), selected);
	}

	/**
	 * Returns whether a component of the given class and placement can be added while the given component is selected.
	 *
	 * @param selected the selected component, or null if nothing is selected
	 */
	public static boolean isAddable(Class<? extends RocketComponent> componentClass, Placement placement,
									RocketComponent selected) {
		return switch (placement) {
			case STAGE -> true;
			case BODY -> fitsInside(componentClass, selected) || selected instanceof BodyComponent;
			case INSIDE -> fitsInside(componentClass, selected);
		};
	}

	/**
	 * Returns where a new part goes when the given component is selected. May ask the user whether to insert it
	 * after the selection or at the end, as the add buttons do.
	 *
	 * @return the parent and the index in it (null index to add at the end), or null if the user cancelled or the
	 * 			part does not fit
	 */
	public static Pair<RocketComponent, Integer> getAdditionPosition(OpenRocketDocument document, PartType part,
																	 RocketComponent selected) {
		return getAdditionPosition(document, part.getComponentClass(), part.getPlacement(), selected);
	}

	/**
	 * Returns where a new component of the given class and placement goes when the given component is selected.
	 * May ask the user whether to insert it after the selection or at the end.
	 *
	 * @return the parent and the index in it (null index to add at the end), or null if the user cancelled or the
	 * 			part does not fit
	 */
	public static Pair<RocketComponent, Integer> getAdditionPosition(OpenRocketDocument document,
																	 Class<? extends RocketComponent> componentClass,
																	 Placement placement, RocketComponent selected) {
		return switch (placement) {
			case STAGE -> getStagePosition(document, selected);
			case BODY -> getBodyPosition(document, componentClass, selected);
			case INSIDE -> new Pair<>(selected, null);
		};
	}

	private static Pair<RocketComponent, Integer> getBodyPosition(OpenRocketDocument document,
																  Class<? extends RocketComponent> componentClass,
																  RocketComponent c) {
		if (fitsInside(componentClass, c)) {
			// Handled automatically
			return new Pair<>(c, null);
		}

		if (c == null || c instanceof Rocket) {
			// Add as last body component of the last stage
			Rocket rocket = document.getRocket();
			return new Pair<>(rocket.getChild(rocket.getStageCount() - 1), null);
		}

		if (!(c instanceof BodyComponent)) {
			return null;
		}
		RocketComponent parent = c.getParent();
		if (parent == null) {
			throw new BugException("Component " + c.getComponentName() + " is the root component, " +
					"componentClass=" + componentClass);
		}

		// Check whether to insert between or at the end.
		// 0 = ask, 1 = in between, 2 = at the end
		int pos = Application.getPreferences().getChoice(ApplicationPreferences.BODY_COMPONENT_INSERT_POSITION_KEY, 2, 0);
		if (pos == 0) {
			if (parent.getChildPosition(c) == parent.getChildCount() - 1) {
				pos = 2; // Selected component is the last component
			} else {
				pos = askPosition("compaddbuttons.lbl.insertcomp", "compaddbuttons.Selectcomppos",
						ApplicationPreferences.BODY_COMPONENT_INSERT_POSITION_KEY);
			}
		}

		return switch (pos) {
			case 0 ->
				// Cancel
					null;
			case 1 ->
				// Insert after current position
					new Pair<>(parent, parent.getChildPosition(c) + 1);
			case 2 ->
				// Insert at the end of the parent
					new Pair<>(parent, null);
			default -> {
				Application.getExceptionHandler().handleErrorCondition("ERROR:  Bad position type: " + pos);
				yield null;
			}
		};
	}

	/**
	 * If a stage or any of its subcomponents is selected and there is already a stage after it, asks whether to
	 * insert the new stage after it or at the end. In any other case the new stage goes at the end of the rocket.
	 */
	private static Pair<RocketComponent, Integer> getStagePosition(OpenRocketDocument document, RocketComponent c) {
		if (c == null || c instanceof Rocket) {
			// Add to the end
			return new Pair<>(document.getRocket(), null);
		}

		RocketComponent parentStage;
		if (c instanceof AxialStage) {
			parentStage = c;
		} else {
			parentStage = c.getStage();
		}
		if (parentStage == null) {
			throw new BugException("Component " + c.getComponentName() + " has no parent stage");
		}

		// Check whether to insert between or at the end.
		// 0 = ask, 1 = in between, 2 = at the end
		int pos = Application.getPreferences().getChoice(ApplicationPreferences.STAGE_INSERT_POSITION_KEY, 2, 0);
		if (pos == 0) {
			if (document.getRocket().getChildPosition(parentStage) == document.getRocket().getChildCount() - 1) {
				pos = 2; // Selected component is the last component
			} else {
				pos = askPosition("compaddbuttons.lbl.insertstage", "compaddbuttons.Selectstagepos",
						ApplicationPreferences.STAGE_INSERT_POSITION_KEY);
			}
		}

		return switch (pos) {
			case 0 ->
				// Cancel
					null;
			case 1 ->
				// Insert after current stage
					new Pair<>(document.getRocket(), document.getRocket().getChildPosition(parentStage) + 1);
			case 2 ->
				// Insert at the end
					new Pair<>(document.getRocket(), null);
			default -> {
				Application.getExceptionHandler().handleErrorCondition("ERROR:  Bad position type: " + pos);
				yield null;
			}
		};
	}

	/**
	 * Asks whether to insert after the selection or at the end.
	 *
	 * @return 0 to cancel, 1 to insert after the selection, 2 to add at the end
	 */
	private static int askPosition(String questionKey, String titleKey, String preferenceKey) {
		//// Insert here
		//// Add to the end
		//// Cancel
		Object[] options = { trans.get("compaddbuttons.askPosition.Inserthere"),
				trans.get("compaddbuttons.askPosition.Addtotheend"),
				trans.get("compaddbuttons.askPosition.Cancel") };

		JPanel panel = new JPanel(new MigLayout());
		//// Do not ask me again
		JCheckBox check = new JCheckBox(trans.get("compaddbuttons.Donotaskmeagain"));
		panel.add(check, "wrap");
		//// You can change the default operation in the preferences.
		panel.add(new StyledLabel(trans.get("compaddbuttons.lbl.Youcanchange"), -2));

		int sel = JOptionPane.showOptionDialog(null, // parent component
				new Object[] { trans.get(questionKey), panel },
				trans.get(titleKey), // title
				JOptionPane.DEFAULT_OPTION, // default selections
				JOptionPane.QUESTION_MESSAGE, // dialog type
				null, // icon
				options, // options
				options[0]); // initial value

		switch (sel) {
			case JOptionPane.CLOSED_OPTION:
			case 2:
				// Cancel
				return 0;
			case 0:
				// Insert
				sel = 1;
				break;
			case 1:
				// Add
				sel = 2;
				break;
			default:
				Application.getExceptionHandler().handleErrorCondition("ERROR:  JOptionPane returned " + sel);
				return 0;
		}

		if (check.isSelected()) {
			// Save the preference
			Application.getPreferences().putInt(preferenceKey, sel);
		}
		return sel;
	}

	/**
	 * Adds the part relative to the given component: finds its position (asking if needed), then inserts it as
	 * {@link #insert(OpenRocketDocument, TreeSelectionModel, Class, Pair, Component)} does.
	 *
	 * @param relativeTo the component the part goes into or next to, usually the selection
	 * @return the new component, or null if nothing was added
	 */
	public static RocketComponent insert(OpenRocketDocument document, TreeSelectionModel selectionModel,
										 PartType part, RocketComponent relativeTo, Component invoker) {
		if (!isAddable(part, relativeTo)) {
			log.info("Cannot add " + part + " to " + relativeTo);
			return null;
		}
		return insert(document, selectionModel, part.getComponentClass(),
				getAdditionPosition(document, part, relativeTo), invoker);
	}

	/**
	 * Creates a component of the given class, adds it at the given position as one undo step, selects it and
	 * opens it for editing.
	 *
	 * @param position the parent and the index in it (null index to add at the end), or null to add nothing
	 * @param invoker the button or window that asked for the part; its window owns the editor if it opens as a dialog
	 * @return the new component, or null if nothing was added
	 */
	public static RocketComponent insert(OpenRocketDocument document, TreeSelectionModel selectionModel,
										 Class<? extends RocketComponent> componentClass,
										 Pair<RocketComponent, Integer> position, Component invoker) {
		log.info("Adding component of type " + componentClass.getSimpleName());
		if (position == null || position.getU() == null) {
			log.info("No position to add component");
			return null;
		}

		RocketComponent component = addComponent(document, componentClass, position.getU(), position.getV());

		selectAndEdit(document, selectionModel, component, invoker);
		return component;
	}

	static void selectAndEdit(OpenRocketDocument document, TreeSelectionModel selectionModel,
							  RocketComponent component, Component invoker) {
		selectionModel.setSelectionPath(ComponentTreeModel.makeTreePath(component));

		Window parentWindow = invoker == null || invoker instanceof Window ? (Window) invoker
				: SwingUtilities.getWindowAncestor(invoker);
		ComponentConfigDialog.showDialog(parentWindow, document, component, false, true);
	}

	/**
	 * Creates a component of the given class and adds it to the parent, after adding an undo position.
	 *
	 * @param index the index in the parent, or null to add it at the end
	 * @return the new component
	 */
	static RocketComponent addComponent(OpenRocketDocument document, Class<? extends RocketComponent> componentClass,
										RocketComponent parent, Integer index) {
		RocketComponent component;
		try {
			component = componentClass.getConstructor().newInstance();
		} catch (NoSuchMethodException e) {
			throw new IllegalArgumentException("Unable to get default constructor for class " + componentClass, e);
		} catch (InstantiationException | IllegalAccessException e) {
			throw new BugException("Could not construct new instance of class " + componentClass, e);
		} catch (InvocationTargetException e) {
			throw Reflection.handleWrappedException(e);
		}

		// Add to document with undo position
		document.addUndoPosition(String.format(trans.get("ComponentInserter.Undo"), component.getComponentName()));

		log.info("Adding component " + component.getComponentName() +
				" to component " + parent.getComponentName() + " position=" + index);

		if (index == null) {
			parent.addChild(component);
		} else {
			parent.addChild(component, index);
		}
		return component;
	}
}
