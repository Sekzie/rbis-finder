package com.rbis;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import com.bisfinder.calc.Gear;
import com.bisfinder.calc.Optimizer.Group;
import com.bisfinder.ui.EquipmentGrid;
import com.rbis.calc.Fight;
import com.rbis.calc.P2Warden;
import com.rbis.calc.RaidPart;
import com.rbis.calc.RaidPlan;
import com.rbis.calc.RaidPlanner;
import com.rbis.calc.RaidRoom;
import com.rbis.calc.RaidType;
import com.rbis.ui.RbisPanel;
import java.awt.Color;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JSpinner;
import javax.swing.JToggleButton;
import javax.swing.SwingUtilities;
import net.runelite.client.game.ItemManager;
import net.runelite.client.game.SpriteManager;
import org.junit.AfterClass;
import org.junit.Before;
import org.junit.Test;

/** Uses the side panel the way a player does. */
public class PanelTest
{
	private static final ExecutorService POOL = Executors.newFixedThreadPool(6);
	private static final List<Gear> OWNED = TestGear.gear("Void melee helm", "Void ranger helm", "Void mage helm", "Elite void top",
		"Elite void robe", "Void knight gloves", "Toxic blowpipe", "Amethyst dart", "Osmumten's fang", "Dragon defender", "Fire cape",
		"Amulet of fury", "Occult necklace", "Primordial boots", "Berserker ring (i)", "Dragon pickaxe", "Trident of the seas",
		"Rada's blessing 4");

	private RbisPanel panel;
	/** The last thing the panel asked the plugin for. */
	private RaidRequest asked;

	@Before
	public void open() throws Exception
	{
		ItemManager items = FakeGame.manager(ItemManager.class);
		SpriteManager sprites = FakeGame.manager(SpriteManager.class);
		SwingUtilities.invokeAndWait(() ->
		{
			panel = new RbisPanel(TestGear.RAIDS, items, sprites, "test", q -> asked = q, g -> { });
			panel.setOwned(OWNED);
		});
	}

	@AfterClass
	public static void stop()
	{
		POOL.shutdown();
	}

	private void ui(Runnable r) throws Exception
	{
		SwingUtilities.invokeAndWait(r);
	}

	/** Answers what the panel asked for, like the plugin does. */
	private void answer() throws Exception
	{
		RaidRequest q = asked;
		List<Fight> fights = TestGear.fights(q.raid, q.party, q.skippedRooms.toArray(new String[0]));
		RaidPlan plan = new RaidPlanner(OWNED, TestGear.player(), fights, q.options, TestGear.provided(), POOL).plan();
		RaidPlan now = q.readGear ? RaidPlanner.evaluate(OWNED, TestGear.player(), fights, null, null, q.options, TestGear.provided(), POOL) : null;
		ui(() -> panel.show(q, plan, now, OWNED, null, "test", ""));
		ui(() -> assertEquals("nothing to say once the plan is up", 0, FakeGame.all(panel, JLabel.class, l -> l.isVisible() && l.getText() != null
			&& (l.getText().contains("Working it out") || l.getText().contains("Reading your gear") || l.getText().contains("'></div>"))).size()));
	}

	private int grids()
	{
		return FakeGame.all(panel, EquipmentGrid.class, g -> SwingUtilities.isDescendingFrom(g, panel) && showing(g)).size();
	}

	/** Whether nothing between a component and the panel is hidden. */
	private boolean showing(java.awt.Component c)
	{
		for (java.awt.Component x = c; x != panel; x = x.getParent())
		{
			if (!x.isVisible())
			{
				return false;
			}
		}
		return true;
	}

	@SuppressWarnings("unchecked")
	private void choose(RaidType t) throws Exception
	{
		ui(() -> FakeGame.all(panel, JComboBox.class, b -> b.getItemAt(0) instanceof RaidType).get(0).setSelectedItem(t));
	}

	@Test
	public void everyMonsterOfEveryRaidOpensItsSetup() throws Exception
	{
		for (RaidType t : RaidType.values())
		{
			choose(t);
			for (boolean read : new boolean[]{false, true})
			{
				ui(() -> FakeGame.press(panel, read ? "Read My Gear" : "Find Raid Setup"));
				assertEquals(t, asked.raid);
				answer();
				for (RaidRoom r : TestGear.RAIDS.rooms(t, 1, P2Warden.ELIDINIS))
				{
					for (RaidPart p : r.parts)
					{
						ui(() -> FakeGame.click(panel, p.name));
						assertEquals(t + " " + p.name, 1, grids());
					}
				}
			}
		}
	}

	@Test
	public void clickingAMonsterFirstWorksOutTheRaid() throws Exception
	{
		assertEquals(0, grids());
		ui(() -> FakeGame.click(panel, "Guardian"));
		assertNotNull(asked);
		answer();
		assertEquals(1, grids());
		ui(() -> FakeGame.click(panel, "Guardian"));
		assertEquals("a second click closes it", 0, grids());
	}

	@Test
	public void changingSettingsDropsTheOldAnswer() throws Exception
	{
		ui(() -> FakeGame.click(panel, "Guardian"));
		RaidRequest old = asked;
		ui(() -> FakeGame.all(panel, JSpinner.class, s -> true).get(0).setValue(2));
		answer();
		assertEquals("an answer for a solo raid must not show up for two", 0, grids());
		ui(() -> FakeGame.click(panel, "Guardian"));
		assertTrue(asked != old && asked.party == 2);
		answer();
		assertEquals(1, grids());
	}

	@Test
	public void untickedRoomsAreLeftOut() throws Exception
	{
		ui(() -> FakeGame.all(panel, JCheckBox.class, b -> "Count this room".equals(b.getToolTipText())).get(0).doClick());
		ui(() -> FakeGame.press(panel, "Find Raid Setup"));
		assertEquals(Collections.singleton("Tekton"), asked.skippedRooms);
		answer();
		ui(() -> FakeGame.click(panel, "Tekton (enraged)"));
		assertEquals(0, grids());
	}

	@Test
	public void failingClosesTheMonsterAgain() throws Exception
	{
		ui(() -> FakeGame.click(panel, "Guardian"));
		ui(() -> panel.failed(asked, "Log in first."));
		assertEquals(0, FakeGame.all(panel, JLabel.class, l -> l.getText() != null && l.getText().contains("Working it out")).size());
		ui(() -> FakeGame.click(panel, "Guardian"));
		answer();
		assertEquals(1, grids());
	}

	@Test
	public void theOpenFightIsPassedOnForTheOutlines() throws Exception
	{
		RaidPlan[] plan = new RaidPlan[1];
		RaidPlan.Kill[] fight = new RaidPlan.Kill[1];
		panel.setOnShow((p, k) ->
		{
			plan[0] = p;
			fight[0] = k;
		});
		ui(() -> FakeGame.click(panel, "Olm head"));
		answer();
		assertEquals("Olm head", fight[0].fight.part.name);
		ui(() -> FakeGame.click(panel, "Olm head"));
		assertTrue(plan[0] != null && fight[0] == null);
		ui(() -> FakeGame.all(panel, JSpinner.class, s -> true).get(0).setValue(2));
		assertTrue("changed settings take the outlines down", plan[0] == null);
	}

	@Test
	public void clickingARoomOutlinesAllItsStyles() throws Exception
	{
		RaidPlan[] plan = new RaidPlan[1];
		RaidPlan.Kill[] fight = new RaidPlan.Kill[1];
		panel.setOnShow((p, k) ->
		{
			plan[0] = p;
			fight[0] = k;
		});
		ui(() -> FakeGame.clickRoom(panel, "Great Olm"));
		answer();
		assertEquals("Great Olm", fight[0].fight.room.name);
		assertEquals("no single setup opens", 0, grids());
		Set<Group> colours = EnumSet.noneOf(Group.class);
		plan[0].switches(fight[0]).values().forEach(colours::addAll);
		assertEquals(EnumSet.allOf(Group.class), colours);
		ui(() -> FakeGame.clickRoom(panel, "Great Olm"));
		assertEquals("a second click closes it", null, fight[0]);
		// a room and its monster of the same name open separately
		ui(() -> FakeGame.clickRoom(panel, "Tekton"));
		assertEquals(0, grids());
		ui(() -> FakeGame.click(panel, "Tekton"));
		assertEquals(1, grids());
	}

	@Test
	public void theSetupOpensBelowAllOfTheRoomsMonsters() throws Exception
	{
		ui(() -> FakeGame.click(panel, "Olm right claw (mage)"));
		answer();
		for (String monster : new String[]{"Olm right claw (mage)", "Olm left claw (melee)", "Olm head", "Vanguard (melee)"})
		{
			if (!monster.equals("Olm right claw (mage)"))
			{
				ui(() -> FakeGame.click(panel, monster));
			}
			List<javax.swing.JComponent> order = FakeGame.all(panel, javax.swing.JComponent.class, this::showing);
			int grid = 0;
			int last = 0;
			String end = monster.startsWith("Olm") ? "Olm head" : "Vanguard (magic)";
			for (int i = 0; i < order.size(); i++)
			{
				grid = order.get(i) instanceof EquipmentGrid ? i : grid;
				last = order.get(i) instanceof JLabel && String.valueOf(((JLabel) order.get(i)).getText()).endsWith(" " + end) ? i : last;
			}
			assertTrue(monster, last > 0 && grid > last);
		}
	}

	/** The panel's outline choices are the plugin's settings, and follow them when they're changed on the settings page. */
	@Test
	public void outlineChoicesAreSaved() throws Exception
	{
		Map<String, Object> set = new HashMap<>();
		RbisConfig config = new RbisConfig()
		{
			@Override
			public boolean highlightSwitches()
			{
				return (boolean) set.getOrDefault("highlightSwitches", true);
			}

			@Override
			public Color rangedColor()
			{
				return (Color) set.getOrDefault("rangedColor", Color.GREEN);
			}
		};
		ui(() ->
		{
			panel.initOutlines(config, set::put, (button, now, title, chosen) ->
			{
				assertEquals(Color.GREEN, now);
				chosen.accept(Color.PINK);
			});
			assertTrue("opening the panel changes nothing", set.isEmpty());
			JButton ranged = FakeGame.all(panel, JButton.class, b -> (Group.RANGED + " colour").equals(b.getName())).get(0);
			ranged.doClick();
			assertEquals(Collections.singletonMap("rangedColor", Color.PINK), set);
			assertEquals(Color.PINK, ranged.getBackground());
			FakeGame.press(panel, "Reset colours");
			assertEquals(Color.GREEN, set.get("rangedColor"));
			assertEquals(Color.RED, set.get("meleeColor"));
			assertEquals(Color.WHITE, set.get("specColor"));
			FakeGame.press(panel, "Outline gear in the inventory");
			assertEquals(false, set.get("highlightSwitches"));
			assertEquals(1, FakeGame.all(panel, JToggleButton.class, b -> b.getText().startsWith("Outlines: off")).size());
			set.put("highlightSwitches", true);
			set.put("rangedColor", Color.WHITE);
			panel.refreshOutlines();
			assertEquals(Color.WHITE, ranged.getBackground());
			assertEquals(1, FakeGame.all(panel, JToggleButton.class, b -> b.getText().startsWith("Outlines: on")).size());
		});
	}

	/** How many downs the Warden takes varies, so the list doesn't give a number. */
	@Test
	public void wardenDownsAreNotCounted() throws Exception
	{
		ui(() ->
		{
			panel.initState("raid=TOA\n", s -> { });
			assertEquals(2, FakeGame.all(panel, JLabel.class, l -> l.getText() != null && l.getText().matches(". Elidinis P2 \\(praying \\w+\\)")).size());
			assertEquals(1, FakeGame.all(panel, JLabel.class, l -> l.getText() != null && l.getText().endsWith("Akkha's Shadow x4")).size());
		});
	}

	/** Special attacks are on by default, and the core says what to do on each down. */
	@Test
	public void specialAttacksAreShown() throws Exception
	{
		ui(() ->
		{
			panel.initState("raid=TOA\nskip.TOA=Baba (And Baboons)|Kephri|Akkha|Zebak\n", s -> { });
			FakeGame.press(panel, "Find Raid Setup");
		});
		assertEquals(2, asked.options.maxSpecs);
		assertTrue(asked.options.adrenaline);
		answer();
		ui(() -> FakeGame.click(panel, "Elidinis' core"));
		assertEquals(1, FakeGame.all(panel, JLabel.class, l -> l.getText() != null && l.getText().contains(">Down 1<")).size());
		String[] saved = new String[1];
		ui(() ->
		{
			panel.initState("raid=TOA\nspecs=0\nadrenaline=false\n", s -> saved[0] = s);
			FakeGame.press(panel, "Find Raid Setup");
		});
		assertEquals(0, asked.options.maxSpecs);
		assertTrue(!asked.options.adrenaline);
	}

	/** Neither Akkha and his shadows nor a path and its boss can be done apart: one tick for both. */
	@Test
	public void whatCannotBeDoneApartSharesATick() throws Exception
	{
		ui(() -> panel.initState("raid=TOA\n", s -> { }));
		List<JCheckBox> ticks = FakeGame.all(panel, JCheckBox.class, c -> "Count this room".equals(c.getToolTipText()));
		assertEquals(5, ticks.size()); // Apmeken with Ba-Ba, Kephri, Akkha, Zebak and the Wardens
		assertEquals(1, FakeGame.all(panel, JLabel.class, l -> l.getText() != null && l.getText().endsWith("Baba (And Baboons)")).size());
		assertEquals(0, FakeGame.all(panel, JLabel.class, l -> l.getText() != null && l.getText().endsWith("Akkha's shadows")).size());
		ui(() ->
		{
			ticks.get(2).doClick();
			FakeGame.press(panel, "Find Raid Setup");
		});
		assertEquals(Collections.singleton("Akkha"), asked.skippedRooms);
		answer();
		assertTrue(shownRooms().stream().noneMatch(r -> r.startsWith("Akkha")));
		ui(() ->
		{
			FakeGame.all(panel, JCheckBox.class, c -> "Count this room".equals(c.getToolTipText())).get(2).doClick();
			FakeGame.press(panel, "Find Raid Setup");
		});
		answer();
		assertTrue(shownRooms().containsAll(java.util.Arrays.asList("Akkha", "Akkha's shadows", "Path of Apmeken", "Ba-Ba")));
		ui(() ->
		{
			FakeGame.all(panel, JCheckBox.class, c -> "Count this room".equals(c.getToolTipText())).get(0).doClick();
			FakeGame.press(panel, "Find Raid Setup");
		});
		answer();
		assertTrue(java.util.Collections.disjoint(shownRooms(), java.util.Arrays.asList("Path of Apmeken", "Ba-Ba")));
	}

	/** The rooms in the plan on show. */
	private java.util.Set<String> shownRooms() throws Exception
	{
		RaidPlan[] plan = new RaidPlan[1];
		ui(() ->
		{
			panel.setOnShow((p, k) -> plan[0] = p != null ? p : plan[0]);
			FakeGame.click(panel, "The Wardens");
		});
		java.util.Set<String> names = new java.util.HashSet<>();
		plan[0].kills.forEach(k -> names.add(k.fight.room.name));
		return names;
	}

	/** The override against wrath runes reaches the planner, is remembered, and goes with "Clear all overrides". */
	@Test
	public void wrathRunesCanBeRuledOut() throws Exception
	{
		String[] saved = {""};
		ui(() ->
		{
			panel.initState("raid=COX\n", s -> saved[0] = s);
			FakeGame.press(panel, "No wrath runes");
			assertTrue(saved[0], saved[0].contains("nowrath"));
			FakeGame.press(panel, "Find Raid Setup");
			assertTrue(!asked.options.wrath);
			panel.initState(saved[0], s -> saved[0] = s);
			assertTrue(FakeGame.all(panel, javax.swing.JCheckBox.class, b -> "No wrath runes".equals(b.getText())).get(0).isSelected());
			FakeGame.press(panel, "Clear all overrides");
			assertTrue(saved[0], !saved[0].contains("nowrath"));
			FakeGame.press(panel, "Find Raid Setup");
			assertTrue(asked.options.wrath);
		});
	}
}
