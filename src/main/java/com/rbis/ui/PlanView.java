package com.rbis.ui;

import com.bisfinder.calc.Gear;
import com.bisfinder.calc.Loadout;
import com.bisfinder.calc.Optimizer.Group;
import com.bisfinder.calc.Slots;
import com.bisfinder.ui.EquipmentGrid;
import com.rbis.RaidRequest;
import com.rbis.calc.Fight;
import com.rbis.calc.RaidPart;
import com.rbis.calc.RaidPlan;
import com.rbis.calc.RaidPlanner;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.GridLayout;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import javax.swing.BorderFactory;
import javax.swing.ButtonGroup;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JToggleButton;
import net.runelite.client.game.ItemManager;
import net.runelite.client.game.SpriteManager;
import net.runelite.client.ui.ColorScheme;
import net.runelite.client.ui.FontManager;

/** Draws the parts of an answer: the total time, what to pack, and the exact setup for one monster. */
class PlanView
{
	/** Text width below a monster, which is indented a little. */
	private static final int FIGHT_WRAP = 144;

	private final ItemManager itemManager;
	private final SpriteManager spriteManager;
	private final Supplier<Color> specColor;

	/** @param specColor the outline of special attack weapons */
	PlanView(ItemManager itemManager, SpriteManager spriteManager, Supplier<Color> specColor)
	{
		this.specColor = specColor;
		this.itemManager = itemManager;
		this.spriteManager = spriteManager;
	}

	private static String hex(Color c)
	{
		return String.format("#%02x%02x%02x", c.getRed(), c.getGreen(), c.getBlue());
	}

	private static String warn(String s)
	{
		return "<font color='" + hex(Ui.WARN) + "'>" + s + "</font>";
	}

	private static String party(RaidRequest q)
	{
		return q.party == 1 ? "solo" : "team of " + q.party;
	}

	private JPanel total(String title, RaidPlan plan)
	{
		JPanel p = Ui.column();
		JLabel t = new JLabel(title);
		t.setFont(FontManager.getRunescapeBoldFont());
		t.setForeground(ColorScheme.BRAND_ORANGE);
		Ui.add(p, t);
		// a plus when something can't be killed at all: the real raid would take longer than this
		JLabel big = new JLabel(Ui.time(plan.seconds) + (plan.impossible.isEmpty() ? "" : " +"));
		big.setFont(FontManager.getRunescapeBoldFont().deriveFont(32f));
		big.setForeground(Color.WHITE);
		Ui.add(p, big);
		return p;
	}

	/** Total time of the best plan. */
	JPanel summary(RaidRequest q, RaidPlan p)
	{
		JPanel out = Ui.column();
		Ui.add(out, total(q.raid.label + ", " + party(q), p));
		int slower = (int) Math.round(p.seconds - p.unlimitedSeconds);
		Ui.add(out, Ui.text("Kill time only: walking, puzzles and phases you can't attack come on top."
			+ (slower > 0 ? " Perfect gear for every fight, with no limits, would be " + Ui.time(slower) + " faster." : "")));
		int most = p.biggestSwitch();
		if (most > q.options.maxSwitch)
		{
			Ui.add(out, Ui.text(warn("Your overrides need a " + most + "-item switch, more than the " + q.options.maxSwitch + " you allowed.")));
		}
		impossible(out, p);
		return out;
	}

	/** Everything to pack for the best plan. */
	JPanel bring(RaidRequest q, RaidPlan p, String assumes, Consumer<List<Gear>> showInBank)
	{
		JPanel out = Ui.column();
		// a tab per style
		CardLayout cards = new CardLayout();
		JPanel deck = new JPanel(cards);
		JPanel tabs = new JPanel(new GridLayout(1, 0, 4, 0));
		ButtonGroup group = new ButtonGroup();
		for (Map.Entry<Group, Loadout> e : p.setups.entrySet())
		{
			JToggleButton b = new JToggleButton(e.getKey().label);
			b.setFont(Ui.small());
			b.setForeground(Ui.color(e.getKey()));
			b.addActionListener(a -> cards.show(deck, e.getKey().name()));
			group.add(b);
			tabs.add(b);
			deck.add(setup(q, p, e.getKey()), e.getKey().name());
			if (e.getKey() == p.worn)
			{
				b.setSelected(true);
			}
		}
		if (p.worn != null)
		{
			cards.show(deck, p.worn.name());
		}
		Ui.add(out, tabs);
		Ui.add(out, deck);

		if (!p.extras.isEmpty())
		{
			heading(out, "Extras for single rooms");
			for (RaidPlan.Extra x : p.extras)
			{
				String why = String.join(", ", x.usedOn);
				Ui.add(out, item(x.item, "<b>" + Ui.escape(x.item.displayName) + "</b>" + (x.ammo == null ? "" : " + " + Ui.escape(x.ammo.displayName))
					+ "<br>" + Ui.escape(why) + (x.required ? " (nothing else works)" : ", saves " + Ui.time(x.saves))));
			}
		}
		heading(out, "Ammo slot");
		Ui.add(out, Ui.text(Ui.escape(p.ammoNote)));
		if (!p.specs.isEmpty())
		{
			heading(out, "Special attacks");
			for (RaidPlan.SpecItem x : p.specs)
			{
				Ui.add(out, item(x.weapon, "<b>" + Ui.escape(x.weapon.displayName) + "</b>" + (x.carried ? "" : " (its own slot)")
					+ "<br>" + Ui.escape(String.join(", ", x.usedOn)) + ", saves " + Ui.time(x.saves)));
			}
			boolean core = p.downs.stream().anyMatch(d -> d.swings.stream().anyMatch(x -> x.spec));
			Ui.add(out, Ui.text("Click a monster to see which to use and how often. Already in the total above."
				+ (core && q.options.adrenaline ? " Take the Power supplies: the core counts on liquid adrenaline." : "")));
		}

		List<Gear> carry = p.inventory;
		heading(out, "Inventory: " + carry.size() + " of 28 slots");
		Ui.add(out, icons(carry));
		if (p.book != null)
		{
			String book = p.book.name().toLowerCase();
			Ui.add(out, Ui.text("Spellbook: " + Character.toUpperCase(book.charAt(0)) + book.substring(1) + "."));
			runes(out, p);
		}
		JButton bank = new JButton("Show in bank");
		bank.setFont(Ui.small());
		bank.setToolTipText("Opens a bank tab with everything in this plan");
		bank.addActionListener(e -> showInBank.accept(withRunes(p)));
		gap(out);
		Ui.add(out, bank);

		gap(out);
		Ui.add(out, Ui.text("Assumes " + Ui.escape(assumes) + "."));
		return out;
	}

	private static List<Gear> withRunes(RaidPlan p)
	{
		List<Gear> out = p.allItems();
		p.pouchRunes.forEach(r -> out.add(r.item()));
		return out;
	}

	/** The runes to bring, and what they take. */
	private static void runes(JPanel out, RaidPlan p)
	{
		String loose = p.looseRunes.stream().map(Object::toString).collect(Collectors.joining(", "));
		if (p.pouch != null)
		{
			Ui.add(out, Ui.text("<b>" + p.pouch.item.displayName + "</b>: " + p.pouchRunes.stream().map(Object::toString).collect(Collectors.joining(", "))
				+ (loose.isEmpty() ? "." : ".<br>" + warn("Doesn't fit in it: " + loose + ".") + " Each takes a slot of its own.")));
		}
		else if (!loose.isEmpty())
		{
			Ui.add(out, Ui.text("Runes: " + loose + ".<br>" + warn("No rune pouch found, so each takes a slot.")));
		}
	}

	/** Total time of the gear you're carrying, next to the best plan. */
	JPanel carriedSummary(RaidRequest q, RaidPlan now, RaidPlan best)
	{
		JPanel out = Ui.column();
		Ui.add(out, total("Your gear right now", now));
		Ui.add(out, Ui.text(Ui.escape(q.raid.label) + ", " + party(q)));
		double slower = best == null ? 0 : now.seconds - best.seconds;
		String plan = best == null ? "" : "The best " + (q.options.maxSwitch >= RaidPlanner.Options.FULL ? "" : q.options.maxSwitch + "-way ")
			+ "plan from your bank takes " + Ui.time(best.seconds);
		String verdict = best == null ? "" : !now.impossible.isEmpty() ? plan + " and kills everything."
			: slower > 1 ? plan + ", which is " + Ui.time(slower) + " faster." : "That's as fast as the best plan from your bank.";
		Ui.add(out, Ui.text(verdict + " Kill time only: walking, puzzles and phases you can't attack come on top."));
		impossible(out, now);
		return out;
	}

	/** What the best plan has that you aren't carrying. */
	JPanel missing(RaidRequest q, RaidPlan now, RaidPlan best, List<Gear> carried, Gear darts, String assumes)
	{
		JPanel out = Ui.column();
		boolean asGood = best == null || (now.impossible.isEmpty() && now.seconds - best.seconds <= 1);
		if (asGood)
		{
			Ui.add(out, Ui.text("Nothing: you're carrying gear as good as the best plan."));
		}
		else
		{
			List<Gear> missing = new ArrayList<>();
			for (Gear g : best.allItems())
			{
				boolean dart = g.name().endsWith(" dart");
				if (!dart && carried.stream().noneMatch(c -> c.stats.id == g.stats.id))
				{
					missing.add(g);
				}
			}
			if (!missing.isEmpty())
			{
				heading(out, "In the best plan, not on you");
				Ui.add(out, icons(missing));
			}
		}
		if (darts != null && now.kills.stream().anyMatch(k -> k.loadout.weapon().name().contains("blowpipe")))
		{
			Ui.add(out, Ui.text("Your blowpipe is assumed to hold " + Ui.escape(darts.displayName) + "s."));
		}
		gap(out);
		Ui.add(out, Ui.text("Uses the best you can put on for each fight, however many items that takes. Assumes " + Ui.escape(assumes) + "."));
		return out;
	}

	private void impossible(JPanel out, RaidPlan p)
	{
		if (!p.impossible.isEmpty())
		{
			List<String> names = new ArrayList<>();
			for (Fight f : p.impossible)
			{
				names.add(f.part.name);
			}
			Ui.add(out, Ui.text(warn("Nothing here can hurt: " + Ui.escape(String.join(", ", names)) + ". Not in the total.")));
		}
	}

	/** The exact gear for one monster: what's worn, how to attack and how long it takes. */
	JPanel fight(RaidRequest q, RaidPlan p, RaidPlan.Kill k)
	{
		Loadout l = p.wornFor(k);
		JPanel out = Ui.column();
		JPanel holder = new JPanel(new FlowLayout(FlowLayout.CENTER, 0, 0));
		EquipmentGrid grid = new EquipmentGrid(l, q.readGear ? Collections.emptyMap() : q.options.locks.getOrDefault(k.group, Collections.emptyMap()),
			itemManager, spriteManager);
		Map<Gear, String> specs = new LinkedHashMap<>();
		p.specs(k).forEach((g, n) -> specs.put(g, "Special attack: " + g.displayName + " x" + n));
		SpecIcons.add(grid, specs, specColor, itemManager);
		holder.add(grid);
		Ui.add(out, holder);

		String weapon = "<b>" + Ui.escape(l.weapon().displayName) + "</b>";
		String attack = k.loadout.spell != null ? Ui.escape(k.loadout.spell.displayName) + " with " + weapon
			: weapon + ", " + Ui.escape(k.loadout.style.name.toLowerCase());
		Ui.add(out, Ui.text("<font color='" + hex(Ui.color(k.group)) + "'>" + k.group.label + "</font>: " + attack
			+ (k.fight.part.provided != null ? " (you get it in the raid)" : ""), FIGHT_WRAP));
		Ui.add(out, Ui.text(String.format("%.1f dps, %.0f%% accuracy, max hit %d", k.eval.dps, k.eval.accuracy * 100, k.eval.maxHit), FIGHT_WRAP));
		Ui.add(out, Ui.text(Ui.escape(health(q, p, k)), FIGHT_WRAP));

		List<Gear> off = p.takeOff(k);
		if (!off.isEmpty())
		{
			Ui.add(out, Ui.text("<font color='" + hex(ColorScheme.BRAND_ORANGE) + "'>Take off</font>: "
				+ Ui.escape(off.stream().map(g -> g.displayName).collect(java.util.stream.Collectors.joining(", ")))
				+ ". It only makes you hit less here. Keep a space free for it.", FIGHT_WRAP));
		}
		if (!k.betterOff.isEmpty())
		{
			Ui.add(out, Ui.text("<font color='" + hex(ColorScheme.BRAND_ORANGE) + "'>Optional</font>: one more click to take off "
				+ Ui.escape(k.betterOff.entrySet().stream().map(e -> e.getKey().displayName + " saves " + Ui.time(e.getValue()))
					.collect(java.util.stream.Collectors.joining(", or "))) + ". Not in the total.", FIGHT_WRAP));
		}
		if (!k.specs.isEmpty())
		{
			Ui.add(out, Ui.text(specs(k), FIGHT_WRAP));
		}
		if (k.fight.part.core)
		{
			for (int i = 0; i < p.downs.size(); i++)
			{
				Ui.add(out, Ui.text(down(i, p.downs.get(i)), FIGHT_WRAP));
			}
		}

		JLabel note = Ui.text(Ui.escape(k.fight.room.note), FIGHT_WRAP);
		note.setForeground(ColorScheme.LIGHT_GRAY_COLOR.darker());
		Ui.add(out, note);
		return out;
	}

	/** "Specs: Dragon warhammer x1, then Dragon dagger x2 (saves 0:14)". */
	private static String specs(RaidPlan.Kill k)
	{
		List<String> parts = new ArrayList<>();
		for (RaidPlan.SpecUse u : k.specs)
		{
			parts.add("<b>" + Ui.escape(u.weapon.displayName) + "</b> x" + u.count + (u.lowersDefence ? " to lower Defence" : "")
				+ (u.group == k.group ? "" : " in your " + u.group.label.toLowerCase() + " gear"));
		}
		int bars = k.fight.part.bars ? (int) k.fight.part.count : 1;
		return "<font color='" + hex(ColorScheme.BRAND_ORANGE) + "'>Specs</font>" + (bars > 1 ? " (over all " + bars + " phases)" : "") + ": "
			+ String.join(", then ", parts) + (k.specSaves > 0 ? ". Saves " + Ui.time(k.specSaves) + "." : ".");
	}

	/** What to do on the core each time the Warden goes down. */
	private static String down(int i, RaidPlan.Down d)
	{
		List<String> parts = new ArrayList<>();
		for (RaidPlan.Swing s : d.swings)
		{
			parts.add("<b>" + Ui.escape(s.weapon.displayName) + "</b> " + (s.spec ? "spec" : "hit") + " x" + s.count);
		}
		return "<font color='" + hex(ColorScheme.BRAND_ORANGE) + "'>Down " + (i + 1) + "</font>: " + String.join(", then ", parts)
			+ (d.done >= 1 ? (d.tight ? ". Core destroyed, " + warn("but only just: lose a hit and it takes another down.") : ". Core destroyed.") : ". Core at " + Math.round(100 - 100 * d.done) + "%.");
	}

	private static String health(RaidRequest q, RaidPlan p, RaidPlan.Kill k)
	{
		RaidPart part = k.fight.part;
		String hp = k.fight.target.fullHp + " hp";
		String share = q.party > 1 ? ", with your team of " + q.party : "";
		if (k.fight.room.timeShared)
		{
			return hp + " shared by all his forms, " + Ui.time(k.seconds) + " on this one" + share;
		}
		if (part.downs)
		{
			int n = p.downs.size();
			return hp + " per down, " + Ui.time(k.seconds) + " in all" + (n > 0 ? " (" + n + (n > 1 ? " downs" : " down") + " to destroy the core)" : "") + share;
		}
		if (part.core && !p.downs.isEmpty())
		{
			return "It takes your team " + Math.round(k.fight.target.fullHp * part.count) + " damage to destroy it. It's open for " + Ui.time(k.seconds) + " over " + p.downs.size()
				+ (p.downs.size() > 1 ? " downs" : " down") + share;
		}
		return hp + (part.several() ? " each, " + (int) part.count + " of them: " + Ui.time(k.seconds) + " in all"
			: part.count > 1 ? " and " + Math.round(part.count * 100 - 100) + "% healed back: " + Ui.time(k.seconds)
			: part.count < 1 ? ", " + Math.round(part.count * 100) + "% of it here: " + Ui.time(k.seconds) : ": " + Ui.time(k.seconds)) + share;
	}

	/** One style's tab: the worn equipment, and what changing into it takes. */
	private JPanel setup(RaidRequest q, RaidPlan p, Group g)
	{
		Loadout l = p.setups.get(g);
		JPanel tab = Ui.column();
		tab.setBorder(BorderFactory.createEmptyBorder(6, 0, 4, 0));
		JPanel holder = new JPanel(new FlowLayout(FlowLayout.CENTER, 0, 0));
		holder.add(new EquipmentGrid(l, q.options.locks.getOrDefault(g, Collections.emptyMap()), itemManager, spriteManager));
		Ui.add(tab, holder);
		if (g == p.worn)
		{
			Ui.add(tab, Ui.text("<b>Walk in wearing this.</b>"));
		}
		for (Map.Entry<Group, Loadout> from : p.setups.entrySet())
		{
			if (from.getKey() == g)
			{
				continue;
			}
			List<String> items = new ArrayList<>();
			for (int s = 0; s < Slots.COUNT; s++)
			{
				if (s != Slots.AMMO && l.get(s) != null && l.get(s) != from.getValue().get(s))
				{
					items.add(l.get(s).displayName);
				}
				else if (RaidPlan.comesOff(from.getValue(), l, s))
				{
					items.add("take off " + from.getValue().get(s).displayName);
				}
			}
			Ui.add(tab, Ui.text("<font color='" + hex(Ui.color(from.getKey())) + "'>From " + from.getKey().label.toLowerCase() + "</font> ("
				+ items.size() + "): " + Ui.escape(String.join(", ", items))));
		}
		return tab;
	}

	private JPanel item(Gear g, String html)
	{
		JPanel row = new JPanel(new BorderLayout(6, 0));
		JLabel icon = new JLabel();
		icon.setPreferredSize(new Dimension(36, 32));
		itemManager.getImage(g.displayId).addTo(icon);
		row.add(icon, BorderLayout.WEST);
		row.add(Ui.text(html, 118), BorderLayout.CENTER);
		row.setBorder(BorderFactory.createEmptyBorder(2, 0, 2, 0));
		return row;
	}

	/** Item icons four to a row, like the inventory. */
	private JPanel icons(List<Gear> items)
	{
		JPanel grid = new JPanel(new GridLayout(0, 4, 4, 4));
		grid.setBackground(ColorScheme.DARKER_GRAY_COLOR);
		grid.setBorder(BorderFactory.createEmptyBorder(4, 4, 4, 4));
		for (Gear g : items)
		{
			JLabel l = new JLabel();
			l.setHorizontalAlignment(JLabel.CENTER);
			l.setPreferredSize(new Dimension(36, 34));
			l.setToolTipText(g.displayName);
			itemManager.getImage(g.displayId).addTo(l);
			grid.add(l);
		}
		for (int i = items.size(); i < 4; i++)
		{
			grid.add(new JLabel());
		}
		return grid;
	}

	private static void heading(JPanel out, String text)
	{
		JLabel l = new JLabel(text);
		l.setFont(FontManager.getRunescapeBoldFont());
		l.setForeground(Color.WHITE);
		l.setBorder(BorderFactory.createEmptyBorder(8, 0, 2, 0));
		Ui.add(out, l);
	}

	private static void gap(JPanel out)
	{
		Component c = javax.swing.Box.createVerticalStrut(6);
		out.add(c);
	}
}
