package info.openrocket.swing.gui.main;

import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Container;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Insets;
import java.awt.LayoutManager;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.Path2D;
import java.awt.geom.RoundRectangle2D;
import java.util.EnumMap;
import java.util.Map;
import java.util.function.Consumer;

import javax.swing.AbstractButton;
import javax.swing.Action;
import javax.swing.BorderFactory;
import javax.swing.Icon;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JRadioButtonMenuItem;
import javax.swing.JToggleButton;
import javax.swing.ButtonGroup;

import info.openrocket.core.document.OpenRocketDocument;
import info.openrocket.core.document.Simulation;
import info.openrocket.core.l10n.Translator;
import info.openrocket.core.rocketcomponent.FlightConfiguration;
import info.openrocket.core.rocketcomponent.Rocket;
import info.openrocket.core.startup.Application;
import info.openrocket.core.unit.UnitGroup;
import info.openrocket.core.models.wind.WindModelType;
import info.openrocket.swing.gui.theme.WorkspaceStyle;
import info.openrocket.swing.gui.theme.WorkspaceStyle.Keys;
import info.openrocket.swing.gui.theme.WorkspaceStyle.Tone;
import info.openrocket.swing.gui.theme.WorkspaceStyle.Weight;

/**
 * The dark bar at the top of the main window: the file and its saved state, the workspace switch, the selected
 * flight configuration, the command bar field, the last undoable edit and the state of the live simulation.
 */
public class WorkspaceHeader extends JPanel {
	private static final Translator trans = Application.getTranslator();

	private final OpenRocketDocument document;
	private final JLabel fileName = new JLabel();
	private final JLabel savedState = new JLabel();
	private final Map<Workspace, JToggleButton> tabs = new EnumMap<>(Workspace.class);
	private final JButton configButton = new JButton();
	private final JLabel configName = new JLabel();
	private final JLabel configSite = new JLabel();
	private final JButton undo = new JButton();
	private final JLabel undoName = new JLabel();
	private final WorkspaceStyle.Chip status = WorkspaceStyle.chip("", Tone.LIVE);

	private final JComponent brand;
	private final JComponent nav;
	private final JComponent search;
	private final JComponent tail;

	/**
	 * @param select			shows a workspace
	 * @param openCommandBar	opens the command bar
	 * @param undoAction		undoes the last edit
	 */
	public WorkspaceHeader(OpenRocketDocument document, Consumer<Workspace> select, Runnable openCommandBar,
			Action undoAction, String shortcut) {
		this.document = document;
		setLayout(new HeaderLayout());
		setBackground(WorkspaceStyle.color(Keys.HEADER));
		setBorder(WorkspaceStyle.pad(8, 12, 8, 12));

		brand = brand();
		nav = nav(select);
		search = search(openCommandBar, shortcut);
		tail = tail(undoAction);
		add(brand);
		add(nav);
		add(configButton());
		add(search);
		add(tail);

		document.addDocumentChangeListener(e -> updateDocument());
		document.getRocket().addComponentChangeListener(e -> updateDocument());
		document.addUndoRedoListener(this::updateDocument);
		updateDocument();
	}

	private JComponent brand() {
		JPanel panel = row(8);
		JLabel logo = new JLabel(new RocketMark());
		JLabel name = new JLabel(trans.get("Header.appName"));
		name.setFont(WorkspaceStyle.ui(14, Weight.BOLD));
		name.setForeground(WorkspaceStyle.color(Keys.HEADER_TEXT));
		fileName.setFont(WorkspaceStyle.mono(12));
		fileName.setForeground(WorkspaceStyle.color(Keys.HEADER_FILE));
		savedState.setFont(WorkspaceStyle.ui(11));
		panel.add(logo);
		panel.add(name);
		panel.add(fileName);
		panel.add(savedState);
		panel.setBorder(BorderFactory.createEmptyBorder(0, 0, 0, WorkspaceStyle.px(6)));
		return panel;
	}

	private JComponent nav(Consumer<Workspace> select) {
		JPanel panel = new JPanel(new FlowLayout(FlowLayout.LEADING, 0, 0)) {
			@Override
			protected void paintComponent(Graphics g) {
				Graphics2D g2 = (Graphics2D) g.create();
				g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
				g2.setColor(WorkspaceStyle.color(Keys.HEADER_LINE));
				g2.draw(new RoundRectangle2D.Double(0.5, 0.5, getWidth() - 1, getHeight() - 1,
						WorkspaceStyle.px(12), WorkspaceStyle.px(12)));
				g2.dispose();
			}
		};
		panel.setOpaque(false);
		panel.setBorder(BorderFactory.createEmptyBorder(1, 1, 1, 1));
		ButtonGroup group = new ButtonGroup();
		for (Workspace workspace : Workspace.values()) {
			JToggleButton tab = new NavButton(trans.get(workspace.getKey()));
			tab.addActionListener(e -> select.accept(workspace));
			group.add(tab);
			tabs.put(workspace, tab);
			panel.add(tab);
		}
		tabs.get(Workspace.DESIGN).setSelected(true);
		return panel;
	}

	private JComponent configButton() {
		configButton.setLayout(new FlowLayout(FlowLayout.LEADING, WorkspaceStyle.px(8), 0));
		darkControl(configButton);
		JLabel caption = new JLabel(trans.get("Header.config").toUpperCase(java.util.Locale.getDefault()));
		caption.setFont(WorkspaceStyle.ui(11));
		caption.setForeground(WorkspaceStyle.color(Keys.HEADER_DIM));
		configName.setFont(WorkspaceStyle.mono(12.5f, Weight.MEDIUM));
		configName.setForeground(WorkspaceStyle.color(Keys.HEADER_TEXT));
		configSite.setFont(WorkspaceStyle.ui(12.5f));
		configSite.setForeground(WorkspaceStyle.color(Keys.HEADER_DIM));
		configButton.add(caption);
		configButton.add(configName);
		configButton.add(configSite);
		configButton.add(new JLabel(new Chevron()));
		configButton.setToolTipText(trans.get("Header.config.ttip"));
		configButton.addActionListener(e -> showConfigurations());
		return configButton;
	}

	private JComponent search(Runnable openCommandBar, String shortcut) {
		JPanel field = new JPanel(new BorderLayout(WorkspaceStyle.px(8), 0)) {
			@Override
			protected void paintComponent(Graphics g) {
				paintDarkControl(g, this);
			}
		};
		field.setOpaque(false);
		field.setBorder(WorkspaceStyle.pad(5, 10, 5, 10));
		field.add(new JLabel(new Magnifier()), BorderLayout.LINE_START);
		JLabel placeholder = new JLabel(trans.get("CommandBar.placeholder"));
		placeholder.setFont(WorkspaceStyle.ui(13));
		placeholder.setForeground(WorkspaceStyle.color(Keys.HEADER_DIM));
		field.add(placeholder, BorderLayout.CENTER);
		JLabel key = new JLabel(shortcut) {
			@Override
			protected void paintComponent(Graphics g) {
				Graphics2D g2 = (Graphics2D) g.create();
				g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
				g2.setColor(WorkspaceStyle.color(Keys.HEADER_LINE).brighter());
				g2.draw(new RoundRectangle2D.Double(0.5, 0.5, getWidth() - 1, getHeight() - 1,
						WorkspaceStyle.px(8), WorkspaceStyle.px(8)));
				g2.dispose();
				super.paintComponent(g);
			}
		};
		key.setFont(WorkspaceStyle.mono(11));
		key.setForeground(WorkspaceStyle.color(Keys.HEADER_DIM));
		key.setBorder(WorkspaceStyle.pad(1, 5, 1, 5));
		field.add(key, BorderLayout.LINE_END);
		field.setCursor(Cursor.getPredefinedCursor(Cursor.TEXT_CURSOR));
		field.setToolTipText(trans.get("Header.search.ttip"));
		field.addMouseListener(new MouseAdapter() {
			@Override
			public void mousePressed(MouseEvent e) {
				openCommandBar.run();
			}
		});
		field.getAccessibleContext().setAccessibleName(trans.get("CommandBar.placeholder"));
		return field;
	}

	private JComponent tail(Action undoAction) {
		JPanel panel = row(6);
		undo.setLayout(new FlowLayout(FlowLayout.LEADING, WorkspaceStyle.px(5), 0));
		darkControl(undo);
		JLabel word = new JLabel(trans.get("Header.undo"));
		word.setFont(WorkspaceStyle.ui(12));
		word.setForeground(WorkspaceStyle.color(Keys.HEADER_TEXT));
		undoName.setFont(WorkspaceStyle.mono(12));
		undoName.setForeground(WorkspaceStyle.color(Keys.HEADER_DIM));
		undo.add(word);
		undo.add(undoName);
		undo.addActionListener(undoAction);
		panel.add(undo);
		status.setDot(WorkspaceStyle.color(Keys.LIVE_DOT));
		panel.add(status);
		return panel;
	}

	private static JPanel row(int gap) {
		JPanel panel = new JPanel(new FlowLayout(FlowLayout.LEADING, WorkspaceStyle.px(gap), 0));
		panel.setOpaque(false);
		((FlowLayout) panel.getLayout()).setAlignOnBaseline(true);
		// FlowLayout puts the gap before the first component too; take it back
		panel.setBorder(BorderFactory.createEmptyBorder(0, -WorkspaceStyle.px(gap), 0, 0));
		return panel;
	}

	private static void darkControl(AbstractButton button) {
		button.setContentAreaFilled(false);
		button.setBorderPainted(false);
		button.setFocusPainted(false);
		button.setOpaque(false);
		button.setBorder(WorkspaceStyle.pad(5, 10, 5, 10));
		button.setUI(new javax.swing.plaf.basic.BasicButtonUI() {
			@Override
			public void paint(Graphics g, JComponent c) {
				paintDarkControl(g, c);
				super.paint(g, c);
			}
		});
		button.setBorder(WorkspaceStyle.pad(5, 10, 5, 10));
		button.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
	}

	private static void paintDarkControl(Graphics g, JComponent c) {
		Graphics2D g2 = (Graphics2D) g.create();
		g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
		RoundRectangle2D shape = new RoundRectangle2D.Double(0.5, 0.5, c.getWidth() - 1, c.getHeight() - 1,
				WorkspaceStyle.px(12), WorkspaceStyle.px(12));
		boolean hover = c instanceof AbstractButton b && b.getModel().isRollover() && b.isEnabled();
		g2.setColor(hover ? WorkspaceStyle.color(Keys.HEADER_LINE) : WorkspaceStyle.color(Keys.HEADER_CONTROL));
		g2.fill(shape);
		g2.setColor(WorkspaceStyle.color(Keys.HEADER_LINE));
		g2.draw(shape);
		g2.dispose();
	}

	/** Mark a workspace as the shown one. */
	public void setWorkspace(Workspace workspace) {
		tabs.get(workspace).setSelected(true);
	}

	/**
	 * Show the state of the live simulation, such as "Sim live / RK4 / 38 ms".
	 */
	public void setSimulationStatus(String text, Tone tone, String tooltip) {
		status.setText(text);
		status.setTone(tone);
		status.setDot(tone == Tone.LIVE ? WorkspaceStyle.color(Keys.LIVE_DOT) : null);
		status.setToolTipText(tooltip);
		revalidate();
	}

	/** Returns the text of the simulation state, for tests. */
	String getSimulationStatus() {
		return status.getText();
	}

	private void updateDocument() {
		java.io.File file = document.getFile();
		fileName.setText(file == null ? trans.get("Header.untitled") : file.getName());
		boolean saved = document.isSaved();
		savedState.setText(trans.get(saved ? "Header.saved" : "Header.unsaved"));
		savedState.setForeground(WorkspaceStyle.color(saved ? Keys.HEADER_SAVED : Keys.HEADER_DIM));

		FlightConfiguration config = document.getSelectedConfiguration();
		configName.setText(config.getName());
		String site = siteOf(document, config);
		configSite.setText(site.isEmpty() ? "" : "/ " + site);
		configSite.setVisible(!site.isEmpty());

		boolean canUndo = document.isUndoAvailable();
		String description = document.getUndoDescription();
		undo.setEnabled(canUndo);
		undoName.setText(canUndo && description != null ? description : "");
		undoName.setVisible(!undoName.getText().isEmpty());
		undo.setToolTipText(canUndo && description != null
				? String.format(trans.get("Header.undo.ttip"), description) : trans.get("Header.undo.none"));
		revalidate();
		repaint();
	}

	/**
	 * Returns the launch site and wind of the configuration's first simulation, such as "Club field, 4 m/s", or
	 * an empty string if it has none.
	 */
	public static String siteOf(OpenRocketDocument document, FlightConfiguration config) {
		for (Simulation sim : document.getSimulations()) {
			if (!config.getId().equals(sim.getFlightConfigurationId())) {
				continue;
			}
			String name = sim.getLaunchSiteName() == null ? "" : sim.getLaunchSiteName();
			if (sim.getOptions().getWindModelType() != WindModelType.AVERAGE) {
				return name;
			}
			String wind = UnitGroup.UNITS_WINDSPEED.toStringUnit(sim.getOptions().getAverageWindModel()
					.getAverage());
			return name.isEmpty() ? wind : name + ", " + wind;
		}
		return "";
	}

	private void showConfigurations() {
		JPopupMenu menu = new JPopupMenu();
		Rocket rocket = document.getRocket();
		FlightConfiguration selected = rocket.getSelectedConfiguration();
		ButtonGroup group = new ButtonGroup();
		for (FlightConfiguration config : rocket.getFlightConfigurations()) {
			String site = siteOf(document, config);
			JMenuItem item = new JRadioButtonMenuItem(site.isEmpty() ? config.getName()
					: config.getName() + "  /  " + site, config.getId().equals(selected.getId()));
			item.addActionListener(e -> rocket.setSelectedConfiguration(config.getId()));
			group.add(item);
			menu.add(item);
		}
		menu.show(configButton, 0, configButton.getHeight() + WorkspaceStyle.px(2));
	}

	/**
	 * Lays out the brand, workspace switch, configuration and command field in one row, the command field taking
	 * the free width, and the undo button and simulation state after them. On narrow windows the undo button and
	 * simulation state move to a second row, and the configuration and command field join them there when the
	 * first row has no room for them.
	 */
	private class HeaderLayout implements LayoutManager {
		private static final int MIN_SEARCH = 260;

		@Override
		public void addLayoutComponent(String name, Component comp) {
		}

		@Override
		public void removeLayoutComponent(Component comp) {
		}

		private int gap() {
			return WorkspaceStyle.px(10);
		}

		private int inner(int width) {
			Insets in = getInsets();
			return width - in.left - in.right;
		}

		/** Whether everything fits in one row, with the command field at least its minimum width */
		private boolean oneRow(int width) {
			int used = 0;
			for (Component c : getComponents()) {
				if (c != search) {
					used += c.getPreferredSize().width + gap();
				}
			}
			return inner(width) - used >= WorkspaceStyle.px(MIN_SEARCH);
		}

		/** Whether, on two rows, the configuration and command field stay on the first row */
		private boolean searchOnFirstRow(int width) {
			int used = brand.getPreferredSize().width + nav.getPreferredSize().width
					+ configButton.getPreferredSize().width + 3 * gap();
			return inner(width) - used >= WorkspaceStyle.px(MIN_SEARCH);
		}

		private int rowHeight() {
			int h = 0;
			for (Component c : getComponents()) {
				h = Math.max(h, c.getPreferredSize().height);
			}
			return h;
		}

		@Override
		public Dimension preferredLayoutSize(Container parent) {
			Insets in = getInsets();
			int width = parent.getWidth() > 0 ? parent.getWidth() : WorkspaceStyle.px(1440);
			int rows = oneRow(width) ? 1 : 2;
			int h = rows * rowHeight() + (rows - 1) * gap();
			return new Dimension(width, h + in.top + in.bottom);
		}

		@Override
		public Dimension minimumLayoutSize(Container parent) {
			return preferredLayoutSize(parent);
		}

		@Override
		public void layoutContainer(Container parent) {
			Insets in = getInsets();
			int gap = gap();
			int h = rowHeight();
			int width = parent.getWidth();
			boolean one = oneRow(width);
			boolean searchFirst = one || searchOnFirstRow(width);
			int right = width - in.right;
			int y = in.top;
			int x = place(brand, in.left, y, h, gap);
			x = place(nav, x, y, h, gap);
			if (!searchFirst) {
				// Second row: configuration, command field, then undo and state at the right
				x = in.left;
				y += h + gap;
			}
			x = place(configButton, x, y, h, gap);
			Dimension td = tail.getPreferredSize();
			boolean tailBesideSearch = one || !searchFirst;
			int searchEnd = tailBesideSearch ? right - td.width - gap : right;
			Dimension sd = search.getPreferredSize();
			search.setBounds(x, y + (h - sd.height) / 2, Math.max(0, searchEnd - x), sd.height);
			if (tailBesideSearch) {
				tail.setBounds(right - td.width, y + (h - td.height) / 2, td.width, td.height);
			} else {
				int tailY = in.top + h + gap;
				tail.setBounds(in.left, tailY + (h - td.height) / 2, td.width, td.height);
			}
		}

		private int place(Component c, int x, int y, int h, int gap) {
			Dimension d = c.getPreferredSize();
			c.setBounds(x, y + (h - d.height) / 2, d.width, d.height);
			return x + d.width + gap;
		}
	}

	/** A workspace tab: white with dark text when selected */
	private static class NavButton extends JToggleButton {
		NavButton(String text) {
			super(text);
			setContentAreaFilled(false);
			setBorderPainted(false);
			setFocusPainted(false);
			setOpaque(false);
			setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
		}

		@Override
		public void updateUI() {
			setUI(new javax.swing.plaf.basic.BasicToggleButtonUI());
			setBorder(WorkspaceStyle.pad(6, 12, 6, 12));
			setFont(WorkspaceStyle.ui(12.5f));
		}

		@Override
		public Dimension getPreferredSize() {
			// As wide as the bold text of the selected tab, so selecting does not cut the name off
			java.awt.Font bold = WorkspaceStyle.ui(12.5f, Weight.BOLD);
			double text = Math.max(getFontMetrics(bold).stringWidth(getText()), bold.getStringBounds(getText(),
					new java.awt.font.FontRenderContext(null, true, true)).getWidth());
			Insets in = getInsets();
			Dimension size = super.getPreferredSize();
			size.width = Math.max(size.width, (int) Math.ceil(text) + in.left + in.right + WorkspaceStyle.px(10));
			return size;
		}

		@Override
		protected void paintComponent(Graphics g) {
			boolean on = isSelected();
			setForeground(WorkspaceStyle.color(on ? Keys.INK : Keys.HEADER_NAV));
			setFont(WorkspaceStyle.ui(12.5f, on ? Weight.BOLD : Weight.REGULAR));
			if (on || getModel().isRollover()) {
				Graphics2D g2 = (Graphics2D) g.create();
				g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
				g2.setColor(on ? WorkspaceStyle.color(Keys.HEADER_TEXT) : WorkspaceStyle.color(Keys.HEADER_CONTROL));
				Container parent = getParent();
				boolean first = parent != null && parent.getComponent(0) == this;
				boolean last = parent != null && parent.getComponent(parent.getComponentCount() - 1) == this;
				int r = WorkspaceStyle.px(5);
				g2.fill(new RoundRectangle2D.Double(first ? 0 : -r, 0, getWidth() + (first ? 0 : r) + (last ? 0 : r),
						getHeight(), first || last ? 2 * r : 0, first || last ? 2 * r : 0));
				g2.dispose();
			}
			// Drawn here rather than by the look, which shortens the bold name with an ellipsis
			Graphics2D text = (Graphics2D) g.create();
			text.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
			text.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
			text.setFont(getFont());
			text.setColor(getForeground());
			java.awt.FontMetrics fm = text.getFontMetrics();
			float x = (float) (getWidth() - fm.getStringBounds(getText(), text).getWidth()) / 2;
			float y = (getHeight() + fm.getAscent() - fm.getDescent()) / 2f;
			text.drawString(getText(), x, y);
			text.dispose();
		}
	}

	/** The OpenRocket mark from the mockups: a rocket outline with fins */
	private static class RocketMark implements Icon {
		@Override
		public void paintIcon(Component c, Graphics g, int x, int y) {
			Graphics2D g2 = (Graphics2D) g.create();
			g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
			g2.translate(x, y);
			double s = getIconWidth() / 20.0;
			g2.scale(s, s);
			g2.setColor(WorkspaceStyle.color(Keys.HEADER_TEXT));
			g2.setStroke(new BasicStroke(1.6f));
			Path2D body = new Path2D.Double();
			body.moveTo(10, 1);
			body.curveTo(13, 4, 14, 8, 14, 12);
			body.lineTo(10, 15);
			body.lineTo(6, 12);
			body.curveTo(6, 8, 7, 4, 10, 1);
			body.closePath();
			g2.draw(body);
			Path2D fins = new Path2D.Double();
			fins.moveTo(6, 12);
			fins.lineTo(3, 16);
			fins.lineTo(7, 16);
			fins.moveTo(14, 12);
			fins.lineTo(17, 16);
			fins.lineTo(13, 16);
			g2.draw(fins);
			g2.dispose();
		}

		@Override
		public int getIconWidth() {
			return WorkspaceStyle.px(20);
		}

		@Override
		public int getIconHeight() {
			return WorkspaceStyle.px(20);
		}
	}

	private static class Chevron implements Icon {
		@Override
		public void paintIcon(Component c, Graphics g, int x, int y) {
			Graphics2D g2 = (Graphics2D) g.create();
			g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
			g2.translate(x, y);
			double s = getIconWidth() / 10.0;
			g2.scale(s, s);
			g2.setColor(WorkspaceStyle.color(Keys.HEADER_TEXT));
			g2.setStroke(new BasicStroke(1.5f));
			Path2D p = new Path2D.Double();
			p.moveTo(2, 3.5);
			p.lineTo(5, 6.5);
			p.lineTo(8, 3.5);
			g2.draw(p);
			g2.dispose();
		}

		@Override
		public int getIconWidth() {
			return WorkspaceStyle.px(10);
		}

		@Override
		public int getIconHeight() {
			return WorkspaceStyle.px(10);
		}
	}

	private static class Magnifier implements Icon {
		@Override
		public void paintIcon(Component c, Graphics g, int x, int y) {
			Graphics2D g2 = (Graphics2D) g.create();
			g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
			g2.translate(x, y);
			double s = getIconWidth() / 14.0;
			g2.scale(s, s);
			g2.setColor(WorkspaceStyle.color(Keys.HEADER_DIM));
			g2.setStroke(new BasicStroke(1.5f));
			g2.draw(new java.awt.geom.Ellipse2D.Double(1.5, 1.5, 9, 9));
			g2.draw(new java.awt.geom.Line2D.Double(9.5, 9.5, 13, 13));
			g2.dispose();
		}

		@Override
		public int getIconWidth() {
			return WorkspaceStyle.px(14);
		}

		@Override
		public int getIconHeight() {
			return WorkspaceStyle.px(14);
		}
	}
}
