package com.rbis.calc;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.bisfinder.calc.Loadout;
import com.bisfinder.calc.Spell;
import com.rbis.TestGearAccess;
import java.util.Arrays;
import java.util.Collections;
import org.junit.Test;

public class RuneTest
{
	private static String needed(Spell s, String... worn)
	{
		Loadout l = new Loadout();
		for (String n : worn)
		{
			com.bisfinder.calc.Gear g = TestGearAccess.gear(n);
			l.set(g.slot, g);
		}
		return Rune.of(Rune.needed(s, l)).toString();
	}

	/** Costs from the OSRS Wiki, and what staves and tomes supply. */
	@Test
	public void runesPerSpell()
	{
		assertEquals("[air, fire, wrath]", needed(Spell.FIRE_SURGE, "Purging staff"));
		assertEquals("[air, wrath]", needed(Spell.FIRE_SURGE, "Purging staff", "Tome of Fire"));
		assertEquals("[air, blood]", needed(Spell.WATER_WAVE, "Twinflame staff"));
		assertEquals("[death, blood]", needed(Spell.ICE_BARRAGE, "Kodai wand"));
		assertEquals("[fire, soul]", needed(Spell.DARK_DEMONBANE, "Purging staff"));
		assertEquals("[mind]", needed(Spell.FIRE_STRIKE, "Smoke battlestaff"));
		for (Spell s : Spell.values())
		{
			assertEquals(s.displayName, s.displayName.endsWith(" Surge"), Rune.wrath(s));
			assertTrue(s.displayName, Rune.cost(s) != 0);
		}
		assertTrue(Rater.spells(99, false).contains(Spell.FIRE_WAVE));
		assertTrue(Rater.spells(99, false).contains(Spell.ICE_BARRAGE));
		assertTrue(Rater.spells(99, false).stream().noneMatch(Rune::wrath));
	}

	@Test
	public void pouches()
	{
		assertNull(RunePouch.among(Collections.singletonList(4151)));
		assertEquals(3, RunePouch.among(Arrays.asList(4151, 12791)).holds);
		assertEquals("the better one counts", 4, RunePouch.among(Arrays.asList(12791, 27509)).holds);
		RunePouch three = RunePouch.among(Collections.singletonList(24416));
		assertEquals(0, RunePouch.slots(three, 0));
		assertEquals(1, RunePouch.slots(three, 3));
		assertEquals(2, RunePouch.slots(three, 4));
		assertEquals("without one each kind takes a slot", 4, RunePouch.slots(null, 4));
	}
}
