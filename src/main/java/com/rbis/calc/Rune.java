package com.rbis.calc;

import com.bisfinder.calc.Gear;
import com.bisfinder.calc.Loadout;
import com.bisfinder.calc.Slots;
import com.bisfinder.calc.Spell;
import com.bisfinder.data.Equip;
import java.util.ArrayList;
import java.util.List;

/** The runes combat spells use. Sets of them are passed around as bits, one per rune. */
public enum Rune
{
	AIR(556), WATER(555), EARTH(557), FIRE(554), MIND(558), CHAOS(562), DEATH(560), BLOOD(565), SOUL(566), WRATH(21880);

	public final int id;

	Rune(int id)
	{
		this.id = id;
	}

	@Override
	public String toString()
	{
		return name().toLowerCase();
	}

	/** As something to carry. */
	public Gear item()
	{
		String s = toString();
		return item(id, Character.toUpperCase(s.charAt(0)) + s.substring(1) + " rune");
	}

	/** An item that isn't worn. */
	static Gear item(int id, String name)
	{
		Equip e = new Equip();
		e.id = id;
		e.n = name;
		return new Gear(id, name, e);
	}

	int bit()
	{
		return 1 << ordinal();
	}

	private static int bits(Rune... runes)
	{
		int out = 0;
		for (Rune r : runes)
		{
			out |= r.bit();
		}
		return out;
	}

	static List<Rune> of(int bits)
	{
		List<Rune> out = new ArrayList<>();
		for (Rune r : values())
		{
			if ((bits & r.bit()) != 0)
			{
				out.add(r);
			}
		}
		return out;
	}

	/** Whether a spell costs wrath runes: the surges. */
	public static boolean wrath(Spell s)
	{
		return (cost(s) & WRATH.bit()) != 0;
	}

	/** The runes to carry for a spell in this gear: what a staff or tome supplies isn't needed. */
	static int needed(Spell s, Loadout l)
	{
		return s == null ? 0 : cost(s) & ~supplied(l.get(Slots.WEAPON)) & ~supplied(l.get(Slots.SHIELD));
	}

	/** What a spell costs, from the OSRS Wiki. */
	static int cost(Spell s)
	{
		String n = s.displayName;
		if (s.element != null)
		{
			String tier = n.substring(n.indexOf(' ') + 1);
			return bits(AIR, valueOf(s.element.toUpperCase()), tier.equals("Strike") ? MIND : tier.equals("Bolt") ? CHAOS
				: tier.equals("Blast") ? DEATH : tier.equals("Wave") ? BLOOD : WRATH);
		}
		if (s.book == Spell.Book.ANCIENT)
		{
			String family = n.substring(0, n.indexOf(' '));
			return bits(DEATH, n.endsWith("Rush") || n.endsWith("Burst") ? CHAOS : BLOOD)
				| (family.equals("Smoke") ? bits(AIR, FIRE) : family.equals("Shadow") ? bits(AIR, SOUL) : family.equals("Ice") ? bits(WATER)
				: s == Spell.BLOOD_BARRAGE ? bits(BLOOD, SOUL) : bits(BLOOD));
		}
		switch (s)
		{
			case CRUMBLE_UNDEAD:
				return bits(EARTH, AIR, CHAOS);
			case MAGIC_DART:
				return bits(MIND, DEATH);
			case IBAN_BLAST:
				return bits(FIRE, DEATH);
			case GHOSTLY_GRASP:
				return bits(AIR, CHAOS);
			case SKELETAL_GRASP:
				return bits(EARTH, DEATH);
			case UNDEAD_GRASP:
				return bits(FIRE, BLOOD);
			case INFERIOR_DEMONBANE:
				return bits(FIRE, CHAOS);
			case SUPERIOR_DEMONBANE:
			case DARK_DEMONBANE:
				return bits(FIRE, SOUL);
			default:
				// the three god spells
				return bits(FIRE, BLOOD, AIR);
		}
	}

	private static int supplied(Gear g)
	{
		String n = g == null ? "" : g.name().toLowerCase();
		if (n.equals("kodai wand"))
		{
			return bits(WATER);
		}
		if (n.equals("devil's element") || n.equals("shadowflame quadrant"))
		{
			return bits(AIR, WATER, EARTH, FIRE);
		}
		if (n.equals("twinflame staff"))
		{
			return bits(FIRE, WATER);
		}
		if (!n.startsWith("tome of ") && !n.startsWith("staff of ") && !n.startsWith("mystic ") && !n.contains("battlestaff"))
		{
			return 0;
		}
		int out = 0;
		for (String word : n.split(" "))
		{
			out |= word.equals("air") ? bits(AIR) : word.equals("water") ? bits(WATER) : word.equals("earth") ? bits(EARTH)
				: word.equals("fire") ? bits(FIRE) : word.equals("dust") ? bits(AIR, EARTH) : word.equals("lava") ? bits(EARTH, FIRE)
				: word.equals("mist") ? bits(AIR, WATER) : word.equals("mud") ? bits(WATER, EARTH) : word.equals("smoke") ? bits(AIR, FIRE)
				: word.equals("steam") ? bits(WATER, FIRE) : 0;
		}
		return out;
	}
}
