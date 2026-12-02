package info.openrocket.swing.gui.plot.analysis;

import java.awt.Dimension;
import java.awt.Window;

import javax.swing.JDialog;

import info.openrocket.core.document.OpenRocketDocument;
import info.openrocket.core.document.Simulation;
import info.openrocket.core.l10n.Translator;
import info.openrocket.core.startup.Application;
import info.openrocket.swing.gui.util.GUIUtil;

/** Modeless window with the flight analysis of one document, for windows without a Flight workspace. */
public class FlightAnalysisDialog extends JDialog {
	private static final Translator trans = Application.getTranslator();

	/** A window that shows the flight analysis itself, such as the main window's Flight workspace. */
	public interface Host {
		/**
		 * Show the flight analysis of a document with the simulations pinned.
		 *
		 * @return	false if this window cannot show it, so a dialog opens instead
		 */
		boolean showFlightAnalysis(OpenRocketDocument document, Simulation... simulations);
	}

	private final FlightAnalysisPanel panel;

	public FlightAnalysisDialog(Window owner, OpenRocketDocument document) {
		super(owner, trans.get("FlightAnalysis.Title"), ModalityType.MODELESS);
		panel = new FlightAnalysisPanel(document);
		setContentPane(panel);
		setPreferredSize(new Dimension(1080, 680));
		GUIUtil.setDisposableDialogOptions(this, null);
		setLocationRelativeTo(owner);
	}

	/**
	 * Show the flight analysis of a document with the simulations pinned: in the owner if it can show it, else in
	 * the owner's open analysis window, else in a new one.
	 */
	public static void open(Window owner, OpenRocketDocument document, Simulation... simulations) {
		if (owner instanceof Host host && host.showFlightAnalysis(document, simulations)) {
			return;
		}
		for (Window owned : owner.getOwnedWindows()) {
			if (owned instanceof FlightAnalysisDialog view && view.isDisplayable()
					&& view.panel.getDocument() == document) {
				view.panel.pin(simulations);
				view.setVisible(true);
				view.toFront();
				return;
			}
		}
		var view = new FlightAnalysisDialog(owner, document);
		view.panel.pin(simulations);
		view.setVisible(true);
	}

	@Override
	public void dispose() {
		panel.dispose();
		super.dispose();
	}
}
