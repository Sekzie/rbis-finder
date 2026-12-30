package com.rbis.calc;

import com.bisfinder.calc.DpsCalc;
import com.bisfinder.calc.Gear;
import com.bisfinder.calc.Loadout;
import com.bisfinder.calc.Optimizer;
import com.bisfinder.calc.Optimizer.Group;
import com.bisfinder.calc.PlayerSetup;
import com.bisfinder.calc.Slots;
import com.bisfinder.calc.Spell;
import com.bisfinder.data.Equip;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;

/**
 * Finds the one set of gear that finishes a whole raid fastest.
 *
 * <p>The score is the summed kill time of every fight, so gear that is only great on one short fight loses to gear that is
 * good on the long ones. There is one main setup per combat style; changing between any two of them may take at most
 * {@link Options#maxSwitch} items. On top of that come a few extras for particular rooms (a pickaxe, a salve amulet, a
 * second weapon), each of which has to earn its inventory slot.
 *
 * <p>The search starts from the best setup per style ignoring the limit (with and without gear sets such as void or
 * crystal), then shares slots between styles, cheapest loss first, until every switch is small enough, and finally tries
 * swapping what is shared and what isn't while the total keeps dropping.
 */
public final class RaidPlanner
{
	/** What the player allows. */
	public static final class Options
	{
		/** "Full" for {@link #maxSwitch}: every slot may change. */
		public static final int FULL = 11;

		/** The most items to click when changing from one style to another. */
		public int maxSwitch = 4;
		/** Items for particular rooms besides the style switches (required ones come on top). */
		public int maxExtras = 3;
		/** Seconds of raid time an inventory slot has to save to be worth it. */
		public double minSaving = 3;
		/** Slots the player fixed, per style. */
		public final Map<Group, Map<Integer, Gear>> locks = new EnumMap<>(Group.class);
		/** Fixed ammo (null = best). A blessing here rules out weapons that need the ammo slot. */
		public Gear ammo;
		/** Only ranged weapons that fire nothing from the ammo slot. */
		public boolean freeAmmo;
		/** Darts for a blowpipe (null = best owned). */
		public Gear darts;
		/** Spellbook to cast from; null = whichever is best. */
		public Spell.Book book;
		/** Weapons to bring only for their special attack. */
		public int maxSpecs = 2;
		/** Liquid adrenaline for the Wardens: special attacks cost half during their first two phases. */
		public boolean adrenaline = true;
		/** Allows spells that use wrath runes. */
		public boolean wrath = true;
		/** The rune pouch the player has, or null: then every kind of rune takes a slot. */
		public RunePouch pouch;

		Map<Integer, Gear> locks(Group g)
		{
			return locks.getOrDefault(g, Collections.emptyMap());
		}
	}

	/** Slots besides weapon and ammo, which are what style switches are made of. */
	private static final int[] ARMOUR = {Slots.HEAD, Slots.CAPE, Slots.NECK, Slots.BODY, Slots.SHIELD, Slots.LEGS, Slots.HANDS,
		Slots.FEET, Slots.RING};
	private static final Group[] GROUPS = Group.values();

	/** Gear sets whose effect needs several pieces at once, with the style they help. */
	private static final Object[][] SETS = {
		{Group.MELEE, new String[][]{{"Void melee helm"}, {"Elite void top", "Void knight top"}, {"Elite void robe", "Void knight robe"},
			{"Void knight gloves"}}},
		{Group.MELEE, new String[][]{{"Obsidian helmet"}, {"Obsidian platebody"}, {"Obsidian platelegs"}}},
		{Group.MELEE, new String[][]{{"Inquisitor's great helm"}, {"Inquisitor's hauberk"}, {"Inquisitor's plateskirt"}}},
		{Group.MELEE, new String[][]{{"Blood Moon helm"}, {"Blood Moon chestplate"}, {"Blood Moon tassets"}}},
		{Group.RANGED, new String[][]{{"Void ranger helm"}, {"Elite void top", "Void knight top"}, {"Elite void robe", "Void knight robe"},
			{"Void knight gloves"}}},
		{Group.RANGED, new String[][]{{"Crystal helm"}, {"Crystal body"}, {"Crystal legs"}}},
		{Group.MAGIC, new String[][]{{"Void mage helm"}, {"Elite void top", "Void knight top"}, {"Elite void robe", "Void knight robe"},
			{"Void knight gloves"}}},
	};

	/** Items with effects their stats don't show: never dismissed as "worse than another". */
	private static final String[] SPECIAL = {"Salve amulet", "Void", "Crystal ", "Obsidian", "Inquisitor's", "Blood Moon", "Virtus",
		"Berserker necklace", "Tome of", "Chaos gauntlets", "Confliction gauntlets", "Brimstone ring", "Dizana's"};

	/** Weapons per style that get the full search. */
	private static final int WEAPONS = 9;
	/** Weapons per style the search starts from (the best with free choice of armour). */
	private static final int STARTS = 4;
	/** Starting points that get the slow final polish. */
	private static final int FINALISTS = 24;
	/** Of those, how many get the slow search for special attacks, and how many plans are worked out exactly. */
	private static final int SETTLED = 8;
	private static final int EXACT = 3;
	/** Seconds on one fight that make an extra click worth pointing out. */
	private static final double WORTH_TELLING = 1;
	/** Seconds an armour change may lose without special attacks and still be tried with them. */
	private static final double ARMOUR_LOSS = 20;
	/** A style this many times slower than the best one is never tried on a fight. */
	private static final double HOPELESS = 2.5;

	private final List<Gear> owned;
	private final PlayerSetup player;
	private final List<Fight> fights;
	private final Options opt;
	private final Map<String, Gear> provided;
	private final ExecutorService pool;

	private Rater rater;
	/** The fights each style is worth trying on. */
	private Map<Group, boolean[]> relevant;
	private Specials specials;
	private Gear dart;
	private final Map<Group, Map<Integer, List<Gear>>> armour = new EnumMap<>(Group.class);
	private final Map<Group, List<Weapon>> weapons = new EnumMap<>(Group.class);
	/** The best possible kill time (seconds, your share) per style and fight; infinite where the style can't be used. */
	private final Map<Group, double[]> ideal = new EnumMap<>(Group.class);
	/** Melee and ranged searches, the same for every spellbook. */
	private final Map<String, Future<Optimizer.Result>> anyBook = new HashMap<>();
	/** Best weapon and armour per style and fight without any limits. */
	private final Map<Group, Loadout[]> idealGear = new EnumMap<>(Group.class);

	/** A weapon with the ammo it fires (if any). */
	private static final class Weapon
	{
		final Gear gear;
		final Gear ammo;

		Weapon(Gear gear, Gear ammo)
		{
			this.gear = gear;
			this.ammo = ammo;
		}
	}

	/** A candidate answer: one setup per style in use, plus extras. */
	private static final class Kit
	{
		final Loadout[] core = new Loadout[GROUPS.length];
		final List<RaidPlan.Extra> extras = new ArrayList<>();
		/** Weapons along only for their special attack. */
		final List<Gear> specs = new ArrayList<>();
		double cost = Double.POSITIVE_INFINITY;

		Kit copy()
		{
			Kit k = new Kit();
			for (int i = 0; i < core.length; i++)
			{
				k.core[i] = core[i];
			}
			k.extras.addAll(extras);
			k.specs.addAll(specs);
			k.cost = cost;
			return k;
		}

		Loadout get(Group g)
		{
			return core[g.ordinal()];
		}
	}

	/**
	 * @param owned    everything the player can wear
	 * @param provided weapons the raid itself hands out, by name
	 * @param pool     threads to search on
	 */
	public RaidPlanner(List<Gear> owned, PlayerSetup player, List<Fight> fights, Options opt, Map<String, Gear> provided,
		ExecutorService pool)
	{
		this.owned = owned;
		this.player = player;
		this.fights = fights;
		this.opt = opt;
		this.provided = provided;
		this.pool = pool;
	}

	/** The fastest plan, or null if nothing owned can hurt anything in the raid. */
	public RaidPlan plan() throws InterruptedException
	{
		dart = opt.darts != null ? own(opt.darts) : bestDart(owned);
		// Search with every spellbook allowed first. If that mixes books, settle on the best single one.
		RaidPlan plan = plan(opt.book);
		if (plan == null || opt.book != null)
		{
			return plan;
		}
		Set<Spell.Book> books = booksUsed(plan);
		if (books.size() > 1)
		{
			RaidPlan best = null;
			for (Spell.Book b : books)
			{
				RaidPlan p = plan(b);
				if (p != null && (best == null || worth(p) < worth(best)))
				{
					best = p;
				}
			}
			return best;
		}
		return plan;
	}

	/** A finished plan's seconds plus what its inventory slots are worth: lower is better. */
	private double worth(RaidPlan p)
	{
		return p.seconds + opt.minSaving * (p.inventory.size() + RaidPlan.takenOff(p.setups.values())) + 1e4 * p.impossible.size();
	}

	static Set<Spell.Book> booksUsed(RaidPlan plan)
	{
		Set<Spell.Book> books = EnumSet.noneOf(Spell.Book.class);
		for (RaidPlan.Kill k : plan.kills)
		{
			if (k.loadout.spell != null)
			{
				books.add(k.loadout.spell.book);
			}
		}
		return books;
	}

	private RaidPlan plan(Spell.Book book) throws InterruptedException
	{
		rater = new Rater(fights, player, book, opt.wrath, Collections.emptySet(), provided);
		specials = new Specials(fights, player, rater, dart, opt.adrenaline, provided);
		findIdeal(book);
		for (Group g : GROUPS)
		{
			armour.put(g, new HashMap<>());
			for (int slot : ARMOUR)
			{
				armour.get(g).put(slot, candidates(g, slot));
			}
			weapons.put(g, weaponCandidates(g));
		}
		// the search goes by quick estimates: work the best few out exactly before choosing
		RaidPlan best = null;
		Kit kit = null;
		double cost = Double.POSITIVE_INFINITY;
		for (Kit k : search())
		{
			double over = 1e5 * excess(k);
			RaidPlan p = finish(k);
			double c = worth(p) + over;
			if (c < cost - 1e-6)
			{
				cost = c;
				best = p;
				kit = k;
			}
		}
		return best == null ? null : fewerRunes(kit, best, book);
	}

	/** Runes that don't fit in the pouch cost a slot each: leaves out spells while another does nearly as well without them. */
	private RaidPlan fewerRunes(Kit kit, RaidPlan plan, Spell.Book book) throws InterruptedException
	{
		RaidPlan best = plan;
		Set<Spell> not = EnumSet.noneOf(Spell.class);
		while (!best.looseRunes.isEmpty())
		{
			RaidPlan better = null;
			Spell gone = null;
			Set<Spell> cast = EnumSet.noneOf(Spell.class);
			best.kills.stream().filter(k -> k.loadout.spell != null).forEach(k -> cast.add(k.loadout.spell));
			for (Spell s : cast)
			{
				Set<Spell> without = EnumSet.of(s);
				without.addAll(not);
				rater = new Rater(fights, player, book, opt.wrath, without, provided);
				rater.limitTo(relevant);
				specials = new Specials(fights, player, rater, dart, opt.adrenaline, provided);
				RaidPlan p = finish(kit);
				if (worth(p) < worth(better == null ? best : better) - 1e-6)
				{
					better = p;
					gone = s;
				}
			}
			if (better == null)
			{
				return best;
			}
			best = better;
			not.add(gone);
		}
		return best;
	}

	// ------------------------------------------------------------------ what each fight could be at best

	/** Runs BIS Finder's own search on every fight and style: the unlimited-switches ideal everything is measured against. */
	private void findIdeal(Spell.Book book) throws InterruptedException
	{
		PlayerSetup p = withBook(player, book);
		Map<String, Future<Optimizer.Result>> jobs = new HashMap<>();
		for (Fight f : fights)
		{
			for (Group g : f.part.styles)
			{
				String key = f.part.monster.key() + f.part.provided + g;
				// the spellbook makes no difference to the other styles: those are only worked out once
				(g == Group.MAGIC ? jobs : anyBook).computeIfAbsent(key, k -> pool.submit(() -> bisSearch(owned, p, f, g, opt, opt.wrath, dart, provided)));
			}
		}
		jobs.putAll(anyBook);
		relevant = new EnumMap<>(Group.class);
		for (Group g : GROUPS)
		{
			ideal.put(g, new double[fights.size()]);
			idealGear.put(g, new Loadout[fights.size()]);
			relevant.put(g, new boolean[fights.size()]);
		}
		for (int i = 0; i < fights.size(); i++)
		{
			Fight f = fights.get(i);
			double best = Double.POSITIVE_INFINITY;
			for (Group g : GROUPS)
			{
				Future<Optimizer.Result> job = jobs.get(f.part.monster.key() + f.part.provided + g);
				Optimizer.Result r = f.part.styles.contains(g) && job != null ? get(job) : null;
				ideal.get(g)[i] = r == null || r.ttkSeconds <= 0 ? Double.POSITIVE_INFINITY : r.ttkSeconds * f.share;
				idealGear.get(g)[i] = r == null ? null : r.loadout;
				best = Math.min(best, ideal.get(g)[i]);
			}
			for (Group g : GROUPS)
			{
				relevant.get(g)[i] = ideal.get(g)[i] <= best * HOPELESS && ideal.get(g)[i] < Double.POSITIVE_INFINITY;
			}
		}
		rater.limitTo(relevant);
	}

	private static PlayerSetup withBook(PlayerSetup player, Spell.Book book)
	{
		if (book == null)
		{
			return player;
		}
		PlayerSetup p = copy(player);
		p.ancients = book == Spell.Book.ANCIENT;
		p.arceuus = book == Spell.Book.ARCEUUS;
		return p;
	}

	private static PlayerSetup copy(PlayerSetup player)
	{
		PlayerSetup p = new PlayerSetup();
		try
		{
			for (java.lang.reflect.Field f : PlayerSetup.class.getFields())
			{
				f.set(p, f.get(player));
			}
		}
		catch (IllegalAccessException e)
		{
			throw new IllegalStateException(e);
		}
		return p;
	}

	/** BIS Finder's best setup from this gear for one fight and style (null if it can't be hurt that way). */
	private static Optimizer.Result bisSearch(List<Gear> gear, PlayerSetup p, Fight f, Group g, Options opt, boolean wrath, Gear dart,
		Map<String, Gear> provided)
	{
		if (wrath || g != Group.MAGIC || p.baseMagic <= Rater.NO_WRATH)
		{
			return bisSearch(gear, p, f, g, opt, dart, provided);
		}
		// it always casts the best spells for your level: search as if yours were below wrath runes, and with the strongest
		// spell above that in each of the other books
		PlayerSetup low = copy(p);
		low.baseMagic = Rater.NO_WRATH;
		Optimizer.Result best = bisSearch(gear, low, f, g, opt, dart, provided);
		for (Spell.Book book : Spell.Book.values())
		{
			Spell s = Rater.spells(p.baseMagic, false).stream()
				.filter(x -> x.book == book && x.level > Rater.NO_WRATH && (!x.isDemonbane() || f.target.has("demon")))
				.max(Comparator.comparingInt(x -> x.baseMax)).orElse(null);
			if (s == null || !(book == Spell.Book.ANCIENT ? p.ancients : p.arceuus))
			{
				continue;
			}
			PlayerSetup cast = copy(p);
			cast.spell = s;
			Optimizer.Result r = bisSearch(gear, cast, f, g, opt, dart, provided);
			if (r != null && r.ttkSeconds > 0 && (best == null || best.ttkSeconds <= 0 || r.ttkSeconds < best.ttkSeconds))
			{
				best = r;
			}
		}
		return best;
	}

	private static Optimizer.Result bisSearch(List<Gear> gear, PlayerSetup p, Fight f, Group g, Options opt, Gear dart,
		Map<String, Gear> provided)
	{
		List<Gear> use = gear;
		Gear given = f.part.provided == null ? null : provided.get(f.part.provided);
		if (given != null)
		{
			use = new ArrayList<>(gear);
			use.add(given);
		}
		Optimizer o = new Optimizer(use, p, f.target);
		o.setSpecPlanner(false);
		if (opt != null)
		{
			opt.locks(g).forEach((slot, item) ->
			{
				// a fixed weapon doesn't stop you bringing the pickaxe the Guardians need
				if (slot != Slots.WEAPON || f.part.tool == null)
				{
					o.lock(slot, item);
				}
			});
			o.setFreeAmmoOnly(opt.freeAmmo || (opt.ammo != null && !opt.ammo.stats.firedAmmo()));
			if (opt.ammo != null && opt.ammo.stats.firedAmmo())
			{
				o.lock(Slots.AMMO, opt.ammo);
			}
		}
		if (dart != null)
		{
			o.lock(Slots.DARTS, dart);
		}
		if (given != null)
		{
			o.lock(Slots.WEAPON, given);
		}
		return o.best(g);
	}

	// ------------------------------------------------------------------ candidates

	private Gear own(Gear g)
	{
		for (Gear o : owned)
		{
			if (o.stats.id == g.stats.id)
			{
				return o;
			}
		}
		return g;
	}

	/** The strongest darts in this gear, or null. */
	public static Gear bestDart(Collection<Gear> gear)
	{
		Gear best = null;
		for (Gear g : gear)
		{
			if (g.slot == Slots.WEAPON && g.name().endsWith(" dart") && (best == null || g.stats.rangedStr() > best.stats.rangedStr()))
			{
				best = g;
			}
		}
		return best;
	}

	private static int[] offence(Equip e, Group g)
	{
		switch (g)
		{
			case MELEE:
				return new int[]{e.stab(), e.slash(), e.crush(), e.str()};
			case RANGED:
				return new int[]{e.ranged(), e.rangedStr()};
			default:
				return new int[]{e.magic(), e.magicDmg()};
		}
	}

	private static boolean special(Gear g)
	{
		for (String s : SPECIAL)
		{
			if (g.name().contains(s))
			{
				return true;
			}
		}
		return false;
	}

	/** Items worth trying in an armour slot for a style: those that help it, minus any that another beats in every way. */
	private List<Gear> candidates(Group g, int slot)
	{
		List<Gear> out = new ArrayList<>();
		Gear lock = opt.locks(g).get(slot);
		if (lock != null)
		{
			out.add(own(lock));
			return out;
		}
		List<Gear> useful = new ArrayList<>();
		for (Gear x : owned)
		{
			if (x.slot == slot && (special(x) || Arrays.stream(offence(x.stats, g)).anyMatch(v -> v > 0)))
			{
				useful.add(x);
			}
		}
		for (Gear a : useful)
		{
			boolean beaten = false;
			int[] ra = offence(a.stats, g);
			for (Gear b : useful)
			{
				if (a == b || special(a))
				{
					continue;
				}
				int[] rb = offence(b.stats, g);
				boolean geq = true;
				boolean more = false;
				for (int i = 0; i < ra.length; i++)
				{
					geq &= rb[i] >= ra[i];
					more |= rb[i] > ra[i];
				}
				if (geq && (more || tieRank(b) > tieRank(a) || (tieRank(b) == tieRank(a) && useful.indexOf(b) < useful.indexOf(a))))
				{
					beaten = true;
					break;
				}
			}
			if (!beaten)
			{
				out.add(a);
			}
		}
		if (out.isEmpty())
		{
			// nothing helps this style here: at least offer something that doesn't hurt it
			owned.stream().filter(x -> x.slot == slot && Arrays.stream(offence(x.stats, g)).allMatch(v -> v >= 0))
				.max(Comparator.comparingInt(RaidPlanner::tieRank)).ifPresent(out::add);
		}
		return out;
	}

	/** Between items with the same damage: more prayer, then more defence. */
	private static int tieRank(Gear g)
	{
		int def = 0;
		for (int i = 0; i < 5; i++)
		{
			def += Math.max(0, g.stats.defence(i));
		}
		return g.stats.prayer() * 1000 + def;
	}

	private boolean firesAmmo(Gear weapon)
	{
		return weapon.stats.am != null && weapon.stats.am.length > 0;
	}

	/** Ammo this weapon can fire, honouring the player's choice. */
	private List<Gear> ammoFor(Gear weapon)
	{
		List<Gear> out = new ArrayList<>();
		for (Gear a : owned)
		{
			if (a.slot != Slots.AMMO)
			{
				continue;
			}
			for (int id : weapon.stats.am)
			{
				if (id == a.stats.id || id == a.displayId)
				{
					if (opt.ammo != null && opt.ammo.stats.id == a.stats.id)
					{
						return new ArrayList<>(Collections.singletonList(a));
					}
					out.add(a);
					break;
				}
			}
		}
		return out;
	}

	/** Whether the player's ammo choice leaves the ammo slot to a blessing. */
	private boolean noAmmoWeapons()
	{
		return opt.freeAmmo || (opt.ammo != null && !opt.ammo.stats.firedAmmo());
	}

	/** Every weapon option of a style: each owned weapon, with each ammo it could fire. */
	private List<Weapon> allWeapons(Group g)
	{
		List<Weapon> out = new ArrayList<>();
		Gear lock = opt.locks(g).get(Slots.WEAPON);
		boolean shieldLocked = opt.locks(g).get(Slots.SHIELD) != null;
		for (Gear w : lock != null ? Collections.singletonList(own(lock)) : owned)
		{
			if (w.slot != Slots.WEAPON || w.stats.category().isEmpty() || rater.styles(w, g).isEmpty()
				|| (shieldLocked && w.stats.twoHanded() && lock == null) || (w.name().contains("blowpipe") && dart == null))
			{
				continue;
			}
			if (g == Group.RANGED && firesAmmo(w))
			{
				if (!noAmmoWeapons())
				{
					ammoFor(w).forEach(a -> out.add(new Weapon(w, a)));
				}
			}
			else
			{
				out.add(new Weapon(w, null));
			}
		}
		return out;
	}

	/** The weapons worth the full search: the best on some fight, and the best over all of them. */
	private List<Weapon> weaponCandidates(Group g)
	{
		List<Weapon> all = allWeapons(g);
		double[] w = importance(g);
		Map<Weapon, double[]> times = new LinkedHashMap<>();
		Map<Weapon, Double> total = new HashMap<>();
		for (Weapon x : all)
		{
			Loadout l = greedy(g, x);
			double[] t = rater.times(l, g);
			double sum = 0;
			for (int i = 0; i < t.length; i++)
			{
				// something it can't hurt is somebody else's job: don't let that hide a specialist
				sum += w[i] * Math.min(t[i], ideal.get(g)[i] * 4);
			}
			times.put(x, t);
			total.put(x, sum);
		}
		Set<Weapon> pick = new LinkedHashSet<>();
		all.sort(Comparator.comparingDouble(total::get));
		all.stream().limit(WEAPONS).forEach(pick::add);
		// one-handers let a shield stay on, which matters when few items may change
		all.stream().filter(x -> !x.gear.stats.twoHanded()).limit(2).forEach(pick::add);
		for (int i = 0; i < fights.size(); i++)
		{
			if (w[i] <= 0)
			{
				continue;
			}
			int fight = i;
			all.stream().filter(x -> times.get(x)[fight] < Rater.CANT_KILL)
				.sorted(Comparator.comparingDouble(x -> times.get(x)[fight])).limit(2).forEach(pick::add);
		}
		return new ArrayList<>(pick);
	}

	/** How much each fight matters to a style: fully when it's the natural pick, less when another style is faster. */
	private double[] importance(Group g)
	{
		double[] w = new double[fights.size()];
		boolean any = false;
		for (int i = 0; i < w.length; i++)
		{
			double best = Double.POSITIVE_INFINITY;
			for (Group o : GROUPS)
			{
				best = Math.min(best, ideal.get(o)[i]);
			}
			double mine = fights.get(i).part.tool != null ? Double.POSITIVE_INFINITY : ideal.get(g)[i];
			w[i] = mine == Double.POSITIVE_INFINITY ? 0 : mine <= best * 1.0001 ? 1 : mine <= best * 1.25 ? 0.4 : 0;
			any |= w[i] > 0;
		}
		for (int i = 0; !any && i < w.length; i++)
		{
			w[i] = ideal.get(g)[i] < Double.POSITIVE_INFINITY ? 1 : 0;
		}
		return w;
	}

	private Loadout withWeapon(Loadout base, Weapon w)
	{
		Loadout l = base.copy();
		l.set(Slots.WEAPON, w.gear);
		l.set(Slots.AMMO, w.ammo);
		l.dart = w.gear.name().contains("blowpipe") ? dart : null;
		if (w.gear.stats.twoHanded())
		{
			l.set(Slots.SHIELD, null);
		}
		return l;
	}

	/** A quick setup around a weapon: the highest attack and strength in each slot. */
	private Loadout greedy(Group g, Weapon w)
	{
		Loadout l = new Loadout();
		for (int slot : ARMOUR)
		{
			Gear best = null;
			int score = 0;
			for (Gear x : armour.get(g).get(slot))
			{
				int[] o = offence(x.stats, g);
				int s = 3 * o[o.length - 1];
				for (int i = 0; i < o.length - 1; i++)
				{
					s += o[i];
				}
				if (best == null || s > score)
				{
					best = x;
					score = s;
				}
			}
			l.set(slot, best);
		}
		return withWeapon(l, w);
	}

	// ------------------------------------------------------------------ scoring

	/** Every way a style can be worn with the extras: its main setup, with any extras that fit swapped in. */
	private List<Loadout> variants(Kit k, Group g)
	{
		Loadout core = k.get(g);
		List<Loadout> out = new ArrayList<>();
		out.add(core);
		if (k.extras.isEmpty())
		{
			return out;
		}
		Map<Integer, Gear> locks = opt.locks(g);
		for (RaidPlan.Extra e : k.extras)
		{
			if (e.item.slot == Slots.WEAPON && !rater.styles(e.item, g).isEmpty() && (e.required || !locks.containsKey(Slots.WEAPON)))
			{
				Gear ammo = e.ammo != null ? e.ammo : g == Group.RANGED && firesAmmo(e.item) ? firedBy(k, e.item) : null;
				if (g == Group.RANGED && firesAmmo(e.item) && ammo == null)
				{
					continue;
				}
				Loadout l = withWeapon(core, new Weapon(e.item, ammo));
				out.add(l);
				if (!e.item.stats.twoHanded() && l.get(Slots.SHIELD) == null)
				{
					// a one-hander next to a two-handed main weapon: borrow a shield that's coming along anyway
					for (Loadout o : k.core)
					{
						if (o != null && o.get(Slots.SHIELD) != null)
						{
							Loadout s = l.copy();
							s.set(Slots.SHIELD, o.get(Slots.SHIELD));
							out.add(s);
						}
					}
				}
			}
		}
		for (RaidPlan.Extra e : k.extras)
		{
			if (e.item.slot == Slots.WEAPON || locks.containsKey(e.item.slot))
			{
				continue;
			}
			for (Loadout l : new ArrayList<>(out))
			{
				if (e.item.slot != Slots.SHIELD || !l.weapon().stats.twoHanded())
				{
					Loadout v = l.copy();
					v.set(e.item.slot, e.item);
					out.add(v);
				}
			}
		}
		return out;
	}

	/** Ammo already in the kit that this weapon can fire, or null. */
	private Gear firedBy(Kit k, Gear weapon)
	{
		List<Gear> have = new ArrayList<>();
		if (k.get(Group.RANGED) != null && k.get(Group.RANGED).get(Slots.AMMO) != null)
		{
			have.add(k.get(Group.RANGED).get(Slots.AMMO));
		}
		k.extras.forEach(e -> RaidPlan.addOnce(have, e.ammo));
		for (Gear a : have)
		{
			for (int id : weapon.stats.am)
			{
				if (id == a.stats.id || id == a.displayId)
				{
					return a;
				}
			}
		}
		return null;
	}

	/** What a fight is done in: a style, the gear, and how long it takes. */
	private static final class Use
	{
		final Group group;
		final Loadout loadout;
		final double[] times;

		Use(Group group, Loadout loadout, double[] times)
		{
			this.group = group;
			this.loadout = loadout;
			this.times = times;
		}
	}

	/**
	 * The gear used on each fight (null where nothing works). Extras can go on before a room, but within one the limit
	 * still counts: no two loadouts used in the same room may be more than the allowed number of items apart.
	 */
	private Use[] assign(Kit k)
	{
		List<Use> plain = new ArrayList<>();
		List<Use> all = new ArrayList<>();
		for (Group g : GROUPS)
		{
			if (k.get(g) != null)
			{
				// the plain setup comes first, so an extra is only used where it's really faster
				for (Loadout l : variants(k, g))
				{
					Use u = new Use(g, l, rater.times(l, g));
					all.add(u);
					if (l == k.get(g))
					{
						plain.add(u);
					}
				}
			}
		}
		Use[] use = new Use[fights.size()];
		for (int i = 0; i < use.length; i++)
		{
			use[i] = fastest(plain, i, null, 0, 0);
		}
		if (all.size() == plain.size())
		{
			return use;
		}
		for (int from = 0; from < use.length; )
		{
			int to = from + 1;
			while (to < use.length && fights.get(to).room.place.equals(fights.get(from).room.place))
			{
				to++;
			}
			for (int pass = 0; pass < (to - from > 1 ? 2 : 1); pass++)
			{
				for (int i = from; i < to; i++)
				{
					Use u = fastest(all, i, use, from, to);
					if (u != null && (use[i] == null || u.times[i] < use[i].times[i] - 1e-9))
					{
						use[i] = u;
					}
				}
			}
			from = to;
		}
		return use;
	}

	/** The fastest option for a fight that is within the switch limit of what the rest of its room (from..to) uses. */
	private Use fastest(List<Use> options, int fight, Use[] room, int from, int to)
	{
		Use best = null;
		for (Use u : options)
		{
			if (u.times[fight] >= (best == null ? Rater.CANT_KILL : best.times[fight] - 1e-9))
			{
				continue;
			}
			boolean ok = true;
			for (int i = from; ok && i < to; i++)
			{
				ok = i == fight || room[i] == null || room[i].loadout == u.loadout
					|| RaidPlan.switchItems(room[i].loadout, u.loadout) <= opt.maxSwitch;
			}
			if (ok)
			{
				best = u;
			}
		}
		return best;
	}

	/** The best seconds for each fight with this kit. */
	private double[] fightTimes(Kit k)
	{
		return times(assign(k));
	}

	private static double[] times(Use[] use)
	{
		double[] best = new double[use.length];
		for (int i = 0; i < best.length; i++)
		{
			best[i] = use[i] == null ? Rater.CANT_KILL : use[i].times[i];
		}
		return best;
	}

	/** Inventory slots for the runes these fights are done with. */
	private int runeSlots(Use[] use)
	{
		int runes = 0;
		for (int i = 0; i < use.length; i++)
		{
			// nothing is cast at the Warden's core
			if (use[i] != null && use[i].group == Group.MAGIC && !fights.get(i).part.core)
			{
				runes |= rater.runes(use[i].loadout, Group.MAGIC)[i];
			}
		}
		return RunePouch.slots(opt.pouch, Integer.bitCount(runes));
	}

	/** Total raid seconds from the seconds of each fight (time-shared rooms: the forms' damage adds up instead). */
	private double sum(double[] t)
	{
		double total = 0;
		Map<RaidRoom, Double> rate = null;
		for (int i = 0; i < t.length; i++)
		{
			RaidRoom room = fights.get(i).room;
			if (room.timeShared)
			{
				if (rate == null)
				{
					rate = new HashMap<>();
				}
				rate.merge(room, 1 / t[i], Double::sum);
				// a form nothing can hurt has to be waited out: count it like any other fight that can't be done
				total += t[i] >= Rater.CANT_KILL ? Rater.CANT_KILL : 0;
			}
			else
			{
				total += t[i];
			}
		}
		if (rate != null)
		{
			for (Map.Entry<RaidRoom, Double> e : rate.entrySet())
			{
				total += e.getKey().parts.size() / e.getValue();
			}
		}
		return total;
	}

	/** Raid seconds plus what the inventory slots are worth: lower is better. */
	private double cost(Kit k)
	{
		Use[] use = assign(k);
		return sum(times(use)) + opt.minSaving * (carried(k) + runeSlots(use));
	}

	/** The cost with a huge penalty for every item over the switch limit (only fixed gear can force that). */
	private double score(Kit k)
	{
		return cost(k) + 1e5 * excess(k);
	}

	/** Inventory slots needed: everything not worn at the start except required items, and room for what a style takes off. */
	private int carried(Kit k)
	{
		Set<Gear> all = new LinkedHashSet<>();
		int most = 0;
		for (Loadout l : k.core)
		{
			if (l == null)
			{
				continue;
			}
			int n = 0;
			for (int s = 0; s < Slots.COUNT; s++)
			{
				if (s != Slots.AMMO && l.get(s) != null)
				{
					all.add(l.get(s));
					n++;
				}
			}
			most = Math.max(most, n);
		}
		int extra = 0;
		for (RaidPlan.Extra e : k.extras)
		{
			extra += e.required ? 0 : e.ammo != null && !quiverHolds(k, e.ammo) ? 2 : 1;
		}
		return all.size() - most + extra + RaidPlan.takenOff(Arrays.asList(k.core));
	}

	/** How far over the limit the switches are, added up over each pair of styles. */
	private int excess(Kit k)
	{
		int over = 0;
		for (int a = 0; a < GROUPS.length; a++)
		{
			for (int b = a + 1; b < GROUPS.length; b++)
			{
				if (k.core[a] != null && k.core[b] != null)
				{
					over += Math.max(0, RaidPlan.switchItems(k.core[a], k.core[b]) - opt.maxSwitch);
				}
			}
		}
		return over;
	}

	// ------------------------------------------------------------------ search

	/** The most promising kits, best first (none if nothing works). */
	private List<Kit> search() throws InterruptedException
	{
		// 1. good setups per style, ignoring the switch limit: free choice, and built around each owned set
		Map<Group, List<Loadout>> starts = new EnumMap<>(Group.class);
		Map<Group, List<Future<List<Loadout>>>> jobs = new EnumMap<>(Group.class);
		for (Group g : GROUPS)
		{
			List<Future<List<Loadout>>> list = new ArrayList<>();
			if (!weapons.get(g).isEmpty() && Arrays.stream(ideal.get(g)).anyMatch(d -> d < Double.POSITIVE_INFINITY))
			{
				list.add(pool.submit(() -> bestSetups(g, Collections.emptyMap(), STARTS)));
				for (Object[] set : SETS)
				{
					Map<Integer, Gear> pieces = set[0] == g ? ownedSet((String[][]) set[1], g) : null;
					if (pieces != null)
					{
						list.add(pool.submit(() -> bestSetups(g, pieces, 1)));
					}
				}
			}
			jobs.put(g, list);
		}
		for (Group g : GROUPS)
		{
			List<Loadout> list = new ArrayList<>();
			for (Future<List<Loadout>> f : jobs.get(g))
			{
				list.addAll(get(f));
			}
			starts.put(g, list);
		}

		// 2. every combination of those (and of leaving a style at home), brought within the switch limit
		List<Callable<Kit>> tries = new ArrayList<>();
		for (Loadout m : orNone(starts.get(Group.MELEE)))
		{
			for (Loadout r : orNone(starts.get(Group.RANGED)))
			{
				for (Loadout mg : orNone(starts.get(Group.MAGIC)))
				{
					if (m == null && r == null && mg == null)
					{
						continue;
					}
					Kit k = new Kit();
					k.core[0] = m;
					k.core[1] = r;
					k.core[2] = mg;
					fillGaps(k);
					addTools(k);
					tries.add(() ->
					{
						fit(k);
						polish(k, false);
						return k;
					});
				}
			}
		}
		List<Kit> kits = runAll(tries);
		kits.sort(Comparator.comparingDouble(k -> k.cost));
		if (kits.isEmpty())
		{
			return kits;
		}

		// 3. the best few get extras for single rooms and the thorough polish
		List<Callable<Kit>> finals = new ArrayList<>();
		Set<String> seen = new LinkedHashSet<>();
		for (Kit k : kits)
		{
			if (seen.size() < FINALISTS && seen.add(Arrays.toString(Arrays.stream(k.core).map(RaidPlanner::names).toArray())))
			{
				finals.add(() ->
				{
					addExtras(k);
					polish(k, true);
					retune(k);
					promote(k);
					return k;
				});
			}
		}
		// 4. special attacks change what the rest is worth: settle those together
		List<Callable<Kit>> special = new ArrayList<>();
		for (Kit k : runAll(finals))
		{
			special.add(() ->
			{
				addSpecs(k);
				return k;
			});
		}
		List<Kit> done = distinct(runAll(special));
		Kit first = done.get(0);
		if (opt.maxSpecs > 0)
		{
			List<Callable<Kit>> settle = new ArrayList<>();
			for (Kit k : done.subList(0, Math.min(SETTLED, done.size())))
			{
				Kit n = k.copy();
				settle.add(() ->
				{
					settle(n);
					return n;
				});
			}
			done = distinct(runAll(settle));
		}
		List<Kit> out = new ArrayList<>(done.subList(0, Math.min(EXACT, done.size())));
		if (!out.contains(first))
		{
			out.add(first);
		}
		return out;
	}

	// ------------------------------------------------------------------ special attacks

	/** Everything along in a kit. */
	private List<Gear> along(Kit k, boolean specs)
	{
		List<Gear> out = new ArrayList<>();
		for (Loadout l : k.core)
		{
			for (int s = 0; l != null && s < Slots.COUNT; s++)
			{
				RaidPlan.addOnce(out, l.get(s));
			}
		}
		for (RaidPlan.Extra e : k.extras)
		{
			RaidPlan.addOnce(out, e.item);
			RaidPlan.addOnce(out, e.ammo);
		}
		if (specs)
		{
			k.specs.forEach(g -> RaidPlan.addOnce(out, g));
		}
		return out;
	}

	private Specials.Outcome specials(Kit k, Specials.Plain[] plain, List<Gear> along)
	{
		return specials.plan(plain, along, (i, g) -> plain[i].group == g || k.get(g) == null ? plain[i].loadout : k.get(g), opt.maxSpecs > 0,
			opt.maxSwitch);
	}

	private Specials.Plain[] plain(Use[] use)
	{
		Specials.Plain[] p = new Specials.Plain[use.length];
		for (int i = 0; i < p.length; i++)
		{
			p[i] = use[i] == null || use[i].times[i] >= Rater.CANT_KILL ? null
				: new Specials.Plain(use[i].group, use[i].loadout, use[i].times[i]);
		}
		return p;
	}

	/** The score with the special attacks counted. */
	private double fullScore(Kit k)
	{
		Use[] use = assign(k);
		return seconds(k, use) + opt.minSaving * (carried(k) + k.specs.size() + runeSlots(use)) + 1e5 * excess(k);
	}

	private double seconds(Kit k, Use[] use)
	{
		return sum(times(use)) - specials(k, plain(use), along(k, true)).saved;
	}

	/**
	 * Special attacks, and the armour with them counted, until neither gets faster. One weapon or item alone often does
	 * nothing where two of them save a whole down of the Warden, so pairs of weapons are tried as well.
	 */
	private void settle(Kit k)
	{
		for (int round = 0; round < 4; round++)
		{
			boolean better = pairSpecs(k);
			better |= swapExtras(k);
			better |= armourWithSpecs(k);
			if (!better)
			{
				return;
			}
			addSpecs(k);
		}
	}

	/** Owned weapons with a special attack, one of each kind. */
	private List<Gear> specWeapons()
	{
		List<Gear> out = new ArrayList<>();
		Set<String> names = new LinkedHashSet<>();
		for (Gear g : owned)
		{
			if (opt.maxSpecs > 0 && Specials.cost(g) != null && names.add(Specials.plainName(g)))
			{
				out.add(g);
			}
		}
		return out;
	}

	/** Takes the best two special attack weapons together, in place of the ones along now, if that's faster. */
	private boolean pairSpecs(Kit k)
	{
		if (opt.maxSpecs < 2)
		{
			return false;
		}
		List<Gear> along = along(k, false);
		List<Gear> spec = specWeapons();
		spec.removeIf(along::contains);
		Kit best = null;
		double cost = k.cost - 0.05;
		for (int a = 0; a < spec.size(); a++)
		{
			for (int b = a + 1; b < spec.size(); b++)
			{
				Kit n = k.copy();
				n.specs.clear();
				n.specs.add(spec.get(a));
				n.specs.add(spec.get(b));
				for (Gear old : k.specs)
				{
					if (n.specs.size() < opt.maxSpecs)
					{
						RaidPlan.addOnce(n.specs, old);
					}
				}
				n.cost = fullScore(n);
				if (n.cost < cost)
				{
					cost = n.cost;
					best = n;
				}
			}
		}
		if (best != null)
		{
			copy(best, k);
		}
		return best != null;
	}

	/** Another extra in place of one that's along, for when there's no room for both. */
	private boolean swapExtras(Kit k)
	{
		Kit best = null;
		double cost = k.cost - 0.05;
		List<RaidPlan.Extra> others = extraCandidates(k, false);
		for (RaidPlan.Extra old : k.extras)
		{
			for (RaidPlan.Extra e : old.required ? Collections.<RaidPlan.Extra>emptyList() : others)
			{
				if (k.specs.contains(e.item))
				{
					continue;
				}
				Kit n = k.copy();
				n.extras.set(n.extras.indexOf(old), e);
				n.cost = fullScore(n);
				if (n.cost < cost)
				{
					cost = n.cost;
					best = n;
				}
			}
		}
		if (best != null)
		{
			copy(best, k);
		}
		return best != null;
	}

	/** Other armour, for one style or shared by several, judged with the special attacks counted. */
	private boolean armourWithSpecs(Kit k)
	{
		boolean better = false;
		double plain = score(k);
		for (int slot : ARMOUR)
		{
			Set<Gear> items = new LinkedHashSet<>(shareable(k, slot));
			for (Group g : GROUPS)
			{
				if (k.get(g) != null)
				{
					items.addAll(options(k, g, slot));
				}
			}
			for (Gear x : items)
			{
				for (int styles = 1; styles <= 7; styles++)
				{
					Kit n = withShared(k, styles, slot, x);
					// a change that costs this much without specs won't be made up by them
					if (n == null || excess(n) > excess(k) || Arrays.equals(n.core, k.core) || score(n) > plain + ARMOUR_LOSS)
					{
						continue;
					}
					n.cost = fullScore(n);
					if (n.cost < k.cost - 0.05)
					{
						copy(n, k);
						plain = score(k);
						better = true;
					}
				}
			}
		}
		return better;
	}

	/**
	 * Picks the special attack weapons, one change at a time while it pays off. An extra that's no longer worth its slot next
	 * to them goes, and so does a main weapon that another now beats.
	 */
	private void addSpecs(Kit k)
	{
		List<Gear> weaponsWithSpec = specWeapons();
		k.cost = fullScore(k);
		for (int round = 0; round < 15; round++)
		{
			List<Gear> along = along(k, true);
			List<Kit> tries = new ArrayList<>();
			for (Gear g : weaponsWithSpec)
			{
				if (along.contains(g))
				{
					continue;
				}
				if (k.specs.size() < opt.maxSpecs)
				{
					Kit n = k.copy();
					n.specs.add(g);
					tries.add(n);
				}
				for (Gear old : k.specs)
				{
					Kit n = k.copy();
					n.specs.set(n.specs.indexOf(old), g);
					tries.add(n);
				}
			}
			for (Gear old : k.specs)
			{
				Kit n = k.copy();
				n.specs.remove(old);
				tries.add(n);
			}
			for (RaidPlan.Extra e : k.extras)
			{
				if (!e.required)
				{
					Kit n = k.copy();
					n.extras.remove(e);
					tries.add(n);
				}
			}
			if (countExtras(k) < opt.maxExtras)
			{
				for (RaidPlan.Extra e : extraCandidates(k, false))
				{
					if (!k.specs.contains(e.item))
					{
						Kit n = k.copy();
						n.extras.add(e);
						tries.add(n);
					}
				}
			}
			for (Group g : GROUPS)
			{
				for (Weapon w : k.get(g) == null || opt.locks(g).containsKey(Slots.WEAPON) ? Collections.<Weapon>emptyList() : weapons.get(g))
				{
					if (w.gear != k.get(g).weapon() && k.extras.stream().noneMatch(e -> e.item == w.gear))
					{
						Kit n = k.copy();
						n.core[g.ordinal()] = withWeapon(k.get(g), w);
						n.specs.remove(w.gear);
						tries.add(n);
					}
				}
			}
			Kit best = null;
			double cost = k.cost - 0.05;
			for (Kit n : tries)
			{
				n.cost = fullScore(n);
				if (n.cost < cost)
				{
					cost = n.cost;
					best = n;
				}
			}
			if (best == null)
			{
				return;
			}
			copy(best, k);
		}
	}

	/** Best first, each different kit once. */
	private static List<Kit> distinct(List<Kit> kits)
	{
		List<Kit> sorted = new ArrayList<>(kits);
		sorted.sort(Comparator.comparingDouble(k -> k.cost));
		Map<String, Kit> out = new LinkedHashMap<>();
		for (Kit k : sorted)
		{
			String extras = k.extras.stream().map(e -> e.item.stats.id + "+" + (e.ammo == null ? 0 : e.ammo.stats.id)).sorted().collect(java.util.stream.Collectors.joining(","));
			String specs = k.specs.stream().map(g -> String.valueOf(g.stats.id)).sorted().collect(java.util.stream.Collectors.joining(","));
			out.putIfAbsent(Arrays.stream(k.core).map(RaidPlanner::names).collect(java.util.stream.Collectors.joining("/")) + "|" + extras + "|" + specs, k);
		}
		return new ArrayList<>(out.values());
	}

	private static List<Loadout> orNone(List<Loadout> list)
	{
		List<Loadout> out = new ArrayList<>(list);
		out.add(null);
		return out;
	}

	private static String names(Loadout l)
	{
		StringBuilder sb = new StringBuilder();
		for (int s = 0; l != null && s < Slots.COUNT; s++)
		{
			sb.append(l.get(s) == null ? "-" : l.get(s).stats.id).append(',');
		}
		return sb.toString();
	}

	private <T> List<T> runAll(List<Callable<T>> jobs) throws InterruptedException
	{
		List<T> out = new ArrayList<>();
		for (Future<T> f : pool.invokeAll(jobs))
		{
			out.add(get(f));
		}
		return out;
	}

	private static <T> T get(Future<T> f) throws InterruptedException
	{
		try
		{
			return f.get();
		}
		catch (ExecutionException e)
		{
			throw new IllegalStateException(e.getCause());
		}
	}

	/** The owned pieces of a gear set by slot, or null if one is missing or its slot is fixed to something else. */
	private Map<Integer, Gear> ownedSet(String[][] set, Group g)
	{
		Map<Integer, Gear> out = new HashMap<>();
		for (String[] names : set)
		{
			Gear found = null;
			for (String n : names)
			{
				for (Gear o : owned)
				{
					if (found == null && (o.name().equals(n) || o.name().equals(n + " (or)")))
					{
						found = o;
					}
				}
			}
			if (found == null || (opt.locks(g).containsKey(found.slot) && opt.locks(g).get(found.slot).stats.id != found.stats.id))
			{
				return null;
			}
			out.put(found.slot, found);
		}
		return out;
	}

	/** The best setups for one style over the fights it matters for, each with another weapon, keeping some pieces fixed. */
	private List<Loadout> bestSetups(Group g, Map<Integer, Gear> fixed, int count)
	{
		double[] w = importance(g);
		Map<Loadout, Double> found = new HashMap<>();
		for (Weapon x : weapons.get(g))
		{
			Loadout l = greedy(g, x);
			for (Map.Entry<Integer, Gear> e : fixed.entrySet())
			{
				l.set(e.getKey(), e.getValue());
			}
			double score = weighted(l, g, w);
			for (int pass = 0; pass < 3; pass++)
			{
				boolean better = false;
				for (int slot : ARMOUR)
				{
					if (fixed.containsKey(slot) || (slot == Slots.SHIELD && x.gear.stats.twoHanded()) || opt.locks(g).containsKey(slot))
					{
						continue;
					}
					Gear keep = l.get(slot);
					for (Gear c : armour.get(g).get(slot))
					{
						l.set(slot, c);
						double s = weighted(l, g, w);
						if (s < score - 1e-6)
						{
							score = s;
							keep = c;
							better = true;
						}
					}
					l.set(slot, keep);
				}
				if (!better)
				{
					break;
				}
			}
			found.put(l, score);
		}
		List<Loadout> out = new ArrayList<>(found.keySet());
		out.sort(Comparator.comparingDouble(found::get));
		return out.subList(0, Math.min(count, out.size()));
	}

	private double weighted(Loadout l, Group g, double[] w)
	{
		double[] t = rater.times(l.copy(), g);
		double sum = 0;
		for (int i = 0; i < t.length; i++)
		{
			sum += w[i] * Math.min(t[i], ideal.get(g)[i] * 6);
		}
		return sum;
	}

	private boolean canWear(Group g, Loadout l, int slot, Gear item)
	{
		Gear lock = opt.locks(g).get(slot);
		if (lock != null)
		{
			return item != null && item.stats.id == lock.stats.id;
		}
		return item == null || slot != Slots.SHIELD || !l.weapon().stats.twoHanded();
	}

	/** The kit with an item in a slot for some styles (bit set by style), or null if one of them can't wear it. */
	private Kit withShared(Kit k, int styles, int slot, Gear item)
	{
		Kit n = k.copy();
		for (Group g : GROUPS)
		{
			if ((styles & 1 << g.ordinal()) != 0)
			{
				if (k.get(g) == null || !canWear(g, k.get(g), slot, item))
				{
					return null;
				}
				Loadout l = k.get(g).copy();
				l.set(slot, item);
				n.core[g.ordinal()] = l;
			}
		}
		return n;
	}

	/** Items worth sharing in a slot: whatever the styles wear there now, and the best all-rounders. */
	private Set<Gear> shareable(Kit k, int slot)
	{
		Set<Gear> out = new LinkedHashSet<>();
		Map<Gear, Double> rank = new HashMap<>();
		for (Group g : GROUPS)
		{
			if (k.get(g) == null)
			{
				continue;
			}
			if (slot == Slots.SHIELD || k.get(g).get(slot) != null)
			{
				out.add(k.get(g).get(slot));
			}
			List<Gear> c = armour.get(g).get(slot);
			double top = 1;
			for (Gear x : c)
			{
				top = Math.max(top, value(x, g));
			}
			for (Group o : GROUPS)
			{
				for (Gear x : k.get(o) == null ? Collections.<Gear>emptyList() : armour.get(o).get(slot))
				{
					rank.merge(x, value(x, g) / top, Double::sum);
				}
			}
		}
		rank.entrySet().stream().sorted((a, b) -> Double.compare(b.getValue(), a.getValue())).limit(4).forEach(e -> out.add(e.getKey()));
		return out;
	}

	private static double value(Gear x, Group g)
	{
		int[] o = offence(x.stats, g);
		double s = 3 * o[o.length - 1];
		for (int i = 0; i < o.length - 1; i++)
		{
			s += o[i] / (g == Group.MELEE ? 3.0 : 1.0);
		}
		return s;
	}

	/** Shares slots between styles, smallest loss per saved click first, until no switch is over the limit. */
	private void fit(Kit k)
	{
		int over = excess(k);
		while (over > 0)
		{
			Kit best = null;
			double bestLoss = Double.POSITIVE_INFINITY;
			double now = cost(k);
			for (int slot : ARMOUR)
			{
				Set<Gear> items = shareable(k, slot);
				for (int styles = 3; styles <= 7; styles++)
				{
					if (Integer.bitCount(styles) < 2)
					{
						continue;
					}
					for (Gear x : items)
					{
						Kit n = withShared(k, styles, slot, x);
						int o = n == null ? over : excess(n);
						if (o < over)
						{
							double c = cost(n);
							double loss = (c - now) / (over - o);
							if (loss < bestLoss)
							{
								bestLoss = loss;
								best = n;
								best.cost = c;
							}
						}
					}
				}
			}
			if (best == null)
			{
				// only fixed items are left in the way: nothing more to share
				break;
			}
			System.arraycopy(best.core, 0, k.core, 0, k.core.length);
			over = excess(k);
		}
		k.cost = score(k);
	}

	/** Takes the change if it's faster and no switch gets further over the limit. */
	private boolean take(Kit k, Kit n)
	{
		if (n == null || excess(n) > excess(k))
		{
			return false;
		}
		double c = score(n);
		if (c < k.cost - 1e-6)
		{
			copy(n, k);
			k.cost = c;
			return true;
		}
		return false;
	}

	/**
	 * Improves a kit within the limit: other weapons, other items in one style or shared by several, and (when thorough)
	 * giving one style its own item in a slot while sharing a different slot instead.
	 */
	private void polish(Kit k, boolean thorough)
	{
		for (int pass = 0; pass < 6; pass++)
		{
			boolean better = false;
			for (Group g : GROUPS)
			{
				if (k.get(g) != null)
				{
					better |= tryWeapons(k, g);
				}
			}
			for (int slot : ARMOUR)
			{
				for (Group g : GROUPS)
				{
					if (k.get(g) == null)
					{
						continue;
					}
					for (Gear x : options(k, g, slot))
					{
						better |= take(k, withShared(k, 1 << g.ordinal(), slot, x));
					}
				}
				for (Gear x : shareable(k, slot))
				{
					for (int styles = 1; styles <= 7; styles++)
					{
						better |= take(k, withShared(k, styles, slot, x));
					}
				}
			}
			if (thorough && !better)
			{
				better = exchange(k);
			}
			if (!better)
			{
				return;
			}
		}
	}

	/** What a style could wear in a slot, null for nothing at all. */
	private List<Gear> options(Kit k, Group g, int slot)
	{
		List<Gear> out = new ArrayList<>(armour.get(g).get(slot));
		Gear on = k.get(g).get(slot);
		if (slot == Slots.SHIELD || (on != null && Arrays.stream(offence(on.stats, g)).anyMatch(v -> v < 0)))
		{
			// leaving the shield at home saves a click; anything else only comes off when it does harm (a serpentine helm's
			// magic attack)
			out.add(null);
		}
		return out;
	}

	private boolean tryWeapons(Kit k, Group g)
	{
		boolean better = false;
		for (Weapon w : weapons.get(g))
		{
			if (k.get(g).weapon() == w.gear && k.get(g).get(Slots.AMMO) == w.ammo)
			{
				continue;
			}
			Loadout l = withWeapon(k.get(g), w);
			Kit n = k.copy();
			n.core[g.ordinal()] = l;
			better |= take(k, n);
			if (!w.gear.stats.twoHanded() && l.get(Slots.SHIELD) == null)
			{
				for (Gear shield : armour.get(g).get(Slots.SHIELD))
				{
					Loadout s = l.copy();
					s.set(Slots.SHIELD, shield);
					Kit m = k.copy();
					m.core[g.ordinal()] = s;
					better |= take(k, m);
				}
			}
		}
		return better;
	}

	/** Gives a style its own item in one slot, and pays for the extra click by sharing another slot. */
	private boolean exchange(Kit k)
	{
		boolean better = false;
		for (Group g : GROUPS)
		{
			if (k.get(g) == null)
			{
				continue;
			}
			for (int slot : ARMOUR)
			{
				for (Gear x : options(k, g, slot))
				{
					if (x == k.get(g).get(slot))
					{
						continue;
					}
					Kit n = withShared(k, 1 << g.ordinal(), slot, x);
					if (n == null || excess(n) <= excess(k))
					{
						continue;
					}
					// a quick look first: is this item worth anything here?
					if (cost(n) + 1e5 * excess(k) > k.cost - 1e-6)
					{
						continue;
					}
					for (int other : ARMOUR)
					{
						if (other == slot)
						{
							continue;
						}
						Set<Gear> now = new LinkedHashSet<>();
						for (Loadout l : n.core)
						{
							if (l != null)
							{
								now.add(l.get(other));
							}
						}
						if (now.size() < 2)
						{
							continue;
						}
						for (Gear y : shareable(n, other))
						{
							for (int styles = 1; styles <= 7; styles++)
							{
								better |= take(k, withShared(n, styles, other, y));
							}
						}
					}
				}
			}
		}
		return better;
	}

	// ------------------------------------------------------------------ extras

	/** Items that might be worth bringing for single rooms: each fight's ideal gear, and the other good weapons. */
	private List<RaidPlan.Extra> extraCandidates(Kit k, boolean required)
	{
		Map<Gear, RaidPlan.Extra> out = new LinkedHashMap<>();
		for (Group g : GROUPS)
		{
			if (k.get(g) == null)
			{
				continue;
			}
			for (Weapon w : weapons.get(g))
			{
				boolean needs = g == Group.RANGED && firesAmmo(w.gear);
				Gear ammo = needs && firedBy(k, w.gear) != w.ammo ? w.ammo : null;
				if (w.gear != k.get(g).weapon())
				{
					out.putIfAbsent(w.gear, new RaidPlan.Extra(w.gear, ammo, required));
				}
			}
			for (Loadout l : idealGear.get(g))
			{
				for (int slot : ARMOUR)
				{
					if (l != null && l.get(slot) != null && l.get(slot) != k.get(g).get(slot))
					{
						out.putIfAbsent(l.get(slot), new RaidPlan.Extra(l.get(slot), null, required));
					}
				}
			}
		}
		k.extras.forEach(e -> out.remove(e.item));
		return new ArrayList<>(out.values());
	}

	private int countExtras(Kit k)
	{
		return (int) k.extras.stream().filter(e -> !e.required).count();
	}

	private void addExtras(Kit k)
	{
		// things that can't be hurt at all without some item come first and don't use up the player's allowance
		for (int i = 0; i < fights.size(); i++)
		{
			if (fightTimes(k)[i] < Rater.CANT_KILL || fights.get(i).room.timeShared)
			{
				continue;
			}
			RaidPlan.Extra best = null;
			double bestTime = Rater.CANT_KILL;
			for (RaidPlan.Extra e : extraCandidates(k, true))
			{
				k.extras.add(e);
				double t = fightTimes(k)[i];
				k.extras.remove(e);
				if (t < bestTime)
				{
					bestTime = t;
					best = e;
				}
			}
			if (best != null)
			{
				k.extras.add(best);
			}
		}
		k.cost = score(k);
		while (countExtras(k) < opt.maxExtras)
		{
			RaidPlan.Extra best = null;
			double bestCost = k.cost - 1e-6;
			for (RaidPlan.Extra e : extraCandidates(k, false))
			{
				k.extras.add(e);
				double c = score(k);
				k.extras.remove(e);
				if (c < bestCost)
				{
					bestCost = c;
					best = e;
				}
			}
			if (best == null)
			{
				return;
			}
			k.extras.add(best);
			k.cost = bestCost;
		}
	}

	/** Checks the extras again once the main setups have settled: drops any that stopped paying off, and swaps for better. */
	private void retune(Kit k)
	{
		for (int round = 0; round < 3; round++)
		{
			Kit before = k.copy();
			for (RaidPlan.Extra e : new ArrayList<>(k.extras))
			{
				if (!e.required)
				{
					k.extras.remove(e);
					k.cost = score(k);
					addExtras(k);
				}
			}
			polish(k, true);
			if (k.cost > before.cost - 1e-6)
			{
				if (k.cost > before.cost)
				{
					copy(before, k);
				}
				return;
			}
		}
	}

	private static void copy(Kit from, Kit to)
	{
		System.arraycopy(from.core, 0, to.core, 0, to.core.length);
		to.extras.clear();
		to.extras.addAll(from.extras);
		to.specs.clear();
		to.specs.addAll(from.specs);
		to.cost = from.cost;
	}

	/** A style with nothing of its own for a slot keeps on whatever another style wears there. */
	private void fillGaps(Kit k)
	{
		for (int slot : ARMOUR)
		{
			Gear any = null;
			for (Loadout l : k.core)
			{
				any = any == null && l != null ? l.get(slot) : any;
			}
			for (Group g : GROUPS)
			{
				if (slot != Slots.SHIELD && any != null && k.get(g) != null && k.get(g).get(slot) == null)
				{
					Loadout l = k.get(g).copy();
					l.set(slot, any);
					k.core[g.ordinal()] = l;
				}
			}
		}
	}

	/**
	 * When an extra ends up on for longer than the item it replaces, it belongs in the main setup, and that item is the
	 * extra. Changes nothing about the plan's time, only which of the two is called what.
	 */
	private void promote(Kit k)
	{
		for (RaidPlan.Extra e : new ArrayList<>(k.extras))
		{
			for (Group g : GROUPS)
			{
				Loadout core = k.get(g);
				Gear old = core == null ? null : core.get(e.item.slot);
				if (e.required || e.ammo != null || old == null || (e.item.slot == Slots.WEAPON && core.get(Slots.AMMO) != null)
					|| Arrays.stream(k.core).filter(l -> l != null && l.get(e.item.slot) == old).count() > 1)
				{
					continue;
				}
				double with = 0;
				double without = 0;
				boolean others = false;
				Use[] use = assign(k);
				for (int i = 0; i < use.length; i++)
				{
					boolean on = use[i] != null && use[i].loadout.get(e.item.slot) == e.item;
					others |= on && use[i].group != g;
					if (use[i] != null && use[i].group == g)
					{
						with += on ? use[i].times[i] : 0;
						without += on ? 0 : use[i].times[i];
					}
				}
				if (others || with <= without)
				{
					continue;
				}
				Kit n = k.copy();
				Loadout l = e.item.slot == Slots.WEAPON ? withWeapon(core, new Weapon(e.item, null)) : core.copy();
				l.set(e.item.slot, e.item);
				n.core[g.ordinal()] = l;
				n.extras.remove(e);
				n.extras.add(new RaidPlan.Extra(old, null, false));
				n.cost = score(n);
				if (n.cost <= k.cost + 0.5)
				{
					copy(n, k);
					break;
				}
			}
		}
	}

	/** Tools a fight can't do without (a pickaxe for the Guardians), packed from the start so they never become a main weapon. */
	private void addTools(Kit k)
	{
		for (int i = 0; i < fights.size(); i++)
		{
			String tool = fights.get(i).part.tool;
			if (tool == null || k.get(Group.MELEE) == null)
			{
				continue;
			}
			RaidPlan.Extra best = null;
			double time = Rater.CANT_KILL;
			for (Gear x : owned)
			{
				if (x.slot == Slots.WEAPON && x.name().toLowerCase().contains(tool))
				{
					double t = rater.times(greedy(Group.MELEE, new Weapon(x, null)), Group.MELEE)[i];
					if (t < time)
					{
						time = t;
						best = new RaidPlan.Extra(x, null, true);
					}
				}
			}
			if (best != null)
			{
				k.extras.add(best);
			}
		}
	}

	// ------------------------------------------------------------------ the finished plan

	private boolean quiver(Loadout l)
	{
		Gear cape = l == null ? null : l.get(Slots.CAPE);
		return cape != null && cape.name().contains("Dizana's");
	}

	/** Whether this ammo can live in the kit's quiver (arrows and bolts only), leaving the ammo slot free. */
	private boolean quiverHolds(Kit k, Gear ammo)
	{
		boolean has = false;
		for (Loadout l : k.core)
		{
			has |= quiver(l);
		}
		String n = ammo.name().toLowerCase();
		return has && (n.contains("arrow") || n.contains("bolt"));
	}

	private RaidPlan finish(Kit kit) throws InterruptedException
	{
		RaidPlan plan = new RaidPlan();
		// kits share their extras, and what is noted on them here is only about this plan
		Kit k = kit.copy();
		k.extras.replaceAll(e -> new RaidPlan.Extra(e.item, e.ammo, e.required));

		// which setup each fight uses, worked out exactly
		Use[] use = assign(k);
		double full = seconds(k, use);
		List<Callable<RaidPlan.Kill>> jobs = new ArrayList<>();
		for (int i = 0; i < use.length; i++)
		{
			if (use[i] == null)
			{
				plan.impossible.add(fights.get(i));
				continue;
			}
			int fight = i;
			jobs.add(() -> rater.explain(use[fight].loadout, use[fight].group, fight));
		}
		for (RaidPlan.Kill kill : runAll(jobs))
		{
			if (kill != null)
			{
				plan.kills.add(kill);
			}
		}
		useSpecs(plan, fights, p -> specials(k, p, along(k, true)));
		plan.unlimitedSeconds = unlimited();

		// only styles that are really used get packed
		for (Group g : GROUPS)
		{
			if (k.get(g) != null && plan.kills.stream().anyMatch(x -> x.group == g || x.specs.stream().anyMatch(u -> u.group == g)
				|| (x.fight.part.core && plan.downs.stream().anyMatch(d -> d.swings.stream().anyMatch(u -> u.group == g)))))
			{
				plan.setups.put(g, k.get(g).copy());
			}
			else
			{
				k.core[g.ordinal()] = null;
			}
		}
		for (RaidPlan.Extra e : k.extras)
		{
			for (RaidPlan.Kill kill : plan.kills)
			{
				boolean on = kill.loadout.get(e.item.slot) == e.item && k.get(kill.group).get(e.item.slot) != e.item;
				on |= kill.specs.stream().anyMatch(u -> u.weapon == e.item);
				on |= kill.fight.part.core && plan.downs.stream().anyMatch(d -> d.swings.stream().anyMatch(u -> u.weapon == e.item));
				if (on)
				{
					e.usedOn.add(kill.fight.part.name);
				}
			}
			if (e.usedOn.isEmpty())
			{
				continue;
			}
			Kit without = k.copy();
			without.extras.remove(e);
			e.saves = e.required ? 0 : seconds(without, assign(without)) - full;
			plan.extras.add(e);
		}
		pack(plan);
		listSpecs(plan, k);
		packRunes(plan);
		plan.kills.forEach(this::findBetterOff);
		Set<Spell.Book> books = booksUsed(plan);
		plan.book = books.isEmpty() ? null : books.iterator().next();
		return plan;
	}

	/** Notes the worn items a fight would go faster without. */
	private void findBetterOff(RaidPlan.Kill kill)
	{
		int fight = fights.indexOf(kill.fight);
		double now = rater.times(kill.loadout, kill.group)[fight];
		if (kill.fight.part.core || now <= 0 || now >= Rater.CANT_KILL)
		{
			return;
		}
		for (int slot : ARMOUR)
		{
			Gear on = kill.loadout.get(slot);
			if (on == null || opt.locks(kill.group).containsKey(slot) || Arrays.stream(offence(on.stats, kill.group)).noneMatch(v -> v < 0))
			{
				continue;
			}
			Loadout l = kill.loadout.copy();
			l.set(slot, null);
			double saves = (now - rater.times(l, kill.group)[fight]) * kill.seconds / now;
			if (saves >= WORTH_TELLING)
			{
				kill.betterOff.put(on, saves);
			}
		}
	}

	/** Adds up the plan's times with the special attacks in them. */
	private static void useSpecs(RaidPlan plan, List<Fight> fights, java.util.function.Function<Specials.Plain[], Specials.Outcome> how)
	{
		Specials.Plain[] plain = new Specials.Plain[fights.size()];
		Map<RaidPlan.Kill, Integer> order = new LinkedHashMap<>();
		for (RaidPlan.Kill kill : plan.kills)
		{
			int i = fights.indexOf(kill.fight);
			order.put(kill, i);
			plain[i] = new Specials.Plain(kill.group, kill.loadout, kill.seconds);
		}
		plan.total(fights);
		plan.use(how.apply(plain), order);
	}

	/** Lists the weapons whose special attack is used, and packs the ones that are along for nothing else. */
	private void listSpecs(RaidPlan plan, Kit k)
	{
		Map<Gear, List<String>> used = new LinkedHashMap<>();
		for (RaidPlan.Kill kill : plan.kills)
		{
			if (kill.fight.part.provided == null)
			{
				kill.specs.forEach(u -> RaidPlanner.note(used, u.weapon, kill.fight.part.name));
			}
			if (kill.fight.part.core)
			{
				plan.downs.forEach(d -> d.swings.stream().filter(x -> x.spec || k.specs.contains(x.weapon))
					.forEach(x -> RaidPlanner.note(used, x.weapon, kill.fight.part.name)));
			}
		}
		Specials.Plain[] plain = plain(assign(k));
		List<Gear> along = along(k, true);
		double saved = specials(k, plain, along).saved;
		used.forEach((w, on) ->
		{
			List<Gear> without = new ArrayList<>(along);
			without.remove(w);
			boolean carried = !k.specs.contains(w);
			RaidPlan.SpecItem item = new RaidPlan.SpecItem(w, carried, saved - specials(k, plain, without).saved);
			item.usedOn.addAll(on);
			plan.specs.add(item);
			if (!carried)
			{
				RaidPlan.addOnce(plan.inventory, w);
			}
		});
		plan.specs.sort(Comparator.comparingDouble(x -> -x.saves));
	}

	private static void note(Map<Gear, List<String>> used, Gear weapon, String on)
	{
		List<String> l = used.computeIfAbsent(weapon, w -> new ArrayList<>());
		if (!l.contains(on))
		{
			l.add(on);
		}
	}

	/** The raid with every fight in its own best gear, and every special attack weapon along. */
	private double unlimited()
	{
		double[] t = new double[fights.size()];
		Specials.Plain[] plain = new Specials.Plain[t.length];
		for (int i = 0; i < t.length; i++)
		{
			t[i] = Rater.CANT_KILL;
			for (Group g : GROUPS)
			{
				if (ideal.get(g)[i] < t[i])
				{
					t[i] = ideal.get(g)[i];
					plain[i] = new Specials.Plain(g, idealGear.get(g)[i], t[i]);
				}
			}
		}
		return sum(t) - specials.plan(plain, owned, (i, g) -> idealGear.get(g)[i] == null ? plain[i].loadout : idealGear.get(g)[i],
			opt.maxSpecs > 0, Options.FULL).saved;
	}

	/** Fills the slots damage doesn't care about, sorts out the ammo slot, and splits worn from carried. */
	private void pack(RaidPlan plan)
	{
		for (int slot : ARMOUR)
		{
			boolean empty = true;
			for (Loadout l : plan.setups.values())
			{
				empty &= l.get(slot) == null && !(slot == Slots.SHIELD && l.weapon().stats.twoHanded());
			}
			if (empty && !plan.setups.isEmpty())
			{
				Gear filler = owned.stream().filter(x -> x.slot == slot && noPenalty(x))
					.max(Comparator.comparingInt(RaidPlanner::tieRank)).orElse(null);
				if (filler != null && tieRank(filler) > 0)
				{
					plan.setups.values().forEach(l -> l.set(slot, filler));
					for (RaidPlan.Kill k : plan.kills)
					{
						if (k.loadout.get(slot) == null && (slot != Slots.SHIELD || !k.loadout.weapon().stats.twoHanded()))
						{
							k.loadout.set(slot, filler);
						}
					}
				}
			}
		}
		packAmmo(plan);

		Group worn = null;
		int most = -1;
		for (Map.Entry<Group, Loadout> e : plan.setups.entrySet())
		{
			int n = 0;
			for (int s = 0; s < Slots.COUNT; s++)
			{
				n += e.getValue().get(s) != null ? 1 : 0;
			}
			if (n > most)
			{
				most = n;
				worn = e.getKey();
			}
		}
		plan.worn = worn;
		if (worn == null)
		{
			return;
		}
		Loadout on = plan.setups.get(worn);
		for (Map.Entry<Group, Loadout> e : plan.setups.entrySet())
		{
			List<Gear> items = new ArrayList<>();
			RaidPlan.addOnce(items, e.getValue().weapon());
			for (int s = 0; s < Slots.COUNT; s++)
			{
				RaidPlan.addOnce(items, e.getValue().get(s));
			}
			for (Gear g : items)
			{
				if (on.get(g.slot) != g)
				{
					RaidPlan.addOnce(plan.inventory, g);
				}
			}
		}
		for (RaidPlan.Extra e : plan.extras)
		{
			RaidPlan.addOnce(plan.inventory, e.item);
			if (e.ammo != null && e.ammo != plan.quiverAmmo && on.get(Slots.AMMO) != e.ammo)
			{
				RaidPlan.addOnce(plan.inventory, e.ammo);
			}
		}
	}

	/** Packs the runes for the plan's spells: in the pouch, the most used ones first, and what doesn't fit next to it. */
	private void packRunes(RaidPlan plan)
	{
		Map<Rune, Double> used = new EnumMap<>(Rune.class);
		for (RaidPlan.Kill k : plan.kills)
		{
			if (!k.fight.part.core)
			{
				Rune.of(Rune.needed(k.loadout.spell, k.loadout)).forEach(r -> used.merge(r, k.seconds, Double::sum));
			}
		}
		if (used.isEmpty())
		{
			return;
		}
		List<Rune> runes = new ArrayList<>(used.keySet());
		runes.sort(Comparator.comparingDouble(r -> -used.get(r)));
		plan.pouch = opt.pouch;
		int fit = opt.pouch == null ? 0 : Math.min(opt.pouch.holds, runes.size());
		plan.pouchRunes.addAll(runes.subList(0, fit));
		plan.looseRunes.addAll(runes.subList(fit, runes.size()));
		if (opt.pouch != null)
		{
			plan.inventory.add(opt.pouch.item);
		}
		plan.looseRunes.forEach(r -> plan.inventory.add(r.item()));
	}

	private static boolean noPenalty(Gear g)
	{
		Equip e = g.stats;
		return e.stab() >= 0 && e.slash() >= 0 && e.crush() >= 0 && e.magic() >= 0 && e.ranged() >= 0;
	}

	/** The best blessing: the highest Rada's, else whatever gives the most prayer. */
	static Gear blessing(Collection<Gear> gear)
	{
		Gear best = null;
		int top = 0;
		for (Gear a : gear)
		{
			if (a.slot != Slots.AMMO || a.stats.firedAmmo())
			{
				continue;
			}
			String n = a.name();
			int rank = a.stats.prayer() + (n.startsWith("Rada's blessing") ? 100 + Character.getNumericValue(n.charAt(n.length() - 1)) : 0);
			if (rank > top)
			{
				top = rank;
				best = a;
			}
		}
		return best;
	}

	/**
	 * Decides what the ammo slot holds. Ammo a weapon in the plan fires has to be worn (or sit in Dizana's quiver); with
	 * nothing to fire, the slot is free for a blessing. Swapping the two mid-raid is never worth it.
	 */
	private void packAmmo(RaidPlan plan)
	{
		Loadout ranged = plan.setups.get(Group.RANGED);
		List<Gear> fired = new ArrayList<>();
		List<String> by = new ArrayList<>();
		if (ranged != null && ranged.get(Slots.AMMO) != null)
		{
			fired.add(ranged.get(Slots.AMMO));
			by.add(ranged.weapon().displayName);
		}
		for (RaidPlan.Extra e : plan.extras)
		{
			if (e.ammo != null && !fired.contains(e.ammo))
			{
				fired.add(e.ammo);
				by.add(e.item.displayName);
			}
		}
		Gear blessing = opt.ammo != null && !opt.ammo.stats.firedAmmo() ? own(opt.ammo) : blessing(owned);
		boolean quiver = plan.setups.values().stream().anyMatch(this::quiver);
		Gear slot = blessing;
		if (fired.isEmpty())
		{
			String why = ranged == null ? "no ranged weapon in this plan"
				: ranged.weapon().displayName + " fires nothing from the ammo slot";
			plan.ammoNote = blessing == null ? "Ammo slot is free (" + why + ")."
				: blessing.displayName + " (+" + blessing.stats.prayer() + " prayer): " + why + ".";
		}
		else
		{
			Gear first = fired.get(0);
			String lower = first.name().toLowerCase();
			if (quiver && (lower.contains("arrow") || lower.contains("bolt")))
			{
				plan.quiverAmmo = first;
				if (fired.size() > 1)
				{
					slot = fired.get(1);
					plan.ammoNote = first.displayName + " in the quiver for " + by.get(0) + ", " + slot.displayName + " in the ammo slot for "
						+ by.get(1) + ".";
				}
				else
				{
					plan.ammoNote = first.displayName + " in the quiver for " + by.get(0)
						+ (blessing == null ? "." : ", so the ammo slot is free for " + blessing.displayName + ".");
				}
			}
			else
			{
				slot = first;
				plan.ammoNote = first.displayName + " stays on all raid: " + by.get(0) + " needs it."
					+ (blessing == null ? "" : " Leave " + blessing.displayName + " at home; its +" + blessing.stats.prayer()
					+ " prayer isn't worth a slot and an extra click.");
			}
		}
		for (Loadout l : plan.setups.values())
		{
			l.set(Slots.AMMO, slot);
		}
		// the kills keep the ammo they were calculated with; styles that fire nothing just show what's worn
		for (RaidPlan.Kill kill : plan.kills)
		{
			if (kill.loadout.get(Slots.AMMO) == null)
			{
				kill.loadout.set(Slots.AMMO, slot);
			}
		}
	}

	// ------------------------------------------------------------------ the gear you're carrying

	/**
	 * How the raid goes with exactly this gear: every fight uses the best that can be put on from it.
	 *
	 * @param opt    whether to count special attacks, and liquid adrenaline
	 * @param loaded darts to assume inside a blowpipe (they can't be seen from outside), or null for the best carried
	 */
	public static RaidPlan evaluate(List<Gear> carried, PlayerSetup player, List<Fight> fights, Spell.Book book,
		Gear loaded, Options opt, Map<String, Gear> provided, ExecutorService pool) throws InterruptedException
	{
		RaidPlan plan = new RaidPlan();
		PlayerSetup p = withBook(player, book);
		Gear dart = loaded != null ? loaded : bestDart(carried);
		Rater rater = new Rater(fights, player, book, opt.wrath, Collections.emptySet(), provided);
		List<Future<RaidPlan.Kill>> jobs = new ArrayList<>();
		for (int i = 0; i < fights.size(); i++)
		{
			int fight = i;
			jobs.add(pool.submit(() ->
			{
				Fight f = fights.get(fight);
				RaidPlan.Kill best = null;
				for (Group g : f.part.styles)
				{
					Optimizer.Result r = bisSearch(carried, p, f, g, null, opt.wrath, dart, provided);
					RaidPlan.Kill k = r == null ? null : rater.explain(r.loadout, g, fight);
					if (k != null && (best == null || k.seconds < best.seconds))
					{
						best = k;
					}
				}
				return best;
			}));
		}
		for (int i = 0; i < jobs.size(); i++)
		{
			RaidPlan.Kill k = get(jobs.get(i));
			if (k == null)
			{
				plan.impossible.add(fights.get(i));
			}
			else
			{
				plan.kills.add(k);
			}
		}
		// whatever is in the ammo slot stays there while a weapon fires nothing from it
		Gear ammo = carried.stream().filter(g -> g.slot == Slots.AMMO).findFirst().orElse(null);
		for (RaidPlan.Kill k : plan.kills)
		{
			if (k.loadout.get(Slots.AMMO) == null)
			{
				k.loadout.set(Slots.AMMO, ammo);
			}
		}
		Map<Group, Loadout> longest = new EnumMap<>(Group.class);
		plan.kills.stream().filter(k -> k.fight.part.provided == null).sorted(Comparator.comparingDouble(k -> k.seconds))
			.forEach(k -> longest.put(k.group, k.loadout));
		Specials specials = new Specials(fights, player, rater, dart, opt.adrenaline, provided);
		useSpecs(plan, fights, x -> specials.plan(x, carried,
			(i, g) -> x[i].group == g || !longest.containsKey(g) ? x[i].loadout : longest.get(g), opt.maxSpecs > 0, Options.FULL));
		Set<Spell.Book> books = booksUsed(plan);
		plan.book = books.isEmpty() ? null : books.iterator().next();
		return plan;
	}
}
