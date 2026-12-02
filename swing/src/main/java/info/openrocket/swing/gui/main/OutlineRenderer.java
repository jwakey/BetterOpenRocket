package info.openrocket.swing.gui.main;

import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.util.Map;

import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTree;
import javax.swing.SwingConstants;
import javax.swing.tree.TreeCellRenderer;

import info.openrocket.core.l10n.Translator;
import info.openrocket.core.rocketcomponent.AxialStage;
import info.openrocket.core.rocketcomponent.BodyTube;
import info.openrocket.core.rocketcomponent.Bulkhead;
import info.openrocket.core.rocketcomponent.CenteringRing;
import info.openrocket.core.rocketcomponent.ComponentAssembly;
import info.openrocket.core.rocketcomponent.EngineBlock;
import info.openrocket.core.rocketcomponent.FinSet;
import info.openrocket.core.rocketcomponent.FlightConfiguration;
import info.openrocket.core.rocketcomponent.InnerTube;
import info.openrocket.core.rocketcomponent.LaunchLug;
import info.openrocket.core.rocketcomponent.MassComponent;
import info.openrocket.core.rocketcomponent.NoseCone;
import info.openrocket.core.rocketcomponent.ParallelStage;
import info.openrocket.core.rocketcomponent.Parachute;
import info.openrocket.core.rocketcomponent.PodSet;
import info.openrocket.core.rocketcomponent.RailButton;
import info.openrocket.core.rocketcomponent.Rocket;
import info.openrocket.core.rocketcomponent.RocketComponent;
import info.openrocket.core.rocketcomponent.ShockCord;
import info.openrocket.core.rocketcomponent.Streamer;
import info.openrocket.core.rocketcomponent.Transition;
import info.openrocket.core.rocketcomponent.TubeCoupler;
import info.openrocket.core.rocketcomponent.TubeFinSet;
import info.openrocket.core.startup.Application;
import info.openrocket.core.unit.UnitGroup;
import info.openrocket.core.util.CoordinateIF;
import info.openrocket.swing.gui.main.componenttree.ComponentTreeRenderer;
import info.openrocket.swing.gui.theme.WorkspaceStyle;
import info.openrocket.swing.gui.theme.WorkspaceStyle.Keys;
import info.openrocket.swing.gui.theme.WorkspaceStyle.Weight;

/**
 * Draws a row of the outline: a type badge and the part's name, then its station and mass in fixed columns at the
 * right edge of the tree.
 */
public class OutlineRenderer implements TreeCellRenderer {
	private static final Translator trans = Application.getTranslator();

	/** Width of the station column, in mockup pixels */
	static final int STATION_WIDTH = 58;
	/** Width of the mass column, in mockup pixels */
	static final int MASS_WIDTH = 50;
	/** Horizontal indent per tree level, in mockup pixels */
	static final int INDENT = 14;
	/** Gap between the columns, in mockup pixels */
	static final int GAP = 4;

	private static final Map<Class<? extends RocketComponent>, String> CODES = Map.ofEntries(
			Map.entry(Rocket.class, "RKT"),
			Map.entry(AxialStage.class, "STG"),
			Map.entry(ParallelStage.class, "BST"),
			Map.entry(PodSet.class, "POD"),
			Map.entry(NoseCone.class, "NOS"),
			Map.entry(BodyTube.class, "TUB"),
			Map.entry(Transition.class, "TRN"),
			Map.entry(TubeFinSet.class, "TFN"),
			Map.entry(LaunchLug.class, "LUG"),
			Map.entry(RailButton.class, "RBN"),
			Map.entry(InnerTube.class, "INT"),
			Map.entry(TubeCoupler.class, "CPL"),
			Map.entry(CenteringRing.class, "RNG"),
			Map.entry(Bulkhead.class, "BLK"),
			Map.entry(EngineBlock.class, "ENB"),
			Map.entry(Parachute.class, "REC"),
			Map.entry(Streamer.class, "REC"),
			Map.entry(ShockCord.class, "CRD"),
			Map.entry(MassComponent.class, "MAS"));

	private final ComponentTreeRenderer tooltips = new ComponentTreeRenderer();
	private final JPanel row = new JPanel(new GridBagLayout());
	private final JLabel badge = WorkspaceStyle.badge("", Keys.MUTED);
	private final JLabel name = new JLabel();
	private final JLabel station = new JLabel();
	private final JLabel mass = new JLabel();

	OutlineRenderer() {
		row.setOpaque(false);
		name.setFont(WorkspaceStyle.ui(12.5f));
		station.setFont(WorkspaceStyle.mono(11));
		mass.setFont(WorkspaceStyle.mono(11.5f));
		station.setHorizontalAlignment(SwingConstants.TRAILING);
		mass.setHorizontalAlignment(SwingConstants.TRAILING);

		GridBagConstraints c = new GridBagConstraints();
		c.gridy = 0;
		c.anchor = GridBagConstraints.LINE_START;
		c.gridx = 0;
		row.add(badge, c);
		c.gridx = 1;
		c.weightx = 1;
		c.fill = GridBagConstraints.HORIZONTAL;
		c.insets = new Insets(0, WorkspaceStyle.px(6), 0, WorkspaceStyle.px(GAP));
		row.add(name, c);
		c.gridx = 2;
		c.weightx = 0;
		c.fill = GridBagConstraints.BOTH;
		c.insets = new Insets(0, 0, 0, WorkspaceStyle.px(GAP));
		row.add(station, c);
		c.gridx = 3;
		c.insets = new Insets(0, 0, 0, 0);
		row.add(mass, c);
		// Fixed number columns; the name gives way when the row is narrow
		for (JLabel column : new JLabel[] { station, mass }) {
			int width = WorkspaceStyle.px(column == station ? STATION_WIDTH : MASS_WIDTH);
			Dimension size = new Dimension(width, column.getPreferredSize().height);
			column.setPreferredSize(size);
			column.setMinimumSize(size);
		}
		name.setMinimumSize(new Dimension(WorkspaceStyle.px(20), name.getPreferredSize().height));
	}

	/** Returns the short type code shown in a part's badge. */
	public static String codeOf(RocketComponent component) {
		if (component instanceof FinSet) {
			return "FIN";
		}
		if (component instanceof InnerTube tube && tube.isMotorMount()) {
			return "MMT";
		}
		String code = CODES.get(component.getClass());
		if (code != null) {
			return code;
		}
		for (Map.Entry<Class<? extends RocketComponent>, String> e : CODES.entrySet()) {
			if (e.getKey().isInstance(component)) {
				return e.getValue();
			}
		}
		String simple = component.getClass().getSimpleName();
		return simple.substring(0, Math.min(3, simple.length())).toUpperCase(java.util.Locale.ROOT);
	}

	/** Returns the depth of a part in the tree: 0 for the rocket. */
	static int depthOf(RocketComponent component) {
		int depth = 0;
		for (RocketComponent c = component.getParent(); c != null; c = c.getParent()) {
			depth++;
		}
		return depth;
	}

	@Override
	public Component getTreeCellRendererComponent(JTree tree, Object value, boolean selected, boolean expanded,
			boolean leaf, int rowIndex, boolean hasFocus) {
		if (!(value instanceof RocketComponent component)) {
			name.setText(String.valueOf(value));
			return row;
		}
		Component legacy = tooltips.getTreeCellRendererComponent(tree, value, selected, expanded, leaf, rowIndex,
				false);
		row.setToolTipText(legacy instanceof JComponent j ? j.getToolTipText() : null);

		Rocket rocket = component.getRocket();
		FlightConfiguration config = rocket.getSelectedConfiguration();
		boolean active = component instanceof Rocket || config.isComponentActive(component);
		boolean emphasis = selected || component instanceof ComponentAssembly || component instanceof Rocket;

		badge.setText(codeOf(component));
		String badgeColor = selected ? Keys.ACCENT : Keys.MUTED;
		badge.setForeground(WorkspaceStyle.color(badgeColor));

		name.setText(component.getName());
		Font nameFont = WorkspaceStyle.ui(12.5f, emphasis ? Weight.BOLD : Weight.REGULAR);
		if (!active) {
			nameFont = nameFont.deriveFont(Font.ITALIC);
		}
		name.setFont(nameFont);
		Color text = WorkspaceStyle.color(Keys.INK);
		if (!component.isVisible() || !active) {
			text = WorkspaceStyle.color(Keys.FAINT);
		}
		name.setForeground(text);

		station.setText(stationText(component));
		station.setForeground(WorkspaceStyle.color(Keys.MUTED));
		mass.setText(massText(component, config));
		mass.setForeground(component.getMassOverriddenBy() != null ? WorkspaceStyle.color(Keys.FAINT) : text);

		// Fill the width of the tree, so the number columns line up at its right edge
		int width = tree.getParent() != null ? tree.getParent().getWidth() : tree.getWidth();
		int x = WorkspaceStyle.px(12) + depthOf(component) * WorkspaceStyle.px(INDENT);
		int height = row.getPreferredSize().height;
		Dimension size = new Dimension(Math.max(WorkspaceStyle.px(120), width - x - WorkspaceStyle.px(12)), height);
		row.setPreferredSize(null);
		size.height = row.getPreferredSize().height;
		row.setPreferredSize(size);
		return row;
	}

	private static String stationText(RocketComponent component) {
		if (component instanceof Rocket) {
			return "";
		}
		CoordinateIF[] locations = component.getComponentLocations();
		if (locations.length == 0) {
			return "";
		}
		return UnitGroup.UNITS_LENGTH.getDefaultUnit().toString(locations[0].getX());
	}

	private static String massText(RocketComponent component, FlightConfiguration config) {
		if (component instanceof Rocket) {
			return UnitGroup.UNITS_MASS.getDefaultUnit().toString(
					info.openrocket.core.masscalc.MassCalculator.calculateLaunch(config).getMass());
		}
		if (component.getMassOverriddenBy() != null) {
			return trans.get("Outline.inParent");
		}
		double value;
		if (component.isMassOverridden()) {
			value = component.getOverrideMass();
		} else if (component instanceof ComponentAssembly) {
			return "";
		} else {
			value = component.getMass();
		}
		if (value <= 0) {
			return "";
		}
		return UnitGroup.UNITS_MASS.getDefaultUnit().toString(value);
	}
}
