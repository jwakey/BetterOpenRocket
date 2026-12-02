package info.openrocket.swing.gui.configdialog;

import javax.swing.JPanel;

import info.openrocket.core.l10n.Translator;
import info.openrocket.core.rocketcomponent.RocketComponent;
import info.openrocket.core.startup.Application;
import info.openrocket.core.unit.UnitGroup;
import info.openrocket.swing.gui.components.StyledLabel;
import info.openrocket.swing.gui.scalefigure.ContributionData;
import net.miginfocom.swing.MigLayout;

/**
 * Inspector section that says what the selected part does to the flight: its share of the rocket's mass, normal
 * force and drag, and where its own center of pressure is. The numbers are those of the contribution strip under
 * the drawing, at the same flight conditions.
 */
class PartEffectPanel extends JPanel {
	private static final long serialVersionUID = 1L;
	private static final Translator trans = Application.getTranslator();

	private final StyledLabel mass = new StyledLabel(" ", -1);
	private final StyledLabel cna = new StyledLabel(" ", -1);
	private final StyledLabel cp = new StyledLabel(" ", -1);
	private final StyledLabel drag = new StyledLabel(" ", -1);
	private final StyledLabel conditions = new StyledLabel(" ", -2, StyledLabel.Style.ITALIC);
	private boolean known = false;

	PartEffectPanel() {
		super(new MigLayout("fillx, ins 0, wrap 1, gapy 2", "[grow]"));
		add(mass);
		add(cna);
		add(cp);
		add(drag);
		add(conditions, "gaptop para");
	}

	void update(RocketComponent component, ContributionData data) {
		ContributionData.Part part = data == null ? null : data.find(component);
		known = part != null;
		cna.setVisible(known);
		cp.setVisible(known);
		drag.setVisible(known);
		conditions.setVisible(known);
		if (!known) {
			mass.setText(trans.get("ComponentInspector.effect.None"));
			return;
		}
		mass.setText(String.format(trans.get("ComponentInspector.effect.Mass"),
				UnitGroup.UNITS_MASS.toStringUnit(part.mass()), share(part.mass(), data.getTotalMass())));
		cna.setText(String.format(trans.get("ComponentInspector.effect.CNa"),
				UnitGroup.UNITS_COEFFICIENT.getDefaultUnit().toString(part.cna()),
				share(part.cna(), data.getTotalCna())));
		cp.setText(Double.isNaN(part.cp()) ? trans.get("ComponentInspector.effect.NoCP")
				: String.format(trans.get("ComponentInspector.effect.CP"),
						UnitGroup.UNITS_LENGTH.toStringUnit(part.cp())));
		drag.setText(String.format(trans.get("ComponentInspector.effect.Drag"),
				share(Math.max(0, part.cd()), data.getTotalCd())));
		conditions.setText(String.format(trans.get("ComponentInspector.effect.Conditions"),
				UnitGroup.UNITS_COEFFICIENT.getDefaultUnit().toString(data.getMach()),
				UnitGroup.UNITS_ANGLE.toStringUnit(data.getAoa())));
	}

	private static String share(double value, double total) {
		return total != 0 && Double.isFinite(total) ? UnitGroup.UNITS_RELATIVE.toStringUnit(value / total)
				: trans.get("RocketInfo.apogeeValue");
	}

	/** Returns whether the panel shows numbers for its part, rather than saying it contributes nothing. */
	boolean isShowingContribution() {
		return known;
	}
}
