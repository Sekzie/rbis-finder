package com.rbis.calc;

import com.bisfinder.calc.Optimizer.Group;
import com.bisfinder.data.GameData;
import com.bisfinder.data.Monster;
import java.util.ArrayList;
import java.util.List;

/**
 * What you fight in each raid. Stats come from BIS Finder's monster data; how many of each there are, which styles work
 * and how bosses change form come from the OSRS Wiki's raid pages (December 2026).
 */
public final class Raids
{
	private static final Group MELEE = Group.MELEE;
	private static final Group RANGED = Group.RANGED;
	private static final Group MAGIC = Group.MAGIC;
	/** Ba-Ba and the path before him: you can't do one without the other. */
	private static final String BABA = "Baba (And Baboons)";

	private final GameData data;

	public Raids(GameData data)
	{
		this.data = data;
	}

	/** The rooms of a raid for this many players. {@code warden} only matters in the Tombs. */
	public List<RaidRoom> rooms(RaidType type, int party, P2Warden warden)
	{
		if (type.cox())
		{
			return cox(party);
		}
		if (type.tob())
		{
			return tob(type, party);
		}
		return toa(warden);
	}

	private List<RaidRoom> cox(int ps)
	{
		List<RaidRoom> r = new ArrayList<>();
		String n = "Normal";
		int mystics = Math.min(12, 3 + (ps - 1) / 2);
		int shamans = Math.min(5, 2 + (ps - 1) / 2);
		int rope = Math.min(4, 2 + (ps - 1) / 2);
		int claws = 3 + ps / 8;
		// the fixed order of Challenge Mode and full layouts
		r.add(new RaidRoom("Tekton", "A quarter of his health while enraged (it only lasts briefly after each trip to the anvil).", false,
			new RaidPart("Tekton", monster(7540, n), 0.75).boss(),
			new RaidPart("Tekton (enraged)", monster(7543, "Enraged"), 0.25).goesOn()));
		r.add(new RaidRoom("Ice demon", "The demon itself, not the kindling. Weak to fire spells and demonbane.", false,
			new RaidPart("Ice demon", monster(7584, n), 1).boss()));
		r.add(new RaidRoom("Lizardman shamans", shamans + " shamans (estimated for your team size, 2 to 5).", false,
			new RaidPart("Lizardman shaman", monster(7573, n), shamans)));
		r.add(new RaidRoom("Vanguards", "All three. Remember to keep their health close together.", false,
			new RaidPart("Vanguard (melee)", monster(7527, "Melee"), 1),
			new RaidPart("Vanguard (ranged)", monster(7528, "Ranged"), 1),
			new RaidPart("Vanguard (magic)", monster(7529, "Magic"), 1)));
		r.add(new RaidRoom("Vespula (portal)", "Killing the abyssal portal, which ends the room. Melee can't hurt it.", false,
			new RaidPart("Abyssal portal", monster(7533, n), 1, RANGED, MAGIC).boss()));
		r.add(new RaidRoom("Tightrope", rope + " deathly rangers and " + rope + " mages (estimated for your team size), hit from across the gap.", false,
			new RaidPart("Deathly ranger", monster(7559, n), rope, RANGED, MAGIC),
			new RaidPart("Deathly mage", monster(7560, n), rope, RANGED, MAGIC)));
		r.add(new RaidRoom("Guardians", "Two guardians. Only a pickaxe hurts them.", false,
			new RaidPart("Guardian", monster(7569, n), 2, MELEE).tool("pickaxe")));
		r.add(new RaidRoom("Vasa Nistirio", "Vasa plus two crystals. Crystals can't be hurt by ranged.", false,
			new RaidPart("Vasa Nistirio", monster(7566, n), 1).boss(),
			new RaidPart("Glowing crystal", monster(7568, n), 2)));
		r.add(new RaidRoom("Skeletal Mystics", mystics + " mystics (estimated for your team size). Undead, so a salve amulet works.", false,
			new RaidPart("Skeletal Mystic", monster(7604, n), mystics)));
		r.add(new RaidRoom("Muttadiles", "Both muttadiles, without any healing from the meat tree.", false,
			new RaidPart("Muttadile (small)", monster(7562, "Small"), 1).boss(),
			new RaidPart("Muttadile (large)", monster(7561, "Large"), 1).boss()));
		r.add(new RaidRoom("Great Olm", "Both claws " + claws + " times, then the head. The head and the right (mage) claw are left "
			+ "to ranged and magic: the wiki says they shrug off two thirds of melee damage.", false,
			new RaidPart("Olm right claw (mage)", monster(7550, "Right claw (Normal)"), claws, RANGED, MAGIC).boss().bars(),
			new RaidPart("Olm left claw (melee)", monster(7552, "Left claw (Normal)"), claws).boss().bars(),
			new RaidPart("Olm head", monster(7551, "Head (Normal)"), 1, RANGED, MAGIC).boss()));
		r.forEach(x -> x.keepsEnergy = true);
		return r;
	}

	private List<RaidRoom> tob(RaidType type, int ps)
	{
		boolean entry = type == RaidType.TOB_ENTRY;
		boolean hard = type == RaidType.TOB_HARD;
		List<RaidRoom> r = new ArrayList<>();
		// two Matomenos per player at 70%, 50% and 30%, always ten in hard mode
		int crabs = 3 * (hard ? 10 : Math.min(10, 2 * ps));
		r.add(new RaidRoom("Maiden", crabs + " Matomenos in all, killed one at a time (barraging them in a clump is faster).", false,
			new RaidPart("Maiden", entry ? monster(10814, "Entry Mode") : hard ? monster(10822, "Hard Mode") : monster(8360, "Normal"), 1).boss(),
			new RaidPart("Nylocas Matomenos", entry ? monster(10820, "Entry Mode Maiden") : hard ? monster(10828, "Hard Mode Maiden")
				: monster(8366, "Normal Mode Maiden"), crabs)));
		r.add(new RaidRoom("Bloat", "Undead, so a salve amulet works. Time he spends walking isn't counted.", false,
			new RaidPart("Pestilent Bloat", entry ? monster(10812, "Entry") : hard ? monster(10813, "Hard") : monster(8359, "Normal"), 1).boss()));
		Monster vasilias = entry ? monster(10786, "Entry") : hard ? monster(10807, "Hard") : monster(8354, "Normal");
		r.add(new RaidRoom("Nylocas Vasilias", "The boss only: the waves before him run on a timer. He changes style every 6 seconds and "
			+ "only takes damage from the matching one, so a third of the fight goes to each style.", true,
			new RaidPart("Vasilias (melee form)", vasilias, 1, MELEE).boss(),
			new RaidPart("Vasilias (ranged form)", vasilias, 1, RANGED).boss(),
			new RaidPart("Vasilias (magic form)", vasilias, 1, MAGIC).boss()));
		r.add(new RaidRoom("Sotetseg", "Without the time spent in the maze.", false,
			new RaidPart("Sotetseg", entry ? monster(10864, "Entry") : hard ? monster(10867, "Hard") : monster(8387, "Normal"), 1).boss()));
		r.add(new RaidRoom("Xarpus", "Full health, as if he healed off every exhumed.", false,
			new RaidPart("Xarpus", entry ? monster(10768, "Entry mode") : hard ? monster(10772, "Hard mode") : monster(8340, "Normal mode"), 1).boss()));
		String mode = entry ? "Entry mode" : hard ? "Hard mode" : "Normal mode";
		int[] ids = entry ? new int[]{10830, 10833, 10835} : hard ? new int[]{10847, 10850, 10852} : new int[]{8369, 8372, 8374};
		r.add(new RaidRoom("Verzik Vitur", "Phase 1 uses the Dawnbringer the raid gives you. Phase 2 adds four Matomenos."
			+ (hard ? " Phase 3 counts the 30% she heals once at 5%." : ""), false,
			new RaidPart("Verzik P1 (Dawnbringer)", monster(ids[0], mode + ", Phase 1"), 1, MAGIC).provided("Dawnbringer").boss(),
			new RaidPart("Verzik P2", monster(ids[1], mode + ", Phase 2"), 1).boss(),
			new RaidPart("Matomenos (Verzik)", entry ? monster(10820, "Entry Mode Maiden") : hard ? monster(10862, "Hard Mode Verzik")
				: monster(8385, "Normal Mode Verzik"), 4),
			// in hard mode she heals 30% of her health once, at 5%
			new RaidPart("Verzik P3", monster(ids[2], mode + ", Phase 3"), hard ? 1.3 : 1).boss()));
		return r;
	}

	private List<RaidRoom> toa(P2Warden warden)
	{
		List<RaidRoom> r = new ArrayList<>();
		r.add(new RaidRoom("Path of Apmeken", "The baboon waves, following the wiki's solo wave table. Each kind is weak to one style, which always hits its max.", false,
			new RaidPart("Baboon Brawler", monster(11712, "Level 68"), 5),
			new RaidPart("Baboon Thrower", monster(11713, "Level 68"), 5),
			new RaidPart("Baboon Mage", monster(11714, "Level 68"), 4),
			new RaidPart("Baboon Shaman", monster(11715, ""), 5),
			new RaidPart("Cursed Baboon", monster(11717, ""), 4)).under(BABA));
		r.add(new RaidRoom("Ba-Ba", "Without the boulder phases.", false,
			new RaidPart("Ba-Ba", monster(11778, ""), 1).boss()).under(BABA));
		r.add(new RaidRoom("Kephri", "Three shields, one of each big scarab, then her own health bar. Swarms aren't counted.", false,
			new RaidPart("Kephri (shielded)", monster(11719, "Shielded"), 3).boss(),
			new RaidPart("Soldier Scarab", monster(11724, ""), 1),
			new RaidPart("Spitting Scarab", monster(11725, ""), 1),
			new RaidPart("Arcane Scarab", monster(11726, ""), 1),
			new RaidPart("Kephri (final phase)", monster(11721, "Aggressive"), 1).boss()));
		Monster akkha = monster(11789, "");
		r.add(new RaidRoom("Akkha", "He prays against the style he's attacking with and rotates melee, ranged, magic, so you always need "
			+ "one of the other two.", true,
			new RaidPart("Akkha (praying melee)", akkha, 1, RANGED, MAGIC).boss(),
			new RaidPart("Akkha (praying missiles)", akkha, 1, MELEE, MAGIC).boss(),
			new RaidPart("Akkha (praying magic)", akkha, 1, MELEE, RANGED).boss()));
		r.add(new RaidRoom("Akkha's shadows", "One shadow at 80%, 60%, 40% and 20%, then his final stand (a fifth of his health, melee only).", false,
			new RaidPart("Akkha's Shadow", monster(11797, ""), 4),
			new RaidPart("Akkha (final stand)", akkha, 0.2, MELEE).boss()).at("Akkha"));
		r.add(new RaidRoom("Zebak", "Enraged for the last quarter of his health.", false,
			new RaidPart("Zebak", monster(11730, "Normal"), 0.75).boss(),
			new RaidPart("Zebak (enraged)", monster(11732, "Enraged"), 0.25).goesOn()));
		boolean elidinis = warden == P2Warden.ELIDINIS;
		List<RaidPart> wardens = new ArrayList<>();
		wardens.add(new RaidPart("Obelisk", monster(11751, ""), 1).boss());
		if (elidinis)
		{
			// three downs, swapping prayer after each one: missiles, magic, missiles
			Monster active = monster(11753, "Active");
			wardens.add(new RaidPart("Elidinis P2 (praying missiles)", active, 2, MAGIC).downs());
			wardens.add(new RaidPart("Elidinis P2 (praying magic)", active, 1, RANGED).downs());
		}
		else
		{
			wardens.add(new RaidPart("Tumeken P2 (praying magic)", monster(11756, "Active"), 3, RANGED).downs());
		}
		wardens.add(new RaidPart(elidinis ? "Elidinis' core" : "Tumeken's core", monster(elidinis ? 11755 : 11758, "Core-ejected"), 0.2).core());
		// The other Warden comes back for the last phase, without protection prayers. It enrages at 5%, which heals 20%.
		// Before that, each of the four skull sets takes about 5.3% off it, which leaves 74% for you.
		int last = elidinis ? 11762 : 11761;
		String lastName = elidinis ? "Tumeken P3" : "Elidinis P3";
		wardens.add(new RaidPart(lastName, monster(last, "Damaged"), 0.74).boss());
		wardens.add(new RaidPart(lastName + " (enraged)", monster(last, "Enraged"), 0.25).goesOn());
		r.add(new RaidRoom("The Wardens", "Obelisk, then the phase 2 Warden. How many downs it takes depends on your gear: the core is only open for 13 seconds the first time, 17 to 22 after that. " + (elidinis
			? "Elidinis' Warden always blocks melee and swaps between blocking ranged and magic after each down: start with magic, then ranged, and so on. "
			: "Tumeken's Warden blocks melee and magic: use ranged. ")
			+ "The core takes five times damage and melee always hits its max. Phase 3 has no prayers, and assumes every skull set is cleared.",
			false, wardens.toArray(new RaidPart[0])));
		return r;
	}

	/** The monster with this id and version (which may have been merged into an identical variant's entry). */
	private Monster monster(int id, String version)
	{
		String key = id + "|" + version;
		for (Monster m : data.getMonsters())
		{
			if (m.matches(key))
			{
				return m;
			}
		}
		throw new IllegalStateException("No monster data for " + key);
	}
}
