package com.rbis.calc;

import com.bisfinder.calc.CombatStyle;
import com.bisfinder.calc.DpsCalc;
import com.bisfinder.calc.Gear;
import com.bisfinder.calc.Loadout;
import com.bisfinder.calc.Optimizer.Group;
import com.bisfinder.calc.PlayerSetup;
import com.bisfinder.calc.Slots;
import com.bisfinder.calc.Spell;
import com.bisfinder.calc.Target;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * How long each fight of the raid takes in a given loadout, picking the best attack style and spell for each one.
 * Results are remembered, since the planner asks about the same loadout again and again. Safe to use from several threads.
 */
final class Rater
{
	/** Seconds charged for something the gear can't hurt at all: far worse than any real kill, but still comparable. */
	static final double CANT_KILL = 1800;
	/** The highest Magic level without spells that use wrath runes. */
	static final int NO_WRATH = 80;

	private static final double SECONDS_PER_TICK = 0.6;

	final List<Fight> fights;
	private final PlayerSetup player;
	private final List<Spell> spells = new ArrayList<>();
	/** Weapons the raid provides, by name. */
	private final Map<String, Gear> provided;
	private final Map<Long, double[]> cache = new ConcurrentHashMap<>();
	/** The runes to carry for each fight, for the loadouts in {@link #cache}. */
	private final Map<Long, int[]> runes = new ConcurrentHashMap<>();
	private final Map<Long, Double> dps = new ConcurrentHashMap<>();
	private final Map<String, List<CombatStyle>> styles = new HashMap<>();
	/** Fights a style is worth trying on (see {@link #limitTo}); null = all of them. */
	private Map<Group, boolean[]> relevant;

	/**
	 * @param book  the spellbook to cast from (the whole raid is done on one), or null for any
	 * @param wrath whether spells that use wrath runes are allowed
	 * @param not   other spells to leave out
	 */
	Rater(List<Fight> fights, PlayerSetup player, Spell.Book book, boolean wrath, Collection<Spell> not, Map<String, Gear> provided)
	{
		this.fights = fights;
		this.player = player;
		this.provided = provided;
		for (Spell s : spells(player.baseMagic, wrath))
		{
			if ((book == null || s.book == book) && !not.contains(s))
			{
				spells.add(s);
			}
		}
	}

	/** The spells worth casting at a Magic level. */
	static List<Spell> spells(int magic, boolean wrath)
	{
		List<Spell> out = new ArrayList<>(Spell.candidates(magic, true, true));
		if (!wrath && out.removeIf(Rune::wrath))
		{
			// the best elemental spells below those
			for (Spell s : Spell.candidates(NO_WRATH, false, false))
			{
				if (s.element != null && !out.contains(s))
				{
					out.add(s);
				}
			}
		}
		return out;
	}

	/** Skips fights a style could never be the best choice for. Call before sharing between threads. */
	void limitTo(Map<Group, boolean[]> relevant)
	{
		this.relevant = relevant;
		cache.clear();
		runes.clear();
	}

	static boolean matches(CombatStyle.Type t, Group g)
	{
		return g == Group.RANGED ? t == CombatStyle.Type.RANGED : g == Group.MAGIC ? t == CombatStyle.Type.MAGIC : t.melee();
	}

	/** The weapon's attack styles of this combat style. */
	List<CombatStyle> styles(Gear weapon, Group g)
	{
		String key = weapon.stats.category() + "|" + g;
		synchronized (styles)
		{
			return styles.computeIfAbsent(key, k ->
			{
				List<CombatStyle> out = new ArrayList<>();
				for (CombatStyle s : CombatStyle.forCategory(weapon.stats.category()))
				{
					if (matches(s.type, g))
					{
						out.add(s);
					}
				}
				return out;
			});
		}
	}

	/** Seconds each fight takes (your share of it) in this loadout; {@link #CANT_KILL} where it does nothing. */
	double[] times(Loadout l, Group g)
	{
		long key = key(l, g);
		double[] t = cache.get(key);
		if (t == null)
		{
			t = new double[fights.size()];
			int[] need = new int[t.length];
			boolean[] use = relevant == null ? null : relevant.get(g);
			for (int i = 0; i < t.length; i++)
			{
				t[i] = use != null && !use[i] ? CANT_KILL : time(l, g, i, need);
			}
			runes.put(key, need);
			cache.put(key, t);
		}
		return t;
	}

	/** The runes (see {@link Rune}) to carry for the spell this loadout casts on each fight. */
	int[] runes(Loadout l, Group g)
	{
		times(l, g);
		return runes.get(key(l, g));
	}

	/** Seconds one fight takes (your share of it), from the average damage and a small allowance for overkill. */
	private double time(Loadout loadout, Group g, int fight, int[] need)
	{
		Fight f = fights.get(fight);
		if (!f.part.styles.contains(g))
		{
			return CANT_KILL;
		}
		Loadout l = prepared(loadout, f);
		if (l == null)
		{
			return CANT_KILL;
		}
		double best = CANT_KILL;
		for (CombatStyle s : styles(l.weapon(), g))
		{
			l.style = s;
			for (Spell sp : spellsFor(s))
			{
				l.spell = sp;
				DpsCalc.Eval e = DpsCalc.evaluate(l, player, f.target, false, false);
				double t = e.expected > 0 ? quick(e, f.target.hp) * f.share : CANT_KILL;
				if (t < best)
				{
					best = t;
					need[fight] = Rune.needed(sp, l);
				}
			}
		}
		return best;
	}

	/** Kill time without working through every HP: average hits needed, plus the damage the last hit wastes. */
	private static double quick(DpsCalc.Eval e, int hp)
	{
		double hits;
		if (e.accuracy > 0.9999 && Math.abs(e.expected - e.maxHit) < 1e-6)
		{
			hits = Math.ceil((double) hp / e.maxHit);
		}
		else
		{
			hits = Math.max(1 / Math.max(e.accuracy, 1e-6), (hp + e.maxHit / 3.0) / e.expected);
		}
		return hits * e.speed * SECONDS_PER_TICK;
	}

	/** The loadout as used in this fight (with the raid's own weapon where it hands you one); null without a weapon. */
	private Loadout prepared(Loadout loadout, Fight f)
	{
		Loadout l = loadout.copy();
		if (f.part.provided != null)
		{
			Gear w = provided.get(f.part.provided);
			if (w == null)
			{
				return null;
			}
			l.set(Slots.WEAPON, w);
		}
		return l.weapon() == null ? null : l;
	}

	private List<Spell> spellsFor(CombatStyle s)
	{
		if (s.isAutocast())
		{
			return spells;
		}
		List<Spell> none = new ArrayList<>(1);
		none.add(null);
		return none;
	}

	/** The exact numbers for one fight: best style and spell, and the average kill time worked out hit by hit. Null if immune. */
	RaidPlan.Kill explain(Loadout loadout, Group g, int fight)
	{
		Fight f = fights.get(fight);
		if (!f.part.styles.contains(g))
		{
			return null;
		}
		Loadout l = prepared(loadout, f);
		if (l == null)
		{
			return null;
		}
		double best = Double.POSITIVE_INFINITY;
		CombatStyle style = null;
		Spell spell = null;
		for (CombatStyle s : styles(l.weapon(), g))
		{
			l.style = s;
			for (Spell sp : spellsFor(s))
			{
				l.spell = sp;
				DpsCalc.Eval e = DpsCalc.evaluate(l, player, f.target, false, false);
				if (e.expected > 0 && quick(e, f.target.hp) < best)
				{
					best = quick(e, f.target.hp);
					style = s;
					spell = sp;
				}
			}
		}
		if (style == null)
		{
			return null;
		}
		l.style = style;
		l.spell = spell;
		DpsCalc.Eval e = DpsCalc.evaluate(l, player, f.target, false, true);
		return new RaidPlan.Kill(f, g, l, e, DpsCalc.timeToKill(l, player, f.target, e) * f.share);
	}

	/** DPS on a fight's monster at a Defence it may have been lowered to ({@code defence} stands for which one). */
	double dps(Loadout loadout, Group g, int fight, Target t, int defence)
	{
		return dps.computeIfAbsent(mix(mix(key(loadout, g), fight), defence), k ->
		{
			Loadout l = prepared(loadout, fights.get(fight));
			double best = 0;
			for (CombatStyle s : l == null ? new ArrayList<CombatStyle>() : styles(l.weapon(), g))
			{
				l.style = s;
				for (Spell sp : spellsFor(s))
				{
					l.spell = sp;
					best = Math.max(best, DpsCalc.evaluate(l, player, t, false, false).dps);
				}
			}
			return best;
		});
	}

	/** Everything that decides a loadout's damage, mixed into one number. */
	static long key(Loadout l, Group g)
	{
		long h = 1469598103934665603L + g.ordinal();
		for (int s = 0; s < Slots.COUNT; s++)
		{
			Gear x = l.get(s);
			h = mix(h, x == null ? -1 : x.stats.id);
		}
		return mix(h, l.dart == null ? -1 : l.dart.stats.id);
	}

	static long mix(long h, int v)
	{
		h ^= v + 0x9E3779B97F4A7C15L + (h << 6) + (h >>> 2);
		return h * 0xff51afd7ed558ccdL;
	}
}
