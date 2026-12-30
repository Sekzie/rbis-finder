package com.rbis.ui;

import com.bisfinder.calc.Optimizer.Group;
import com.rbis.RbisConfig;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.util.EnumMap;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.JSpinner;
import javax.swing.SpinnerNumberModel;
import net.runelite.client.ui.ColorScheme;

/** Turns the outlines on the player's items on or off, and sets how they look. The same choices are in the plugin's settings. */
public class OutlinesPanel extends JPanel
{
	/** Lets the player pick a colour. */
	public interface Picker
	{
		/** @param chosen gets every colour tried, the last one being the one to keep */
		void pick(Component button, Color now, String title, Consumer<Color> chosen);
	}

	private final JCheckBox on = new JCheckBox("Outline gear in the inventory");
	private final Map<Group, JButton> colors = new EnumMap<>(Group.class);
	private final JSpinner thickness = new JSpinner(new SpinnerNumberModel(2, 1, 4, 1));
	private final JButton reset = new JButton("Reset colours");

	private RbisConfig config = new RbisConfig() { };
	private BiConsumer<String, Object> save = (key, value) -> { };
	private Picker picker = (button, now, title, chosen) -> { };
	private Consumer<Boolean> onRefresh = b -> { };
	private boolean refreshing;

	OutlinesPanel()
	{
		JPanel rows = Ui.column();
		on.setFont(Ui.small());
		on.setToolTipText("Outlines the gear for the room you're in, or have open here, in your inventory and worn equipment");
		on.addActionListener(e -> save("highlightSwitches", on.isSelected()));
		Ui.add(rows, on);
		for (Group g : Group.values())
		{
			JButton b = new JButton();
			b.setName(g + " colour");
			b.setPreferredSize(new Dimension(60, 20));
			b.setFocusPainted(false);
			b.addActionListener(e -> picker.pick(b, RbisConfig.color(config, g), g.label + " outline", c -> save(RbisConfig.colorKey(g), c)));
			colors.put(g, b);
			Ui.add(rows, row(g.label, b, "Click to pick the outline's colour"));
		}
		Ui.add(rows, row("Thickness", thickness, "How thick the outlines are, in pixels"));
		thickness.addChangeListener(e -> save("outlineThickness", thickness.getValue()));
		reset.setFont(Ui.small());
		reset.setToolTipText("Back to red, green and blue");
		reset.addActionListener(e ->
		{
			for (Group g : Group.values())
			{
				save(RbisConfig.colorKey(g), RbisConfig.defaultColor(g));
			}
		});
		Ui.add(rows, reset);
		setLayout(new BorderLayout());
		add(rows);
	}

	/** A row whose label is as wide as the longest one here, so the controls line up. */
	private static JPanel row(String label, JComponent control, String tooltip)
	{
		JPanel row = Ui.row(label, control, tooltip);
		Component name = ((BorderLayout) row.getLayout()).getLayoutComponent(BorderLayout.WEST);
		int width = name.getFontMetrics(name.getFont()).stringWidth("Thickness") + 2;
		name.setPreferredSize(new Dimension(width, name.getPreferredSize().height));
		return row;
	}

	/** @param save stores one setting by its key */
	void init(RbisConfig config, BiConsumer<String, Object> save, Picker picker)
	{
		this.config = config;
		this.save = save;
		this.picker = picker;
		refresh();
	}

	/** Called with whether outlines are on, whenever the settings have been read. */
	void setOnRefresh(Consumer<Boolean> onRefresh)
	{
		this.onRefresh = onRefresh;
		refresh();
	}

	private void save(String key, Object value)
	{
		if (!refreshing)
		{
			save.accept(key, value);
			refresh();
		}
	}

	/** Shows the settings as they are now. */
	void refresh()
	{
		refreshing = true;
		boolean outlined = config.highlightSwitches();
		on.setSelected(outlined);
		thickness.setValue(Math.max(1, Math.min(4, config.outlineThickness())));
		thickness.setEnabled(outlined);
		reset.setEnabled(outlined);
		colors.forEach((g, b) ->
		{
			b.setBackground(RbisConfig.color(config, g));
			b.setBorder(BorderFactory.createLineBorder(ColorScheme.MEDIUM_GRAY_COLOR));
			b.setEnabled(outlined);
		});
		refreshing = false;
		onRefresh.accept(outlined);
	}
}
