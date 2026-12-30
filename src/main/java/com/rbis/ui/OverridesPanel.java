package com.rbis.ui;

import com.bisfinder.calc.CombatStyle;
import com.bisfinder.calc.Gear;
import com.bisfinder.calc.Optimizer.Group;
import com.bisfinder.calc.Slots;
import com.rbis.calc.RaidPlanner;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.swing.DefaultComboBoxModel;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JPanel;

/**
 * Fixes slots to an item of your choice while the rest is worked out around it. "All styles" fixes the slot in every
 * setup (so it never needs switching); a single style overrules that for its own setup.
 */
class OverridesPanel extends JPanel
{
	private static final Object[][] SLOTS = {
		{Slots.HEAD, "Head"}, {Slots.CAPE, "Cape"}, {Slots.NECK, "Neck"}, {Slots.AMMO, "Ammo"}, {Slots.DARTS, "Darts"},
		{Slots.WEAPON, "Weapon"}, {Slots.BODY, "Body"}, {Slots.SHIELD, "Shield"}, {Slots.LEGS, "Legs"},
		{Slots.HANDS, "Hands"}, {Slots.FEET, "Feet"}, {Slots.RING, "Ring"},
	};
	private static final String[] SCOPES = {"All styles", "Melee", "Ranged", "Magic"};
	/** Saved in place of an item id for "Blessing (no arrows or bolts)". */
	private static final int FREE_AMMO = -10;
	/** Saved when wrath runes are ruled out. */
	private static final String NO_WRATH = "nowrath";

	private static final class Option
	{
		final int id;
		final String label;
		final Gear gear;

		Option(int id, String label, Gear gear)
		{
			this.id = id;
			this.label = label;
			this.gear = gear;
		}

		@Override
		public String toString()
		{
			return label;
		}
	}

	private final JComboBox<String> scope = new JComboBox<>(SCOPES);
	private final JCheckBox noWrath = new JCheckBox("No wrath runes");
	private final Map<Integer, JComboBox<Option>> boxes = new LinkedHashMap<>();
	/** Chosen item ids by scope (0 = all styles, then the styles in order) and slot. */
	private final List<Map<Integer, Integer>> chosen = new ArrayList<>();
	private List<Gear> owned = new ArrayList<>();
	private boolean filling;
	private Runnable onChange = () -> { };

	OverridesPanel()
	{
		setLayout(new javax.swing.BoxLayout(this, javax.swing.BoxLayout.Y_AXIS));
		for (int i = 0; i < SCOPES.length; i++)
		{
			chosen.add(new HashMap<>());
		}
		Ui.add(this, Ui.row("Applies to", scope, "All styles: worn in every setup, so it's never switched. A single style overrules that."));
		scope.addActionListener(e -> fill());
		for (Object[] s : SLOTS)
		{
			int slot = (int) s[0];
			JComboBox<Option> box = new JComboBox<>();
			box.setPrototypeDisplayValue(new Option(0, "Auto", null));
			box.addActionListener(e -> pick(slot));
			boxes.put(slot, box);
			String tip = slot == Slots.AMMO ? "Ammo to fire, or keep the slot for a blessing (only weapons that fire nothing from it)"
				: slot == Slots.DARTS ? "Darts loaded in a blowpipe" : slot == Slots.WEAPON ? "Pick a single style above to fix its weapon" : null;
			JPanel row = Ui.row((String) s[1], box, tip);
			row.getComponent(0).setPreferredSize(new java.awt.Dimension(44, 16));
			Ui.add(this, row);
		}
		noWrath.setFont(Ui.small());
		noWrath.setToolTipText("Never plans the surge spells (Fire Surge and so on), which use wrath runes");
		noWrath.addActionListener(e -> onChange.run());
		Ui.add(this, noWrath);
		JButton clear = new JButton("Clear all overrides");
		clear.setFont(Ui.small());
		clear.addActionListener(e ->
		{
			chosen.forEach(Map::clear);
			noWrath.setSelected(false);
			fill();
			onChange.run();
		});
		Ui.add(this, clear);
		fill();
	}

	void setOnChange(Runnable onChange)
	{
		this.onChange = onChange;
	}

	void setOwned(List<Gear> owned)
	{
		this.owned = owned;
		fill();
	}

	/** Ammo and darts are the same whichever style is picked. */
	private Map<Integer, Integer> store(int slot)
	{
		return chosen.get(slot == Slots.AMMO || slot == Slots.DARTS ? 0 : scope.getSelectedIndex());
	}

	private void pick(int slot)
	{
		Option o = (Option) boxes.get(slot).getSelectedItem();
		if (filling || o == null)
		{
			return;
		}
		if (o.id == 0)
		{
			store(slot).remove(slot);
		}
		else
		{
			store(slot).put(slot, o.id);
		}
		onChange.run();
	}

	private void fill()
	{
		filling = true;
		int at = scope.getSelectedIndex();
		for (Map.Entry<Integer, JComboBox<Option>> e : boxes.entrySet())
		{
			int slot = e.getKey();
			boolean shared = slot == Slots.AMMO || slot == Slots.DARTS;
			Integer all = at == 0 || shared ? null : chosen.get(0).get(slot);
			DefaultComboBoxModel<Option> model = new DefaultComboBoxModel<>();
			model.addElement(new Option(0, all == null ? "Auto" : "Same as All styles", null));
			if (slot == Slots.AMMO)
			{
				model.addElement(new Option(FREE_AMMO, "Blessing (nothing to fire)", null));
			}
			int want = store(slot).getOrDefault(slot, 0);
			for (Gear g : choices(slot, at))
			{
				int pray = g.stats.prayer();
				model.addElement(new Option(g.stats.id, g.displayName + (pray > 0 ? "  (+" + pray + " pray)" : ""), g));
			}
			JComboBox<Option> box = e.getValue();
			box.setModel(model);
			box.setSelectedIndex(0);
			for (int i = 0; i < model.getSize(); i++)
			{
				if (model.getElementAt(i).id == want)
				{
					box.setSelectedIndex(i);
				}
			}
			box.setEnabled(slot != Slots.WEAPON || at > 0);
		}
		filling = false;
	}

	private List<Gear> choices(int slot, int scope)
	{
		List<Gear> out = new ArrayList<>();
		for (Gear g : owned)
		{
			boolean dart = g.slot == Slots.WEAPON && g.name().endsWith(" dart");
			if (slot == Slots.DARTS ? dart : g.slot == slot && (slot != Slots.WEAPON || (scope > 0 && attacksWith(g, Group.values()[scope - 1]))))
			{
				out.add(g);
			}
		}
		out.sort(slot == Slots.DARTS ? Comparator.comparingInt((Gear g) -> -g.stats.rangedStr()) : Comparator.comparing((Gear g) -> g.displayName));
		return out;
	}

	private static boolean attacksWith(Gear weapon, Group g)
	{
		for (CombatStyle s : CombatStyle.forCategory(weapon.stats.category()))
		{
			if (g == Group.RANGED ? s.type == CombatStyle.Type.RANGED : g == Group.MAGIC ? s.type == CombatStyle.Type.MAGIC : s.type.melee())
			{
				return true;
			}
		}
		return false;
	}

	int count()
	{
		return chosen.stream().mapToInt(Map::size).sum() + (noWrath.isSelected() ? 1 : 0);
	}

	/** Puts the choices into the planner's options. */
	void apply(RaidPlanner.Options o)
	{
		Map<Integer, Gear> byId = new HashMap<>();
		owned.forEach(g -> byId.putIfAbsent(g.stats.id, g));
		for (Group g : Group.values())
		{
			Map<Integer, Gear> locks = new HashMap<>();
			for (int s : new int[]{0, g.ordinal() + 1})
			{
				chosen.get(s).forEach((slot, id) ->
				{
					if (slot != Slots.AMMO && slot != Slots.DARTS && byId.containsKey(id))
					{
						locks.put(slot, byId.get(id));
					}
				});
			}
			o.locks.put(g, locks);
		}
		o.wrath = !noWrath.isSelected();
		Integer ammo = chosen.get(0).get(Slots.AMMO);
		o.freeAmmo = ammo != null && ammo == FREE_AMMO;
		o.ammo = ammo == null ? null : byId.get(ammo);
		o.darts = byId.get(chosen.get(0).getOrDefault(Slots.DARTS, 0));
	}

	/** The choices as "scope:slot:item" entries, and a word when wrath runes are ruled out. */
	String save()
	{
		List<String> out = new ArrayList<>();
		for (int i = 0; i < chosen.size(); i++)
		{
			int s = i;
			chosen.get(i).forEach((slot, id) -> out.add(s + ":" + slot + ":" + id));
		}
		if (noWrath.isSelected())
		{
			out.add(NO_WRATH);
		}
		return String.join(",", out);
	}

	void load(String saved)
	{
		chosen.forEach(Map::clear);
		noWrath.setSelected(false);
		for (String s : saved.split(","))
		{
			if (s.equals(NO_WRATH))
			{
				noWrath.setSelected(true);
			}
			String[] p = s.split(":");
			if (p.length == 3)
			{
				chosen.get(Integer.parseInt(p[0])).put(Integer.parseInt(p[1]), Integer.parseInt(p[2]));
			}
		}
		fill();
	}
}
