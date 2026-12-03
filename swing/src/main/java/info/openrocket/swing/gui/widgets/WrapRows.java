package info.openrocket.swing.gui.widgets;

import java.awt.Dimension;
import java.awt.Insets;
import java.awt.Rectangle;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;

/**
 * A toolbar of groups of controls laid out like words: in one row while they fit, and otherwise wrapped onto
 * more rows. The last groups keep to the right of whatever row they are on. Its minimum width is that of the
 * widest group, so it never makes the panel it is in wider than its rows need.
 */
public class WrapRows extends JPanel {
	private final JComponent[] groups;
	private final int gap;
	/** The index of the first group kept to the right */
	private final int firstRight;
	private int laidOutHeight = -1;

	public WrapRows(int gap, int rightGroups, JComponent... groups) {
		this.groups = groups;
		this.gap = gap;
		this.firstRight = groups.length - rightGroups;
		setLayout(null);
		for (JComponent group : groups) {
			add(group);
		}
	}

	/** Lays the groups out at the given width, if bounds is not null, and returns the height they need */
	private int arrange(int width, Rectangle[] bounds) {
		Insets in = getInsets();
		int inner = width - in.left - in.right;
		Rectangle[] r = new Rectangle[groups.length];
		int x = 0;
		int y = 0;
		int rowHeight = 0;
		int rowStart = 0;
		for (int i = 0; i <= groups.length; i++) {
			boolean end = i == groups.length;
			Dimension size = end ? null : groups[i].isVisible() ? groups[i].getPreferredSize() : new Dimension(0, 0);
			if (end || (x > 0 && x + gap + size.width > inner)) {
				// Finish the row: center its groups vertically and move its right groups to the right edge
				int right = in.left + inner;
				for (int j = i - 1; j >= rowStart && j >= firstRight; j--) {
					r[j].x = Math.max(r[j].x, right - r[j].width);
					right = r[j].x - gap;
				}
				for (int j = rowStart; j < i; j++) {
					r[j].y += (rowHeight - r[j].height) / 2;
				}
				if (end) {
					break;
				}
				y += rowHeight + gap / 2;
				x = 0;
				rowHeight = 0;
				rowStart = i;
			}
			int left = x == 0 ? 0 : x + gap;
			r[i] = new Rectangle(in.left + left, in.top + y, Math.min(size.width, inner), size.height);
			x = left + size.width;
			rowHeight = Math.max(rowHeight, size.height);
		}
		if (bounds != null) {
			System.arraycopy(r, 0, bounds, 0, r.length);
		}
		return y + rowHeight + in.top + in.bottom;
	}

	@Override
	public Dimension getPreferredSize() {
		Insets in = getInsets();
		int oneRow = in.left + in.right;
		for (JComponent group : groups) {
			oneRow += group.getPreferredSize().width + gap;
		}
		return new Dimension(oneRow, arrange(getWidth() > 0 ? getWidth() : Integer.MAX_VALUE / 2, null));
	}

	@Override
	public Dimension getMinimumSize() {
		Insets in = getInsets();
		int widest = 0;
		for (JComponent group : groups) {
			widest = Math.max(widest, group.getPreferredSize().width);
		}
		return new Dimension(widest + in.left + in.right, getPreferredSize().height);
	}

	@Override
	public void doLayout() {
		Rectangle[] bounds = new Rectangle[groups.length];
		int height = arrange(getWidth(), bounds);
		for (int i = 0; i < groups.length; i++) {
			groups[i].setBounds(bounds[i]);
		}
		if (height != laidOutHeight) {
			// The height depends on the width, which is only known now
			laidOutHeight = height;
			SwingUtilities.invokeLater(this::revalidate);
		}
	}
}
