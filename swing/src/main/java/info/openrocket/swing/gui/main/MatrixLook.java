package info.openrocket.swing.gui.main;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.RoundRectangle2D;
import java.util.Locale;

import javax.swing.JComponent;
import javax.swing.JTable;
import javax.swing.table.JTableHeader;
import javax.swing.table.TableCellRenderer;
import javax.swing.table.TableColumnModel;

import info.openrocket.core.l10n.Translator;
import info.openrocket.core.rocketcomponent.RocketComponent;
import info.openrocket.core.startup.Application;
import info.openrocket.swing.gui.theme.WorkspaceStyle;
import info.openrocket.swing.gui.theme.WorkspaceStyle.Keys;
import info.openrocket.swing.gui.theme.WorkspaceStyle.Tone;
import info.openrocket.swing.gui.theme.WorkspaceStyle.Weight;

import static info.openrocket.swing.gui.theme.WorkspaceStyle.px;

/**
 * The workspace look of the configuration matrix: grouped column headers, two-line cells with boxed values, and
 * a checks column.
 */
final class MatrixLook {
	private static final Translator trans = Application.getTranslator();

	private MatrixLook() {
	}

	/** What a column shows */
	enum Kind {
		NAME, MOTOR, RECOVERY, STAGE, SITE, RAIL, APOGEE, MACH, STABILITY, LANDING, CHECKS;

		boolean numeric() {
			return ordinal() >= RAIL.ordinal() && ordinal() <= LANDING.ordinal();
		}
	}

	/** A band of columns in the top header row */
	enum Group {
		CONFIGURATION("Matrix.group.configuration", Keys.INK2),
		RECOVERY("Matrix.group.recovery", Keys.MUTED),
		STAGES("Matrix.group.stages", Keys.MUTED),
		SITE("Matrix.group.site", Keys.INK2),
		RESULTS("Matrix.group.results", Keys.ACCENT);

		final String title;
		final String colorKey;

		Group(String title, String colorKey) {
			this.title = title;
			this.colorKey = colorKey;
		}
	}

	/** One column: what it shows, its band, its title and unit, and the part it edits, if any */
	record Column(Kind kind, Group group, String title, String unit, RocketComponent part) {
		int width() {
			return px(switch (kind) {
				case NAME -> 200;
				case MOTOR, RECOVERY, STAGE, SITE -> 150;
				case STABILITY, LANDING -> 118;
				case CHECKS -> 150;
				default -> 100;
			});
		}
	}

	/** How a cell draws its first line */
	enum Style {
		/** Bold text, such as the configuration name */
		NAME,
		/** A value in a box, as an editor would show it */
		BOX,
		/** Plain muted text, such as "no motor" */
		TEXT,
		/** A right-aligned number */
		NUMBER,
		/** A rounded chip */
		PILL
	}

	/**
	 * One cell. The second line can start with a marker, such as a status dot, drawn in its own colour.
	 *
	 * @param style	how the first line is drawn
	 * @param text	the first line
	 * @param textKey	the colour of the first line, or null for the default
	 * @param marker	a marker before the second line, or null
	 * @param markerKey	the colour of the marker
	 * @param sub	the second line, or null
	 * @param subKey	the colour of the second line, or null for muted
	 * @param tone	the tone of a chip
	 */
	record Cell(Style style, String text, String textKey, String marker, String markerKey, String sub, String subKey,
			Tone tone) {
		static final Cell EMPTY = new Cell(Style.TEXT, "", null, null, null, null, null, null);

		static Cell name(String name, String marker, String markerKey, String status) {
			return new Cell(Style.NAME, name, null, marker, markerKey, status, null, null);
		}

		static Cell box(String text, String sub) {
			return new Cell(Style.BOX, text, null, null, null, sub, null, null);
		}

		static Cell text(String text) {
			return new Cell(Style.TEXT, text, Keys.MUTED, null, null, null, null, null);
		}

		static Cell number(String text, boolean warn) {
			return new Cell(Style.NUMBER, text, warn ? Keys.WARN : null, null, null, null, null, null);
		}

		static Cell pill(String text, Tone tone) {
			return new Cell(Style.PILL, text, null, null, null, null, null, tone);
		}

		Cell withSubColor(String key) {
			return new Cell(style, text, textKey, marker, markerKey, sub, key, tone);
		}

		@Override
		public String toString() {
			return sub == null || sub.isEmpty() ? text : text + " / " + sub;
		}
	}

	/** Returns the height of a row of two lines. */
	static int rowHeight() {
		return px(50);
	}

	/** Shortens a text with an ellipsis so that it fits a width. */
	static String fit(String text, FontMetrics metrics, int width) {
		if (text == null || metrics.stringWidth(text) <= width) {
			return text;
		}
		String ellipsis = "\u2026";
		int end = text.length();
		while (end > 0 && metrics.stringWidth(text.substring(0, end) + ellipsis) > width) {
			end--;
		}
		return text.substring(0, end) + ellipsis;
	}

	private static Graphics2D smooth(Graphics g) {
		Graphics2D g2 = (Graphics2D) g.create();
		g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
		g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
		g2.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
		return g2;
	}

	private static Color color(String key) {
		return WorkspaceStyle.color(key);
	}

	private static Color color(String key, String fallback) {
		return WorkspaceStyle.color(key == null ? fallback : key);
	}

	/** Draws the cells of the matrix */
	static final class CellRenderer extends JComponent implements TableCellRenderer {
		private final WorkspaceStyle.Chip chip = WorkspaceStyle.chip("", Tone.NEUTRAL);
		private Cell cell = Cell.EMPTY;
		private boolean rowSelected;
		private boolean cellSelected;

		@Override
		public Component getTableCellRendererComponent(JTable table, Object value, boolean isSelected,
				boolean hasFocus, int row, int column) {
			cell = value instanceof Cell c ? c : Cell.EMPTY;
			rowSelected = table.isRowSelected(row);
			cellSelected = rowSelected && table.isColumnSelected(column) && cell.style != Style.NUMBER
					&& cell.style != Style.NAME;
			setToolTipText(cell.toString().isEmpty() ? null : cell.toString());
			return this;
		}

		@Override
		protected void paintComponent(Graphics g) {
			Graphics2D g2 = smooth(g);
			int w = getWidth(), h = getHeight();
			g2.setColor(color(rowSelected ? Keys.ACCENT_SOFT : Keys.PANEL));
			g2.fillRect(0, 0, w, h);
			g2.setColor(color(Keys.LINE));
			g2.fillRect(0, h - 1, w, 1);
			int padX = px(9), top = px(7), inner = w - 2 * padX;
			Font first = switch (cell.style) {
				case NAME -> WorkspaceStyle.ui(12.5f, Weight.BOLD);
				case BOX -> WorkspaceStyle.mono(12, Weight.MEDIUM);
				case NUMBER -> WorkspaceStyle.mono(12.5f);
				case TEXT -> WorkspaceStyle.ui(12.5f);
				case PILL -> WorkspaceStyle.ui(11, Weight.BOLD);
			};
			FontMetrics fm = g2.getFontMetrics(first);
			int boxPadX = px(6), boxPadY = px(2);
			int lineTop = top;
			int firstHeight = fm.getAscent() + fm.getDescent();
			switch (cell.style) {
				case NAME, TEXT -> {
					g2.setFont(first);
					g2.setColor(color(cell.textKey, Keys.INK));
					g2.drawString(fit(cell.text, fm, inner), padX, lineTop + fm.getAscent());
				}
				case NUMBER -> {
					g2.setFont(first);
					g2.setColor(color(cell.textKey, Keys.INK));
					String text = fit(cell.text, fm, inner);
					g2.drawString(text, w - padX - fm.stringWidth(text), lineTop + boxPadY + fm.getAscent());
				}
				case BOX -> {
					String text = fit(cell.text, fm, inner - 2 * boxPadX);
					int bw = fm.stringWidth(text) + 2 * boxPadX, bh = firstHeight + 2 * boxPadY;
					RoundRectangle2D box = new RoundRectangle2D.Double(padX + 0.5, lineTop + 0.5, bw - 1, bh - 1,
							px(4), px(4));
					g2.setColor(color(Keys.PANEL));
					g2.fill(box);
					g2.setColor(color(cellSelected ? Keys.ACCENT : Keys.INPUT_LINE));
					g2.setStroke(new BasicStroke(cellSelected ? 1.5f : 1f));
					g2.draw(box);
					g2.setFont(first);
					g2.setColor(color(cell.textKey, Keys.INK));
					g2.drawString(text, padX + boxPadX, lineTop + boxPadY + fm.getAscent());
					firstHeight = bh;
				}
				case PILL -> {
					chip.setText(fit(cell.text, fm, inner - px(16)));
					chip.setTone(cell.tone == null ? Tone.NEUTRAL : cell.tone);
					Dimension size = chip.getPreferredSize();
					chip.setSize(Math.min(size.width, inner), size.height);
					Graphics2D cg = (Graphics2D) g2.create(padX, lineTop, chip.getWidth(), chip.getHeight());
					chip.paint(cg);
					cg.dispose();
				}
			}
			if (cell.sub != null || cell.marker != null) {
				Font subFont = WorkspaceStyle.mono(11);
				FontMetrics sm = g2.getFontMetrics(subFont);
				int baseline = lineTop + firstHeight + px(3) + sm.getAscent();
				int x = padX;
				if (cell.marker != null) {
					g2.setFont(WorkspaceStyle.ui(11, Weight.BOLD));
					g2.setColor(color(cell.markerKey, Keys.MUTED));
					g2.drawString(cell.marker, x, baseline);
					x += g2.getFontMetrics().stringWidth(cell.marker) + px(4);
				}
				if (cell.sub != null) {
					g2.setFont(subFont);
					g2.setColor(color(cell.subKey, Keys.MUTED));
					g2.drawString(fit(cell.sub, sm, w - padX - x), x, baseline);
				}
			}
			g2.dispose();
		}
	}

	/** The two header rows: column bands, then column titles with their units */
	static final class Header extends JTableHeader {
		private final java.util.function.IntFunction<Column> columns;

		Header(TableColumnModel model, java.util.function.IntFunction<Column> columns) {
			super(model);
			this.columns = columns;
			setReorderingAllowed(false);
		}

		private int bandHeight() {
			return px(24);
		}

		@Override
		public Dimension getPreferredSize() {
			Dimension size = super.getPreferredSize();
			return new Dimension(size.width, bandHeight() + px(28));
		}

		@Override
		public String getToolTipText(java.awt.event.MouseEvent event) {
			int index = columnAtPoint(event.getPoint());
			Column column = index < 0 ? null : columns.apply(getColumnModel().getColumn(index).getModelIndex());
			return column == null ? null : column.title + (column.unit == null ? "" : " (" + column.unit + ")");
		}

		@Override
		protected void paintComponent(Graphics g) {
			Graphics2D g2 = smooth(g);
			int band = bandHeight(), h = getHeight(), padX = px(9);
			g2.setColor(color(Keys.SECTION));
			g2.fillRect(0, 0, getWidth(), h);
			TableColumnModel model = getColumnModel();
			Font caps = WorkspaceStyle.capsFont(10.5f);
			FontMetrics cm = g2.getFontMetrics(caps);
			Font unitFont = WorkspaceStyle.ui(10.5f);
			FontMetrics um = g2.getFontMetrics(unitFont);
			int x = 0, groupStart = 0;
			Group group = null;
			for (int i = 0; i < model.getColumnCount(); i++) {
				Column column = columns.apply(model.getColumn(i).getModelIndex());
				int width = model.getColumn(i).getWidth();
				if (column == null) {
					x += width;
					continue;
				}
				if (column.group != group) {
					paintBand(g2, group, groupStart, x - groupStart, band, caps);
					group = column.group;
					groupStart = x;
				}
				String title = column.title.toUpperCase(Locale.getDefault());
				String unit = column.unit == null || column.unit.isEmpty() ? "" : " " + column.unit;
				int inner = width - 2 * padX;
				title = fit(title, cm, Math.max(0, inner - um.stringWidth(unit)));
				int textWidth = cm.stringWidth(title) + um.stringWidth(unit);
				int tx = column.kind.numeric() ? x + width - padX - textWidth : x + padX;
				int baseline = band + (h - band + cm.getAscent() - cm.getDescent()) / 2;
				g2.setFont(caps);
				g2.setColor(color(Keys.MUTED));
				g2.drawString(title, tx, baseline);
				if (!unit.isEmpty()) {
					g2.setFont(unitFont);
					g2.setColor(color(Keys.FAINT));
					g2.drawString(unit, tx + cm.stringWidth(title), baseline);
				}
				x += width;
			}
			paintBand(g2, group, groupStart, x - groupStart, band, caps);
			g2.setColor(color(Keys.LINE));
			g2.fillRect(0, h - 1, getWidth(), 1);
			g2.dispose();
		}

		private void paintBand(Graphics2D g2, Group group, int x, int width, int height, Font caps) {
			if (group == null || width <= 0) {
				return;
			}
			g2.setColor(color(group.colorKey));
			g2.fillRect(x, 0, width, height);
			g2.setColor(color(Keys.PANEL));
			g2.setFont(caps);
			FontMetrics fm = g2.getFontMetrics();
			String title = fit(trans.get(group.title).toUpperCase(Locale.getDefault()), fm, width - px(18));
			g2.drawString(title, x + px(9), (height + fm.getAscent() - fm.getDescent()) / 2);
		}
	}
}
