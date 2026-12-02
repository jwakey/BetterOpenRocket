package info.openrocket.swing.gui.theme;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.FontFormatException;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Insets;
import java.awt.RenderingHints;
import java.awt.font.TextAttribute;
import java.awt.geom.RoundRectangle2D;
import java.io.IOException;
import java.io.InputStream;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import javax.swing.AbstractButton;
import javax.swing.BorderFactory;
import javax.swing.ButtonGroup;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JToggleButton;
import javax.swing.SwingConstants;
import javax.swing.border.AbstractBorder;
import javax.swing.border.Border;

import com.formdev.flatlaf.FlatClientProperties;
import com.formdev.flatlaf.util.UIScale;

import info.openrocket.swing.gui.util.GUIUtil;

/**
 * The look of the redesigned main window: its colours, fonts and the small building blocks (section bars, caps
 * labels, chips, type badges, segmented buttons) that the workspaces share. Colours come from the theme's
 * {@code OR.ws.*} keys, so each theme can set its own.
 */
public final class WorkspaceStyle {
	private WorkspaceStyle() {
	}

	/** Theme keys of the workspace colours */
	public static final class Keys {
		private Keys() {
		}

		public static final String INK = "OR.ws.ink";
		public static final String INK2 = "OR.ws.ink2";
		public static final String MUTED = "OR.ws.muted";
		public static final String FAINT = "OR.ws.faint";
		public static final String LINE = "OR.ws.line";
		public static final String INPUT_LINE = "OR.ws.inputLine";
		public static final String GUTTER = "OR.ws.gutter";
		public static final String PANEL = "OR.ws.panel";
		public static final String SECTION = "OR.ws.section";
		public static final String CANVAS = "OR.ws.canvas";
		public static final String GRID = "OR.ws.grid";
		public static final String ACCENT = "OR.ws.accent";
		public static final String ACCENT_STRONG = "OR.ws.accentStrong";
		public static final String ACCENT_SOFT = "OR.ws.accentSoft";
		public static final String GOOD = "OR.ws.good";
		public static final String GOOD_SOFT = "OR.ws.goodSoft";
		public static final String WARN = "OR.ws.warn";
		public static final String WARN_SOFT = "OR.ws.warnSoft";
		public static final String WARN_LINE = "OR.ws.warnLine";
		public static final String BAD = "OR.ws.bad";
		public static final String BAD_SOFT = "OR.ws.badSoft";
		public static final String CHIP = "OR.ws.chip";
		public static final String SECONDARY = "OR.ws.secondary";
		public static final String HEADER = "OR.ws.header";
		public static final String HEADER_CONTROL = "OR.ws.header.control";
		public static final String HEADER_LINE = "OR.ws.header.line";
		public static final String HEADER_TEXT = "OR.ws.header.text";
		public static final String HEADER_DIM = "OR.ws.header.dim";
		public static final String HEADER_NAV = "OR.ws.header.nav";
		public static final String HEADER_FILE = "OR.ws.header.file";
		public static final String HEADER_SAVED = "OR.ws.header.saved";
		public static final String LIVE = "OR.ws.live";
		public static final String LIVE_TEXT = "OR.ws.live.text";
		public static final String LIVE_DOT = "OR.ws.live.dot";
	}

	private static final Map<String, Color> FALLBACKS = new HashMap<>();
	static {
		FALLBACKS.put(Keys.INK, new Color(0x16191D));
		FALLBACKS.put(Keys.INK2, new Color(0x3D4450));
		FALLBACKS.put(Keys.MUTED, new Color(0x59606C));
		FALLBACKS.put(Keys.FAINT, new Color(0x8A929E));
		FALLBACKS.put(Keys.LINE, new Color(0xE1E4E9));
		FALLBACKS.put(Keys.INPUT_LINE, new Color(0xCDD2D9));
		FALLBACKS.put(Keys.GUTTER, new Color(0xD3D8DF));
		FALLBACKS.put(Keys.PANEL, Color.WHITE);
		FALLBACKS.put(Keys.SECTION, new Color(0xF6F7F9));
		FALLBACKS.put(Keys.CANVAS, new Color(0xF7F8FA));
		FALLBACKS.put(Keys.GRID, new Color(0xECEFF3));
		FALLBACKS.put(Keys.ACCENT, new Color(0x1D5FC7));
		FALLBACKS.put(Keys.ACCENT_STRONG, new Color(0x123F86));
		FALLBACKS.put(Keys.ACCENT_SOFT, new Color(0xE8F0FC));
		FALLBACKS.put(Keys.GOOD, new Color(0x1B7444));
		FALLBACKS.put(Keys.GOOD_SOFT, new Color(0xE7F4EC));
		FALLBACKS.put(Keys.WARN, new Color(0x8A5300));
		FALLBACKS.put(Keys.WARN_SOFT, new Color(0xFFF3DC));
		FALLBACKS.put(Keys.WARN_LINE, new Color(0xF0D29A));
		FALLBACKS.put(Keys.BAD, new Color(0xB42318));
		FALLBACKS.put(Keys.BAD_SOFT, new Color(0xFDECEA));
		FALLBACKS.put(Keys.CHIP, new Color(0xEEF0F3));
		FALLBACKS.put(Keys.SECONDARY, new Color(0xB85A0B));
		FALLBACKS.put(Keys.HEADER, new Color(0x16191D));
		FALLBACKS.put(Keys.HEADER_CONTROL, new Color(0x23282F));
		FALLBACKS.put(Keys.HEADER_LINE, new Color(0x3A414B));
		FALLBACKS.put(Keys.HEADER_TEXT, Color.WHITE);
		FALLBACKS.put(Keys.HEADER_DIM, new Color(0x9AA3AF));
		FALLBACKS.put(Keys.HEADER_NAV, new Color(0xDDE2E8));
		FALLBACKS.put(Keys.HEADER_FILE, new Color(0xB9C0CB));
		FALLBACKS.put(Keys.HEADER_SAVED, new Color(0x8FD3A8));
		FALLBACKS.put(Keys.LIVE, new Color(0x1F3B2A));
		FALLBACKS.put(Keys.LIVE_TEXT, new Color(0x9BE0B5));
		FALLBACKS.put(Keys.LIVE_DOT, new Color(0x4CC27E));
	}

	/** Returns a workspace colour of the current theme. */
	public static Color color(String key) {
		return UITheme.getColor(key, FALLBACKS.get(key));
	}

	// ---- Fonts ----

	private static final String MONO_REGULAR = "/fonts/IBMPlexMono/IBMPlexMono-Regular.ttf";
	private static final String MONO_MEDIUM = "/fonts/IBMPlexMono/IBMPlexMono-Medium.ttf";
	private static final String MONO_SEMIBOLD = "/fonts/IBMPlexMono/IBMPlexMono-SemiBold.ttf";
	private static final Map<String, Font> MONO_FONTS = new HashMap<>();

	/** Font weights used by the mockups */
	public enum Weight { REGULAR, MEDIUM, BOLD }

	/** Returns a size given in mockup pixels in the current UI scale. */
	public static float px(float size) {
		return UIScale.scale(size);
	}

	/** Returns a size given in mockup pixels in the current UI scale. */
	public static int px(int size) {
		return UIScale.scale(size);
	}

	/** The interface font, at a size in mockup pixels */
	public static Font ui(float size, Weight weight) {
		String style = switch (weight) {
			case REGULAR -> GUIUtil.UI_FONT_STYLE_REGULAR;
			case MEDIUM -> GUIUtil.UI_FONT_STYLE_MEDIUM;
			case BOLD -> GUIUtil.UI_FONT_STYLE_BOLD;
		};
		return GUIUtil.createUIFont(style, px(size), 0);
	}

	/** The interface font, regular weight */
	public static Font ui(float size) {
		return ui(size, Weight.REGULAR);
	}

	/** The font for numbers and units: monospaced with tabular figures, at a size in mockup pixels */
	public static Font mono(float size, Weight weight) {
		String path = switch (weight) {
			case REGULAR -> MONO_REGULAR;
			case MEDIUM -> MONO_MEDIUM;
			case BOLD -> MONO_SEMIBOLD;
		};
		Font base;
		synchronized (MONO_FONTS) {
			base = MONO_FONTS.computeIfAbsent(path, WorkspaceStyle::loadFont);
		}
		return base.deriveFont(px(size));
	}

	/** The number font, regular weight */
	public static Font mono(float size) {
		return mono(size, Weight.REGULAR);
	}

	private static Font loadFont(String path) {
		try (InputStream in = WorkspaceStyle.class.getResourceAsStream(path)) {
			if (in != null) {
				return Font.createFont(Font.TRUETYPE_FONT, in);
			}
		} catch (IOException | FontFormatException ignore) {
			// Fall back to the platform's monospaced font
		}
		return new Font(Font.MONOSPACED, Font.PLAIN, 12);
	}

	/** Small capitals: the font of section and column labels */
	public static Font capsFont(float size) {
		Map<TextAttribute, Object> attributes = new HashMap<>();
		attributes.put(TextAttribute.TRACKING, 0.06f);
		return ui(size, Weight.BOLD).deriveFont(attributes);
	}

	// ---- Building blocks ----

	/** Returns an upper-case label in the style of the mockups' section and column headers. */
	public static JLabel caps(String text) {
		JLabel label = new JLabel(text == null ? "" : text.toUpperCase(Locale.ROOT));
		label.setFont(capsFont(10.5f));
		label.setForeground(color(Keys.MUTED));
		return label;
	}

	/** Returns a label in the number font. */
	public static JLabel number(String text, float size, String colorKey) {
		JLabel label = new JLabel(text);
		label.setFont(mono(size));
		label.setForeground(color(colorKey));
		return label;
	}

	/** Returns a label in the interface font. */
	public static JLabel text(String text, float size, String colorKey) {
		JLabel label = new JLabel(text);
		label.setFont(ui(size));
		label.setForeground(color(colorKey));
		return label;
	}

	/** A one-pixel line on some sides of a component, plus padding in mockup pixels */
	public static Border lines(int top, int left, int bottom, int right, Insets padding) {
		Border line = BorderFactory.createMatteBorder(top, left, bottom, right, color(Keys.LINE));
		return BorderFactory.createCompoundBorder(line, BorderFactory.createEmptyBorder(
				px(padding.top), px(padding.left), px(padding.bottom), px(padding.right)));
	}

	/** Padding in mockup pixels */
	public static Border pad(int top, int left, int bottom, int right) {
		return BorderFactory.createEmptyBorder(px(top), px(left), px(bottom), px(right));
	}

	/**
	 * A section bar: a caps title on the left, an optional component on the right, a line above and a light
	 * background, as above each group of the inspector.
	 */
	public static JPanel sectionBar(String title, JComponent right) {
		JPanel bar = new JPanel(new java.awt.BorderLayout());
		bar.setBackground(color(Keys.SECTION));
		bar.setBorder(lines(1, 0, 0, 0, new Insets(7, 12, 7, 12)));
		bar.add(caps(title), java.awt.BorderLayout.LINE_START);
		if (right != null) {
			bar.add(right, java.awt.BorderLayout.LINE_END);
		}
		return bar;
	}

	/** Tones of chips and badges */
	public enum Tone {
		NEUTRAL(Keys.CHIP, Keys.INK2, null),
		ACCENT(Keys.ACCENT_SOFT, Keys.ACCENT_STRONG, null),
		GOOD(Keys.GOOD_SOFT, Keys.GOOD, null),
		WARN(Keys.WARN_SOFT, Keys.WARN, Keys.WARN_LINE),
		BAD(Keys.BAD_SOFT, Keys.BAD, null),
		LIVE(Keys.LIVE, Keys.LIVE_TEXT, null);

		final String background;
		final String foreground;
		final String border;

		Tone(String background, String foreground, String border) {
			this.background = background;
			this.foreground = foreground;
			this.border = border;
		}

		public Color background() {
			return color(background);
		}

		public Color foreground() {
			return color(foreground);
		}
	}

	/** Returns a rounded chip with a text, such as "in Lower airframe" or a warning. */
	public static Chip chip(String text, Tone tone) {
		return new Chip(text, tone);
	}

	/** A rounded label with a tinted background, as used for facts and warnings */
	public static class Chip extends JLabel {
		private Tone tone;
		private Color dot;

		Chip(String text, Tone tone) {
			super(text);
			setFont(ui(11, Weight.BOLD));
			setTone(tone);
			setBorder(pad(2, 8, 2, 8));
			setOpaque(false);
		}

		public void setTone(Tone tone) {
			this.tone = tone;
			setForeground(tone.foreground());
			repaint();
		}

		public Tone getTone() {
			return tone;
		}

		/** Show a coloured dot before the text, or none if null. */
		public void setDot(Color dot) {
			this.dot = dot;
			setBorder(pad(2, dot == null ? 8 : 20, 2, 8));
			repaint();
		}

		@Override
		protected void paintComponent(Graphics g) {
			Graphics2D g2 = (Graphics2D) g.create();
			g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
			double arc = getHeight();
			RoundRectangle2D shape = new RoundRectangle2D.Double(0.5, 0.5, getWidth() - 1, getHeight() - 1, arc, arc);
			g2.setColor(tone.background());
			g2.fill(shape);
			if (tone.border != null) {
				g2.setColor(color(tone.border));
				g2.draw(shape);
			}
			if (dot != null) {
				int d = px(8);
				g2.setColor(dot);
				g2.fillOval(px(8), (getHeight() - d) / 2, d, d);
			}
			g2.dispose();
			super.paintComponent(g);
		}
	}

	/** Returns a button that looks like a link, such as "Open flight analysis". */
	public static JButton link(String text) {
		JButton button = new JButton(text);
		button.setFont(ui(12, Weight.BOLD));
		button.setCursor(java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.HAND_CURSOR));
		button.putClientProperty(com.formdev.flatlaf.FlatClientProperties.STYLE, "borderWidth: 0; focusWidth: 0;"
				+ " innerFocusWidth: 0; margin: 0,0,0,0; minimumWidth: 0; background: null; hoverBackground: null;"
				+ " pressedBackground: null; foreground: $OR.ws.accent; disabledText: $OR.ws.faint");
		button.setContentAreaFilled(false);
		button.setBorderPainted(false);
		button.setOpaque(false);
		return button;
	}

	/** Returns a chip that can be clicked, such as a warning that shows its source. */
	public static JButton chipButton(String text, Tone tone) {
		JButton button = new JButton(text);
		button.setFont(ui(11, Weight.BOLD));
		button.setCursor(java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.HAND_CURSOR));
		button.putClientProperty(com.formdev.flatlaf.FlatClientProperties.STYLE, "arc: 999; focusWidth: 0;"
				+ " innerFocusWidth: 0; borderWidth: 1; margin: 1,8,1,8; minimumWidth: 0;"
				+ " background: $" + tone.background + "; foreground: $" + tone.foreground + ";"
				+ " borderColor: $" + (tone.border == null ? tone.background : tone.border) + ";"
				+ " hoverBorderColor: $" + tone.foreground);
		return button;
	}

	/**
	 * Returns a part type badge, such as "FIN", in the number font with a thin rounded outline.
	 */
	public static JLabel badge(String code, String colorKey) {
		JLabel label = new JLabel(code) {
			@Override
			protected void paintComponent(Graphics g) {
				Graphics2D g2 = (Graphics2D) g.create();
				g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
				g2.setColor(getForeground());
				g2.setStroke(new BasicStroke(1f));
				g2.draw(new RoundRectangle2D.Double(0.5, 0.5, getWidth() - 1, getHeight() - 1, px(5), px(5)));
				g2.dispose();
				super.paintComponent(g);
			}
		};
		label.setFont(mono(9.5f, Weight.BOLD));
		label.setForeground(color(colorKey));
		label.setBorder(pad(0, 3, 0, 3));
		label.setHorizontalAlignment(SwingConstants.CENTER);
		return label;
	}

	/** Style a button like the mockups' plain tool buttons: white, thin grey outline, small radius. */
	public static <B extends AbstractButton> B toolButton(B button, float fontSize) {
		button.setFont(ui(fontSize, Weight.MEDIUM));
		button.putClientProperty(FlatClientProperties.STYLE, "arc: 10; focusWidth: 0; innerFocusWidth: 0;"
				+ " borderWidth: 1; margin: 4,9,4,9;"
				+ " background: $OR.ws.panel; borderColor: $OR.ws.inputLine; foreground: $OR.ws.ink;"
				+ " hoverBorderColor: $OR.ws.faint; focusedBorderColor: $OR.ws.accent");
		return button;
	}

	/** Returns a plain tool button. */
	public static JButton toolButton(String text) {
		return toolButton(new JButton(text), 12);
	}

	/**
	 * A row of joined toggle buttons. The selected ones are drawn dark, as in the mockups' view and overlay
	 * switches.
	 */
	public static class Segmented extends JPanel {
		private final ButtonGroup group;

		/**
		 * @param exclusive	whether only one button can be selected at a time
		 */
		public Segmented(boolean exclusive) {
			super(new FlowLayout(FlowLayout.LEADING, 0, 0));
			setOpaque(false);
			group = exclusive ? new ButtonGroup() : null;
		}

		/** Add a button and return it. */
		public JToggleButton add(String text) {
			JToggleButton button = new SegmentButton(text);
			add(button);
			return button;
		}

		/** Add an existing toggle button, restyled. */
		public <B extends AbstractButton> B addButton(B button) {
			SegmentButton.style(button);
			add((Component) button);
			return button;
		}

		@Override
		public Component add(Component component) {
			super.add(component);
			if (group != null && component instanceof AbstractButton button) {
				group.add(button);
			}
			return component;
		}

		/** Returns the buttons in order. */
		public List<AbstractButton> buttons() {
			List<AbstractButton> buttons = new java.util.ArrayList<>();
			for (Component c : getComponents()) {
				if (c instanceof AbstractButton b) {
					buttons.add(b);
				}
			}
			return buttons;
		}

		boolean isFirst(Component c) {
			return getComponentCount() > 0 && getComponent(0) == c;
		}

		boolean isLast(Component c) {
			return getComponentCount() > 0 && getComponent(getComponentCount() - 1) == c;
		}
	}

	/** A button of a {@link Segmented} row */
	private static class SegmentButton extends JToggleButton {
		SegmentButton(String text) {
			super(text);
			style(this);
		}

		static void style(AbstractButton button) {
			button.setFont(ui(11.5f, Weight.MEDIUM));
			button.setFocusPainted(false);
			button.setContentAreaFilled(false);
			button.setBorderPainted(true);
			button.setOpaque(false);
			button.setRolloverEnabled(true);
			button.setBorder(new SegmentBorder());
			button.setMargin(new Insets(0, 0, 0, 0));
			button.putClientProperty("OR.ws.segment", Boolean.TRUE);
			button.addChangeListener(e -> button.setForeground(button.isSelected()
					? color(Keys.PANEL) : color(Keys.INK2)));
			button.setForeground(button.isSelected() ? color(Keys.PANEL) : color(Keys.INK2));
			if (!(button instanceof SegmentButton)) {
				button.setUI(new javax.swing.plaf.basic.BasicToggleButtonUI() {
					@Override
					public void paint(Graphics g, JComponent c) {
						paintSegment(g, (AbstractButton) c);
						super.paint(g, c);
					}
				});
				button.setBorder(new SegmentBorder());
			}
		}

		@Override
		public void updateUI() {
			super.updateUI();
			if (getClientProperty("OR.ws.segment") != null) {
				style(this);
			}
		}

		@Override
		public void setModel(javax.swing.ButtonModel model) {
			super.setModel(model);
			// A shared model can arrive selected
			setForeground(isSelected() ? color(Keys.PANEL) : color(Keys.INK2));
		}

		@Override
		protected void paintComponent(Graphics g) {
			paintSegment(g, this);
			super.paintComponent(g);
		}
	}

	private static void paintSegment(Graphics g, AbstractButton button) {
		Graphics2D g2 = (Graphics2D) g.create();
		g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
		boolean selected = button.isSelected();
		Color fill = selected ? color(Keys.INK)
				: button.getModel().isRollover() ? color(Keys.SECTION) : color(Keys.PANEL);
		g2.setColor(fill);
		g2.fill(segmentShape(button));
		g2.dispose();
	}

	private static java.awt.Shape segmentShape(AbstractButton button) {
		boolean first = true;
		boolean last = true;
		if (button.getParent() instanceof Segmented row) {
			first = row.isFirst(button);
			last = row.isLast(button);
		}
		int w = button.getWidth();
		int h = button.getHeight();
		double r = px(4);
		java.awt.geom.Path2D path = new java.awt.geom.Path2D.Double();
		double x0 = 0.5;
		double y0 = 0.5;
		double x1 = w - 0.5;
		double y1 = h - 0.5;
		path.moveTo(x0 + (first ? r : 0), y0);
		path.lineTo(x1 - (last ? r : 0), y0);
		if (last) {
			path.quadTo(x1, y0, x1, y0 + r);
			path.lineTo(x1, y1 - r);
			path.quadTo(x1, y1, x1 - r, y1);
		} else {
			path.lineTo(x1, y0);
			path.lineTo(x1, y1);
		}
		path.lineTo(x0 + (first ? r : 0), y1);
		if (first) {
			path.quadTo(x0, y1, x0, y1 - r);
			path.lineTo(x0, y0 + r);
			path.quadTo(x0, y0, x0 + r, y0);
		} else {
			path.lineTo(x0, y1);
			path.lineTo(x0, y0);
		}
		path.closePath();
		return path;
	}

	/** Draws the outline of a segment; neighbours share one line. */
	private static class SegmentBorder extends AbstractBorder {
		@Override
		public void paintBorder(Component c, Graphics g, int x, int y, int width, int height) {
			if (!(c instanceof AbstractButton button)) {
				return;
			}
			Graphics2D g2 = (Graphics2D) g.create();
			g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
			g2.setColor(button.isSelected() ? color(Keys.INK) : color(Keys.INPUT_LINE));
			g2.draw(segmentShape(button));
			g2.dispose();
		}

		@Override
		public Insets getBorderInsets(Component c) {
			return new Insets(px(3), px(8), px(3), px(8));
		}

		@Override
		public Insets getBorderInsets(Component c, Insets insets) {
			Insets i = getBorderInsets(c);
			insets.set(i.top, i.left, i.bottom, i.right);
			return insets;
		}
	}

	/** Returns a fixed-size empty component, in mockup pixels. */
	public static Component gap(int width, int height) {
		return javax.swing.Box.createRigidArea(new Dimension(px(width), px(height)));
	}
}
