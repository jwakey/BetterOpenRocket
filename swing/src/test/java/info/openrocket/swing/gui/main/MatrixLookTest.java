package info.openrocket.swing.gui.main;

import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.image.BufferedImage;
import java.util.List;

import org.junit.jupiter.api.Test;

import info.openrocket.swing.util.BaseTestCase;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MatrixLookTest extends BaseTestCase {
	@Test
	void csvQuotesOnlyValuesThatNeedIt() {
		String line = ConfigurationMatrix.csvLine(List.of("J350W-14", "2.20 to 3.17", "a, b", "say \"hi\""));
		assertEquals("J350W-14,2.20 to 3.17,\"a, b\",\"say \"\"hi\"\"\"" + System.lineSeparator(), line);
	}

	@Test
	void fitKeepsShortTextAndShortensLongText() {
		FontMetrics metrics = new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB).createGraphics()
				.getFontMetrics(new Font(Font.SANS_SERIF, Font.PLAIN, 12));
		assertEquals("Apogee", MatrixLook.fit("Apogee", metrics, 200));
		String fitted = MatrixLook.fit("Specified altitude during descent", metrics, 60);
		assertTrue(fitted.endsWith("\u2026"), fitted);
		assertTrue(metrics.stringWidth(fitted) <= 60, fitted);
	}

	@Test
	void cellTextJoinsBothLines() {
		assertEquals("J350W-14 / at launch", MatrixLook.Cell.box("J350W-14", "at launch").toString());
		assertEquals("22.9", MatrixLook.Cell.number("22.9", false).toString());
	}
}
