package com.rbis;

import com.bisfinder.calc.Gear;
import com.bisfinder.calc.PlayerSetup;
import com.bisfinder.calc.Spell;
import com.bisfinder.calc.Target;
import com.bisfinder.data.Equip;
import com.bisfinder.data.GameData;
import com.google.gson.Gson;
import com.google.inject.Provides;
import com.rbis.calc.Fight;
import com.rbis.calc.RaidPart;
import com.rbis.calc.RaidPlan;
import com.rbis.calc.RaidPlanner;
import com.rbis.calc.RaidRoom;
import com.rbis.calc.RaidType;
import com.rbis.calc.RunePouch;
import com.rbis.calc.Raids;
import com.rbis.ui.RbisPanel;
import java.awt.Color;
import java.awt.Component;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import javax.inject.Inject;
import javax.swing.SwingUtilities;
import lombok.extern.slf4j.Slf4j;
import net.runelite.api.Client;
import net.runelite.api.Constants;
import net.runelite.api.GameState;
import net.runelite.api.Item;
import net.runelite.api.ItemComposition;
import net.runelite.api.ItemContainer;
import net.runelite.api.NPC;
import net.runelite.api.Skill;
import net.runelite.api.SpritePixels;
import net.runelite.api.coords.WorldPoint;
import net.runelite.api.events.GameStateChanged;
import net.runelite.api.events.GameTick;
import net.runelite.api.events.ItemContainerChanged;
import net.runelite.api.events.WidgetClosed;
import net.runelite.api.events.WidgetLoaded;
import net.runelite.api.gameval.InterfaceID;
import net.runelite.api.gameval.InventoryID;
import net.runelite.api.gameval.ItemID;
import net.runelite.api.gameval.VarPlayerID;
import net.runelite.api.gameval.VarbitID;
import net.runelite.client.callback.ClientThread;
import net.runelite.client.config.ConfigManager;
import net.runelite.client.eventbus.Subscribe;
import net.runelite.client.events.ConfigChanged;
import net.runelite.client.events.RuneScapeProfileChanged;
import net.runelite.client.game.ItemEquipmentStats;
import net.runelite.client.game.ItemManager;
import net.runelite.client.game.ItemStats;
import net.runelite.client.game.SpriteManager;
import net.runelite.client.plugins.Plugin;
import net.runelite.client.plugins.PluginDependency;
import net.runelite.client.plugins.PluginDescriptor;
import net.runelite.client.plugins.PluginManager;
import net.runelite.client.plugins.banktags.BankTagsPlugin;
import net.runelite.client.plugins.banktags.BankTagsService;
import net.runelite.client.plugins.banktags.TagManager;
import net.runelite.client.ui.ClientToolbar;
import net.runelite.client.ui.NavigationButton;
import net.runelite.client.ui.components.colorpicker.ColorPickerManager;
import net.runelite.client.ui.components.colorpicker.RuneliteColorPicker;
import net.runelite.client.ui.overlay.OverlayManager;

/**
 * RBIS (Raid BIS): the one set of gear, with a limited number of switches, that gets a whole raid's killing done fastest.
 * Damage, monsters and items come from BIS Finder; the raids and the search over them live in {@code calc}.
 */
@Slf4j
@PluginDependency(BankTagsPlugin.class)
@PluginDescriptor(
	name = "RBIS",
	description = "Raid BIS: the fastest gear for a whole raid with as many switches as you like, and the kill time of what you're carrying",
	tags = {"bis", "raid", "cox", "tob", "toa", "gear", "dps", "ttk", "switch"}
)
public class RbisPlugin extends Plugin
{
	private static final String BANK_KEY = "bankItems";
	/** BIS Finder keeps the same list, updated whenever the bank is opened with it running. */
	private static final String BIS_FINDER_GROUP = "bisfinder";
	private static final String BANK_TAG = "rbis";
	/** Item params holding wear requirements: (skill, level) pairs. */
	private static final int[][] REQ_PARAMS = {{434, 436}, {435, 437}};
	/** Slot names in the bundled data, by RuneLite's equipment slot number. */
	private static final String[] SLOT_NAMES = {"head", "cape", "neck", "weapon", "body", "shield", null, "legs", null,
		"hands", "feet", null, "ring", "ammo"};

	@Inject
	private Client client;

	@Inject
	private ClientThread clientThread;

	@Inject
	private ItemManager itemManager;

	@Inject
	private SpriteManager spriteManager;

	@Inject
	private ClientToolbar clientToolbar;

	@Inject
	private ConfigManager configManager;

	@Inject
	private RbisConfig config;

	@Inject
	private Gson gson;

	@Inject
	private BankTagsService bankTagsService;

	@Inject
	private TagManager tagManager;

	@Inject
	private PluginManager pluginManager;

	@Inject
	private OverlayManager overlayManager;

	@Inject
	private ColorPickerManager colorPickerManager;

	private GameData data;
	private Raids raids;
	/** Weapons a raid hands out itself, by name. */
	private Map<String, Gear> provided;
	/** Runs one request at a time, off the client's own threads. */
	private ExecutorService executor;
	/** Threads the search spreads over. */
	private ExecutorService pool;
	private RbisPanel panel;
	private NavigationButton navButton;
	private final SwitchHighlights highlights = new SwitchHighlights();
	private SwitchOverlay overlay;

	/** Item ids last seen in the bank (client thread only). */
	private final Set<Integer> bankIds = new LinkedHashSet<>();
	private volatile Set<Integer> bankTagItems = Collections.emptySet();
	private boolean openTagWhenBankOpens;
	private boolean bankOpen;
	/** Logged in (or hopped) since what the player owns was last read (client thread only). */
	private boolean newLogin = true;

	@Provides
	RbisConfig provideConfig(ConfigManager configManager)
	{
		return configManager.getConfig(RbisConfig.class);
	}

	@Override
	protected void startUp()
	{
		data = new GameData(gson);
		raids = new Raids(data);
		Equip dawnbringer = data.byName("Dawnbringer");
		provided = dawnbringer == null ? Collections.emptyMap()
			: Collections.singletonMap("Dawnbringer", new Gear(dawnbringer.id, dawnbringer.n, data.charged(dawnbringer)));
		executor = Executors.newSingleThreadExecutor(r -> daemon(r, "rbis"));
		// leave a couple of cores to the game
		pool = Executors.newFixedThreadPool(Math.max(2, Math.min(10, Runtime.getRuntime().availableProcessors() - 2)), r -> daemon(r, "rbis-search"));
		panel = new RbisPanel(raids, itemManager, spriteManager, version(), this::run, this::showInBank);
		panel.initState(config.panelState(), s -> configManager.setConfiguration(RbisConfig.GROUP, "panelState", s));
		panel.initOutlines(config, (key, value) -> configManager.setConfiguration(RbisConfig.GROUP, key, value), this::pickColor);
		panel.setOnShow((p, k) -> clientThread.invokeLater(() -> highlights.show(p, k)));
		overlay = new SwitchOverlay(highlights, this::gearName, this::picture, g -> RbisConfig.color(config, g), config::specColor, config::outlineThickness);
		if (config.highlightSwitches())
		{
			overlayManager.add(overlay);
		}
		tagManager.registerTag(BANK_TAG, id -> bankTagItems.contains(id));
		navButton = NavigationButton.builder().tooltip("RBIS (Raid BIS)").icon(icon()).priority(8).panel(panel).build();
		clientToolbar.addNavigation(navButton);
		clientThread.invokeLater(this::refreshOwned);
	}

	@Override
	protected void shutDown()
	{
		clientToolbar.removeNavigation(navButton);
		overlayManager.remove(overlay);
		clientThread.invokeLater(() -> highlights.show(null, null));
		tagManager.unregisterTag(BANK_TAG);
		clientThread.invokeLater(() ->
		{
			if (BANK_TAG.equals(bankTagsService.getActiveTag()))
			{
				bankTagsService.closeBankTag();
			}
		});
		executor.shutdownNow();
		pool.shutdownNow();
		clientThread.invokeLater(() ->
		{
			bankIds.clear();
			bankOpen = false;
			openTagWhenBankOpens = false;
			newLogin = true;
		});
	}

	private static Thread daemon(Runnable r, String name)
	{
		Thread t = new Thread(r, name);
		t.setDaemon(true);
		return t;
	}

	private static String version()
	{
		try (InputStream in = RbisPlugin.class.getResourceAsStream("version.properties"))
		{
			Properties p = new Properties();
			p.load(in);
			return p.getProperty("version", "");
		}
		catch (IOException e)
		{
			return "";
		}
	}

	// ------------------------------------------------------------------ switch outlines

	@Subscribe
	public void onGameTick(GameTick event)
	{
		WorldPoint me = client.getLocalPlayer() == null ? null : client.getLocalPlayer().getWorldLocation();
		if (me == null)
		{
			return;
		}
		WorldPoint at = WorldPoint.fromLocalInstance(client, client.getLocalPlayer().getLocalLocation());
		highlights.tick(Rooms.room(at), client.getTopLevelWorldView().npcs().stream()
			.filter(n -> n.getName() != null
				&& Rooms.here(at, WorldPoint.fromLocalInstance(client, n.getLocalLocation()), n.getWorldArea().distanceTo(me)))
			.sorted(Comparator.comparingInt(n -> n.getWorldArea().distanceTo(me)))
			.map(NPC::getName).collect(Collectors.toList()));
	}

	@Subscribe
	public void onConfigChanged(ConfigChanged event)
	{
		if (RbisConfig.GROUP.equals(event.getGroup()) && !"panelState".equals(event.getKey()))
		{
			SwingUtilities.invokeLater(panel::refreshOutlines);
		}
		if (RbisConfig.GROUP.equals(event.getGroup()) && "highlightSwitches".equals(event.getKey()))
		{
			overlayManager.remove(overlay);
			if (config.highlightSwitches())
			{
				overlayManager.add(overlay);
			}
		}
	}

	/** RuneLite's colour picker, with every colour tried shown on the items straight away. */
	private void pickColor(Component button, Color now, String title, Consumer<Color> chosen)
	{
		RuneliteColorPicker picker = colorPickerManager.create(button, now, title, true);
		picker.setLocationRelativeTo(button);
		picker.setOnColorChange(chosen);
		picker.setOnClose(chosen);
		picker.setVisible(true);
	}

	/** The plain name of an item, the same whatever its charges, or "" when it isn't gear. Client thread only. */
	private String gearName(int itemId)
	{
		Equip e = stats(itemManager.canonicalize(itemId));
		return e == null ? "" : e.name();
	}

	/** An item's picture as the inventory draws it, without the shadow. Client thread only. */
	private BufferedImage picture(int itemId)
	{
		SpritePixels sprite = client.createItemSprite(itemId, 1, 1, 0, 0, false, Constants.CLIENT_DEFAULT_ZOOM);
		return sprite == null ? null : sprite.toBufferedImage();
	}

	// ------------------------------------------------------------------ what the player owns

	/** Reads what the player owns on login. LOGGED_IN also comes up after every loading screen, which changes nothing here. */
	@Subscribe
	public void onGameStateChanged(GameStateChanged event)
	{
		GameState state = event.getGameState();
		if (state == GameState.LOGIN_SCREEN || state == GameState.HOPPING)
		{
			newLogin = true;
			bankOpen = false; // no close event when the connection drops with the bank open
		}
		else if (state == GameState.LOGGED_IN && newLogin)
		{
			clientThread.invokeLater(this::refreshOwned);
		}
	}

	@Subscribe
	public void onRuneScapeProfileChanged(RuneScapeProfileChanged event)
	{
		clientThread.invokeLater(() ->
		{
			bankIds.clear();
			refreshOwned();
		});
	}

	@Subscribe
	public void onItemContainerChanged(ItemContainerChanged event)
	{
		if (event.getContainerId() == InventoryID.BANK)
		{
			bankIds.clear();
			bankIds.addAll(idsOf(event.getItemContainer()));
			configManager.setRSProfileConfiguration(RbisConfig.GROUP, BANK_KEY,
				bankIds.stream().map(String::valueOf).collect(Collectors.joining(",")));
			refreshOwned();
		}
	}

	private void refreshOwned()
	{
		if (client.getGameState() != GameState.LOGGED_IN)
		{
			return;
		}
		newLogin = false;
		loadSavedBank();
		int count = bankIds.size();
		List<Gear> owned = owned();
		SwingUtilities.invokeLater(() ->
		{
			panel.setOwned(owned);
			panel.setStatus(count > 0 ? "Bank loaded: " + count + " items." : "Open your bank once so RBIS knows what you own.");
		});
	}

	private void loadSavedBank()
	{
		if (!bankIds.isEmpty())
		{
			return;
		}
		String saved = configManager.getRSProfileConfiguration(BIS_FINDER_GROUP, BANK_KEY);
		if (saved == null || saved.isEmpty())
		{
			saved = configManager.getRSProfileConfiguration(RbisConfig.GROUP, BANK_KEY);
		}
		for (String s : saved == null || saved.isEmpty() ? new String[0] : saved.split(","))
		{
			try
			{
				bankIds.add(Integer.parseInt(s.trim()));
			}
			catch (NumberFormatException e)
			{
				log.debug("Skipped a saved bank item: {}", s);
			}
		}
	}

	/** Item ids in a container as their plain item, without placeholders. */
	private Set<Integer> idsOf(ItemContainer container)
	{
		Set<Integer> ids = new LinkedHashSet<>();
		for (Item item : container == null ? new Item[0] : container.getItems())
		{
			if (item.getId() > 0 && item.getQuantity() > 0)
			{
				ids.add(itemManager.canonicalize(item.getId()));
			}
		}
		return ids;
	}

	private Set<Integer> carriedIds()
	{
		Set<Integer> ids = idsOf(client.getItemContainer(InventoryID.WORN));
		ids.addAll(idsOf(client.getItemContainer(InventoryID.INV)));
		int quiver = client.getVarpValue(VarPlayerID.DIZANAS_QUIVER_TEMP_AMMO);
		if (quiver > 0)
		{
			ids.add(itemManager.canonicalize(quiver));
		}
		return ids;
	}

	private List<Gear> owned()
	{
		Set<Integer> ids = new LinkedHashSet<>(bankIds);
		ids.addAll(carriedIds());
		return gear(ids);
	}

	/** Everything the player can wear among these items, one entry per distinct set of stats. Client thread only. */
	private List<Gear> gear(Collection<Integer> ids)
	{
		Map<Integer, Gear> out = new LinkedHashMap<>();
		for (int id : ids)
		{
			Equip stats = stats(id);
			if (stats == null)
			{
				continue;
			}
			Gear g = new Gear(id, itemManager.getItemComposition(id).getName(), stats);
			if (g.slot >= 0 && canWear(id))
			{
				out.putIfAbsent(stats.id, g);
			}
		}
		return new ArrayList<>(out.values());
	}

	/** What to calculate an item with (charged, if it has charges), or null if it isn't gear for monsters. Client thread only. */
	private Equip stats(int id)
	{
		Equip e = data.item(id);
		if (e == null)
		{
			e = newItem(id);
		}
		return e == null || e.pvpOnly() ? null : data.charged(e);
	}

	private boolean canWear(int itemId)
	{
		ItemComposition comp = itemManager.getItemComposition(itemId);
		Skill[] skills = Skill.values();
		for (int[] pr : REQ_PARAMS)
		{
			int skill = comp.getIntValue(pr[0]);
			int level = comp.getIntValue(pr[1]);
			if (level > 1 && skill >= 0 && skill < skills.length && client.getRealSkillLevel(skills[skill]) < level)
			{
				return false;
			}
		}
		return true;
	}

	/** Stats for armour newer than the bundled data, from RuneLite (without special effects). Unknown weapons are skipped. */
	private Equip newItem(int id)
	{
		ItemStats stats = itemManager.getItemStats(id);
		if (stats == null || !stats.isEquipable() || stats.getEquipment() == null)
		{
			return null;
		}
		String name = itemManager.getItemComposition(id).getName();
		if (name == null || name.isEmpty() || name.equals("null"))
		{
			return null;
		}
		Equip known = data.byName(name);
		if (known != null)
		{
			return known;
		}
		ItemEquipmentStats s = stats.getEquipment();
		String slot = s.getSlot() >= 0 && s.getSlot() < SLOT_NAMES.length ? SLOT_NAMES[s.getSlot()] : null;
		if (slot == null || slot.equals("weapon") || slot.equals("ammo"))
		{
			return null;
		}
		Equip e = new Equip();
		e.id = id;
		e.n = name;
		e.s = slot;
		e.o = new int[]{s.getAstab(), s.getAslash(), s.getAcrush(), s.getAmagic(), s.getArange()};
		e.b = new int[]{s.getStr(), s.getRstr(), Math.round(s.getMdmg() * 10), s.getPrayer()};
		e.d = new int[]{s.getDstab(), s.getDslash(), s.getDcrush(), s.getDmagic(), s.getDrange()};
		e.h = s.isTwoHanded() ? 1 : 0;
		e.fromRuneLite = true;
		return e;
	}

	// ------------------------------------------------------------------ calculation

	/** Reads the player's state on the client thread, then works out the answer in the background. */
	private void run(RaidRequest q)
	{
		clientThread.invokeLater(() ->
		{
			if (client.getGameState() != GameState.LOGGED_IN)
			{
				fail(q, "Log in first.");
				return;
			}
			loadSavedBank();
			boolean bankKnown = !bankIds.isEmpty();
			List<Gear> owned = owned();
			List<Gear> carried = q.readGear ? gear(carriedIds()) : Collections.emptyList();
			List<String> assumed = new ArrayList<>();
			PlayerSetup player = player(q, assumed);
			Target.Raid scale = new Target.Raid();
			scale.partySize = q.party;
			scale.toaInvocation = q.invocation;
			scale.toaPathLevel = q.pathLevel;
			scale.coxChallengeMode = q.raid == RaidType.COX_CM;
			scale.partyMaxCombat = client.getLocalPlayer() == null ? 126 : client.getLocalPlayer().getCombatLevel();
			scale.partyMaxHp = client.getRealSkillLevel(Skill.HITPOINTS);
			Set<Integer> have = new HashSet<>(bankIds);
			have.addAll(carriedIds());
			q.options.pouch = RunePouch.among(have);
			List<Gear> runes = RunePouch.items(carriedIds());
			Spell.Book current = book(client.getVarbitValue(VarbitID.SPELLBOOK));
			if (q.raid == RaidType.TOA)
			{
				assumed.add(q.invocation + " invocation, path level " + q.pathLevel);
			}
			executor.execute(() -> work(q, owned, carried, runes, player, scale, current, bankKnown, String.join(", ", assumed)));
		});
	}

	private static Spell.Book book(int varbit)
	{
		return varbit == 0 ? Spell.Book.STANDARD : varbit == 1 ? Spell.Book.ANCIENT : varbit == 3 ? Spell.Book.ARCEUUS : null;
	}

	private void work(RaidRequest q, List<Gear> owned, List<Gear> carried, List<Gear> runes, PlayerSetup player, Target.Raid scale, Spell.Book current,
		boolean bankKnown, String assumes)
	{
		try
		{
			long start = System.currentTimeMillis();
			List<Fight> fights = new ArrayList<>();
			for (RaidRoom r : raids.rooms(q.raid, q.party, q.warden))
			{
				if (!q.skippedRooms.contains(r.heading))
				{
					for (RaidPart part : r.parts)
					{
						fights.add(new Fight(r, part, scale));
					}
				}
			}
			RaidPlan plan = new RaidPlanner(owned, player, fights, q.options, provided, pool).plan();
			// darts inside a blowpipe can't be seen: take the ones fixed in the overrides, else the best owned
			Gear darts = q.options.darts != null ? q.options.darts : RaidPlanner.bestDart(owned);
			RaidPlan now = q.readGear ? RaidPlanner.evaluate(carried, player, fights, current, darts, q.options, provided, pool) : null;
			log.debug("RBIS: {} took {} ms over {} items", q.raid, System.currentTimeMillis() - start, owned.size());
			if (q.readGear && now.kills.isEmpty())
			{
				fail(q, "You aren't wearing or carrying a weapon that can hurt anything here.");
				return;
			}
			if (plan == null)
			{
				fail(q, "No weapon you own can hurt anything here.");
				return;
			}
			String note = bankKnown ? "" : "Your bank isn't loaded: only worn and carried gear was used. Open your bank to include it.";
			List<Gear> along = new ArrayList<>(carried);
			along.addAll(runes);
			SwingUtilities.invokeLater(() -> panel.show(q, plan, now, along, darts, assumes, note));
		}
		catch (InterruptedException e)
		{
			Thread.currentThread().interrupt();
		}
		catch (Exception e)
		{
			log.warn("RBIS calculation failed", e);
			fail(q, "Something went wrong: " + e.getMessage());
		}
	}

	private void fail(RaidRequest q, String why)
	{
		SwingUtilities.invokeLater(() -> panel.failed(q, why));
	}

	/** Levels with the chosen potions and the best prayers this account has. Client thread only. */
	private PlayerSetup player(RaidRequest q, List<String> assumed)
	{
		PlayerSetup p = new PlayerSetup();
		int atk = client.getRealSkillLevel(Skill.ATTACK);
		int str = client.getRealSkillLevel(Skill.STRENGTH);
		int rng = client.getRealSkillLevel(Skill.RANGED);
		int mag = client.getRealSkillLevel(Skill.MAGIC);
		int def = client.getRealSkillLevel(Skill.DEFENCE);
		p.baseMagic = mag;
		p.mining = client.getRealSkillLevel(Skill.MINING);
		switch (q.boost.resolve(q.raid))
		{
			case OVERLOAD:
				boost(p, atk, str, rng, mag, def, 6);
				assumed.add("Overload (+)");
				break;
			case SALTS:
				boost(p, atk, str, rng, mag, def, 11);
				assumed.add("smelling salts");
				break;
			case POTIONS:
				p.attack = atk + 5 + atk * 15 / 100;
				p.strength = str + 5 + str * 15 / 100;
				p.defence = def + 5 + def * 15 / 100;
				p.ranged = rng + 4 + rng / 10;
				Set<Integer> have = new HashSet<>(bankIds);
				have.addAll(carriedIds());
				boolean saturated = have.contains(ItemID.SATURATED_HEART);
				boolean heart = saturated || have.contains(ItemID.IMBUED_HEART);
				p.magic = heart ? mag + (saturated ? 4 : 1) + mag / 10 : mag + 4;
				assumed.add("super combat, ranging potion, " + (saturated ? "saturated heart" : heart ? "imbued heart" : "magic potion"));
				break;
			default:
				p.attack = atk;
				p.strength = str;
				p.ranged = rng;
				p.magic = mag;
				p.defence = def;
				assumed.add("no potions");
		}
		prayers(p, assumed);
		return p;
	}

	private static void boost(PlayerSetup p, int atk, int str, int rng, int mag, int def, int flat)
	{
		p.attack = atk + flat + atk * 16 / 100;
		p.strength = str + flat + str * 16 / 100;
		p.ranged = rng + flat + rng * 16 / 100;
		p.magic = mag + flat + mag * 16 / 100;
		p.defence = def + flat + def * 16 / 100;
	}

	private boolean unlocked(int varbit)
	{
		return client.getVarbitValue(varbit) > 0;
	}

	private void prayers(PlayerSetup p, List<String> assumed)
	{
		int pray = client.getRealSkillLevel(Skill.PRAYER);
		int def = client.getRealSkillLevel(Skill.DEFENCE);
		boolean knightWaves = client.getVarbitValue(VarbitID.KR_KNIGHTWAVES_STATE) >= 8;
		if (pray >= 84 && def >= 70 && client.getRealSkillLevel(Skill.ATTACK) >= 75 && client.getRealSkillLevel(Skill.STRENGTH) >= 75
			&& unlocked(VarbitID.PRAYER_ZEAL_UNLOCKED))
		{
			melee(p, 125, 128, "Zeal", assumed);
		}
		else if (pray >= 70 && def >= 70 && knightWaves)
		{
			melee(p, 120, 123, "Piety", assumed);
		}
		else if (pray >= 60 && def >= 65 && knightWaves)
		{
			melee(p, 115, 118, "Chivalry", assumed);
		}
		else if (pray >= 34)
		{
			melee(p, 115, 115, "Ultimate Strength", assumed);
		}
		if (pray >= 74 && def >= 70 && unlocked(VarbitID.PRAYER_RIGOUR_UNLOCKED))
		{
			ranged(p, 120, 123, "Rigour", assumed);
		}
		else if (pray >= 62 && unlocked(VarbitID.PRAYER_DEADEYE_UNLOCKED))
		{
			ranged(p, 118, 118, "Deadeye", assumed);
		}
		else if (pray >= 44)
		{
			ranged(p, 115, 115, "Eagle Eye", assumed);
		}
		if (pray >= 77 && def >= 70 && unlocked(VarbitID.PRAYER_AUGURY_UNLOCKED))
		{
			magic(p, 125, 40, "Augury", assumed);
		}
		else if (pray >= 63 && unlocked(VarbitID.PRAYER_MYSTIC_VIGOUR_UNLOCKED))
		{
			magic(p, 118, 30, "Mystic Vigour", assumed);
		}
		else if (pray >= 45)
		{
			magic(p, 115, 20, "Mystic Might", assumed);
		}
	}

	private static void melee(PlayerSetup p, int accuracy, int strength, String name, List<String> assumed)
	{
		p.meleeAccuracyPct = accuracy;
		p.meleeStrengthPct = strength;
		assumed.add(name);
	}

	private static void ranged(PlayerSetup p, int accuracy, int strength, String name, List<String> assumed)
	{
		p.rangedAccuracyPct = accuracy;
		p.rangedStrengthPct = strength;
		assumed.add(name);
	}

	private static void magic(PlayerSetup p, int accuracy, int damage, String name, List<String> assumed)
	{
		p.magicAccuracyPct = accuracy;
		p.magicDamagePrayer = damage;
		assumed.add(name);
	}

	// ------------------------------------------------------------------ bank tab

	private void showInBank(List<Gear> items)
	{
		clientThread.invokeLater(() ->
		{
			Set<Integer> ids = new HashSet<>();
			for (Gear g : items)
			{
				ids.add(g.displayId);
				ids.add(itemManager.canonicalize(g.displayId));
			}
			bankTagItems = ids;
			openTagWhenBankOpens = !bankOpen;
			String status = !bankOpen ? "Open your bank: the plan's items will be shown there."
				: bankTagStatus();
			SwingUtilities.invokeLater(() -> panel.setStatus(status));
		});
	}

	@Subscribe
	public void onWidgetLoaded(WidgetLoaded event)
	{
		if (event.getGroupId() == InterfaceID.BANKMAIN)
		{
			bankOpen = true;
			if (openTagWhenBankOpens)
			{
				openTagWhenBankOpens = false;
				clientThread.invokeLater(() ->
				{
					String status = bankTagStatus();
					SwingUtilities.invokeLater(() -> panel.setStatus(status));
				});
			}
		}
	}

	@Subscribe
	public void onWidgetClosed(WidgetClosed event)
	{
		if (event.getGroupId() == InterfaceID.BANKMAIN)
		{
			bankOpen = false;
		}
	}

	/** Filters the open bank to the plan's items, and says how that went. */
	private String bankTagStatus()
	{
		return openBankTag() ? "Showing the plan in your bank." : "Turn on RuneLite's Bank Tags plugin to use Show in bank.";
	}

	/** Opens the RBIS bank tab (client thread); false if RuneLite's Bank Tags plugin is turned off. */
	private boolean openBankTag()
	{
		// opening a tag "works" even while Bank Tags is off, but then nothing filters the bank
		boolean bankTagsOn = pluginManager.getPlugins().stream()
			.anyMatch(pl -> pl instanceof BankTagsPlugin && pluginManager.isPluginActive(pl));
		if (bankTagsOn)
		{
			bankTagsService.openBankTag(BANK_TAG, BankTagsService.OPTION_NO_LAYOUT);
		}
		return bankTagsOn;
	}

	/** The sidebar icon: "RBIS" on a purple tile. */
	private static BufferedImage icon()
	{
		String[] rows = {
			"110.110.1.011",
			"101.101.1.100",
			"101.101.1.100",
			"110.110.1.010",
			"110.101.1.001",
			"101.101.1.001",
			"101.110.1.110",
		};
		BufferedImage img = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
		int fill = new Color(0x7a, 0x4f, 0xb5).getRGB();
		int edge = new Color(0x3d, 0x24, 0x63).getRGB();
		for (int y = 0; y < 16; y++)
		{
			for (int x = 0; x < 16; x++)
			{
				boolean corner = (x == 0 || x == 15) && (y == 0 || y == 15);
				if (!corner)
				{
					img.setRGB(x, y, x == 0 || x == 15 || y == 0 || y == 15 ? edge : fill);
				}
			}
		}
		for (int y = 0; y < rows.length; y++)
		{
			for (int x = 0; x < rows[y].length(); x++)
			{
				if (rows[y].charAt(x) == '1')
				{
					img.setRGB(2 + x, 4 + y, Color.WHITE.getRGB());
				}
			}
		}
		return img;
	}
}
