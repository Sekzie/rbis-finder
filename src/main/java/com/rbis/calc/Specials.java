package com.rbis.calc;

import com.bisfinder.calc.CombatStyle;
import com.bisfinder.calc.DpsCalc;
import com.bisfinder.calc.Gear;
import com.bisfinder.calc.Loadout;
import com.bisfinder.calc.Optimizer.Group;
import com.bisfinder.calc.PlayerSetup;
import com.bisfinder.calc.Slots;
import com.bisfinder.calc.Target;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Spends the special attack bar over a whole raid. Each boss can take defence-lowering specs, damage specs, or a mix; what
 * is used on one is missing on the next, except where the raid fills the bar up again. Energy comes back at 10% every 30
 * seconds of fighting.
 *
 * <p>Like everywhere else in RBIS the whole team is taken to do what you do, so everybody uses these specs.
 *
 * <p>Phase 2 of the Wardens is played out down by down: the core is only open for a while, so harder hits can mean one
 * down less.
 */
final class Specials
{
	private static final double TICK = 0.6;
	/** Special energy back per second (10% every 30 seconds). */
	private static final double REGEN = 10.0 / 30;
	/** Energy is counted in steps of 2.5%, which every cost is a multiple of, halved or not. */
	private static final double UNIT = 2.5;
	/** Special attacks on a boss have to save this many seconds, or they aren't worth the trouble. */
	private static final double MIN_GAIN = 1;
	/** The most defence-lowering specs you use on one boss. */
	private static final int MAX_DRAINS = 3;
	/** Of a bigger team, only this many defence-lowering specs per round are followed. */
	private static final int MAX_ROLLS = 5;
	/** A dose of liquid adrenaline halves costs for 150 seconds; the bottle has two. */
	private static final double ADRENALINE = 300;
	/** Only relevant for gear that barely hurts the core. */
	private static final int MAX_DOWNS = 15;
	/** Ticks left on the core that a small delay can eat up. */
	private static final int TIGHT = 4;

	/** What a weapon's special attack does to Defence. */
	private enum Drain
	{
		ELDER_MAUL, DWH, ACCURSED, EMBERLIGHT, ARCLIGHT, BGS
	}

	/** How a fight goes without special attacks. */
	static final class Plain
	{
		final Group group;
		final Loadout loadout;
		final double seconds;

		Plain(Group group, Loadout loadout, double seconds)
		{
			this.group = group;
			this.loadout = loadout;
			this.seconds = seconds;
		}
	}

	/** What is worn for a style during a fight, before the spec weapon goes in. */
	interface Wardrobe
	{
		Loadout get(int fight, Group g);
	}

	/** The raid with special attacks. */
	static final class Outcome
	{
		/** Seconds faster than the plain times (can be negative: the core's windows may cost more than plain damage does). */
		double saved;
		/** What each fight's plain seconds are multiplied by. */
		final double[] factor;
		final List<List<RaidPlan.SpecUse>> uses = new ArrayList<>();
		/** Seconds the special attacks on each fight save. */
		final double[] saves;
		/** What to do on each core of the phase 2 Warden. */
		List<RaidPlan.Down> downs = Collections.emptyList();

		Outcome(int fights)
		{
			factor = new double[fights];
			java.util.Arrays.fill(factor, 1);
			saves = new double[fights];
			for (int i = 0; i < fights; i++)
			{
				uses.add(Collections.emptyList());
			}
		}
	}

	/** One special (or normal) attack: average damage, chance to land, and how long it takes. */
	private static final class Hit
	{
		final double damage;
		final double land;
		final double ticks;
		final Loadout loadout;

		Hit(double damage, double land, double ticks, Loadout loadout)
		{
			this.damage = damage;
			this.land = land;
			this.ticks = ticks;
			this.loadout = loadout;
		}
	}

	private static final Hit NOTHING = new Hit(0, 0, 4, null);

	/** A spec weapon ready for one fight. */
	private static final class Option
	{
		final Gear weapon;
		final Group group;
		final Loadout loadout;
		final int cost;
		final Drain drain;

		Option(Gear weapon, Group group, Loadout loadout, int cost, Drain drain)
		{
			this.weapon = weapon;
			this.group = group;
			this.loadout = loadout;
			this.cost = cost;
			this.drain = drain;
		}
	}

	/** One stretch of fighting against the same enemy. */
	private static final class Stage
	{
		/** The fights in it: phases of one health bar, forms of a time-shared one, or the Warden's downs and core. */
		final List<Integer> fights = new ArrayList<>();
		/** Seconds of each of those, before specs. */
		final List<Double> seconds = new ArrayList<>();
		double total;
		/** Damage you have to do yourself in the first of the fights. */
		double hp;
		boolean fresh;
		boolean specs;
		boolean shared;
		boolean warden;
		boolean half;
		/** Seconds spent in this place before it. */
		double before;
	}

	/** One way through a stage. */
	private static final class Action
	{
		/** Energy it takes in all, and how much of it at the start. */
		double cost;
		double start;
		double seconds;
		/** Energy left afterwards, when that was worked out along the way (else -1). */
		double end = -1;
		List<RaidPlan.SpecUse> uses = Collections.emptyList();
		List<RaidPlan.Down> downs = Collections.emptyList();
		/** The Warden's downs: seconds per fight of the stage. */
		double[] split;
	}

	/** The best way to arrive at a stage with some amount of energy. */
	private static final class Node
	{
		final double energy;
		final double seconds;
		final Node prev;
		final Action action;

		Node(double energy, double seconds, Node prev, Action action)
		{
			this.energy = energy;
			this.seconds = seconds;
			this.prev = prev;
			this.action = action;
		}
	}

	private final List<Fight> fights;
	private final PlayerSetup player;
	private final Rater rater;
	private final Gear dart;
	private final boolean adrenaline;
	private final Map<String, Gear> provided;
	private final Map<Long, Hit> hits = new ConcurrentHashMap<>();
	private final Map<String, Target> targets = new ConcurrentHashMap<>();

	Specials(List<Fight> fights, PlayerSetup player, Rater rater, Gear dart, boolean adrenaline, Map<String, Gear> provided)
	{
		this.fights = fights;
		this.player = player;
		this.rater = rater;
		this.dart = dart;
		this.adrenaline = adrenaline;
		this.provided = provided;
	}

	/** Energy the weapon's special attack costs, or null when it has none that matters here. */
	static Integer cost(Gear weapon)
	{
		return weapon.slot != Slots.WEAPON ? null : weapon.name().equals("Dawnbringer") ? Integer.valueOf(35) : DpsCalc.SPEC_COSTS.get(plainName(weapon));
	}

	/** The name without a poison mark: all versions of a dagger have the same special attack. */
	static String plainName(Gear weapon)
	{
		return weapon.name().replaceAll("\\s*\\(p\\+*\\)$", "");
	}

	private static Drain drain(Gear weapon)
	{
		String n = weapon.name();
		return n.startsWith("Elder maul") ? Drain.ELDER_MAUL : n.startsWith("Dragon warhammer") ? Drain.DWH
			: n.startsWith("Accursed sceptre") ? Drain.ACCURSED : n.equals("Emberlight") ? Drain.EMBERLIGHT
			: n.equals("Arclight") ? Drain.ARCLIGHT : n.startsWith("Bandos godsword") ? Drain.BGS : null;
	}

	/**
	 * The fastest use of the bar.
	 *
	 * @param plain     each fight without specs (null where nothing works)
	 * @param carried   everything along: its weapons can be used, its ammo fired and its shields worn
	 * @param useSpecs  false to only play out the Wardens' downs
	 * @param maxSwitch the most items to change for a special attack
	 */
	Outcome plan(Plain[] plain, Collection<Gear> carried, Wardrobe wardrobe, boolean useSpecs, int maxSwitch)
	{
		List<Stage> stages = stages(plain);
		List<Node> nodes = new ArrayList<>(Collections.singletonList(new Node(100, 0, null, null)));
		for (Stage s : stages)
		{
			if (s.fresh)
			{
				Node best = Collections.min(nodes, Comparator.comparingDouble(n -> n.seconds));
				nodes = Collections.singletonList(new Node(100, best.seconds, best, null));
			}
			double regen = REGEN * (lightbearer(plain[s.fights.get(0)].loadout) ? 2 : 1);
			List<Action> actions = s.warden ? null : actions(s, plain, carried, wardrobe, useSpecs, maxSwitch, regen);
			Core core = s.warden ? new Core(s, plain, carried, wardrobe, useSpecs, maxSwitch, regen) : null;
			Map<Integer, Node> next = new HashMap<>();
			for (Node n : nodes)
			{
				for (Action a : s.warden ? core.actions(n.energy) : actions)
				{
					double back = regen * a.seconds;
					if (a.end < 0 && (a.start > n.energy + 1e-9 || a.cost > n.energy + back + 1e-9))
					{
						continue;
					}
					double left = a.end >= 0 ? a.end : Math.min(100, n.energy + back - a.cost);
					Node m = new Node(left, n.seconds + a.seconds, n, a);
					next.merge((int) (left * 2), m, (x, y) -> x.seconds <= y.seconds ? x : y);
				}
			}
			nodes = undominated(next.values());
		}
		return outcome(Collections.min(nodes, Comparator.comparingDouble(n -> n.seconds)), stages, plain);
	}

	private Outcome outcome(Node last, List<Stage> stages, Plain[] plain)
	{
		Outcome out = new Outcome(fights.size());
		int at = stages.size() - 1;
		for (Node n = last; n != null; n = n.prev)
		{
			Action a = n.action;
			if (a == null)
			{
				continue;
			}
			Stage s = stages.get(at--);
			out.saved += s.total - a.seconds;
			for (int j = 0; j < s.fights.size(); j++)
			{
				int i = s.fights.get(j);
				// a boss with several health bars has a stage for each: average them
				double part = fights.get(i).part.bars ? 1 / fights.get(i).part.count : 1;
				double f = a.split != null ? a.split[j] / s.seconds.get(j) : a.seconds / s.total;
				out.factor[i] += (f - 1) * part;
			}
			if (!a.uses.isEmpty())
			{
				out.saves[place(s, a.uses.get(0), plain)] += s.total - a.seconds;
				for (int x = a.uses.size() - 1; x >= 0; x--)
				{
					RaidPlan.SpecUse u = a.uses.get(x);
					int i = place(s, u, plain);
					out.uses.set(i, merge(Collections.singletonList(u), out.uses.get(i)));
				}
			}
			if (s.warden)
			{
				out.downs = a.downs;
			}
		}
		return out;
	}

	/** The fight to list a special attack with: of a boss that changes form, one that this style hurts. */
	private int place(Stage s, RaidPlan.SpecUse u, Plain[] plain)
	{
		for (int i : s.fights)
		{
			if (s.shared && plain[i].group == u.group)
			{
				return i;
			}
		}
		for (int i : s.fights)
		{
			if (s.shared && fights.get(i).part.styles.contains(u.group))
			{
				return i;
			}
		}
		return s.fights.get(0);
	}

	/** The special attacks of several health bars of one boss together. */
	private static List<RaidPlan.SpecUse> merge(List<RaidPlan.SpecUse> a, List<RaidPlan.SpecUse> b)
	{
		if (b.isEmpty())
		{
			return a;
		}
		Map<Gear, RaidPlan.SpecUse> all = new LinkedHashMap<>();
		for (List<RaidPlan.SpecUse> l : java.util.Arrays.asList(a, b))
		{
			for (RaidPlan.SpecUse u : l)
			{
				all.merge(u.weapon, u, (x, y) -> new RaidPlan.SpecUse(x.weapon, x.group, x.loadout, x.count + y.count, x.lowersDefence));
			}
		}
		return new ArrayList<>(all.values());
	}

	private static boolean lightbearer(Loadout l)
	{
		return l.get(Slots.RING) != null && l.get(Slots.RING).name().equals("Lightbearer");
	}

	private static List<Node> undominated(Collection<Node> nodes)
	{
		List<Node> sorted = new ArrayList<>(nodes);
		sorted.sort(Comparator.comparingDouble((Node n) -> n.seconds).thenComparingDouble(n -> -n.energy));
		List<Node> out = new ArrayList<>();
		double most = -1;
		for (Node n : sorted)
		{
			if (n.energy > most + 1e-9)
			{
				out.add(n);
				most = n.energy;
			}
		}
		return out;
	}

	// ------------------------------------------------------------------ the raid in stages

	private List<Stage> stages(Plain[] plain)
	{
		List<Stage> out = new ArrayList<>();
		String place = null;
		double before = 0;
		boolean fresh = false;
		for (int i = 0; i < fights.size(); )
		{
			RaidRoom room = fights.get(i).room;
			if (!room.place.equals(place))
			{
				fresh |= !room.keepsEnergy;
				before = 0;
				place = room.place;
			}
			int to = i + 1;
			RaidPart part = fights.get(i).part;
			boolean warden = part.downs;
			while (to < fights.size() && fights.get(to).room == room && (room.timeShared || fights.get(to).part.goesOn
				|| (warden && (fights.get(to).part.downs || fights.get(to).part.core))))
			{
				to++;
			}
			Stage s = new Stage();
			for (int j = i; j < to; j++)
			{
				if (plain[j] != null && plain[j].seconds > 0)
				{
					s.fights.add(j);
					s.seconds.add(plain[j].seconds);
				}
			}
			boolean whole = s.fights.size() == to - i;
			int copies = part.bars ? (int) part.count : 1;
			i = to;
			if (s.fights.isEmpty())
			{
				continue;
			}
			Fight first = fights.get(s.fights.get(0));
			s.before = before;
			s.shared = room.timeShared;
			s.specs = first.part.boss;
			// without a way to hurt every part of it there is nothing to play out
			s.warden = warden && whole && fights.get(s.fights.get(s.fights.size() - 1)).part.core;
			s.specs &= !warden;
			s.hp = first.target.hp * first.share / copies;
			if (s.shared)
			{
				double rate = 0;
				for (double t : s.seconds)
				{
					rate += 1 / t;
				}
				s.total = room.parts.size() / rate;
			}
			else
			{
				s.total = s.seconds.stream().mapToDouble(t -> t).sum() / copies;
			}
			before += s.total * copies;
			for (int c = 0; c < copies; c++)
			{
				Stage x = c == 0 ? s : copy(s);
				x.fresh = fresh;
				fresh = false;
				out.add(x);
			}
			if (s.warden)
			{
				// the adrenaline is drunk at the start of the Wardens and lasts through phase 2
				for (Stage x : out)
				{
					x.half |= adrenaline && fights.get(x.fights.get(0)).room == room;
				}
			}
		}
		return out;
	}

	private static Stage copy(Stage s)
	{
		Stage x = new Stage();
		x.fights.addAll(s.fights);
		x.seconds.addAll(s.seconds);
		x.total = s.total;
		x.hp = s.hp;
		x.specs = s.specs;
		x.shared = s.shared;
		x.before = s.before;
		return x;
	}

	// ------------------------------------------------------------------ one boss

	/** Every sensible way to use specs in a stage, nothing at all included. */
	private List<Action> actions(Stage s, Plain[] plain, Collection<Gear> carried, Wardrobe wardrobe, boolean useSpecs, int maxSwitch,
		double regen)
	{
		List<Action> out = new ArrayList<>();
		Action none = new Action();
		none.seconds = s.total;
		out.add(none);
		if (!s.specs || !useSpecs)
		{
			return out;
		}
		List<Option> damage = new ArrayList<>();
		List<Option> drains = new ArrayList<>();
		for (Option o : options(s, plain, carried, wardrobe, maxSwitch))
		{
			(o.drain == null ? damage : drains).add(o);
		}
		double costs = s.half ? 0.5 : 1;
		double budget = 100 + regen * s.total;
		int fight = s.fights.get(0);
		drains.sort(Comparator.comparing(o -> o.drain));
		for (List<Option> lower : multisets(drains))
		{
			Action base = new Action();
			double[] dealt = new double[1];
			Map<String, State> states = new LinkedHashMap<>();
			states.put("", new State(new Target.Reductions(), 1));
			for (Option o : lower)
			{
				base.cost += o.cost * costs;
				states = roll(states, o, fight, dealt, base);
			}
			base.start = base.cost;
			if (base.start > 100)
			{
				continue;
			}
			double rate = 0; // seconds a point of damage saves, with the Defence as it is by then
			for (State st : states.values())
			{
				double first = slowdown(s, plain, st.r, 0);
				rate += st.chance * first * (s.shared ? s.total : s.seconds.get(0) * s.total / sum(s)) / s.hp;
				base.seconds += st.chance * rest(s, plain, st.r);
			}
			base.seconds -= Math.min(dealt[0], s.hp) * rate;
			base.uses = uses(lower);
			if (!lower.isEmpty())
			{
				out.add(base);
			}
			fill(out, base, damage, states, fight, s.hp - dealt[0], rate, costs, budget);
		}
		out.removeIf(a -> a != none && a.seconds > s.total - MIN_GAIN);
		// anything that costs as much and is slower is never the answer
		List<Action> good = new ArrayList<>();
		for (Action a : out)
		{
			if (out.stream().noneMatch(b -> b != a && b.cost <= a.cost && b.start <= a.start && b.seconds <= a.seconds
				&& (b.cost < a.cost || b.start < a.start || b.seconds < a.seconds)))
			{
				good.add(a);
			}
		}
		return good;
	}

	private static double sum(Stage s)
	{
		return s.seconds.stream().mapToDouble(t -> t).sum();
	}

	/** Adds the best damage specs for every amount of energy on top of the defence-lowering ones in {@code base}. */
	private void fill(List<Action> out, Action base, List<Option> damage, Map<String, State> states, int fight, double hp, double rate,
		double costs, double budget)
	{
		int size = (int) ((budget - base.cost) / UNIT);
		if (size <= 0 || damage.isEmpty())
		{
			return;
		}
		double[] gain = new double[size + 1];
		double[] dealt = new double[size + 1];
		int[] pick = new int[size + 1];
		java.util.Arrays.fill(pick, -1);
		double[] each = new double[damage.size()];
		double[] saves = new double[damage.size()];
		for (int w = 0; w < damage.size(); w++)
		{
			double ticks = 0;
			for (State st : states.values())
			{
				Hit h = hit(damage.get(w).loadout, damage.get(w).group, fight, st.r, true);
				each[w] += st.chance * h.damage;
				ticks += st.chance * h.ticks;
			}
			saves[w] = each[w] * rate - ticks * TICK;
		}
		for (int e = 1; e <= size; e++)
		{
			gain[e] = gain[e - 1];
			dealt[e] = dealt[e - 1];
			for (int w = 0; w < damage.size(); w++)
			{
				int c = (int) Math.round(damage.get(w).cost * costs / UNIT);
				if (c <= e && saves[w] > 0 && dealt[e - c] + each[w] <= hp && gain[e - c] + saves[w] > gain[e] + 1e-9)
				{
					gain[e] = gain[e - c] + saves[w];
					dealt[e] = dealt[e - c] + each[w];
					pick[e] = w;
				}
			}
			if (pick[e] >= 0)
			{
				List<Option> used = new ArrayList<>();
				for (int x = e; x > 0; )
				{
					if (pick[x] < 0)
					{
						x--;
						continue;
					}
					used.add(damage.get(pick[x]));
					x -= (int) Math.round(damage.get(pick[x]).cost * costs / UNIT);
				}
				used.sort(Comparator.comparingInt(damage::indexOf));
				Action a = new Action();
				a.start = base.start;
				a.cost = base.cost + e * UNIT;
				a.seconds = base.seconds - gain[e];
				a.uses = new ArrayList<>(base.uses);
				a.uses.addAll(uses(used));
				out.add(a);
			}
		}
	}

	private static List<RaidPlan.SpecUse> uses(List<Option> specs)
	{
		List<RaidPlan.SpecUse> out = new ArrayList<>();
		for (int i = 0; i < specs.size(); )
		{
			int j = i;
			while (j < specs.size() && specs.get(j) == specs.get(i))
			{
				j++;
			}
			Option o = specs.get(i);
			out.add(new RaidPlan.SpecUse(o.weapon, o.group, o.loadout, j - i, o.drain != null));
			i = j;
		}
		return out;
	}

	/** Every handful of defence-lowering specs, the empty one included. */
	private static List<List<Option>> multisets(List<Option> drains)
	{
		List<List<Option>> out = new ArrayList<>();
		out.add(Collections.emptyList());
		for (int from = 0, size = 0; size < MAX_DRAINS; size++)
		{
			int to = out.size();
			for (int i = from; i < to; i++)
			{
				List<Option> l = out.get(i);
				for (int d = l.isEmpty() ? 0 : drains.indexOf(l.get(l.size() - 1)); d < drains.size(); d++)
				{
					List<Option> more = new ArrayList<>(l);
					more.add(drains.get(d));
					out.add(more);
				}
			}
			from = to;
		}
		return out;
	}

	/** A Defence the specs so far may have left, and how likely it is. */
	private static final class State
	{
		final Target.Reductions r;
		final double chance;

		State(Target.Reductions r, double chance)
		{
			this.r = r;
			this.chance = chance;
		}
	}

	/** The whole team uses a defence-lowering spec once, one after the other. */
	private Map<String, State> roll(Map<String, State> states, Option o, int fight, double[] dealt, Action a)
	{
		boolean tekton = fights.get(fight).target.name.startsWith("Tekton");
		int team = (int) Math.max(1, Math.min(MAX_ROLLS, Math.round(fights.get(fight).part.count / fights.get(fight).share)));
		double damage = 0;
		double ticks = 0;
		for (int n = 0; n < team; n++)
		{
			Map<String, State> next = new LinkedHashMap<>();
			for (State s : states.values())
			{
				Hit h = hit(o.loadout, o.group, fight, s.r, true);
				damage += s.chance * h.damage / team;
				ticks += s.chance * h.ticks / team;
				boolean hammer = o.drain == Drain.DWH || o.drain == Drain.ELDER_MAUL;
				// the first hammer or maul on Tekton always lands
				double land = tekton && hammer && s.r.dwh + s.r.elderMaul + s.r.tektonMisses == 0 ? 1 : h.land;
				if (land <= 0)
				{
					put(next, s.r, s.chance);
					continue;
				}
				Target.Reductions hit = s.r.copy();
				switch (o.drain)
				{
					case DWH:
						hit.dwh++;
						break;
					case ELDER_MAUL:
						hit.elderMaul++;
						break;
					case BGS:
						// drains what it deals; rounded so the outcomes stay few
						hit.bgsDamage += (int) (Math.round(h.damage / h.land / 5) * 5);
						break;
					case ARCLIGHT:
						hit.arclight++;
						break;
					case EMBERLIGHT:
						hit.emberlight++;
						break;
					default:
						hit.accursed = true;
				}
				put(next, hit, s.chance * land);
				if (land < 1)
				{
					Target.Reductions miss = s.r.copy();
					miss.tektonMisses += tekton && hammer ? 1 : 0;
					miss.bgsDamage += tekton && o.drain == Drain.BGS ? 10 : 0;
					put(next, miss, s.chance * (1 - land));
				}
			}
			states = next;
		}
		dealt[0] += damage;
		a.seconds += ticks * TICK;
		return states;
	}

	private static void put(Map<String, State> states, Target.Reductions r, double chance)
	{
		states.merge(key(r), new State(r, chance), (a, b) -> new State(a.r, a.chance + b.chance));
	}

	private static String key(Target.Reductions r)
	{
		return r.dwh + "/" + r.elderMaul + "/" + r.bgsDamage + "/" + r.arclight + "/" + r.emberlight + "/" + r.tektonMisses + "/" + r.accursed;
	}

	/** Seconds the whole stage takes at this Defence. */
	private double rest(Stage s, Plain[] plain, Target.Reductions r)
	{
		if (s.shared)
		{
			return s.total * slowdown(s, plain, r, 0);
		}
		double t = 0;
		for (int j = 0; j < s.fights.size(); j++)
		{
			t += s.seconds.get(j) * slowdown(s, plain, r, j);
		}
		return t * s.total / sum(s);
	}

	/** How the time of one of the stage's fights changes at this Defence: 0.8 when it takes a fifth less. */
	private double slowdown(Stage s, Plain[] plain, Target.Reductions r, int j)
	{
		if (!s.shared)
		{
			return slowdown(plain[s.fights.get(j)], s.fights.get(j), r);
		}
		double before = 0;
		double after = 0;
		for (int i : s.fights)
		{
			before += 1 / plain[i].seconds;
			after += 1 / plain[i].seconds / slowdown(plain[i], i, r);
		}
		return before / after;
	}

	private double slowdown(Plain p, int fight, Target.Reductions r)
	{
		String k = key(r);
		if (k.equals("0/0/0/0/0/0/false"))
		{
			return 1;
		}
		double was = rater.dps(p.loadout, p.group, fight, fights.get(fight).target, 0);
		double now = rater.dps(p.loadout, p.group, fight, target(fight, r), k.hashCode());
		return now <= 0 || was <= 0 ? 1 : was / now;
	}

	private Target target(int fight, Target.Reductions r)
	{
		return targets.computeIfAbsent(fight + "|" + key(r), k -> fights.get(fight).target.withReductions(r));
	}

	// ------------------------------------------------------------------ attacks

	/** The spec weapons along that work in a stage, each in the style it does best. */
	private List<Option> options(Stage s, Plain[] plain, Collection<Gear> carried, Wardrobe wardrobe, int maxSwitch)
	{
		List<Option> out = new ArrayList<>();
		int fight = s.fights.get(0);
		String given = fights.get(fight).part.provided;
		if (given != null)
		{
			Gear w = provided.get(given);
			if (w != null && cost(w) != null)
			{
				out.add(new Option(w, plain[fight].group, plain[fight].loadout, cost(w), null));
			}
			return out;
		}
		for (Gear w : carried)
		{
			Integer cost = cost(w);
			if (cost == null)
			{
				continue;
			}
			Option best = null;
			double most = 0;
			for (Group g : Group.values())
			{
				boolean allowed = false;
				for (int i : s.fights)
				{
					allowed |= fights.get(i).part.styles.contains(g);
				}
				Loadout l = allowed ? armed(w, g, fight, plain, carried, wardrobe, maxSwitch, true) : null;
				double d = l == null ? 0 : hit(l, g, fight, new Target.Reductions(), true).damage;
				if (d > most)
				{
					most = d;
					best = new Option(w, g, l, cost, drain(w));
				}
			}
			if (best != null)
			{
				out.add(best);
			}
		}
		return out;
	}

	/** What's worn for a style with this weapon in hand; null when it can't be used or takes too many clicks. */
	private Loadout armed(Gear w, Group g, int fight, Plain[] plain, Collection<Gear> carried, Wardrobe wardrobe, int maxSwitch, boolean spec)
	{
		if (styles(w, g, spec).isEmpty())
		{
			return null;
		}
		Loadout worn = wardrobe.get(fight, g);
		Loadout l = worn.copy();
		l.set(Slots.WEAPON, w);
		l.spell = null;
		l.style = null;
		l.dart = w.name().contains("blowpipe") ? dart : null;
		if (w.name().contains("blowpipe") && dart == null)
		{
			return null;
		}
		if (w.stats.twoHanded())
		{
			l.set(Slots.SHIELD, null);
		}
		if (w.name().equals("Dual macuahuitl") && spec && !(wears(l, "Blood Moon helm") && wears(l, "Blood Moon chestplate")
			&& wears(l, "Blood Moon tassets")))
		{
			return null; // the special attack belongs to the full set
		}
		List<Loadout> ways = new ArrayList<>(Collections.singletonList(l));
		if (w.stats.am != null && w.stats.am.length > 0)
		{
			ways.clear();
			for (Gear a : carried)
			{
				if (a.slot == Slots.AMMO && fires(w, a))
				{
					Loadout x = l.copy();
					x.set(Slots.AMMO, a);
					ways.add(x);
				}
			}
		}
		else if (!w.stats.twoHanded() && l.get(Slots.SHIELD) == null)
		{
			for (Gear a : carried)
			{
				if (a.slot == Slots.SHIELD)
				{
					Loadout x = l.copy();
					x.set(Slots.SHIELD, a);
					ways.add(x);
				}
			}
		}
		Loadout best = null;
		double most = 0;
		for (Loadout x : ways)
		{
			double d = RaidPlan.switchItems(plain[fight].loadout, x) > maxSwitch ? 0 : hit(x, g, fight, new Target.Reductions(), spec).damage;
			if (d > most)
			{
				most = d;
				best = x;
			}
		}
		return best;
	}

	private static boolean wears(Loadout l, String name)
	{
		for (int s = 0; s < Slots.COUNT; s++)
		{
			if (l.get(s) != null && l.get(s).name().equals(name))
			{
				return true;
			}
		}
		return false;
	}

	static boolean fires(Gear weapon, Gear ammo)
	{
		for (int id : weapon.stats.am)
		{
			if (id == ammo.stats.id || id == ammo.displayId)
			{
				return true;
			}
		}
		return false;
	}

	/** The attack styles to try; these staves' own special attack is cast like a powered staff's. */
	private List<CombatStyle> styles(Gear w, Group g, boolean spec)
	{
		String n = w.name();
		List<CombatStyle> all = spec && g == Group.MAGIC && (n.equals("Accursed sceptre (a)") || n.endsWith(" Nightmare staff"))
			? CombatStyle.forCategory("Powered Staff") : rater.styles(w, g);
		List<CombatStyle> out = new ArrayList<>();
		for (CombatStyle s : all)
		{
			if (!s.isAutocast())
			{
				out.add(s);
			}
		}
		return out;
	}

	/** One attack in this gear at this Defence, in whichever attack style hits hardest. */
	private Hit hit(Loadout l, Group g, int fight, Target.Reductions r, boolean spec)
	{
		long key = Rater.mix(Rater.mix(Rater.mix(Rater.key(l, g), fight), key(r).hashCode()), spec ? 1 : 0);
		return hits.computeIfAbsent(key, k ->
		{
			Gear w = l.weapon();
			if (spec && w.name().equals("Dawnbringer"))
			{
				return new Hit(112.5, 1, 4, l); // 75 to 150, whatever you wear
			}
			Target t = target(fight, r);
			Hit best = NOTHING;
			for (CombatStyle s : styles(w, g, spec))
			{
				Loadout x = l.copy();
				x.style = s;
				DpsCalc.Eval e = DpsCalc.evaluate(x, player, t, spec, true);
				double damage = e.expected + (spec ? burn(w.name(), e, t, fight) : 0);
				if (damage > best.damage)
				{
					// a landed 0 doesn't lower Defence
					double land = e.damagePmf != null && e.damagePmf.length > 0 ? 1 - e.damagePmf[0] : e.accuracy;
					best = new Hit(damage, land, e.speed, x);
				}
			}
			return best;
		});
	}

	/** Average burn damage after a special attack (as in BIS Finder); nothing on enemies that don't burn, or on the core. */
	private double burn(String weapon, DpsCalc.Eval e, Target t, int fight)
	{
		if (t.base.bi || t.name.startsWith("Tekton") || t.name.startsWith("Glowing crystal") || fights.get(fight).part.core)
		{
			return 0;
		}
		if (weapon.equals("Arkan blade"))
		{
			return 10 * e.accuracy;
		}
		double total = 0;
		for (int roll = 0; weapon.equals("Burning claws") && roll < 3; roll++)
		{
			double chance = 0.15 * (roll + 1);
			total += Math.pow(1 - e.accuracy, roll) * e.accuracy * (30 * chance - chance * chance);
		}
		return total;
	}

	// ------------------------------------------------------------------ phase 2 of the Wardens

	/** Plays phase 2 out: down the Warden, hit its core while it's open, and again until the core is destroyed. */
	private final class Core
	{
		private final Stage s;
		private final boolean useSpecs;
		private final double regen;
		/** Damage you have to do to the core yourself. */
		private final double need;
		private final List<Swing> swings = new ArrayList<>();

		/** Something to do to the core. */
		private final class Swing
		{
			final Gear weapon;
			final Group group;
			final Loadout loadout;
			final double damage;
			final int ticks;
			/** Energy (0 for a normal attack). */
			final int cost;

			Swing(Gear weapon, Group group, Hit h, int cost)
			{
				this.weapon = weapon;
				this.group = group;
				this.loadout = h.loadout;
				this.damage = h.damage;
				this.ticks = (int) Math.ceil(h.ticks - 1e-9);
				this.cost = cost;
			}
		}

		Core(Stage s, Plain[] plain, Collection<Gear> carried, Wardrobe wardrobe, boolean useSpecs, int maxSwitch, double regen)
		{
			this.s = s;
			this.useSpecs = useSpecs;
			this.regen = regen;
			int fight = s.fights.get(s.fights.size() - 1);
			need = fights.get(fight).target.hp * fights.get(fight).share;
			Target.Reductions none = new Target.Reductions();
			Plain p = plain[fight];
			List<Swing> all = new ArrayList<>();
			Hit normal = p.loadout.spell != null ? NOTHING : hit(p.loadout, p.group, fight, none, false);
			if (normal.damage > 0)
			{
				all.add(new Swing(p.loadout.weapon(), p.group, normal, 0));
			}
			Stage core = new Stage();
			core.fights.add(fight);
			for (Gear w : carried)
			{
				Loadout l = w.slot != Slots.WEAPON ? null : armed(w, Group.MELEE, fight, plain, carried, wardrobe, maxSwitch, false);
				if (l != null)
				{
					all.add(new Swing(w, Group.MELEE, hit(l, Group.MELEE, fight, none, false), 0));
				}
			}
			if (useSpecs)
			{
				for (Option o : options(core, plain, carried, wardrobe, maxSwitch))
				{
					all.add(new Swing(o.weapon, o.group, hit(o.loadout, o.group, fight, none, true), o.cost));
				}
			}
			for (Swing a : all)
			{
				if (a.damage > 0 && all.stream().noneMatch(b -> b != a && b.cost <= a.cost && b.ticks <= a.ticks && b.damage >= a.damage
					&& (b.cost < a.cost || b.ticks < a.ticks || b.damage > a.damage || all.indexOf(b) < all.indexOf(a))))
				{
					swings.add(a);
				}
			}
		}

		List<Action> actions(double energy)
		{
			List<Action> out = new ArrayList<>();
			out.add(play(energy, true));
			if (useSpecs)
			{
				out.add(play(energy, false));
			}
			return out;
		}

		private Action play(double energy, boolean specs)
		{
			Action a = new Action();
			int actives = s.fights.size() - 1;
			a.split = new double[actives + 1];
			a.downs = new ArrayList<>();
			double done = 0;
			while (done < need - 1e-6)
			{
				int d = a.downs.size();
				if (d == MAX_DOWNS || swings.isEmpty())
				{
					// hopeless gear: leave it at the plain time
					a.seconds = s.total;
					a.split = null;
					a.downs = Collections.emptyList();
					a.end = energy;
					return a;
				}
				int which = d % actives;
				double down = s.seconds.get(which) / fights.get(s.fights.get(which)).part.count;
				a.split[which] += down;
				a.seconds += down;
				energy = Math.min(100, energy + regen * down);
				double hp = 1 - done / need;
				int open = hp >= 0.8 ? 21 : hp >= 0.6 ? 29 : 37;
				boolean half = s.half && s.before + a.seconds < ADRENALINE;
				double[] result = new double[3]; // damage, energy used, ticks
				List<RaidPlan.Swing> what = window(open, specs ? energy : 0, half ? 0.5 : 1, need - done, result);
				done += result[0];
				double time = result[2] * TICK;
				a.split[actives] += time;
				a.seconds += time;
				energy = Math.min(100, energy - result[1] + regen * time);
				a.downs.add(new RaidPlan.Down(what, Math.min(1, done / need), done >= need - 1e-6 && open - result[2] < TIGHT));
			}
			a.end = energy;
			return a;
		}

		/** The most damage while the core is open, or the quickest way to destroy it if that's possible. */
		private List<RaidPlan.Swing> window(int open, double energy, double costs, double left, double[] result)
		{
			int full = (int) (energy / UNIT + 1e-9);
			double[][] best = new double[open + 1][full + 1];
			int[][] from = new int[open + 1][full + 1];
			for (double[] row : best)
			{
				java.util.Arrays.fill(row, -1);
			}
			best[0][full] = 0;
			int endTick = -1;
			int endEnergy = 0;
			int endSwing = -1;
			double most = -1;
			// an attack counts if it starts while the core is open
			search:
			for (int t = 0; t < open; t++)
			{
				for (int e = full; e >= 0; e--)
				{
					if (best[t][e] < 0)
					{
						continue;
					}
					for (int w = 0; w < swings.size(); w++)
					{
						Swing x = swings.get(w);
						int c = (int) Math.round(x.cost * costs / UNIT);
						if (c > e)
						{
							continue;
						}
						double total = best[t][e] + x.damage;
						boolean kills = total >= left - 1e-6;
						if (kills || total > most + 1e-9)
						{
							most = total;
							endTick = t;
							endEnergy = e;
							endSwing = w;
						}
						if (kills)
						{
							break search;
						}
						int next = t + x.ticks;
						if (next < open && total > best[next][e - c])
						{
							best[next][e - c] = total;
							from[next][e - c] = w * 1000 + t;
						}
					}
				}
			}
			List<Swing> order = new ArrayList<>();
			order.add(swings.get(endSwing));
			int cost = (int) Math.round(swings.get(endSwing).cost * costs / UNIT);
			int t = endTick;
			int e = endEnergy;
			while (t > 0)
			{
				Swing x = swings.get(from[t][e] / 1000);
				int before = from[t][e] % 1000;
				int c = (int) Math.round(x.cost * costs / UNIT);
				order.add(0, x);
				cost += c;
				e += c;
				t = before;
			}
			boolean dead = most >= left - 1e-6;
			result[0] = most;
			result[1] = cost * UNIT;
			result[2] = dead ? endTick + 1 : open;
			List<RaidPlan.Swing> out = new ArrayList<>();
			// attacks go together by weapon, specs first, but a slow one at the end stays there: its recovery is free
			Swing last = order.get(order.size() - 1);
			boolean slow = order.stream().anyMatch(x -> x.ticks != last.ticks);
			if (slow)
			{
				order.remove(order.size() - 1);
			}
			order.sort(Comparator.comparingInt((Swing x) -> x.cost > 0 ? 0 : 1).thenComparingInt(swings::indexOf));
			if (slow)
			{
				order.add(last);
			}
			for (int i = 0; i < order.size(); )
			{
				int j = i;
				while (j < order.size() && order.get(j) == order.get(i))
				{
					j++;
				}
				Swing x = order.get(i);
				out.add(new RaidPlan.Swing(x.weapon, x.group, x.loadout, j - i, x.cost > 0));
				i = j;
			}
			return out;
		}
	}
}
