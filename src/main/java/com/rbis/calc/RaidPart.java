package com.rbis.calc;

import com.bisfinder.calc.Optimizer.Group;
import com.bisfinder.data.Monster;
import java.util.EnumSet;
import java.util.Set;

/** One monster (or one form of it) in a raid room: how many kills' worth of it there are, and what can hurt it. */
public final class RaidPart
{
	public final String name;
	public final Monster monster;
	/** How many full health bars of it the team goes through (0.25 = a quarter of one). */
	public final double count;
	/** Styles that can be used on it; prayers, forms and reach rule the others out. */
	public final Set<Group> styles;
	/** Name of a weapon the raid itself hands you for this part (the Dawnbringer), or null. */
	public String provided;
	/** Part of the name of the only weapons that hurt it ("pickaxe"), or null. */
	public String tool;
	/** A boss worth a special attack. */
	public boolean boss;

	/** Fought once per down, and how many downs it takes varies: the count is only an estimate, so it isn't listed. */
	public boolean downs;

	RaidPart(String name, Monster monster, double count, Group... styles)
	{
		this.name = name;
		this.monster = monster;
		this.count = count;
		this.styles = styles.length == 0 ? EnumSet.allOf(Group.class) : EnumSet.of(styles[0], styles);
	}

	RaidPart provided(String weapon)
	{
		this.provided = weapon;
		return this;
	}

	RaidPart tool(String weapon)
	{
		this.tool = weapon;
		return this;
	}

	RaidPart downs()
	{
		this.downs = true;
		return this;
	}

	RaidPart boss()
	{
		this.boss = true;
		return this;
	}
}
