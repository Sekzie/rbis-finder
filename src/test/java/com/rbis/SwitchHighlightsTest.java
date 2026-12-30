package com.rbis;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.bisfinder.calc.Gear;
import com.bisfinder.calc.Optimizer.Group;
import com.bisfinder.calc.Slots;
import com.rbis.calc.Fight;
import com.rbis.calc.RaidPlan;
import com.rbis.calc.RaidPlanner;
import com.rbis.calc.RaidType;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import net.runelite.api.widgets.WidgetItem;
import net.runelite.client.ui.overlay.Overlay;
import net.runelite.client.ui.overlay.OverlayManager;
import net.runelite.client.ui.overlay.WidgetItemOverlay;
import org.junit.AfterClass;
import org.junit.BeforeClass;
import org.junit.Test;

/** What gets outlined in the inventory, and when. */
public class SwitchHighlightsTest
{
	private static ExecutorService pool;
	private static RaidPlan plan;

	@BeforeClass
	public static void plan() throws Exception
	{
		pool = Executors.newFixedThreadPool(4);
		List<Gear> owned = TestGear.gear("Void melee helm", "Void ranger helm", "Void mage helm", "Elite void top", "Elite void robe",
			"Void knight gloves", "Toxic blowpipe", "Amethyst dart", "Osmumten's fang", "Dragon defender", "Fire cape", "Amulet of fury",
			"Occult necklace", "Primordial boots", "Berserker ring (i)", "Dragon pickaxe", "Trident of the seas", "Rada's blessing 4");
		List<Fight> fights = TestGear.fights(RaidType.COX, 1);
		// carried gear, the way Read My Gear works it out
		plan = RaidPlanner.evaluate(owned, TestGear.player(), fights, null, null, TestGear.provided(), pool);
	}

	@AfterClass
	public static void stop()
	{
		pool.shutdown();
	}

	private static SwitchHighlights shown(RaidPlan.Kill open)
	{
		SwitchHighlights h = new SwitchHighlights();
		h.show(plan, open);
		return h;
	}

	@Test
	public void theRoomYouAreInWinsOverTheOneOpenInThePanel()
	{
		RaidPlan.Kill vanguard = plan.kill("Vanguards", "Vanguard (magic)");
		RaidPlan.Kill claw = plan.kill("Great Olm", "Olm left claw (melee)");
		SwitchHighlights h = shown(vanguard);
		assertEquals(plan.switches(vanguard), h.items());
		h.tick(Arrays.asList("Somebody", "Great Olm (Left claw)"));
		assertEquals(plan.switches(claw), h.items());
		assertEquals(EnumSet.of(Group.MELEE), h.items().get(claw.loadout.weapon().name()));
		// a room done in one style has all of its gear outlined in that style
		RaidPlan.Kill guardian = plan.kill("Guardians", "Guardian");
		h.tick(Collections.singletonList("Guardian"));
		for (int s = 0; s < Slots.COUNT; s++)
		{
			if (guardian.loadout.get(s) != null && s != Slots.AMMO)
			{
				assertEquals(EnumSet.of(Group.MELEE), h.items().get(guardian.loadout.get(s).name()));
			}
		}
	}

	@Test
	public void everySwitchRoomIsRecognisedByItsMonsters()
	{
		for (RaidPlan.Kill k : plan.kills)
		{
			SwitchHighlights h = shown(null);
			h.tick(Collections.singletonList(k.fight.part.monster.n));
			assertEquals(k.fight.part.name, plan.switches(k), h.items());
		}
	}

	/** The names the game uses, room by room: a wiki name that differs would leave that room without outlines. */
	@Test
	public void monsterNamesAreTheGames()
	{
		Set<String> names = new TreeSet<>();
		for (RaidType t : RaidType.values())
		{
			TestGear.fights(t, 1).forEach(f -> names.add(SwitchHighlights.gameName(f.part.monster.n)));
		}
		System.out.println("NAMES " + names);
		assertTrue(names.stream().noneMatch(n -> n.contains("(")));
		assertTrue(names.containsAll(Arrays.asList("Vanguard", "Great Olm", "Guardian", "Vasa Nistirio", "Glowing crystal",
			"Nylocas Vasilias", "Verzik Vitur", "Akkha", "Kephri", "Zebak", "Obelisk", "Warden")));
		assertEquals("Warden", SwitchHighlights.gameName("Elidinis' Warden"));
		assertEquals("Warden", SwitchHighlights.gameName("Tumeken's Warden"));
	}

	/** A full trident (11905) becomes another item (11907) after its first cast, and an empty one another (11908). */
	@Test
	public void aTridentIsOutlinedAtAnyCharge()
	{
		RaidPlan.Kill cast = plan.kills.stream().filter(k -> k.group == Group.MAGIC && !plan.switches(k).isEmpty()).findFirst().get();
		assertEquals("Trident of the Seas", cast.loadout.weapon().name());
		SwitchHighlights h = shown(cast);
		for (String id : new String[]{"11905", "11907", "11908"})
		{
			assertEquals(id, EnumSet.of(Group.MAGIC), h.items().get(TestGear.byIds(id).get(0).name()));
		}
	}

	@Test
	public void outlinesLastBetweenPhasesAndThenGoAway()
	{
		SwitchHighlights h = shown(null);
		assertTrue(h.items().isEmpty());
		h.tick(Collections.singletonList("Great Olm"));
		for (int i = 0; i < SwitchHighlights.LINGER; i++)
		{
			h.tick(Collections.emptyList());
			assertFalse(h.items().isEmpty());
		}
		h.tick(Collections.emptyList());
		assertTrue(h.items().isEmpty());
		h.tick(Collections.singletonList("Great Olm"));
		h.show(null, null);
		assertTrue("no answer on show", h.items().isEmpty());
	}

	@Test
	public void outlinesGrowOutwardsAndSplitByStyle()
	{
		// an item that touches the left edge of its picture
		BufferedImage item = new BufferedImage(36, 32, BufferedImage.TYPE_INT_ARGB);
		Graphics2D d = item.createGraphics();
		d.setColor(Color.GRAY);
		d.fillRect(0, 10, 30, 10);
		d.dispose();
		int red = Color.RED.getRGB();
		int blue = Color.BLUE.getRGB();
		for (int thick = 1; thick <= 4; thick++)
		{
			BufferedImage out = SwitchOverlay.outline(item, EnumSet.of(Group.MELEE, Group.MAGIC), thick);
			int row = thick + 15;
			int above = thick + 9;
			assertEquals("left of the picture too", red, out.getRGB(0, row));
			for (int n = 0; n < thick; n++)
			{
				assertEquals(red, out.getRGB(thick + 17, above - n));
				assertEquals(blue, out.getRGB(thick + 18, above - n));
				assertEquals(blue, out.getRGB(thick + 30 + n, row));
			}
			assertEquals("no thicker than asked", 0, out.getRGB(thick + 17, above - thick));
			assertEquals("the item isn't covered", 0, out.getRGB(thick + 5, row));
		}
	}

	/** RuneLite's own Inventory Tags uses the default priority; whatever is sorted later is drawn on top. */
	@Test
	@SuppressWarnings("unchecked")
	public void drawnOverInventoryTags() throws Exception
	{
		Field f = OverlayManager.class.getDeclaredField("OVERLAY_COMPARATOR");
		f.setAccessible(true);
		Overlay ours = new SwitchOverlay(new SwitchHighlights(), id -> "", id -> null, () -> 2);
		Overlay tags = new WidgetItemOverlay()
		{
			@Override
			public void renderItemOverlay(Graphics2D g, int id, WidgetItem item)
			{
			}

			@Override
			public Dimension render(Graphics2D g)
			{
				return null;
			}
		};
		assertTrue(((Comparator<Overlay>) f.get(null)).compare(tags, ours) < 0);
	}
}
