package info.openrocket.swing.gui.configdialog;

import java.awt.Component;
import java.awt.Container;
import java.awt.Font;
import java.awt.Toolkit;
import java.awt.event.KeyEvent;

import javax.swing.AbstractButton;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JRadioButton;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SwingConstants;
import javax.swing.plaf.UIResource;

import com.formdev.flatlaf.FlatClientProperties;

import info.openrocket.core.l10n.Translator;
import info.openrocket.core.rocketcomponent.FinSet;
import info.openrocket.core.rocketcomponent.Rocket;
import info.openrocket.core.rocketcomponent.RocketComponent;
import info.openrocket.core.rocketcomponent.AxialStage;
import info.openrocket.core.startup.Application;
import info.openrocket.swing.gui.components.CollapsiblePanel;
import info.openrocket.swing.gui.components.UnitSelector;
import info.openrocket.swing.gui.main.OutlineRenderer;
import info.openrocket.swing.gui.theme.WorkspaceStyle;
import info.openrocket.swing.gui.theme.WorkspaceStyle.Keys;
import info.openrocket.swing.gui.theme.WorkspaceStyle.Weight;
import net.miginfocom.swing.MigLayout;

/**
 * Restyles the component configuration panels for the inspector of the main window's workspace shell, as in the
 * mockups: the part's type badge before its name, chips that describe the part, and compact fields with numbers in
 * the number font. Only the look changes; the fields and what they do stay the same.
 */
final class InspectorLook {
	private static final Translator trans = Application.getTranslator();
	private static final String STYLED = "OR.ws.inspectorStyled";

	private InspectorLook() {
	}

	/**
	 * Restyle the name row of a configuration panel and add the chips that describe the part below it.
	 */
	static void styleHeader(RocketComponentConfig panel, RocketComponent component, JLabel nameLabel,
			JTextField nameField, JComboBox<?> presets, JButton partsLibrary) {
		MigLayout layout = (MigLayout) panel.getLayout();
		JLabel badge = WorkspaceStyle.badge(OutlineRenderer.codeOf(component), Keys.ACCENT);
		nameLabel.setText(badge.getText());
		nameLabel.setFont(badge.getFont());
		nameLabel.setForeground(badge.getForeground());
		nameLabel.setBorder(badge.getBorder());
		layout.setComponentConstraints(nameLabel, "spanx, split, aligny center");

		nameField.setFont(WorkspaceStyle.ui(15, Weight.BOLD));
		nameField.setForeground(WorkspaceStyle.color(Keys.INK));
		nameField.putClientProperty(FlatClientProperties.STYLE, "borderColor: $OR.ws.panel;"
				+ " disabledBorderColor: $OR.ws.panel; background: $OR.ws.panel; focusWidth: 0; innerFocusWidth: 0;"
				+ " focusedBorderColor: $OR.ws.accent");
		nameField.putClientProperty(STYLED, Boolean.TRUE);
		if (presets != null) {
			// The parts library offers the same presets
			presets.setVisible(false);
		}
		if (partsLibrary != null) {
			WorkspaceStyle.toolButton(partsLibrary, 11.5f);
			partsLibrary.putClientProperty(STYLED, Boolean.TRUE);
		}

		JPanel chips = new JPanel(new MigLayout("ins 0, gap " + WorkspaceStyle.px(4) + ", wrap 2"));
		chips.setOpaque(false);
		chips.add(WorkspaceStyle.chip(describe(component), WorkspaceStyle.Tone.ACCENT));
		RocketComponent parent = component.getParent();
		if (parent != null && !(parent instanceof Rocket)) {
			chips.add(WorkspaceStyle.chip(String.format(trans.get("Inspector.chip.in"), parent.getName()),
					WorkspaceStyle.Tone.NEUTRAL));
		}
		String undo = KeyEvent.getModifiersExText(Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx()) + " Z";
		chips.add(WorkspaceStyle.chip(String.format(trans.get("Inspector.chip.live"), undo),
				WorkspaceStyle.Tone.NEUTRAL));
		int index = -1;
		for (int i = 0; i < panel.getComponentCount(); i++) {
			if (panel.getComponent(i) instanceof JPanel p && p.getComponentCount() > 0
					&& p.getComponent(0) instanceof CollapsiblePanel) {
				index = i;
				break;
			}
		}
		panel.add(chips, "newline, spanx, growx, gapbottom " + WorkspaceStyle.px(6), index);
	}

	/** Returns what kind of part the component is, such as "3 × Trapezoidal fin set". */
	static String describe(RocketComponent component) {
		String name = component.getComponentName();
		int count = component instanceof FinSet fins ? fins.getFinCount() : component.getInstanceCount();
		if (component instanceof AxialStage || count <= 1) {
			return name;
		}
		return String.format(trans.get("Inspector.chip.count"), count, name);
	}

	/** Restyle the fields, labels and buttons inside a container. */
	static void style(Component c) {
		if (c instanceof JComponent jc && jc.getClientProperty(STYLED) != null) {
			return;
		}
		if (c instanceof javax.swing.JSlider slider && slider.getParent() != null) {
			// The inspector is one narrow column; the drawing's handles and the field do what the slider did.
			// An empty spacer keeps the slider's place in the layout, such as the end of its row.
			Container parent = slider.getParent();
			int index = parent.getComponentZOrder(slider);
			Object constraints = parent.getLayout() instanceof MigLayout mig ? mig.getComponentConstraints(slider) : null;
			parent.remove(slider);
			parent.add(javax.swing.Box.createRigidArea(new java.awt.Dimension(0, 0)), placeOnly(constraints), index);
			if (parent.getLayout() instanceof MigLayout mig && constraints instanceof String text
					&& text.toLowerCase(java.util.Locale.ROOT).contains("wrap")) {
				// A slider that ends its row is in the last column, which the dialog sized for the slider
				mig.setColumnConstraints(withoutLastColumnSize(mig.getColumnConstraints()));
			}
			return;
		}
		if (c instanceof UnitSelector unit) {
			unit.setFont(WorkspaceStyle.mono(11));
			unit.setForeground(WorkspaceStyle.color(Keys.MUTED));
			unit.setQuiet(WorkspaceStyle.color(Keys.INPUT_LINE));
			return;
		}
		if (c instanceof JComponent jc && !(c.getParent() instanceof JSpinner.DefaultEditor)
				&& !(c instanceof AbstractButton) && !isHtml(c)) {
			// The inspector column is narrower than the dialogs these panels were made for
			allowShrinking(jc);
		}
		if (c instanceof JSpinner spinner) {
			spinner.putClientProperty(FlatClientProperties.STYLE, "buttonStyle: none; arc: 8;"
					+ " borderColor: $OR.ws.inputLine; focusedBorderColor: $OR.ws.accent; focusWidth: 0;"
					+ " innerFocusWidth: 1; padding: 2,6,2,6; buttonArrowColor: $OR.ws.panel;"
					+ " buttonHoverArrowColor: $OR.ws.faint; buttonPressedArrowColor: $OR.ws.muted;"
					+ " buttonDisabledArrowColor: $Spinner.disabledBackground");
			// The arrow buttons are made when the look is installed
			spinner.updateUI();
			if (spinner.getEditor() instanceof JSpinner.DefaultEditor editor) {
				editor.getTextField().setFont(WorkspaceStyle.mono(12.5f, Weight.MEDIUM));
				editor.getTextField().setHorizontalAlignment(SwingConstants.TRAILING);
				editor.getTextField().setForeground(WorkspaceStyle.color(Keys.INK));
			}
			return;
		}
		if (c instanceof JComboBox<?> combo) {
			combo.setFont(WorkspaceStyle.ui(12.5f));
			return;
		}
		if (c instanceof JCheckBox || c instanceof JRadioButton) {
			AbstractButton button = (AbstractButton) c;
			button.setFont(WorkspaceStyle.ui(12));
			if (isDefault(button.getForeground())) {
				button.setForeground(WorkspaceStyle.color(Keys.INK2));
			}
			button.setOpaque(false);
			return;
		}
		if (c instanceof JButton button) {
			if (button.getText() != null && !button.getText().isEmpty()) {
				WorkspaceStyle.toolButton(button, 11.5f);
			}
			return;
		}
		if (c instanceof JLabel label) {
			Font font = label.getFont();
			boolean bold = font != null && font.isBold();
			boolean italic = font != null && font.isItalic();
			Font ui = WorkspaceStyle.ui(12.5f, bold ? Weight.BOLD : Weight.REGULAR);
			String text = label.getText();
			if (text != null && text.endsWith(":") && !text.startsWith("<html")) {
				label.setText(text.substring(0, text.length() - 1));
			}
			label.setFont(italic ? ui.deriveFont(Font.ITALIC) : ui);
			if (isDefault(label.getForeground())) {
				label.setForeground(WorkspaceStyle.color(bold ? Keys.INK : Keys.INK2));
			}
			return;
		}
		if (c instanceof JTextArea area) {
			area.setFont(WorkspaceStyle.ui(12));
			area.setLineWrap(true);
			area.setWrapStyleWord(true);
			return;
		}
		if (c instanceof JTextField field) {
			field.setFont(WorkspaceStyle.ui(12.5f));
			return;
		}
		if (c instanceof JScrollPane scroll) {
			scroll.setBorder(javax.swing.BorderFactory.createLineBorder(WorkspaceStyle.color(Keys.INPUT_LINE)));
		}
		if (c instanceof JPanel panel && panel.isOpaque() && isDefault(panel.getBackground())) {
			panel.setBackground(WorkspaceStyle.color(Keys.PANEL));
		}
		if (c instanceof JComponent jc && jc.getBorder() instanceof javax.swing.border.TitledBorder titled) {
			titled.setTitle(titled.getTitle() == null ? null : titled.getTitle().toUpperCase(java.util.Locale.ROOT));
			titled.setTitleFont(WorkspaceStyle.capsFont(10.5f));
			titled.setTitleColor(WorkspaceStyle.color(Keys.MUTED));
			titled.setBorder(javax.swing.BorderFactory.createMatteBorder(1, 0, 0, 0, WorkspaceStyle.color(Keys.LINE)));
		}
		if (c instanceof JPanel panel && !(c instanceof CollapsiblePanel)) {
			stackColumns(panel);
			compactRows(panel);
		}
		if (c instanceof CollapsiblePanel) {
			// Its header is styled by the panel itself
			style(((CollapsiblePanel) c).getContent());
			return;
		}
		if (c instanceof Container container) {
			for (Component child : container.getComponents()) {
				style(child);
			}
		}
	}

	/** Use the mockup's small gap between rows, rather than the dialogs' paragraph gaps. */
	private static void compactRows(JPanel panel) {
		if (panel.getLayout() instanceof MigLayout mig && mig.getLayoutConstraints() instanceof String lc) {
			mig.setLayoutConstraints((lc.isBlank() ? "" : lc + ", ") + "gapy " + WorkspaceStyle.px(6));
		}
	}

	/** Returns the parts of a layout constraint that place a component, without those that size it. */
	/**
	 * Returns the column constraints with the size of the last column removed, so a column left with only the
	 * placeholder of a removed slider takes no width. Other constraints of that column, and the other columns,
	 * are kept.
	 */
	static Object withoutLastColumnSize(Object columns) {
		if (!(columns instanceof String text)) {
			return columns;
		}
		int open = text.lastIndexOf('[');
		int close = text.lastIndexOf(']');
		if (open < 0 || close < open) {
			return columns;
		}
		StringBuilder kept = new StringBuilder();
		for (String part : text.substring(open + 1, close).split(",")) {
			String p = part.trim();
			// A size is a number with an optional unit, or a min:pref:max triple of them
			if (!p.isEmpty() && !p.matches("[0-9.:a-z%!]*[0-9][0-9.:a-z%!]*")) {
				kept.append(kept.length() == 0 ? "" : ", ").append(p);
			}
		}
		return text.substring(0, open + 1) + kept + text.substring(close);
	}

	private static String placeOnly(Object constraints) {
		if (!(constraints instanceof String text)) {
			return "";
		}
		StringBuilder kept = new StringBuilder();
		for (String part : text.split(",")) {
			String p = part.trim().toLowerCase(java.util.Locale.ROOT);
			if (p.startsWith("wrap")) {
				// Without the slider's paragraph gap, as the inspector's rows are compact
				kept.append(kept.length() == 0 ? "" : ", ").append("wrap");
			} else if (p.startsWith("newline") || p.startsWith("cell") || p.startsWith("skip")
					|| p.startsWith("span") || p.startsWith("split")) {
				kept.append(kept.length() == 0 ? "" : ", ").append(part.trim());
			}
		}
		return kept.toString();
	}

	/** Let a field get narrower than it likes, when its layout runs out of room. */
	private static void allowShrinking(JComponent c) {
		if (c.getParent() != null && c.getParent().getLayout() instanceof MigLayout mig) {
			Object constraints = mig.getComponentConstraints(c);
			String text = constraints instanceof String s ? s : "";
			String add = "wmin 0";
			if (!text.contains("align")) {
				// Rows align on the text baseline, which the number font's fields report lower; center them instead
				add += ", aligny center";
			}
			mig.setComponentConstraints(c, text.isBlank() ? add : text + ", " + add);
		}
	}

	/**
	 * A panel that holds only other panels shows them side by side, as columns of a wide dialog. In the narrow
	 * inspector, put them below each other instead.
	 */
	private static void stackColumns(JPanel panel) {
		if (!(panel.getLayout() instanceof MigLayout) || panel.getComponentCount() < 2) {
			return;
		}
		for (Component child : panel.getComponents()) {
			if (!(child instanceof JPanel)) {
				return;
			}
		}
		Component[] children = panel.getComponents();
		panel.removeAll();
		panel.setLayout(new MigLayout("ins 0, gap 0 " + WorkspaceStyle.px(8) + ", wrap 1, fillx", "[grow, fill]"));
		for (Component child : children) {
			panel.add(child);
		}
	}

	/** HTML text needs a positive width to find its baseline, so such components keep their minimum width. */
	private static boolean isHtml(Component c) {
		String text = c instanceof JLabel label ? label.getText() : null;
		return text != null && text.regionMatches(true, 0, "<html", 0, 5);
	}

	private static boolean isDefault(java.awt.Color color) {
		return color == null || color instanceof UIResource;
	}
}
