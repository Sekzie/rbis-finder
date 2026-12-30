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
import java.awt.Rectangle;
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
import net.runelite.api.coords.WorldPoint;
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
		plan = RaidPlanner.evaluate(owned, TestGear.player(), fights, null, null, new RaidPlanner.Options(), TestGear.provided(), pool);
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
		h.tick(0, Arrays.asList("Somebody", "Great Olm (Left claw)"));
		assertEquals(plan.switches(claw), h.items());
		assertEquals(EnumSet.of(Group.MELEE), h.items().get(claw.loadout.weapon().name()));
		// a room done in one style has all of its gear outlined in that style
		RaidPlan.Kill guardian = plan.kill("Guardians", "Guardian");
		h.tick(0, Collections.singletonList("Guardian"));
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
			h.tick(0, Collections.singletonList(k.fight.part.monster.n));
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
		h.tick(0, Collections.singletonList("Great Olm"));
		for (int i = 0; i < SwitchHighlights.LINGER; i++)
		{
			h.tick(0, Collections.emptyList());
			assertFalse(h.items().isEmpty());
		}
		h.tick(0, Collections.emptyList());
		assertTrue(h.items().isEmpty());
		h.tick(0, Collections.singletonList("Great Olm"));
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
		int red = Color.ORANGE.getRGB();
		int blue = Color.CYAN.getRGB();
		for (int thick = 1; thick <= 4; thick++)
		{
			BufferedImage out = SwitchOverlay.outline(item, new Color[]{Color.ORANGE, Color.CYAN}, thick);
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

	/** New colours and thickness show on items that were already outlined. */
	@Test
	public void outlinesFollowTheSettings()
	{
		RaidPlan.Kill guardian = plan.kill("Guardians", "Guardian");
		String pickaxe = guardian.loadout.weapon().name();
		BufferedImage item = new BufferedImage(36, 32, BufferedImage.TYPE_INT_ARGB);
		item.setRGB(18, 16, -1);
		Color[] color = {Color.RED};
		int[] thick = {1};
		SwitchOverlay overlay = new SwitchOverlay(shown(guardian), id -> pickaxe, id -> item, g -> color[0], () -> Color.WHITE, () -> thick[0]);
		for (Color c : new Color[]{Color.RED, Color.PINK})
		{
			for (int t = 1; t <= 4; t++)
			{
				color[0] = c;
				thick[0] = t;
				BufferedImage screen = new BufferedImage(60, 60, BufferedImage.TYPE_INT_ARGB);
				overlay.renderItemOverlay(screen.createGraphics(), 1, new WidgetItem(1, 1, new Rectangle(10, 10, 36, 32), null, null));
				assertEquals(c.getRGB(), screen.getRGB(28, 26 - t));
				assertEquals(0, screen.getRGB(28, 26 - t - 1));
			}
		}
	}

	/** A weapon that's only there for its special attack is white; one you also fight with has both colours. */
	@Test
	public void specWeaponsHaveTheirOwnColour() throws Exception
	{
		List<Gear> owned = TestGear.gear("Osmumten's fang", "Dragon defender", "Fire cape", "Amulet of fury", "Primordial boots",
			"Dragon warhammer", "Dragon claws", "Dragon pickaxe");
		RaidPlan p = RaidPlanner.evaluate(owned, TestGear.player(), TestGear.fights(RaidType.COX, 1), null, null, new RaidPlanner.Options(),
			TestGear.provided(), pool);
		RaidPlan.Kill tekton = p.kill("Tekton", "Tekton");
		SwitchHighlights h = new SwitchHighlights();
		h.show(p, null);
		assertTrue(h.specs().isEmpty());
		h.tick(0, Collections.singletonList("Tekton"));
		assertTrue(h.specs().contains("Dragon warhammer"));
		BufferedImage item = new BufferedImage(36, 32, BufferedImage.TYPE_INT_ARGB);
		item.setRGB(18, 16, -1);
		Color[] spec = {Color.WHITE};
		String[] names = {"", "Dragon warhammer", tekton.loadout.get(Slots.CAPE).name(), "Shark"};
		SwitchOverlay overlay = new SwitchOverlay(h, id -> names[id], id -> item, g -> Color.RED, () -> spec[0], () -> 1);
		for (Color c : new Color[]{Color.WHITE, Color.PINK})
		{
			spec[0] = c;
			int[] want = {0, c.getRGB(), Color.RED.getRGB(), 0};
			for (int id = 1; id <= 3; id++)
			{
				BufferedImage screen = new BufferedImage(60, 60, BufferedImage.TYPE_INT_ARGB);
				overlay.renderItemOverlay(screen.createGraphics(), id, new WidgetItem(id, 1, new Rectangle(10, 10, 36, 32), null, null));
				assertEquals(names[id], want[id], screen.getRGB(28, 25));
			}
		}
	}

	/** RuneLite's own Inventory Tags uses the default priority; whatever is sorted later is drawn on top. */
	@Test
	@SuppressWarnings("unchecked")
	public void drawnOverInventoryTags() throws Exception
	{
		Field f = OverlayManager.class.getDeclaredField("OVERLAY_COMPARATOR");
		f.setAccessible(true);
		Overlay ours = new SwitchOverlay(new SwitchHighlights(), id -> "", id -> null, g -> Color.RED, () -> Color.WHITE, () -> 2);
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

	/** Guardians right beside Vasa: only the room you're standing in counts, and going through the door switches at once. */
	@Test
	public void theRoomNextDoorDoesNotCount()
	{
		// where RuneLite's InstanceTemplates has these rooms copied from
		WorldPoint guardians = new WorldPoint(3264 + 31, 5248 + 16, 2);
		WorldPoint vasa = new WorldPoint(3264, 5280 + 16, 0);
		WorldPoint tekton = new WorldPoint(3264, 5280 + 16, 1);
		WorldPoint olm = new WorldPoint(3232, 5738, 0);
		assertFalse(Rooms.here(guardians, vasa, 3));
		assertFalse(Rooms.here(vasa, tekton, 3));
		assertTrue("anywhere in the same room", Rooms.here(guardians, new WorldPoint(3264, 5248, 2), 31));
		assertTrue(Rooms.here(olm, olm, Rooms.NEAR));
		assertFalse(Rooms.here(olm, olm, Rooms.NEAR + 1));
		int[][] bases = {{5248, 0}, {5280, 0}, {5312, 0}, {5344, 0}, {5312, 1}, {5248, 1}, {5280, 1}, {5344, 1}, {5248, 2}, {5280, 2}};
		Set<Integer> rooms = new TreeSet<>();
		for (int[] base : bases)
		{
			for (int x = 0; x < 3; x++)
			{
				int room = Rooms.room(new WorldPoint(3264 + 32 * x, base[0], base[1]));
				assertEquals(room, Rooms.room(new WorldPoint(3264 + 32 * x + 31, base[0] + 31, base[1])));
				rooms.add(room);
			}
		}
		assertEquals("each its own room", 30, rooms.size());
		assertFalse(rooms.contains(0));

		SwitchHighlights h = shown(null);
		h.tick(Rooms.room(vasa), Collections.singletonList("Vasa Nistirio"));
		assertEquals(plan.switches(plan.kill("Vasa Nistirio", "Vasa Nistirio")), h.items());
		h.tick(Rooms.room(vasa), Collections.emptyList());
		assertFalse("still in the room", h.items().isEmpty());
		h.tick(Rooms.room(guardians), Collections.emptyList());
		assertTrue("next door, before its monsters are in sight", h.items().isEmpty());
		h.tick(Rooms.room(guardians), Collections.singletonList("Guardian"));
		assertEquals(plan.switches(plan.kill("Guardians", "Guardian")), h.items());
	}
}
