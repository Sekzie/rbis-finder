package com.rbis.calc;

import com.bisfinder.calc.Gear;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/** The player's rune pouch, which holds three kinds of runes in one inventory slot (a divine one four). */
public final class RunePouch
{
	/** Item ids, the best first, each next to the same pouch in its locked form. */
	private static final int[] DIVINE = {27281, 27509};
	private static final int[] NORMAL = {12791, 24416};

	public final Gear item;
	/** How many kinds of runes fit. */
	public final int holds;

	private RunePouch(Gear item, int holds)
	{
		this.item = item;
		this.holds = holds;
	}

	/** The best pouch among these items, or null without one. */
	public static RunePouch among(Collection<Integer> ids)
	{
		for (int id : DIVINE)
		{
			if (ids.contains(id))
			{
				return new RunePouch(Rune.item(id, "Divine rune pouch"), 4);
			}
		}
		for (int id : NORMAL)
		{
			if (ids.contains(id))
			{
				return new RunePouch(Rune.item(id, "Rune pouch"), 3);
			}
		}
		return null;
	}

	/** The pouch and loose runes among these items. */
	public static List<Gear> items(Collection<Integer> ids)
	{
		List<Gear> out = new ArrayList<>();
		RunePouch p = among(ids);
		if (p != null)
		{
			out.add(p.item);
		}
		for (Rune r : Rune.values())
		{
			if (ids.contains(r.id))
			{
				out.add(r.item());
			}
		}
		return out;
	}

	/** Inventory slots for some kinds of runes: the pouch and what doesn't fit in it, or without a pouch one for each. */
	static int slots(RunePouch p, int kinds)
	{
		return kinds == 0 ? 0 : p == null ? kinds : 1 + Math.max(0, kinds - p.holds);
	}
}
