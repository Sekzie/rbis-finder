package com.rbis.calc;

import com.bisfinder.calc.DpsCalc;
import com.bisfinder.calc.Gear;
import com.bisfinder.calc.Loadout;
import com.bisfinder.calc.Optimizer.Group;
import com.bisfinder.calc.Slots;
import com.bisfinder.calc.Spell;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** What to bring to a raid and how long the killing takes with it. Also used for the gear you're carrying right now. */
public final class RaidPlan
{
	/** One fight: the gear used and how long it takes. */
	public static final class Kill
	{
		public final Fight fight;
		public final Group group;
		public final Loadout loadout;
		public final DpsCalc.Eval eval;
		/** Seconds for your share of it (in a time-shared room: the time spent on this form). */
		public double seconds;

		Kill(Fight fight, Group group, Loadout loadout, DpsCalc.Eval eval, double seconds)
		{
			this.fight = fight;
			this.group = group;
			this.loadout = loadout;
			this.eval = eval;
			this.seconds = seconds;
		}
	}

	/** An item carried for particular rooms, on top of the style switches. */
	public static final class Extra
	{
		public final Gear item;
		/** Ammo it needs that nothing else in the plan fires, or null. */
		public final Gear ammo;
		/** Something can't be killed at all without it (a pickaxe for the Guardians). */
		public final boolean required;
		/** Seconds it saves over the raid (0 when required). */
		public double saves;
		/** The fights it's used on. */
		public final List<String> usedOn = new ArrayList<>();

		Extra(Gear item, Gear ammo, boolean required)
		{
			this.item = item;
			this.ammo = ammo;
			this.required = required;
		}
	}

	/** A special attack weapon worth bringing: what one spec on each boss saves. */
	public static final class SpecTip
	{
		public final Gear weapon;
		/** Already part of the plan, so it takes no extra slot. */
		public final boolean carried;
		public final double saves;
		public final List<String> bosses;

		SpecTip(Gear weapon, boolean carried, double saves, List<String> bosses)
		{
			this.weapon = weapon;
			this.carried = carried;
			this.saves = saves;
			this.bosses = bosses;
		}
	}

	/** The main setup of each style in use (empty when evaluating carried gear). */
	public final Map<Group, Loadout> setups = new EnumMap<>(Group.class);
	/** The style to walk in wearing: the one that leaves the least in your inventory. */
	public Group worn;
	public final List<Extra> extras = new ArrayList<>();
	/** Gear carried in the inventory, in the order it's needed. */
	public final List<Gear> inventory = new ArrayList<>();
	public final List<Kill> kills = new ArrayList<>();
	/** Fights nothing in the plan can hurt. */
	public final List<Fight> impossible = new ArrayList<>();
	/** Total kill time in seconds. */
	public double seconds;
	/** The same raid with every fight in its own best gear, no limits (0 = not worked out). */
	public double unlimitedSeconds;
	/** Where the ammo goes, and why. */
	public String ammoNote = "";
	/** Ammo kept inside Dizana's quiver, or null. */
	public Gear quiverAmmo;
	public SpecTip specTip;
	/** Spellbook the plan casts from, or null if it needs no spells. */
	public Spell.Book book;

	/** The fight against one monster, or null if it isn't in the plan (left out, or nothing can hurt it). */
	public Kill kill(String room, String part)
	{
		for (Kill k : kills)
		{
			if (k.fight.room.name.equals(room) && k.fight.part.name.equals(part))
			{
				return k;
			}
		}
		return null;
	}

	/**
	 * The gear on you during a fight. Same as its loadout, except that arrows or bolts kept in Dizana's quiver leave the
	 * ammo slot to whatever is worn there.
	 */
	public Loadout wornFor(Kill k)
	{
		Loadout l = k.loadout.copy();
		if (quiverAmmo != null && l.get(Slots.AMMO) == quiverAmmo && worn != null)
		{
			l.set(Slots.AMMO, setups.get(worn).get(Slots.AMMO));
		}
		return l;
	}

	/**
	 * The items to outline for a fight's room and the styles they're worn for, by the item's plain name: a trident becomes a
	 * different item after its first cast, and has to stay recognised. With several styles, items every one of them keeps
	 * on are left out; a room done in one style has everything worn there. The ammo slot is never included.
	 */
	public Map<String, Set<Group>> switches(Kill kill)
	{
		Set<Group> used = EnumSet.noneOf(Group.class);
		Map<String, Set<Group>> out = new HashMap<>();
		for (Kill k : kills)
		{
			if (!k.fight.room.place.equals(kill.fight.room.place))
			{
				continue;
			}
			used.add(k.group);
			for (int s = 0; s < Slots.COUNT; s++)
			{
				Gear g = k.loadout.get(s);
				if (g != null && s != Slots.AMMO)
				{
					out.computeIfAbsent(g.name(), n -> EnumSet.noneOf(Group.class)).add(k.group);
				}
			}
		}
		if (used.size() > 1)
		{
			out.values().removeIf(used::equals);
		}
		return out;
	}

	/** The most items any switch between two styles takes. */
	public int biggestSwitch()
	{
		int most = 0;
		for (Loadout a : setups.values())
		{
			for (Loadout b : setups.values())
			{
				most = Math.max(most, switchItems(a, b));
			}
		}
		return most;
	}

	/**
	 * The items to click when changing between two setups, whichever way takes more. A shield coming off for a two-hander
	 * is free, putting it back on isn't. The ammo slot never counts: ammo stays on all raid.
	 */
	public static int switchItems(Loadout a, Loadout b)
	{
		int to = 0;
		int back = 0;
		for (int s = 0; s < Slots.COUNT; s++)
		{
			if (s != Slots.AMMO && a.get(s) != b.get(s))
			{
				to += b.get(s) != null ? 1 : 0;
				back += a.get(s) != null ? 1 : 0;
			}
		}
		return Math.max(to, back);
	}

	/** Every item in the plan, worn and carried. */
	public List<Gear> allItems()
	{
		List<Gear> out = new ArrayList<>();
		Loadout w = worn == null ? null : setups.get(worn);
		for (int s = 0; w != null && s < Slots.COUNT; s++)
		{
			addOnce(out, w.get(s));
		}
		inventory.forEach(g -> addOnce(out, g));
		addOnce(out, quiverAmmo);
		for (Loadout l : setups.values())
		{
			addOnce(out, l.loadedDart());
		}
		if (specTip != null)
		{
			addOnce(out, specTip.weapon);
		}
		return out;
	}

	static void addOnce(List<Gear> list, Gear g)
	{
		if (g != null && !list.contains(g))
		{
			list.add(g);
		}
	}

	/**
	 * Adds up the kills. In a time-shared room each form is up for the same time, so the damage of all forms adds up:
	 * the seconds of its kills are turned from "time to kill it all in this form" into the time actually spent on the form.
	 */
	void total(List<Fight> fights)
	{
		seconds = 0;
		Map<RaidRoom, List<Kill>> shared = new java.util.LinkedHashMap<>();
		for (Kill k : kills)
		{
			if (k.fight.room.timeShared)
			{
				shared.computeIfAbsent(k.fight.room, r -> new ArrayList<>()).add(k);
			}
			else
			{
				seconds += k.seconds;
			}
		}
		for (Map.Entry<RaidRoom, List<Kill>> e : shared.entrySet())
		{
			double rate = 0;
			for (Kill k : e.getValue())
			{
				rate += 1 / k.seconds;
			}
			for (Kill k : e.getValue())
			{
				k.seconds = 1 / rate;
			}
			// forms nothing here can hurt still take their turn
			seconds += e.getKey().parts.size() / rate;
		}
	}
}
