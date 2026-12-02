package info.openrocket.swing.gui.main;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.util.Iterator;

import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JLayer;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.ScrollPaneConstants;
import javax.swing.SwingConstants;
import javax.swing.plaf.LayerUI;
import javax.swing.plaf.basic.BasicTreeUI;
import javax.swing.tree.TreeSelectionModel;

import com.formdev.flatlaf.FlatClientProperties;

import info.openrocket.core.document.OpenRocketDocument;
import info.openrocket.core.l10n.Translator;
import info.openrocket.core.masscalc.MassCalculator;
import info.openrocket.core.motor.MotorConfiguration;
import info.openrocket.core.rocketcomponent.FlightConfiguration;
import info.openrocket.core.rocketcomponent.Rocket;
import info.openrocket.core.rocketcomponent.RocketComponent;
import info.openrocket.core.rocketcomponent.SymmetricComponent;
import info.openrocket.core.startup.Application;
import info.openrocket.core.unit.UnitGroup;
import info.openrocket.core.util.MathUtil;
import info.openrocket.swing.gui.main.componenttree.ComponentTree;
import info.openrocket.swing.gui.theme.WorkspaceStyle;
import info.openrocket.swing.gui.theme.WorkspaceStyle.Keys;
import net.miginfocom.swing.MigLayout;

/**
 * The left column of the design workspace: the component outline with each part's station and mass, a mass
 * summary, and the parts that can be added to the selection.
 */
public class OutlinePanel extends JPanel {
	private static final Translator trans = Application.getTranslator();

	private final OpenRocketDocument document;
	private final ComponentTree tree;
	private final JLabel count = WorkspaceStyle.number("", 11, Keys.MUTED);
	private final JLabel dryMass = value();
	private final JLabel loadedLabel = WorkspaceStyle.text("", 12, Keys.INK2);
	private final JLabel loadedMass = value();
	private final JLabel size = value();

	OutlinePanel(BasicFrame parent, OpenRocketDocument document, ComponentTree tree, TreeSelectionModel selection) {
		super(new BorderLayout());
		this.document = document;
		this.tree = tree;
		setBackground(WorkspaceStyle.color(Keys.PANEL));
		DesignPanel.installTreeBehaviour(parent, document, tree);

		JPanel top = new JPanel(new BorderLayout());
		top.setOpaque(false);
		JPanel title = new JPanel(new BorderLayout());
		title.setOpaque(false);
		title.setBorder(WorkspaceStyle.pad(9, 12, 9, 12));
		title.add(WorkspaceStyle.caps(trans.get("Outline.title")), BorderLayout.LINE_START);
		title.add(count, BorderLayout.LINE_END);
		top.add(title, BorderLayout.NORTH);
		top.add(columnHeader(), BorderLayout.SOUTH);
		add(top, BorderLayout.NORTH);

		styleTree();
		JScrollPane scroll = new JScrollPane(new JLayer<>(tree, new SelectionBar()),
				ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED, ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
		scroll.setBorder(WorkspaceStyle.pad(4, 0, 4, 0));
		scroll.getViewport().setBackground(WorkspaceStyle.color(Keys.PANEL));
		scroll.getViewport().addComponentListener(new ComponentAdapter() {
			@Override
			public void componentResized(ComponentEvent e) {
				refreshRows();
			}
		});
		add(scroll, BorderLayout.CENTER);

		JPanel bottom = new JPanel(new BorderLayout());
		bottom.setOpaque(false);
		bottom.add(summary(), BorderLayout.NORTH);
		AddPartsPanel addParts = new AddPartsPanel(document, selection, parent::openCommandBar, true);
		addParts.setBorder(WorkspaceStyle.lines(1, 0, 0, 0, new java.awt.Insets(10, 12, 10, 12)));
		bottom.add(addParts, BorderLayout.CENTER);
		add(bottom, BorderLayout.SOUTH);

		document.getRocket().addComponentChangeListener(e -> update());
		// A theme change gives the tree its default look again
		tree.addPropertyChangeListener("UI", e -> {
			if (!(tree.getUI() instanceof LinelessTreeUI)) {
				javax.swing.SwingUtilities.invokeLater(this::styleTree);
			}
		});
		update();
	}

	private static JLabel value() {
		JLabel label = WorkspaceStyle.number("", 12, Keys.INK);
		label.setHorizontalAlignment(SwingConstants.TRAILING);
		return label;
	}

	private JComponent columnHeader() {
		JPanel header = new JPanel(new MigLayout("ins 0, gap 0, fillx",
				"[grow][" + WorkspaceStyle.px(OutlineRenderer.STATION_WIDTH) + "!]"
						+ WorkspaceStyle.px(OutlineRenderer.GAP) + "[" + WorkspaceStyle.px(OutlineRenderer.MASS_WIDTH)
						+ "!]"));
		header.setBackground(WorkspaceStyle.color(Keys.SECTION));
		header.setBorder(WorkspaceStyle.lines(1, 0, 1, 0, new java.awt.Insets(3, 12, 3, 12)));
		header.add(WorkspaceStyle.caps(trans.get("Outline.part")));
		JLabel station = WorkspaceStyle.caps(trans.get("Outline.station"));
		station.setHorizontalAlignment(SwingConstants.TRAILING);
		station.setToolTipText(UnitGroup.UNITS_LENGTH.getDefaultUnit().getUnit());
		header.add(station, "growx");
		JLabel mass = WorkspaceStyle.caps(trans.get("Outline.mass"));
		mass.setHorizontalAlignment(SwingConstants.TRAILING);
		mass.setToolTipText(UnitGroup.UNITS_MASS.getDefaultUnit().getUnit());
		header.add(mass, "growx");
		return header;
	}

	private JComponent summary() {
		JPanel summary = new JPanel(new MigLayout("ins 0, gap " + WorkspaceStyle.px(8) + " " + WorkspaceStyle.px(2)
				+ ", fillx", "[grow][]"));
		summary.setBackground(WorkspaceStyle.color(Keys.SECTION));
		summary.setBorder(WorkspaceStyle.lines(1, 0, 0, 0, new java.awt.Insets(8, 12, 8, 12)));
		summary.add(WorkspaceStyle.text(trans.get("Outline.dryMass"), 12, Keys.INK2));
		summary.add(dryMass, "wrap");
		summary.add(loadedLabel);
		summary.add(loadedMass, "wrap");
		summary.add(WorkspaceStyle.text(trans.get("Outline.lengthDiameter"), 12, Keys.INK2));
		summary.add(size, "wrap");
		return summary;
	}

	private void styleTree() {
		if (!(tree.getUI() instanceof LinelessTreeUI)) {
			tree.setUI(new LinelessTreeUI());
		}
		tree.setCellRenderer(new OutlineRenderer());
		tree.setRootVisible(true);
		tree.setShowsRootHandles(false);
		tree.setRowHeight(WorkspaceStyle.px(21));
		tree.setBackground(WorkspaceStyle.color(Keys.PANEL));
		tree.putClientProperty(FlatClientProperties.TREE_WIDE_SELECTION, true);
		tree.putClientProperty(FlatClientProperties.STYLE, "selectionBackground: $OR.ws.accentSoft;"
				+ " selectionForeground: $OR.ws.ink; selectionInactiveBackground: $OR.ws.accentSoft;"
				+ " selectionInactiveForeground: $OR.ws.ink; showCellFocusIndicator: false");
		if (tree.getUI() instanceof BasicTreeUI ui) {
			ui.setExpandedIcon(null);
			ui.setCollapsedIcon(null);
			int half = WorkspaceStyle.px(OutlineRenderer.INDENT) / 2;
			ui.setLeftChildIndent(half);
			ui.setRightChildIndent(WorkspaceStyle.px(OutlineRenderer.INDENT) - half);
		}
		tree.setBorder(WorkspaceStyle.pad(0, 12, 0, 0));
	}

	@Override
	public void updateUI() {
		super.updateUI();
		if (tree != null) {
			styleTree();
		}
	}

	/** Lay the rows out again, for example after the width changed. */
	private void refreshRows() {
		tree.setCellRenderer(tree.getCellRenderer());
		if (tree.getUI() instanceof BasicTreeUI ui) {
			// Setting the indent clears the row size cache
			ui.setLeftChildIndent(ui.getLeftChildIndent());
		}
		tree.revalidate();
		tree.repaint();
	}

	/** Update the part count and the mass summary. */
	void update() {
		Rocket rocket = document.getRocket();
		int parts = 0;
		Iterator<RocketComponent> iterator = rocket.iterator(false);
		while (iterator.hasNext()) {
			iterator.next();
			parts++;
		}
		count.setText(String.format(trans.get("Outline.parts"), parts));

		FlightConfiguration config = rocket.getSelectedConfiguration();
		dryMass.setText(UnitGroup.UNITS_MASS.getDefaultUnit().toStringUnit(
				MassCalculator.calculateStructure(config).getMass()));
		StringBuilder motors = new StringBuilder();
		for (MotorConfiguration motor : config.getActiveMotors()) {
			if (motor.getMotor() != null) {
				if (motors.length() > 0) {
					motors.append(", ");
				}
				motors.append(motor.getMotor().getDesignation());
			}
		}
		loadedLabel.setText(motors.length() == 0 ? trans.get("Outline.loadedNoMotor")
				: String.format(trans.get("Outline.loaded"), motors));
		loadedMass.setText(UnitGroup.UNITS_MASS.getDefaultUnit().toStringUnit(
				MassCalculator.calculateLaunch(config).getMass()));

		double diameter = Double.NaN;
		for (RocketComponent c : config.getCoreComponents()) {
			if (c instanceof SymmetricComponent sc) {
				diameter = MathUtil.max(diameter, sc.getForeRadius() * 2, sc.getAftRadius() * 2);
			}
		}
		var length = UnitGroup.UNITS_LENGTH.getDefaultUnit();
		size.setText(length.toString(config.getLength()) + " / " + length.toStringUnit(diameter));
		refreshRows();
	}

	/** The tree look without the lines between parents and children */
	private static class LinelessTreeUI extends com.formdev.flatlaf.ui.FlatTreeUI {
		@Override
		protected void paintHorizontalPartOfLeg(Graphics g, Rectangle clipBounds, java.awt.Insets insets,
				Rectangle bounds, javax.swing.tree.TreePath path, int row, boolean isExpanded, boolean hasBeenExpanded,
				boolean isLeaf) {
		}

		@Override
		protected void paintVerticalPartOfLeg(Graphics g, Rectangle clipBounds, java.awt.Insets insets,
				javax.swing.tree.TreePath path) {
		}
	}

	/** Draws a bar at the left edge of the selected rows, as the mockup marks the selection. */
	private static class SelectionBar extends LayerUI<ComponentTree> {
		@Override
		public void paint(Graphics g, JComponent c) {
			super.paint(g, c);
			@SuppressWarnings("unchecked")
			ComponentTree tree = ((JLayer<ComponentTree>) c).getView();
			int[] rows = tree.getSelectionRows();
			if (rows == null) {
				return;
			}
			Graphics2D g2 = (Graphics2D) g.create();
			Color accent = WorkspaceStyle.color(Keys.ACCENT);
			g2.setColor(accent);
			for (int row : rows) {
				Rectangle bounds = tree.getRowBounds(row);
				if (bounds != null) {
					g2.fillRect(0, bounds.y, WorkspaceStyle.px(3), bounds.height);
				}
			}
			g2.dispose();
		}
	}

	/** Returns the outline's tree. */
	Component getTree() {
		return tree;
	}
}
