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
		o.specTip = false;
		RaidPlan p = new RaidPlanner(owned, TestGear.player(), fights, o, TestGear.provided(), POOL).plan();
		assertNotNull(p);
		return p;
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
				if (k.fight.part.name.startsWith(w + " P2"))
				{
					downs += k.fight.part.count;
					assertEquals(k.fight.part.name.contains("missiles") ? Group.MAGIC : Group.RANGED, k.group);
				}
			}
			assertEquals(3, downs, 0);
			assertEquals(w == P2Warden.ELIDINIS, p.kill("The Wardens", "Elidinis P2 (praying missiles)") != null);
			// the other one is fought in phase 3
			P2Warden other = w == P2Warden.ELIDINIS ? P2Warden.TUMEKEN : P2Warden.ELIDINIS;
			assertTrue(p.kill("The Wardens", other + " P3").fight.part.monster.n.startsWith(other.toString()));
		}
	}

	@Test
	public void carriedGearMatchesThePlan() throws Exception
	{
		List<Fight> fights = TestGear.fights(RaidType.TOA, 1);
		RaidPlan p = plan(mid(), fights, options(4, 2));
		RaidPlan same = RaidPlanner.evaluate(p.allItems(), TestGear.player(), fights, null, null, TestGear.provided(), POOL);
		assertTrue(same.impossible.isEmpty());
		// the same items worn freely can only do as well or better than within the switch limit
		assertTrue(same.seconds + " vs " + p.seconds, same.seconds <= p.seconds * 1.005 && same.seconds > p.seconds * 0.9);

		RaidPlan worse = RaidPlanner.evaluate(TestGear.gear("Osmumten's fang", "Barrows gloves"), TestGear.player(), fights, null, null,
			TestGear.provided(), POOL);
		assertTrue(worse.impossible.stream().anyMatch(f -> f.part.name.startsWith("Elidinis P2")));
	}
}
