package info.openrocket.swing.gui.configdialog;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class InspectorLookTest {

	@Test
	void theSliderColumnLosesItsSizeButKeepsItsOtherConstraints() {
		assertEquals("[][70lp::100lp][::20lp][]", InspectorLook.withoutLastColumnSize("[][70lp::100lp][::20lp][150lp]"));
		assertEquals("[grow][grow, fill]", InspectorLook.withoutLastColumnSize("[grow][grow, fill, 100lp]"));
		assertEquals("[][sg 1]", InspectorLook.withoutLastColumnSize("[][sg 1]"));
	}

	@Test
	void constraintsThatAreNotTextAreLeftAlone() {
		assertEquals(null, InspectorLook.withoutLastColumnSize(null));
		assertEquals("", InspectorLook.withoutLastColumnSize(""));
	}
}
