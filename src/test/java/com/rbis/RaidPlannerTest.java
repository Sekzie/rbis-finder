package com.rbis;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.bisfinder.calc.Gear;
import com.bisfinder.calc.Loadout;
import com.bisfinder.calc.Optimizer.Group;
import com.bisfinder.calc.Slots;
import com.rbis.calc.Fight;
import com.rbis.calc.P2Warden;
import com.rbis.calc.RaidPlan;
import com.rbis.calc.RaidPlanner;
import com.rbis.calc.RaidType;
import com.rbis.calc.Rune;
import com.rbis.calc.RunePouch;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.junit.AfterClass;
import org.junit.Test;

public class RaidPlannerTest
{
	private static final ExecutorService POOL = Executors.newFixedThreadPool(6);

	/** A mid-level account: void, crystal, some of everything. */
	private static final String[] MID = {"Void melee helm", "Void ranger helm", "Void mage helm", "Elite void top", "Elite void robe",
		"Void knight gloves", "Crystal helm", "Crystal body", "Crystal legs", "Bow of faerdhinen (c)", "Osmumten's fang",
		"Dragon defender", "Fire cape", "Amulet of fury", "Necklace of anguish", "Occult necklace", "Salve amulet(ei)", "Barrows gloves",
		"Primordial boots", "Berserker ring (i)", "Dragon pickaxe", "Trident of the seas", "Bandos chestplate", "Bandos tassets",
		"Ahrim's robetop", "Ahrim's robeskirt", "Rada's blessing 4", "Ava's assembler", "Imbued zamorak cape"};

	@AfterClass
	public static void stop()
	{
		POOL.shutdown();
	}

	private static RaidPlan plan(List<Gear> owned, List<Fight> fights, RaidPlanner.Options o) throws Exception
	{
		o.maxSpecs = 0;
		RaidPlan p = new RaidPlanner(owned, TestGear.player(), fights, o, TestGear.provided(), POOL).plan();
		assertNotNull(p);
		return p;
	}

	private static RaidPlanner.Options plain()
	{
		RaidPlanner.Options o = new RaidPlanner.Options();
		o.maxSpecs = 0;
		return o;
	}

	private static RaidPlanner.Options options(int swaps, int extras)
	{
		RaidPlanner.Options o = new RaidPlanner.Options();
		o.maxSwitch = swaps;
		o.maxExtras = extras;
		return o;
	}

	private static List<Gear> mid(String... more)
	{
		List<Gear> out = TestGear.gear(MID);
		out.addAll(TestGear.gear(more));
		return out;
	}

	@Test
	public void everyRaidHasMonsterData()
	{
		for (RaidType t : RaidType.values())
		{
			for (int party = t.minParty; party <= Math.min(8, t.maxParty); party++)
			{
				for (Fight f : TestGear.fights(t, party))
				{
					assertTrue(t + " " + f.part.name, f.target.hp > 0);
				}
			}
		}
	}

	/** BIS Finder's data gives some phases only their part of the health bar: RBIS's own shares must not shrink them again. */
	@Test
	public void sharesAreOfTheFullHealthBar() throws Exception
	{
		for (RaidType t : RaidType.values())
		{
			for (int party = t.minParty; party <= Math.min(8, t.maxParty); party++)
			{
				for (Fight f : TestGear.fights(t, party))
				{
					double full = (double) f.target.fullHp * f.part.count / party;
					assertEquals(t + " " + party + " " + f.part.name, full, f.target.hp * f.share, full / 1000);
				}
			}
		}
		// OSRS Wiki: Zebak is enraged for his last quarter
		List<Fight> toa = TestGear.fights(RaidType.TOA, 1);
		assertEquals(0.75, bars(toa, "Zebak"), 1e-3);
		assertEquals(0.25, bars(toa, "Zebak (enraged)"), 1e-3);
		// the last Warden enrages at 5% and heals 20%; each of the four skull sets takes 5.3% off before that
		assertEquals(0.95 - 4 * 0.053, bars(toa, "Tumeken P3"), 0.005);
		assertEquals(0.05 + 0.2, bars(toa, "Tumeken P3 (enraged)"), 1e-3);
		// Akkha gets a fifth back for his final stand, and the core passes five times the damage on to the Warden
		assertEquals(0.2, bars(toa, "Akkha (final stand)"), 1e-3);
		assertEquals(1 / 5.0, bars(toa, "Elidinis' core"), 1e-3);
		// hard mode Verzik heals 30% once, at 5%
		assertEquals(1.3, bars(TestGear.fights(RaidType.TOB_HARD, 1), "Verzik P3"), 1e-3);
		assertEquals(1, bars(TestGear.fights(RaidType.TOB, 1), "Verzik P3"), 1e-3);

		// and the time is for that much damage
		for (RaidPlan.Kill k : plan(mid(), toa, plain()).kills)
		{
			if (k.fight.part.name.startsWith("Zebak") || k.fight.part.name.startsWith("Tumeken P3"))
			{
				double expected = k.fight.target.fullHp * k.fight.part.count / k.eval.dps;
				assertEquals(k.fight.part.name, expected, k.seconds, expected * 0.1);
			}
		}
	}

	/** How many full health bars of a part one player deals with. */
	private static double bars(List<Fight> fights, String name)
	{
		Fight f = fights.stream().filter(x -> x.part.name.equals(name)).findFirst().orElseThrow(AssertionError::new);
		return f.target.hp * f.share / f.target.fullHp;
	}

	@Test
	public void vasiliasScalesWithTheTeam()
	{
		int five = hp(TestGear.fights(RaidType.TOB, 5), "Vasilias (melee form)");
		int three = hp(TestGear.fights(RaidType.TOB, 3), "Vasilias (melee form)");
		assertEquals(2500, five);
		assertEquals(1875, three);
	}

	private static int hp(List<Fight> fights, String name)
	{
		return fights.stream().filter(f -> f.part.name.equals(name)).findFirst().orElseThrow(AssertionError::new).target.hp;
	}

	@Test
	public void switchesStayWithinTheLimitAndMoreIsNeverSlower() throws Exception
	{
		for (RaidType t : new RaidType[]{RaidType.COX, RaidType.TOB, RaidType.TOA})
		{
			List<Fight> fights = TestGear.fights(t, 1);
			double last = Double.POSITIVE_INFINITY;
			for (int n : new int[]{1, 3, 5, 8, RaidPlanner.Options.FULL})
			{
				RaidPlan p = plan(mid(), fights, options(n, 2));
				assertTrue(t + " " + n + "-way needs " + p.biggestSwitch(), p.biggestSwitch() <= n);
				assertRoomSwitches(p, n);
				// the search isn't exhaustive, and inventory slots have a price, so allow a little noise
				assertTrue(t + " " + n + "-way is slower: " + p.seconds + " after " + last, p.seconds <= last * 1.01);
				assertTrue(p.seconds >= p.unlimitedSeconds * 0.99);
				assertTrue(p.impossible.isEmpty());
				assertTrue(p.extras.stream().filter(e -> !e.required).count() <= 2);
				last = p.seconds;
			}
		}
	}

	private static void assertRoomSwitches(RaidPlan p, int limit)
	{
		Map<String, List<Loadout>> rooms = new HashMap<>();
		for (RaidPlan.Kill k : p.kills)
		{
			if (k.fight.part.provided == null)
			{
				rooms.computeIfAbsent(k.fight.room.place, r -> new ArrayList<>()).add(k.loadout);
			}
		}
		rooms.forEach((r, ls) -> ls.forEach(a -> ls.forEach(b ->
			assertTrue(r + ": " + RaidPlan.switchItems(a, b), RaidPlan.switchItems(a, b) <= limit))));
	}

	/** Clicking through the monsters in order must only ever ask for things that are worn or in the packed inventory. */
	@Test
	public void everyFightIsDressedFromWhatWasPacked() throws Exception
	{
		List<Gear> owned = mid("Twisted bow", "Dragon arrow", "Dizana's quiver", "Toxic blowpipe", "Amethyst dart");
		for (RaidType t : RaidType.values())
		{
			RaidPlan p = plan(owned, TestGear.fights(t, 2), options(5, 3));
			List<Gear> packed = p.allItems();
			for (RaidPlan.Kill k : p.kills)
			{
				Loadout l = p.wornFor(k);
				for (int s = 0; s < Slots.COUNT; s++)
				{
					Gear g = l.get(s);
					boolean given = s == Slots.WEAPON && k.fight.part.provided != null;
					assertTrue(t + " " + k.fight.part.name + " needs " + g, g == null || given || packed.contains(g));
				}
				assertEquals(k, p.kill(k.fight.room.name, k.fight.part.name));
			}
		}
	}

	@Test
	public void switchItemsAreMarkedWithTheirStyle() throws Exception
	{
		RaidPlan p = plan(mid(), TestGear.fights(RaidType.COX, 1), options(4, 0));
		RaidPlan.Kill claw = p.kill("Great Olm", "Olm left claw (melee)");
		Map<String, Set<Group>> olm = p.switches(claw);
		assertEquals(EnumSet.of(Group.MELEE), olm.get(claw.loadout.weapon().name()));
		RaidPlan.Kill head = p.kill("Great Olm", "Olm head");
		assertEquals(EnumSet.of(Group.RANGED), olm.get(head.loadout.weapon().name()));
		// worn for all three: never comes off, so not marked
		assertEquals(claw.loadout.get(Slots.RING), head.loadout.get(Slots.RING));
		assertNull(olm.get(claw.loadout.get(Slots.RING).name()));
		// one style in the whole room: everything worn there
		RaidPlan.Kill guardian = p.kill("Guardians", "Guardian");
		assertEquals(EnumSet.of(Group.MELEE), p.switches(guardian).get(guardian.loadout.get(Slots.RING).name()));
	}

	@Test
	public void challengeModeRoomsAreInOrder()
	{
		List<String> names = new ArrayList<>();
		TestGear.RAIDS.rooms(RaidType.COX_CM, 1, P2Warden.ELIDINIS).forEach(r -> names.add(r.name));
		assertEquals(Arrays.asList("Tekton", "Ice demon", "Lizardman shamans", "Vanguards", "Vespula (portal)", "Tightrope", "Guardians",
			"Vasa Nistirio", "Skeletal Mystics", "Muttadiles", "Great Olm"), names);
	}

	@Test
	public void fewSwitchesMeanVoid() throws Exception
	{
		RaidPlan p = plan(mid(), TestGear.fights(RaidType.TOB, 1), options(3, 0));
		assertEquals("Elite void top", p.setups.get(Group.MELEE).get(Slots.BODY).name());
	}

	@Test
	public void pickaxeIsPackedForGuardiansButIsNotTheMainWeapon() throws Exception
	{
		RaidPlan p = plan(mid(), TestGear.fights(RaidType.COX, 1), options(4, 0));
		assertEquals("Osmumten's fang", p.setups.get(Group.MELEE).weapon().name());
		assertTrue(p.extras.stream().anyMatch(e -> e.required && e.item.name().equals("Dragon pickaxe")));
		assertEquals(1, p.extras.size());
	}

	@Test
	public void blessingWhenNothingUsesTheAmmoSlotAndArrowsWhenTheBowNeedsThem() throws Exception
	{
		RaidPlan bowfa = plan(mid(), TestGear.fights(RaidType.TOA, 1), options(4, 0));
		assertEquals("Rada's blessing 4", bowfa.setups.get(Group.RANGED).get(Slots.AMMO).name());

		RaidPlan tbow = plan(noCrystal("Twisted bow", "Dragon arrow"), TestGear.fights(RaidType.TOA, 1), options(4, 0));
		assertEquals("Twisted bow", tbow.setups.get(Group.RANGED).weapon().name());
		for (Loadout l : tbow.setups.values())
		{
			assertEquals("Dragon arrow", l.get(Slots.AMMO).name());
		}
		assertNull(tbow.quiverAmmo);

		RaidPlan quiver = plan(noCrystal("Twisted bow", "Dragon arrow", "Dizana's quiver"), TestGear.fights(RaidType.TOA, 1), options(4, 0));
		assertEquals("Dragon arrow", quiver.quiverAmmo.name());
		assertEquals("Rada's blessing 4", quiver.setups.get(Group.RANGED).get(Slots.AMMO).name());
	}

	private static List<Gear> noCrystal(String... more)
	{
		List<Gear> out = mid(more);
		out.removeIf(g -> g.name().startsWith("Crystal") || g.name().startsWith("Bow of"));
		return out;
	}

	/** Forcing a weapon the planner passed over must not turn out faster than its own pick. */
	@Test
	public void forcedWeaponsAreNeverFaster() throws Exception
	{
		List<Gear> owned = mid("Twisted bow", "Dragon arrow", "Toxic blowpipe", "Amethyst dart", "Abyssal whip", "Ghrazi rapier");
		for (RaidType t : new RaidType[]{RaidType.COX, RaidType.TOB, RaidType.TOA})
		{
			List<Fight> fights = TestGear.fights(t, 1);
			RaidPlan free = plan(owned, fights, options(4, 0));
			for (String w : new String[]{"Twisted bow", "Toxic blowpipe", "Bow of faerdhinen (c)", "Abyssal whip", "Ghrazi rapier", "Osmumten's fang"})
			{
				Gear weapon = owned.stream().filter(g -> g.name().toLowerCase().startsWith(w.toLowerCase())).findFirst().get();
				RaidPlanner.Options o = options(4, 0);
				Group g = w.contains("ow") ? Group.RANGED : Group.MELEE;
				o.locks.put(g, new HashMap<>());
				o.locks.get(g).put(Slots.WEAPON, weapon);
				RaidPlan forced = plan(owned, fights, o);
				assertTrue(t + " with " + w, forced.impossible.isEmpty());
				assertTrue(t + " with " + w + " is faster: " + forced.seconds + " vs " + free.seconds, forced.seconds >= free.seconds * 0.99);
			}
		}
	}

	@Test
	public void lockedBlessingRulesOutBowsThatNeedArrows() throws Exception
	{
		RaidPlanner.Options o = options(4, 2);
		o.ammo = TestGear.gear("Rada's blessing 4");
		RaidPlan p = plan(mid("Twisted bow", "Dragon arrow"), TestGear.fights(RaidType.TOA, 1), o);
		assertFalse(p.allItems().stream().anyMatch(g -> g.name().equals("Twisted bow")));
	}

	@Test
	public void overridesAreKept() throws Exception
	{
		RaidPlanner.Options o = options(4, 2);
		for (Group g : Group.values())
		{
			o.locks.put(g, new HashMap<>());
			o.locks.get(g).put(Slots.BODY, TestGear.gear("Elite void top"));
		}
		o.locks.get(Group.MELEE).put(Slots.WEAPON, TestGear.gear("Abyssal whip"));
		RaidPlan p = plan(mid("Abyssal whip"), TestGear.fights(RaidType.COX, 1), o);
		assertEquals("Abyssal whip", p.setups.get(Group.MELEE).weapon().name());
		p.kills.forEach(k -> assertEquals("Elite void top", k.loadout.get(Slots.BODY).name()));
	}

	/** Elidinis' Warden swaps its prayer between downs; Tumeken's always blocks magic. Neither can be meleed. */
	@Test
	public void phaseTwoWardenIsHitThroughItsPrayers() throws Exception
	{
		for (P2Warden w : P2Warden.values())
		{
			RaidPlan p = plan(mid(), TestGear.fights(RaidType.TOA, 2, w), options(4, 2));
			assertTrue(p.impossible.isEmpty());
			double downs = 0;
			for (RaidPlan.Kill k : p.kills)
			{
				if (k.fight.part.name.startsWith((w == P2Warden.ELIDINIS ? "Elidinis" : "Tumeken") + " P2"))
				{
					downs += k.fight.part.count;
					assertEquals(k.fight.part.name.contains("missiles") ? Group.MAGIC : Group.RANGED, k.group);
				}
			}
			assertEquals(3, downs, 0);
			assertEquals(w == P2Warden.ELIDINIS, p.kill("The Wardens", "Elidinis P2 (praying missiles)") != null);
			// the other one is fought in phase 3
			String other = w == P2Warden.ELIDINIS ? "Tumeken" : "Elidinis";
			assertTrue(p.kill("The Wardens", other + " P3").fight.part.monster.n.startsWith(other));
		}
	}

	/** Every raid, with and without spec weapons to bring. */
	@Test
	public void specialAttacksSaveTimeWithinTheEnergyThereIs() throws Exception
	{
		List<Gear> owned = mid("Dragon dagger", "Dragon warhammer", "Dragon claws", "Abyssal tentacle");
		for (RaidType t : new RaidType[]{RaidType.COX, RaidType.TOB, RaidType.TOA})
		{
			List<Fight> fights = TestGear.fights(t, 2);
			RaidPlan without = plan(owned, fights, options(5, 2));
			assertTrue(without.specs.isEmpty());
			RaidPlan with = new RaidPlanner(owned, TestGear.player(), fights, options(5, 2), TestGear.provided(), POOL).plan();
			assertTrue(t + ": " + with.seconds + " against " + without.seconds, with.seconds < without.seconds - 10);
			assertTrue(with.specs.stream().filter(x -> !x.carried).count() <= 2);
			assertTrue(with.inventory.containsAll(with.specs.stream().filter(x -> !x.carried).map(x -> x.weapon).collect(java.util.stream.Collectors.toList())));
			Map<String, double[]> bars = new HashMap<>(); // energy used and seconds fought, for each time the bar is filled
			for (RaidPlan.Kill k : with.kills)
			{
				double[] bar = bars.computeIfAbsent(t.cox() ? "all" : k.fight.room.place, p -> new double[2]);
				bar[1] += k.seconds;
				boolean half = k.fight.part.name.equals("Obelisk");
				for (RaidPlan.SpecUse u : k.specs)
				{
					int cost = u.weapon.name().equals("Dawnbringer") ? 35 : com.bisfinder.calc.DpsCalc.SPEC_COSTS.get(u.weapon.name().replaceAll("\\(p.*", ""));
					bar[0] += u.count * cost * (half ? 0.5 : 1);
					// a special attack can't be of a style the monster can't be hurt with
					assertTrue(k.fight.part.name + " " + u.weapon, k.fight.part.styles.contains(u.group));
				}
			}
			bars.forEach((place, b) -> assertTrue(place + ": " + b[0] + "% in " + b[1] + "s", b[0] <= 100 + b[1] / 3 + 1));
			// the parts still add up to the whole
			assertEquals(with.seconds, with.kills.stream().mapToDouble(k -> k.seconds).sum(), 0.5);
		}
	}

	/** Lowering Defence comes first, and pays on the bosses with a lot of it. */
	@Test
	public void warhammerOpensOnTekton() throws Exception
	{
		List<Fight> fights = TestGear.fights(RaidType.COX, 1);
		RaidPlan p = new RaidPlanner(mid("Dragon warhammer", "Dragon claws"), TestGear.player(), fights, options(5, 2), TestGear.provided(), POOL).plan();
		List<RaidPlan.SpecUse> tekton = p.kill("Tekton", "Tekton").specs;
		assertEquals("Dragon warhammer", tekton.get(0).weapon.name());
		assertTrue(tekton.get(0).lowersDefence);
		RaidPlan.Kill k = p.kill("Tekton", "Tekton");
		assertTrue(p.specWeapons(k).contains("Dragon warhammer"));
		assertTrue("only its own colour", !p.switches(k).containsKey("Dragon warhammer"));
		assertTrue(p.switches(k).containsKey(k.loadout.weapon().name()));
	}

	/** The wiki's own example: five dagger specs and one more attack in the first 21 ticks of the core. */
	@Test
	public void daggerSpecsSaveADownAtTheCore() throws Exception
	{
		List<Fight> fights = TestGear.fights(RaidType.TOA, 1);
		List<Gear> owned = mid("Dragon dagger", "Abyssal tentacle", "Infernal cape", "Amulet of torture", "Ferocious gloves",
			"Torva full helm", "Torva platebody", "Torva platelegs", "Ultor ring", "Avernic defender");
		RaidPlan whip = plan(owned, fights, options(7, 3));
		RaidPlan dagger = new RaidPlanner(owned, TestGear.player(), fights, options(7, 3), TestGear.provided(), POOL).plan();
		// the core is open for 21, 29 and 37 ticks: 6, 8 and 10 attacks with a 4-tick weapon
		assertEquals(3, whip.downs.size());
		assertEquals(6, whip.downs.get(0).swings.stream().mapToInt(x -> x.count).sum());
		assertEquals(8, whip.downs.get(1).swings.stream().mapToInt(x -> x.count).sum());
		assertTrue(whip.downs.get(2).swings.stream().mapToInt(x -> x.count).sum() <= 10);
		assertTrue(whip.downs.size() + " then " + dagger.downs.size(), dagger.downs.size() < whip.downs.size());
		assertEquals(6, dagger.downs.get(0).swings.stream().mapToInt(x -> x.count).sum());
		assertTrue(dagger.downs.get(0).swings.stream().anyMatch(x -> x.spec && x.weapon.name().equals("Dragon dagger")));
		assertEquals(1, dagger.downs.get(dagger.downs.size() - 1).done, 1e-9);
		// half the energy for the first two phases makes the difference
		RaidPlanner.Options dry = options(7, 3);
		dry.adrenaline = false;
		RaidPlan sober = new RaidPlanner(owned, TestGear.player(), fights, dry, TestGear.provided(), POOL).plan();
		assertTrue(sober.seconds > dagger.seconds);
		assertEquals(4, sober.downs.get(0).swings.stream().filter(x -> x.spec).mapToInt(x -> x.count).sum(), 1);
		// the dagger is outlined with the rest of what's worn there
		assertTrue(dagger.specWeapons(dagger.kill("The Wardens", "Elidinis' core")).contains("Dragon dagger"));
	}

	@Test
	public void carriedGearMatchesThePlan() throws Exception
	{
		List<Fight> fights = TestGear.fights(RaidType.TOA, 1);
		RaidPlan p = plan(mid(), fights, options(4, 2));
		RaidPlan same = RaidPlanner.evaluate(p.allItems(), TestGear.player(), fights, null, null, plain(), TestGear.provided(), POOL);
		assertTrue(same.impossible.isEmpty());
		// the same items worn freely can only do as well or better than within the switch limit
		assertTrue(same.seconds + " vs " + p.seconds, same.seconds <= p.seconds * 1.005 && same.seconds > p.seconds * 0.9);

		RaidPlan worse = RaidPlanner.evaluate(TestGear.gear("Osmumten's fang", "Barrows gloves"), TestGear.player(), fights, null, null, plain(), TestGear.provided(), POOL);
		assertTrue(worse.impossible.stream().anyMatch(f -> f.part.name.startsWith("Elidinis P2")));
	}

	/** Fixing gear the search was free to pick itself can't lead to a better plan, special attacks included. */
	@Test
	public void fixedGearNeverBeatsTheFreeChoice() throws Exception
	{
		List<Gear> owned = mid("Elder maul", "Dragon dagger", "Burning claws");
		List<Fight> fights = TestGear.fights(RaidType.TOA, 2);
		RaidPlanner.Options free = options(4, 3);
		RaidPlan best = new RaidPlanner(owned, TestGear.player(), fights, free, TestGear.provided(), POOL).plan();
		RaidPlanner.Options crystal = options(4, 3);
		Map<Integer, Gear> set = new java.util.HashMap<>();
		for (Gear g : owned)
		{
			if (g.name().matches("Crystal (helm|body|legs)"))
			{
				set.put(g.slot, g);
			}
		}
		assertEquals(3, set.size());
		crystal.locks.put(Group.RANGED, set);
		RaidPlan fixed = new RaidPlanner(owned, TestGear.player(), fights, crystal, TestGear.provided(), POOL).plan();
		assertTrue(best.seconds + free.minSaving * best.inventory.size() <= fixed.seconds + free.minSaving * fixed.inventory.size() + 1);
	}

	/** A serpentine helm costs magic accuracy: with switches to spare it comes off, without them you're told. */
	@Test
	public void harmfulGearComesOff() throws Exception
	{
		List<Gear> owned = mid("Serpentine helm");
		owned.removeIf(g -> g.slot == Slots.HEAD && !g.name().equals("Serpentine helm"));
		List<Fight> fights = TestGear.fights(RaidType.TOA, 2);
		RaidPlanner.Options o = options(RaidPlanner.Options.FULL, 0);
		o.minSaving = 0;
		RaidPlan full = plan(owned, fights, o);
		assertEquals("Serpentine helm", full.setups.get(Group.MELEE).get(Slots.HEAD).name());
		assertEquals(null, full.setups.get(Group.MAGIC).get(Slots.HEAD));
		RaidPlan.Kill magic = full.kills.stream().filter(k -> k.group == Group.MAGIC).findFirst().get();
		assertTrue(full.takeOff(magic).stream().anyMatch(g -> g.name().equals("Serpentine helm")));
		assertTrue(magic.betterOff.isEmpty());

		RaidPlan tight = plan(owned, fights, options(1, 0));
		assertTrue(tight.biggestSwitch() <= 1);
		assertTrue(tight.kills.stream().filter(k -> k.group != Group.MELEE && k.loadout.get(Slots.HEAD) != null)
			.anyMatch(k -> k.betterOff.keySet().stream().anyMatch(g -> g.name().equals("Serpentine helm"))));
	}

	/** Taking something off is a click, but a shield comes off by itself for a two-hander. */
	@Test
	public void takingOffCountsAsAClick()
	{
		com.bisfinder.calc.Loadout a = new com.bisfinder.calc.Loadout();
		for (Gear g : TestGear.gear("Osmumten's fang", "Dragon defender", "Serpentine helm"))
		{
			a.set(g.slot, g);
		}
		com.bisfinder.calc.Loadout b = a.copy();
		b.set(Slots.HEAD, null);
		assertEquals(1, RaidPlan.switchItems(a, b));
		com.bisfinder.calc.Loadout c = a.copy();
		c.set(Slots.WEAPON, TestGear.gear("Bow of faerdhinen (c)"));
		c.set(Slots.SHIELD, null);
		assertEquals(2, RaidPlan.switchItems(a, c));
		assertTrue(!RaidPlan.comesOff(a, c, Slots.SHIELD));
	}

	/** Spells need runes: the pouch takes a slot, holds three kinds or four, and the rest go next to it. */
	@Test
	public void runesTakeSlots() throws Exception
	{
		List<Gear> owned = mid("Purging staff");
		owned.removeIf(g -> g.name().startsWith("Trident"));
		int[][] pouches = {{27281, 4}, {12791, 3}, {4151, 0}};
		for (int[] pouch : pouches)
		{
			for (boolean wrath : new boolean[]{true, false})
			{
				RaidPlanner.Options o = options(5, 1);
				o.pouch = RunePouch.among(Arrays.asList(pouch[0]));
				o.wrath = wrath;
				RaidPlan p = plan(owned, TestGear.fights(RaidType.COX, 1), o);
				String what = pouch[1] + " " + wrath + " " + p.pouchRunes + p.looseRunes;
				assertTrue(what, p.kills.stream().anyMatch(k -> k.loadout.spell != null));
				assertEquals(what, wrath, p.kills.stream().anyMatch(k -> k.loadout.spell != null && Rune.wrath(k.loadout.spell)));
				assertEquals(what, wrath, p.pouchRunes.contains(Rune.WRATH) || p.looseRunes.contains(Rune.WRATH));
				assertTrue(what, p.pouchRunes.size() <= pouch[1]);
				assertTrue(what, p.looseRunes.isEmpty() || p.pouchRunes.size() == pouch[1]);
				assertEquals(what, pouch[1] > 0, p.pouch != null && p.inventory.contains(p.pouch.item));
				assertEquals(what, p.looseRunes.size(), p.inventory.stream().filter(g -> g.displayName.endsWith(" rune")).count());
			}
		}
		// nothing to cast: no pouch
		RaidPlanner.Options o = options(5, 1);
		o.pouch = RunePouch.among(Arrays.asList(27281));
		RaidPlan p = plan(TestGear.gear("Trident of the swamp", "Osmumten's fang", "Dragon pickaxe"), TestGear.fights(RaidType.COX, 1), o);
		assertTrue(p.pouch == null && p.pouchRunes.isEmpty() && p.looseRunes.isEmpty());
	}
}
