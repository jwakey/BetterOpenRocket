package info.openrocket.swing.gui.adaptors;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

import info.openrocket.core.rocketcomponent.ComponentChangeEvent;
import info.openrocket.core.rocketcomponent.Rocket;
import info.openrocket.core.rocketcomponent.RocketComponent;
import info.openrocket.core.util.ModID;
import info.openrocket.core.util.Reflection;

/** Keep the selected peers available while the inspector detaches its edit listeners outside the panel. */
final class SelectionValues {
	private SelectionValues() {
	}

	/** A setter may update the silent peers and return early because the lead value already matched. */
	static void applyMixedEdit(RocketComponent component, Runnable edit, BooleanSupplier stillMixed) {
		if (!(component.getRoot() instanceof Rocket rocket)) {
			edit.run();
			return;
		}
		ModID before = rocket.getModID();
		edit.run();
		if (before == rocket.getModID() && !stillMixed.getAsBoolean()) {
			component.fireComponentChangeEvent(ComponentChangeEvent.BOTH_CHANGE);
		}
	}

	static List<Supplier<Object>> peers(Object source, Method getter) {
		if (!(source instanceof RocketComponent component) || component.getConfigListeners().isEmpty()) {
			return List.of();
		}
		List<Supplier<Object>> values = new ArrayList<>();
		for (RocketComponent peer : component.getConfigListeners()) {
			try {
				Reflection.Method method = new Reflection.Method(peer.getClass().getMethod(getter.getName()));
				values.add(() -> method.invoke(peer));
			} catch (NoSuchMethodException e) {
				return List.of();
			}
		}
		return values;
	}
}
