package info.openrocket.swing.gui.dialogs.preferences;

import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JSpinner;

import info.openrocket.core.l10n.Translator;
import info.openrocket.core.startup.Application;
import info.openrocket.core.unit.UnitGroup;
import info.openrocket.swing.gui.SpinnerEditor;
import info.openrocket.swing.gui.adaptors.DoubleModel;
import info.openrocket.swing.gui.components.StyledLabel;
import info.openrocket.swing.gui.components.UnitSelector;
import info.openrocket.swing.gui.util.SwingPreferences;
import net.miginfocom.swing.MigLayout;

/** Editor for the limits that the flight results strip checks each flight against. */
class FlightLimitsPanel extends JPanel {
	private static final long serialVersionUID = 1L;
	private static final Translator trans = Application.getTranslator();

	FlightLimitsPanel(SwingPreferences preferences) {
		super(new MigLayout("fillx, ins 0", "[][65lp::][30lp::][grow]"));
		add(new StyledLabel(trans.get("pref.dlg.FlightLimits"), 2, StyledLabel.Style.BOLD), "spanx, wrap");
		add(new StyledLabel(trans.get("pref.dlg.FlightLimits.desc"), -1, StyledLabel.Style.ITALIC),
				"spanx, growx, wmin 0, wrap para");
		addLimit(preferences, "FlightLimitMinRailExit", "pref.dlg.FlightLimits.MinRailExit", UnitGroup.UNITS_VELOCITY);
		addLimit(preferences, "FlightLimitMinStability", "pref.dlg.FlightLimits.MinStability",
				UnitGroup.UNITS_STABILITY_CALIBERS);
		addLimit(preferences, "FlightLimitMaxStability", "pref.dlg.FlightLimits.MaxStability",
				UnitGroup.UNITS_STABILITY_CALIBERS);
		addLimit(preferences, "FlightLimitMaxLandingSpeed", "pref.dlg.FlightLimits.MaxLandingSpeed",
				UnitGroup.UNITS_VELOCITY);
		addLimit(preferences, "FlightLimitCeiling", "pref.dlg.FlightLimits.Ceiling", UnitGroup.UNITS_DISTANCE);
	}

	private void addLimit(SwingPreferences preferences, String property, String label, UnitGroup units) {
		DoubleModel model = new DoubleModel(preferences, property, units, 0);
		JSpinner spinner = new JSpinner(model.getSpinnerModel());
		spinner.setEditor(new SpinnerEditor(spinner));
		JLabel title = new JLabel(trans.get(label));
		title.setLabelFor(spinner);
		add(title);
		add(spinner, "growx");
		add(new UnitSelector(model), "growx, wrap");
	}
}
