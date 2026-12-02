package info.openrocket.swing.gui.configdialog;

import net.miginfocom.swing.MigLayout;
import info.openrocket.swing.gui.SpinnerEditor;
import info.openrocket.swing.gui.adaptors.DoubleModel;
import info.openrocket.swing.gui.adaptors.EnumModel;
import info.openrocket.swing.gui.components.BasicSlider;
import info.openrocket.swing.gui.components.StyledLabel;
import info.openrocket.swing.gui.components.UnitSelector;
import info.openrocket.core.l10n.Translator;
import info.openrocket.core.rocketcomponent.ComponentChangeEvent;
import info.openrocket.core.rocketcomponent.ComponentChangeListener;
import info.openrocket.core.rocketcomponent.RocketComponent;
import info.openrocket.core.rocketcomponent.position.AxialMethod;
import info.openrocket.core.startup.Application;
import info.openrocket.core.unit.UnitGroup;
import info.openrocket.core.util.Invalidatable;

import javax.swing.BorderFactory;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JSpinner;
import javax.swing.JTextArea;
import javax.swing.UIManager;
import java.awt.Component;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.util.ArrayList;
import java.util.EventObject;
import java.util.List;

/**
 * Panel for configuring a component's placement relative to its parent.
 */
public class PlacementPanel extends JPanel implements Invalidatable, InvalidatingWidget {
    private static final Translator trans = Application.getTranslator();
    private final List<Invalidatable> invalidatables = new ArrayList<>();

    private final RocketComponent component;
    private final JComboBox<AxialMethod> axialMethodCombo;
    private final JSpinner axialOffsetSpinner;
    private final UnitSelector unitSelector;
    private final BasicSlider slider;
    private final JLabel positionLabel;
    private final JLabel plusLabel;

    private JTextArea sentence = null;
    private StyledLabel stationLabel = null;
    private ComponentChangeListener sentenceUpdater = null;
    private String sentenceKey = null;

    public PlacementPanel(RocketComponent component, List<Component> order) {
        super(new MigLayout("fill, gap rel unrel", "[][65lp::][30lp::]"));
        this.component = component;
        this.setBorder(BorderFactory.createTitledBorder(trans.get("PlacementPanel.title.Placement")));

        positionLabel = new JLabel(trans.get("PlacementPanel.lbl.PosRelativeTo"));
        this.add(positionLabel);

        final EnumModel<AxialMethod> axialMethodModel = new EnumModel<>(component, "AxialMethod", AxialMethod.axialOffsetMethods );
        register(axialMethodModel);
        axialMethodCombo = new JComboBox<>(axialMethodModel);
        this.add(axialMethodCombo, "spanx, growx, wrap");
        order.add(axialMethodCombo);

        //// plus
        plusLabel = new JLabel(trans.get("PlacementPanel.lbl.plus"));
        this.add(plusLabel, "right");

        final DoubleModel axialOffsetModel = new DoubleModel(component, "AxialOffset", UnitGroup.UNITS_LENGTH);
        register(axialOffsetModel);
        axialOffsetSpinner = new JSpinner(axialOffsetModel.getSpinnerModel());
        axialOffsetSpinner.setEditor(new SpinnerEditor(axialOffsetSpinner));

        this.add(axialOffsetSpinner, "growx");
        order.add(((SpinnerEditor) axialOffsetSpinner.getEditor()).getTextField());

        axialMethodCombo.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                axialOffsetModel.stateChanged(new EventObject(e));
                updateSentence();
            }
        });

        unitSelector = new UnitSelector(axialOffsetModel);
        this.add(unitSelector, "growx");
        slider = new BasicSlider(axialOffsetModel.getSliderModel(
                        new DoubleModel(component.getParent(), "Length", -1.0, UnitGroup.UNITS_NONE),
                        new DoubleModel(component.getParent(), "Length")));
        this.add(slider, "w 100lp");
    }

    /**
     * Lay the placement out as a sentence that says which edge of the component lines up with which edge of its
     * parent, followed by the offset and the resulting station from the tip of the rocket. The sentence follows
     * the component's changes. Used in the docked inspector, where it has a section of its own.
     */
    public void useSentenceForm() {
        if (sentence != null) {
            return;
        }
        // Keep the rows that the component's panel added below the placement, such as fin rotation
        List<Component> extras = new ArrayList<>();
        List<Object> extraConstraints = new ArrayList<>();
        MigLayout oldLayout = (MigLayout) getLayout();
        for (Component c : getComponents()) {
            if (c != axialMethodCombo && c != axialOffsetSpinner && c != unitSelector && c != slider && !isOwnLabel(c)) {
                extras.add(c);
                extraConstraints.add(oldLayout.getComponentConstraints(c));
            }
        }

        removeAll();
        setBorder(null);
        setLayout(new MigLayout("fillx, ins 0, gap rel unrel", "[][65lp::, grow][30lp::][]"));

        sentence = new JTextArea();
        sentence.setEditable(false);
        sentence.setFocusable(false);
        sentence.setLineWrap(true);
        sentence.setWrapStyleWord(true);
        sentence.setOpaque(false);
        sentence.setBorder(null);
        sentence.setFont(UIManager.getFont("Label.font"));
        // A wrapping text area prefers its unwrapped width, which would widen the whole inspector, so it asks
        // for none and takes the width the other rows give it
        this.add(sentence, "spanx, growx, w 10:10:max, wrap");

        //// Offset
        this.add(new JLabel(trans.get("PlacementPanel.lbl.Offset")));
        this.add(axialOffsetSpinner, "growx");
        this.add(unitSelector, "growx");
        this.add(slider, "w 100lp, wrap");

        //// Measured from
        this.add(new JLabel(trans.get("PlacementPanel.lbl.MeasuredFrom")));
        this.add(axialMethodCombo, "spanx, growx, wrap");

        stationLabel = new StyledLabel(" ", -1);
        this.add(stationLabel, "spanx, growx, wrap");

        for (int i = 0; i < extras.size(); i++) {
            this.add(extras.get(i), extraConstraints.get(i));
        }

        sentenceUpdater = new ComponentChangeListener() {
            @Override
            public void componentChanged(ComponentChangeEvent e) {
                updateSentence();
            }
        };
        component.addComponentChangeListener(sentenceUpdater);
        updateSentence();
    }

    private boolean isOwnLabel(Component c) {
        return c == positionLabel || c == plusLabel;
    }

    /**
     * Returns the placement sentence, or null if the panel is not in sentence form.
     */
    String getSentence() {
        return sentence != null ? sentence.getText() : null;
    }

    /**
     * Returns the l10n key of the sentence shown, or null if the panel is not in sentence form.
     */
    String getSentenceKey() {
        return sentenceKey;
    }

    /**
     * Returns the station text, or null if the panel is not in sentence form.
     */
    String getStation() {
        return stationLabel != null ? stationLabel.getText() : null;
    }

    private void updateSentence() {
        if (sentence == null || component.getParent() == null) {
            return;
        }
        AxialMethod method = component.getAxialMethod();
        double offset = component.getAxialOffset();
        String distance = UnitGroup.UNITS_LENGTH.getDefaultUnit().toStringUnit(Math.abs(offset));
        String template;
        if (method == AxialMethod.ABSOLUTE) {
            template = "PlacementPanel.sentence.Absolute";
        } else if (method == AxialMethod.AFTER) {
            template = "PlacementPanel.sentence.After";
        } else if (distance.equals(UnitGroup.UNITS_LENGTH.getDefaultUnit().toStringUnit(0))) {
            // Zero as displayed in the user's unit
            template = "PlacementPanel.sentence.LinesUp";
        } else if (offset > 0) {
            template = "PlacementPanel.sentence.Aft";
        } else {
            template = "PlacementPanel.sentence.Forward";
        }
        sentenceKey = template;
        String edge = trans.get("PlacementPanel.edge." + method.name());
        sentence.setText(String.format(trans.get(template),
                edge, component.getName(), component.getParent().getName(), distance));

        double station = component.getAxialOffset(AxialMethod.ABSOLUTE);
        stationLabel.setText(String.format(trans.get("PlacementPanel.lbl.Station"),
                UnitGroup.UNITS_LENGTH.getDefaultUnit().toStringUnit(station)));
    }

    @Override
    public void register(Invalidatable model) {
        this.invalidatables.add(model);
    }

    @Override
    public void invalidateMe() {
        super.invalidate();
        if (sentenceUpdater != null) {
            component.removeComponentChangeListener(sentenceUpdater);
            sentenceUpdater = null;
        }
        for (Invalidatable i : invalidatables) {
            i.invalidateMe();
        }
    }
}
