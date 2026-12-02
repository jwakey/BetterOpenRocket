package info.openrocket.swing.gui.dialogs.motor;

import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class MotorCandidatesPanelTest {
	@Test
	void impulseClassFollowsTheStandardBands() {
		assertEquals('H', MotorCandidatesPanel.impulseClassOf(320));
		assertEquals('I', MotorCandidatesPanel.impulseClassOf(384));
		assertEquals('I', MotorCandidatesPanel.impulseClassOf(640));
		assertEquals('J', MotorCandidatesPanel.impulseClassOf(641));
	}

	@Test
	void neighboursAreTheClassesNextToTheCurrentOne() {
		assertEquals(Set.of('G', 'H', 'I'), MotorCandidatesPanel.neighbours('H', Set.of('F', 'G', 'H', 'I', 'J')));
		assertEquals(Set.of('H'), MotorCandidatesPanel.neighbours('H', Set.of('H', 'K')));
	}

	@Test
	void classCountsGroupByClass() {
		var counts = MotorCandidatesPanel.classCounts(List.of(300.0, 320.0, 384.0));
		assertEquals(2, counts.get('H'));
		assertEquals(1, counts.get('I'));
	}

	@Test
	void niceStepsAreOneTwoOrFive() {
		assertEquals(200, MotorCandidateCharts.niceStep(180), 1e-9);
		assertEquals(5, MotorCandidateCharts.niceStep(4), 1e-9);
		assertEquals(1, MotorCandidateCharts.niceStep(0), 1e-9);
	}
}
