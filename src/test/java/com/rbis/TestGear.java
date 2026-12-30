package com.rbis;

import com.bisfinder.calc.Gear;
import com.bisfinder.calc.PlayerSetup;
import com.bisfinder.calc.Target;
import com.bisfinder.data.Equip;
import com.bisfinder.data.GameData;
import com.google.gson.Gson;
import com.rbis.calc.Fight;
import com.rbis.calc.P2Warden;
import com.rbis.calc.RaidPart;
import com.rbis.calc.RaidPlan;
import com.rbis.calc.RaidRoom;
import com.rbis.calc.RaidType;
import com.rbis.calc.Raids;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Shared bits for the tests: data, gear by name, a maxed player, and a printout of a plan. */
final class TestGear
{
	static final Gson GSON = new Gson();
	static final GameData DATA = new GameData(GSON);
	static final Raids RAIDS = new Raids(DATA);

	private TestGear()
	{
	}

	/** The item with this name, or the first variant of it ("Bow of faerdhinen (c)" exists once per colour). */
	static Gear gear(String name)
	{
		Gear variant = null;
		for (int id = 0; id < 40000; id++)
		{
			Equip e = DATA.item(id);
			if (e == null || e.id != id)
			{
				continue;
			}
			if (e.n.equalsIgnoreCase(name))
			{
				return new Gear(id, e.n, DATA.charged(e));
			}
			if (variant == null && (e.n.toLowerCase().startsWith(name.toLowerCase()) || name.equalsIgnoreCase(e.cn)))
			{
				variant = new Gear(id, e.n, DATA.charged(e));
			}
		}
		if (variant == null)
		{
			throw new AssertionError("no item " + name);
		}
		return variant;
	}

	static List<Gear> gear(String... names)
	{
		List<Gear> out = new ArrayList<>();
		for (String n : names)
		{
			out.add(gear(n));
		}
		return out;
	}

	static List<Gear> byIds(String ids)
	{
		Map<Integer, Gear> out = new LinkedHashMap<>();
		for (String s : ids.split(","))
		{
			Equip e = DATA.item(Integer.parseInt(s.trim()));
			if (e != null)
			{
				Gear g = new Gear(Integer.parseInt(s.trim()), e.n, DATA.charged(e));
				if (g.slot >= 0)
				{
					out.putIfAbsent(g.stats.id, g);
				}
			}
		}
		return new ArrayList<>(out.values());
	}

	static Map<String, Gear> provided()
	{
		return Collections.singletonMap("Dawnbringer", gear("Dawnbringer"));
	}

	static PlayerSetup player()
	{
		PlayerSetup p = new PlayerSetup();
		p.attack = p.strength = p.ranged = p.magic = 99 + 6 + 15;
		p.baseMagic = 99;
		p.meleeAccuracyPct = 120;
		p.meleeStrengthPct = 123;
		p.rangedAccuracyPct = 120;
		p.rangedStrengthPct = 123;
		p.magicAccuracyPct = 125;
		p.magicDamagePrayer = 40;
		return p;
	}

	static List<Fight> fights(RaidType type, int party, String... skip)
	{
		return fights(type, party, P2Warden.ELIDINIS, skip);
	}

	static List<Fight> fights(RaidType type, int party, P2Warden warden, String... skip)
	{
		Target.Raid raid = new Target.Raid();
		raid.partySize = party;
		raid.toaInvocation = 300;
		raid.toaPathLevel = 1;
		raid.coxChallengeMode = type == RaidType.COX_CM;
		List<Fight> out = new ArrayList<>();
		for (RaidRoom r : RAIDS.rooms(type, party, warden))
		{
			if (java.util.Arrays.asList(skip).contains(r.heading))
			{
				continue;
			}
			for (RaidPart p : r.parts)
			{
				out.add(new Fight(r, p, raid));
			}
		}
		return out;
	}

	static String time(double s)
	{
		return String.format("%d:%04.1f", (int) s / 60, s % 60);
	}

	static void print(String title, RaidPlan p)
	{
		System.out.println("=== " + title + ": " + time(p.seconds) + " (no limit " + time(p.unlimitedSeconds) + "), biggest switch "
			+ p.biggestSwitch() + ", inventory " + p.inventory.size() + ", worn " + p.worn + ", book " + p.book);
		p.setups.forEach((g, l) ->
		{
			StringBuilder sb = new StringBuilder("  " + g + ": ");
			for (int s = 0; s < 14; s++)
			{
				sb.append(l.get(s) == null ? "-" : l.get(s).displayName).append(" | ");
			}
			System.out.println(sb);
		});
		System.out.println("  inventory: " + p.inventory);
		for (RaidPlan.Extra e : p.extras)
		{
			System.out.println("  extra: " + e.item + (e.ammo == null ? "" : " + " + e.ammo) + (e.required ? " (required)" : " saves " + time(e.saves))
				+ " on " + e.usedOn);
		}
		System.out.println("  ammo: " + p.ammoNote);
		p.specs.forEach(x -> System.out.println("  spec: " + x.weapon + " saves " + time(x.saves) + " on " + x.usedOn + (x.carried ? " (carried)" : "")));
		for (RaidPlan.Down d : p.downs)
		{
			StringBuilder sb = new StringBuilder("  down to " + Math.round(100 - d.done * 100) + "%:");
			d.swings.forEach(x -> sb.append(" ").append(x.weapon).append(x.spec ? " SPEC" : "").append(" x").append(x.count).append(";"));
			System.out.println(sb);
		}
		for (RaidPlan.Kill k : p.kills)
		{
			System.out.printf("    %-26s %-7s %-28s %-14s %6.2f dps %5.1f%% %8s%n", k.fight.part.name, k.group, k.loadout.weapon(),
				k.loadout.spell == null ? k.loadout.style.name : k.loadout.spell.displayName, k.eval.dps, k.eval.accuracy * 100, time(k.seconds));
			k.specs.forEach(u -> System.out.println("        SPEC " + u.weapon + " x" + u.count + (u.lowersDefence ? " (defence)" : "") + " fight saves " + time(k.specSaves)));
		}
		p.impossible.forEach(f -> System.out.println("    CAN'T KILL " + f.part.name));
	}
}
