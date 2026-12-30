package com.rbis.calc;

import com.bisfinder.calc.DpsCalc;
import com.bisfinder.calc.Gear;
import com.bisfinder.calc.Loadout;
import com.bisfinder.calc.Optimizer.Group;
import com.bisfinder.calc.Slots;
import com.bisfinder.calc.Spell;
import java.util.ArrayList;
import java.util.Collection;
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
		/** Special attacks to open with, in order (already in {@link #seconds}). */
		public List<SpecUse> specs = new ArrayList<>();
		/** Seconds those save. */
		public double specSaves;
		/** Items that stay on only because the switches run out: the seconds each would save if you took it off anyway. */
		public final Map<Gear, Double> betterOff = new java.util.LinkedHashMap<>();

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

	/** A special attack to use on a boss, one or more times. */
	public static final class SpecUse
	{
		public final Gear weapon;
		public final Group group;
		/** Everything worn for it. */
		public final Loadout loadout;
		public final int count;
		public final boolean lowersDefence;

		SpecUse(Gear weapon, Group group, Loadout loadout, int count, boolean lowersDefence)
		{
			this.weapon = weapon;
			this.group = group;
			this.loadout = loadout;
			this.count = count;
			this.lowersDefence = lowersDefence;
		}
	}

	/** Attacks on the Warden's core: a special attack or normal hits, some number of times. */
	public static final class Swing
	{
		public final Gear weapon;
		public final Group group;
		public final Loadout loadout;
		public final int count;
		public final boolean spec;

		Swing(Gear weapon, Group group, Loadout loadout, int count, boolean spec)
		{
			this.weapon = weapon;
			this.group = group;
			this.loadout = loadout;
			this.count = count;
			this.spec = spec;
		}
	}

	/** One time the Warden goes down: what to hit its core with, in order. */
	public static final class Down
	{
		public final List<Swing> swings;
		/** How much of the core is gone by the end of it (1 = destroyed). */
		public final double done;
		/** The core only just goes: a few ticks lost and it takes another down. */
		public final boolean tight;

		Down(List<Swing> swings, double done, boolean tight)
		{
			this.tight = tight;
			this.swings = swings;
			this.done = done;
		}
	}

	/** A special attack weapon the plan uses, and what that's worth over the raid. */
	public static final class SpecItem
	{
		public final Gear weapon;
		/** Along for its normal attacks anyway, so it takes no slot of its own. */
		public final boolean carried;
		public final double saves;
		public final List<String> usedOn = new ArrayList<>();

		SpecItem(Gear weapon, boolean carried, double saves)
		{
			this.weapon = weapon;
			this.carried = carried;
			this.saves = saves;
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
	/** The special attack weapons in use, the most useful first. */
	public final List<SpecItem> specs = new ArrayList<>();
	/** The phase 2 Warden, down by down (empty when it isn't part of the plan). */
	public List<Down> downs = new ArrayList<>();
	/** Spellbook the plan casts from, or null if it needs no spells. */
	public Spell.Book book;
	/** The rune pouch to bring for those spells, or null if there are none or you have no pouch. */
	public RunePouch pouch;
	/** The runes to put in it, and the ones that need a slot of their own. */
	public final List<Rune> pouchRunes = new ArrayList<>();
	public final List<Rune> looseRunes = new ArrayList<>();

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
	 * on are left out; a room done in one style has everything worn there. The ammo slot is never included, and neither is a
	 * weapon that's only there for its special attack (see {@link #specWeapons}).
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
			outline(out, used, k.group, k.loadout, false);
			k.specs.forEach(u -> outline(out, used, u.group, u.loadout, true));
			if (k.fight.part.core)
			{
				downs.forEach(d -> d.swings.forEach(x -> outline(out, used, x.group, x.loadout, x.spec)));
			}
		}
		if (used.size() > 1)
		{
			out.values().removeIf(used::equals);
		}
		return out;
	}

	/** The weapons to do a special attack with in a fight's room, by plain name. */
	public Set<String> specWeapons(Kill kill)
	{
		Set<String> out = new java.util.HashSet<>();
		for (Kill k : kills)
		{
			if (k.fight.room.place.equals(kill.fight.room.place))
			{
				specs(k).keySet().forEach(g -> out.add(g.name()));
			}
		}
		return out;
	}

	/** The weapons to do a special attack with in one fight, and how often. */
	public Map<Gear, Integer> specs(Kill k)
	{
		Map<Gear, Integer> out = new java.util.LinkedHashMap<>();
		k.specs.forEach(u -> out.merge(u.weapon, u.count, Integer::sum));
		if (k.fight.part.core)
		{
			downs.forEach(d -> d.swings.stream().filter(x -> x.spec).forEach(x -> out.merge(x.weapon, x.count, Integer::sum)));
		}
		return out;
	}

	private static void outline(Map<String, Set<Group>> out, Set<Group> used, Group group, Loadout l, boolean spec)
	{
		used.add(group);
		for (int s = 0; s < Slots.COUNT; s++)
		{
			if (l.get(s) != null && s != Slots.AMMO && !(spec && s == Slots.WEAPON))
			{
				out.computeIfAbsent(l.get(s).name(), n -> EnumSet.noneOf(Group.class)).add(group);
			}
		}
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
	 * The items to click when changing between two setups, whichever way takes more. Taking something off is a click too,
	 * except a shield coming off for a two-hander. The ammo slot never counts: ammo stays on all raid.
	 */
	public static int switchItems(Loadout a, Loadout b)
	{
		int to = 0;
		int back = 0;
		for (int s = 0; s < Slots.COUNT; s++)
		{
			if (s != Slots.AMMO && a.get(s) != b.get(s))
			{
				to += b.get(s) != null || comesOff(a, b, s) ? 1 : 0;
				back += a.get(s) != null || comesOff(b, a, s) ? 1 : 0;
			}
		}
		return Math.max(to, back);
	}

	/** Whether changing from one setup to another means taking off what's in a slot, with nothing to put on there instead. */
	public static boolean comesOff(Loadout from, Loadout to, int slot)
	{
		return slot != Slots.AMMO && from.get(slot) != null && to.get(slot) == null
			&& !(slot == Slots.SHIELD && to.weapon() != null && to.weapon().stats.twoHanded());
	}

	/** Slots of armour that some setup leaves empty and another fills: each needs a free inventory space while it's off. */
	static int takenOff(Collection<Loadout> setups)
	{
		int n = 0;
		for (int s = 0; s < Slots.COUNT; s++)
		{
			boolean off = false;
			for (Loadout to : setups)
			{
				for (Loadout from : setups)
				{
					off |= s != Slots.SHIELD && from != null && to != null && comesOff(from, to, s);
				}
			}
			n += off ? 1 : 0;
		}
		return n;
	}

	/** What the other styles wear that has to come off for a fight, because it would only make you hit less. */
	public List<Gear> takeOff(Kill k)
	{
		List<Gear> out = new ArrayList<>();
		for (Loadout l : setups.values())
		{
			for (int s = 0; s < Slots.COUNT; s++)
			{
				if (s != Slots.SHIELD && comesOff(l, k.loadout, s))
				{
					addOnce(out, l.get(s));
				}
			}
		}
		return out;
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
		return out;
	}

	/** Puts the special attacks into the times. Call after {@link #total}. */
	void use(Specials.Outcome o, Map<Kill, Integer> order)
	{
		order.forEach((k, i) ->
		{
			k.seconds *= o.factor[i];
			k.specs = new ArrayList<>(o.uses.get(i));
			k.specSaves = o.saves[i];
		});
		seconds -= o.saved;
		downs = o.downs;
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
