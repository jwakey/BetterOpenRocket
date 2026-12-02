package info.openrocket.swing.gui.configdialog;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import javax.swing.Timer;

import info.openrocket.core.document.OpenRocketDocument;
import info.openrocket.core.util.ModID;

import info.openrocket.core.l10n.Translator;
import info.openrocket.core.rocketcomponent.RocketComponent;
import info.openrocket.core.startup.Application;
import info.openrocket.core.unit.UnitGroup;
import info.openrocket.swing.gui.components.StyledLabel;
import info.openrocket.swing.gui.scalefigure.ContributionData;
import net.miginfocom.swing.MigLayout;

/**
 * Inspector section that says what the selected part does to the flight: its share of the rocket's mass, normal
 * force and drag, and where its own center of pressure is. The numbers are those of the contribution strip under
 * the drawing, at the same flight conditions.
 */
class PartEffectPanel extends JPanel {
	private static final long serialVersionUID = 1L;
	private static final Translator trans = Application.getTranslator();

	private final StyledLabel mass = new StyledLabel(" ", -1);
	private final StyledLabel cna = new StyledLabel(" ", -1);
	private final StyledLabel cp = new StyledLabel(" ", -1);
	private final StyledLabel drag = new StyledLabel(" ", -1);
	private final StyledLabel conditions = new StyledLabel(" ", -2, StyledLabel.Style.ITALIC);
	private boolean known = false;

	/** One worker for all inspectors, so sensitivity runs never compete with each other */
	private static final ExecutorService WORKER = Executors.newSingleThreadExecutor(runnable -> {
		Thread thread = new Thread(runnable, "Part sensitivity");
		thread.setDaemon(true);
		thread.setPriority(Thread.MIN_PRIORITY);
		return thread;
	});

	private final StyledLabel sensitivityTitle = new StyledLabel(" ", -1, StyledLabel.Style.BOLD);
	private final JPanel sensitivityRows = new JPanel(new MigLayout("fillx, ins 0, wrap 1, gapy 2", "[grow]"));
	private final AtomicInteger generation = new AtomicInteger();
	private final Timer debounce;
	private Object sensitivityKey = null;
	private Runnable pendingRequest = null;
	private List<Sensitivity.Effect> lastEffects = null;

	PartEffectPanel() {
		super(new MigLayout("fillx, ins 0, wrap 1, gapy 2", "[grow]"));
		add(mass);
		add(cna);
		add(cp);
		add(drag);
		add(conditions, "gaptop para");
		add(sensitivityTitle, "gaptop para");
		add(sensitivityRows, "growx");
		sensitivityTitle.setVisible(false);
		debounce = new Timer(400, e -> {
			if (pendingRequest != null) {
				Runnable request = pendingRequest;
				pendingRequest = null;
				request.run();
			}
		});
		debounce.setRepeats(false);
	}

	/**
	 * Work out, in the background, how stability and apogee change when each main dimension of the part grows.
	 * Only starts again when the design, the part, the flight or the drawing's conditions change.
	 */
	void requestSensitivity(OpenRocketDocument document, RocketComponent component, ContributionData data) {
		if (data == null || Sensitivity.dimensionsOf(component).isEmpty()) {
			cancelSensitivity();
			sensitivityTitle.setVisible(false);
			sensitivityRows.removeAll();
			return;
		}
		ModID revision = document.getRocket().getModID();
		Object key = List.of(component.getID(), revision, document.getSelectedConfiguration().getId(),
				data.getMach(), data.getAoa());
		if (Objects.equals(key, sensitivityKey)) {
			return;
		}
		sensitivityKey = key;
		int run = generation.incrementAndGet();
		sensitivityTitle.setVisible(true);
		sensitivityTitle.setText(String.format(trans.get("ComponentInspector.sensitivity.Title"),
				UnitGroup.UNITS_LENGTH.toStringUnit(Sensitivity.STEP)));
		showCalculating();
		double mach = data.getMach();
		double aoa = data.getAoa();
		pendingRequest = () -> {
			if (run != generation.get()) {
				return;
			}
			Sensitivity.Job job = Sensitivity.prepare(document, component, mach, aoa);
			if (job == null) {
				return;
			}
			WORKER.submit(() -> {
				List<Sensitivity.Effect> effects = Sensitivity.evaluate(job, () -> run != generation.get());
				if (effects != null) {
					SwingUtilities.invokeLater(() -> {
						if (run == generation.get()) {
							showEffects(effects);
						}
					});
				}
			});
		};
		debounce.restart();
	}

	private void cancelSensitivity() {
		generation.incrementAndGet();
		sensitivityKey = null;
		pendingRequest = null;
		debounce.stop();
	}

	@Override
	public void removeNotify() {
		cancelSensitivity();
		super.removeNotify();
	}

	private void showCalculating() {
		sensitivityRows.removeAll();
		sensitivityRows.add(new StyledLabel(trans.get("RocketInfo.Calculating"), -1, StyledLabel.Style.ITALIC));
		sensitivityRows.revalidate();
		sensitivityRows.repaint();
	}

	private void showEffects(List<Sensitivity.Effect> effects) {
		lastEffects = new ArrayList<>(effects);
		sensitivityRows.removeAll();
		for (Sensitivity.Effect effect : effects) {
			String apogee = Double.isNaN(effect.apogee()) ? trans.get("ComponentInspector.sensitivity.NoFlight")
					: signed(UnitGroup.UNITS_DISTANCE, effect.apogee());
			sensitivityRows.add(new StyledLabel(String.format(trans.get("ComponentInspector.sensitivity.Row"),
					trans.get(effect.dimension().label()),
					signed(UnitGroup.UNITS_STABILITY_CALIBERS, effect.stability()), apogee), -1));
		}
		sensitivityRows.revalidate();
		sensitivityRows.repaint();
	}

	private static String signed(UnitGroup units, double value) {
		if (!Double.isFinite(value)) {
			return trans.get("RocketInfo.apogeeValue");
		}
		String text = units.toStringUnit(value);
		return value > 0 && !text.startsWith("-") ? "+" + text : text;
	}

	/** Returns the last sensitivity results shown, or null if none were shown yet. For tests. */
	List<Sensitivity.Effect> getShownEffects() {
		return lastEffects;
	}

	void update(RocketComponent component, ContributionData data) {
		ContributionData.Part part = data == null ? null : data.find(component);
		known = part != null;
		cna.setVisible(known);
		cp.setVisible(known);
		drag.setVisible(known);
		conditions.setVisible(known);
		if (!known) {
			mass.setText(trans.get("ComponentInspector.effect.None"));
			return;
		}
		mass.setText(String.format(trans.get("ComponentInspector.effect.Mass"),
				UnitGroup.UNITS_MASS.toStringUnit(part.mass()), share(part.mass(), data.getTotalMass())));
		cna.setText(String.format(trans.get("ComponentInspector.effect.CNa"),
				UnitGroup.UNITS_COEFFICIENT.getDefaultUnit().toString(part.cna()),
				share(part.cna(), data.getTotalCna())));
		cp.setText(Double.isNaN(part.cp()) ? trans.get("ComponentInspector.effect.NoCP")
				: String.format(trans.get("ComponentInspector.effect.CP"),
						UnitGroup.UNITS_LENGTH.toStringUnit(part.cp())));
		drag.setText(String.format(trans.get("ComponentInspector.effect.Drag"),
				share(Math.max(0, part.cd()), data.getTotalCd())));
		conditions.setText(String.format(trans.get("ComponentInspector.effect.Conditions"),
				UnitGroup.UNITS_COEFFICIENT.getDefaultUnit().toString(data.getMach()),
				UnitGroup.UNITS_ANGLE.toStringUnit(data.getAoa())));
	}

	private static String share(double value, double total) {
		return total != 0 && Double.isFinite(total) ? UnitGroup.UNITS_RELATIVE.toStringUnit(value / total)
				: trans.get("RocketInfo.apogeeValue");
	}

	/** Returns whether the panel shows numbers for its part, rather than saying it contributes nothing. */
	boolean isShowingContribution() {
		return known;
	}
}
