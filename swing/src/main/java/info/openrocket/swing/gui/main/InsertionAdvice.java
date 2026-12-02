package info.openrocket.swing.gui.main;

import java.util.Iterator;

import info.openrocket.core.l10n.Translator;
import info.openrocket.core.rocketcomponent.AxialStage;
import info.openrocket.core.rocketcomponent.BodyComponent;
import info.openrocket.core.rocketcomponent.ComponentAssembly;
import info.openrocket.core.rocketcomponent.FinSet;
import info.openrocket.core.rocketcomponent.FreeformFinSet;
import info.openrocket.core.rocketcomponent.Rocket;
import info.openrocket.core.rocketcomponent.RocketComponent;
import info.openrocket.core.rocketcomponent.Transition;
import info.openrocket.core.startup.Application;
import info.openrocket.swing.gui.main.ComponentInserter.PartType;
import info.openrocket.swing.gui.main.ComponentInserter.Placement;

/**
 * Explains in plain language why a part cannot go where the user wants it, following the rules of each component's
 * {@link RocketComponent#isCompatible(Class)}, and suggests the nearest place or part that works instead.
 */
public final class InsertionAdvice {
	private static final Translator trans = Application.getTranslator();

	/**
	 * A part and the component it goes into or next to, which together replace a part that does not fit.
	 *
	 * @param part the part to insert
	 * @param target the component to insert it relative to, as {@link ComponentInserter#insert} takes it
	 * @param labelKey the l10n key of the link text; its %s is the target's name
	 */
	public record Alternative(PartType part, RocketComponent target, String labelKey) {
		public String getLabel() {
			return String.format(trans.get(labelKey), target.getName());
		}
	}

	private InsertionAdvice() {
	}

	/**
	 * Returns why the part cannot be added to the target, as a sentence fragment without the part or target name.
	 * Only meaningful when {@link ComponentInserter#isAddable(PartType, RocketComponent)} is false.
	 */
	public static String getReason(PartType part, RocketComponent target) {
		return trans.get(getReasonKey(part, target));
	}

	/**
	 * Returns the l10n key of {@link #getReason(PartType, RocketComponent)}.
	 */
	public static String getReasonKey(PartType part, RocketComponent target) {
		Class<? extends RocketComponent> type = part.getComponentClass();
		if (target == null) {
			return "CommandBar.why.NoSelection";
		}
		if (target instanceof Rocket) {
			return "CommandBar.why.Rocket";
		}
		if (target instanceof ComponentAssembly) {
			return "CommandBar.why.Assembly";
		}
		if (target instanceof Transition) {
			return FinSet.class.isAssignableFrom(type) ? "CommandBar.why.TransitionFins" : "CommandBar.why.Transition";
		}
		if (acceptsNothing(target)) {
			return "CommandBar.why.Holdsnothing";
		}
		if (!(target instanceof BodyComponent)) {
			return "CommandBar.why.Internal";
		}
		return "CommandBar.why.Other";
	}

	/**
	 * Returns the closest working alternative for a part that cannot be added to the selection, or null if there is
	 * none. In order: a freeform fin set where only freeform fins fit, the part next to the nearest body component
	 * for body parts, the nearest enclosing component that accepts the part, and for the rocket, a stage, booster or
	 * pod set, the last body component inside it that accepts the part.
	 */
	public static Alternative findAlternative(PartType part, RocketComponent selected) {
		if (selected == null || ComponentInserter.isAddable(part, selected)) {
			return null;
		}
		Class<? extends RocketComponent> type = part.getComponentClass();

		// Nose cones and transitions take freeform fins instead of the other fin shapes
		if (FinSet.class.isAssignableFrom(type) && ComponentInserter.fitsInside(FreeformFinSet.class, selected)) {
			return new Alternative(ComponentInserter.getPart(FreeformFinSet.class), selected,
					"CommandBar.alt.Freeform");
		}

		// Body parts go next to the nearest enclosing body component
		if (part.getPlacement() == Placement.BODY) {
			for (RocketComponent c = selected.getParent(); c != null; c = c.getParent()) {
				if (c instanceof BodyComponent) {
					return new Alternative(part, c, "CommandBar.alt.NextTo");
				}
			}
		}

		// The nearest enclosing component that accepts the part
		for (RocketComponent c = selected.getParent(); c != null; c = c.getParent()) {
			if (ComponentInserter.fitsInside(type, c)) {
				return new Alternative(part, c, "CommandBar.alt.Into");
			}
		}

		// For assemblies, the last component inside that accepts the part, which for fins is the aft-most tube
		if (selected instanceof ComponentAssembly) {
			RocketComponent last = null;
			Iterator<RocketComponent> iterator = selected.iterator(false);
			while (iterator.hasNext()) {
				RocketComponent c = iterator.next();
				if (isInsideStageOf(c, selected) && ComponentInserter.fitsInside(type, c)) {
					last = c;
				}
			}
			if (last != null) {
				return new Alternative(part, last, "CommandBar.alt.Into");
			}
		}
		return null;
	}

	/**
	 * Whether the component is a direct part of the airframe within the assembly, rather than a part nested inside
	 * another component or a part of a booster or pod.
	 */
	private static boolean isInsideStageOf(RocketComponent c, RocketComponent assembly) {
		RocketComponent parent = c.getParent();
		if (!(parent instanceof ComponentAssembly)) {
			return false;
		}
		return parent == assembly || (assembly instanceof Rocket && parent instanceof AxialStage
				&& parent.getParent() == assembly);
	}

	private static boolean acceptsNothing(RocketComponent target) {
		for (PartType p : ComponentInserter.PARTS) {
			if (ComponentInserter.fitsInside(p.getComponentClass(), target)) {
				return false;
			}
		}
		return true;
	}
}
