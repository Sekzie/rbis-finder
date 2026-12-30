package com.rbis.ui;

import com.bisfinder.calc.Gear;
import com.bisfinder.calc.Spell;
import com.rbis.RaidRequest;
import com.rbis.RbisConfig;
import com.rbis.calc.P2Warden;
import com.rbis.calc.RaidPlan;
import com.rbis.calc.RaidPlanner;
import com.rbis.calc.RaidType;
import com.rbis.calc.Raids;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.GridLayout;
import java.io.IOException;
import java.io.StringReader;
import java.io.StringWriter;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import javax.swing.BorderFactory;
import javax.swing.ButtonGroup;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JSpinner;
import javax.swing.JToggleButton;
import javax.swing.SpinnerNumberModel;
import net.runelite.client.game.ItemManager;
import net.runelite.client.game.SpriteManager;
import net.runelite.client.ui.ColorScheme;
import net.runelite.client.ui.FontManager;
import net.runelite.client.ui.PluginPanel;

/** The side panel: raid, switch limits, overrides, the two buttons, and the answer below. */
public class RbisPanel extends PluginPanel
{
	private final JComboBox<RaidType> raid = new JComboBox<>(RaidType.values());
	private final JSpinner party = new JSpinner(new SpinnerNumberModel(1, 1, 100, 1));
	private final JSpinner invocation = new JSpinner(new SpinnerNumberModel(300, 0, 600, 5));
	private final JSpinner pathLevel = new JSpinner(new SpinnerNumberModel(0, 0, 6, 1));
	private final JComboBox<P2Warden> warden = new JComboBox<>(P2Warden.values());
	private final JPanel toaRows = Ui.column();
	private final JComboBox<String> swaps = new JComboBox<>();
	private final JSpinner extras = new JSpinner(new SpinnerNumberModel(3, 0, 10, 1));
	private final JSpinner specs = new JSpinner(new SpinnerNumberModel(2, 0, 4, 1));
	private final JCheckBox adrenaline = new JCheckBox("", true);
	private final JSpinner saving = new JSpinner(new SpinnerNumberModel(3, 0, 60, 1));
	private final JComboBox<RaidRequest.Boost> boost = new JComboBox<>(RaidRequest.Boost.values());
	private final JComboBox<String> book = new JComboBox<>(new String[]{"Best", "Standard", "Ancient", "Arceuus"});
	private final OverridesPanel overrides = new OverridesPanel();
	private final Section overrideSection = new Section("Overrides", overrides, false);
	private final OutlinesPanel outlines = new OutlinesPanel();
	private final Section outlineSection = new Section("Outlines", outlines, false);
	private final JButton find = new JButton("Find Raid Setup");
	private final JButton read = new JButton("Read My Gear");
	private final JLabel status = Ui.text("Open your bank once so RBIS knows what you own.");
	private final JPanel summary = new JPanel(new BorderLayout());
	private final JToggleButton monstersTab = new JToggleButton("Monsters", true);
	private final JToggleButton bringTab = new JToggleButton("What to bring");
	private final MonsterList monsters;
	/** The second tab: what to pack, or what's missing after reading your gear. */
	private final JPanel bring = new JPanel(new BorderLayout());

	private final Raids raids;
	private final PlanView view;
	private final Consumer<RaidRequest> onRun;
	private final Consumer<List<Gear>> onShowInBank;
	/** Rooms unticked, by raid ({@link com.rbis.calc.RaidRoom#heading}). */
	private final Map<RaidType, Set<String>> skipped = new EnumMap<>(RaidType.class);
	private Consumer<String> save = s -> { };
	private BiConsumer<RaidPlan, RaidPlan.Kill> onShow = (p, k) -> { };
	private boolean loading;
	/** The request being worked out, or null. An answer to anything else is out of date and dropped. */
	private RaidRequest pending;
	/** The request and answer on show (the best plan, or the gear read), or null. */
	private RaidRequest shownRequest;
	private RaidPlan shown;
	/** The monster or room that is open, or null. */
	private String open;

	public RbisPanel(Raids raids, ItemManager itemManager, SpriteManager spriteManager, String version, Consumer<RaidRequest> onRun,
		Consumer<List<Gear>> onShowInBank)
	{
		this.raids = raids;
		this.view = new PlanView(itemManager, spriteManager, outlines::specColor);
		this.onRun = onRun;
		this.onShowInBank = onShowInBank;
		for (RaidType t : RaidType.values())
		{
			skipped.put(t, new HashSet<>());
		}

		setLayout(new BorderLayout(0, 8));
		setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));
		JPanel top = Ui.column();

		Ui.add(top, Ui.row("Raid", raid, null));
		Ui.add(top, Ui.row("Team size", party, "Boss health scales with this. Your team is assumed to hit as hard as you do."));
		Ui.add(toaRows, Ui.row("Invocation", invocation, "Raid level"));
		Ui.add(toaRows, Ui.row("Path level", pathLevel, "How many paths were done before each boss (0 to 6)"));
		Ui.add(toaRows, Ui.row("P2 Warden", warden, "The Warden you power up for phase 2. Elidinis needs magic and ranged in turn, Tumeken only ranged."));
		Ui.add(toaRows, Ui.row("Liquid adrenaline", adrenaline, "Two doses for the Wardens, so special attacks cost half until phase 3. It's in the Power supplies."));
		top.add(toaRows);
		toaRows.setAlignmentX(LEFT_ALIGNMENT);
		swaps.addItem("1-way (weapon only)");
		for (int i = 2; i <= 8; i++)
		{
			swaps.addItem(i + "-way");
		}
		swaps.addItem("Full (no limit)");
		swaps.setSelectedIndex(3);
		Ui.add(top, Ui.row("Max switches", swaps, "The most items to click when changing from one style to another. Fewer are used when that's just as good."));
		Ui.add(top, Ui.row("Max extra items", extras,
			"The most items for single rooms on top of that, like a salve amulet or a second weapon. A pickaxe for the Guardians doesn't count."));
		Ui.add(top, Ui.row("Max spec weapons", specs, "The most weapons to bring only for their special attack, to lower Defence or for damage. 0 leaves special attacks out completely."));
		Ui.add(top, Ui.row("Worth a slot (sec)", saving, "Every item you carry, switches included, has to save at least this many seconds over the raid. Higher means fewer items but slower kills."));
		Ui.add(top, Ui.row("Potions", boost, "Auto: overloads in Chambers, smelling salts in Tombs, your own potions in Theatre"));
		Ui.add(top, Ui.row("Spellbook", book, "Spells to choose from. Powered staves work on any."));
		top.add(overrideSection);
		overrideSection.setAlignmentX(LEFT_ALIGNMENT);
		top.add(outlineSection);
		outlineSection.setAlignmentX(LEFT_ALIGNMENT);
		outlines.setOnRefresh(on -> outlineSection.setNote(on ? "on" : "off"));

		find.setFont(FontManager.getRunescapeBoldFont());
		find.setBackground(ColorScheme.BRAND_ORANGE);
		find.setForeground(Color.BLACK);
		find.setToolTipText("The fastest set of gear for the whole raid from what you own");
		find.addActionListener(e -> run(false));
		read.setFont(FontManager.getRunescapeBoldFont());
		read.setToolTipText("How long the raid's kills take with what you're wearing and carrying right now");
		read.addActionListener(e -> run(true));
		JPanel buttons = new JPanel(new GridLayout(2, 1, 0, 4));
		buttons.setBorder(BorderFactory.createEmptyBorder(4, 0, 4, 0));
		buttons.add(find);
		buttons.add(read);
		Ui.add(top, buttons);
		top.add(status);
		status.setAlignmentX(LEFT_ALIGNMENT);

		top.add(summary);
		summary.setAlignmentX(LEFT_ALIGNMENT);
		monsters = new MonsterList(this::tick, this::pick, k -> view.fight(shownRequest, shown, k));
		JPanel tabs = new JPanel(new GridLayout(1, 2, 4, 0));
		tabs.setBorder(BorderFactory.createEmptyBorder(6, 0, 4, 0));
		ButtonGroup group = new ButtonGroup();
		for (JToggleButton t : new JToggleButton[]{monstersTab, bringTab})
		{
			t.setFont(Ui.small());
			t.addActionListener(e -> showTab());
			group.add(t);
			tabs.add(t);
		}
		Ui.add(top, tabs);
		JPanel body = Ui.column();
		monsters.setAlignmentX(LEFT_ALIGNMENT);
		bring.setAlignmentX(LEFT_ALIGNMENT);
		body.add(monsters);
		body.add(bring);

		JLabel footer = new JLabel("RBIS " + version);
		footer.setFont(Ui.small());
		footer.setForeground(ColorScheme.MEDIUM_GRAY_COLOR);
		add(top, BorderLayout.NORTH);
		add(body, BorderLayout.CENTER);
		add(footer, BorderLayout.SOUTH);

		raid.addActionListener(e -> raidChanged());
		party.addChangeListener(e -> changed());
		invocation.addChangeListener(e -> changed());
		pathLevel.addChangeListener(e -> changed());
		warden.addActionListener(e -> changed());
		swaps.addActionListener(e -> changed());
		extras.addChangeListener(e -> changed());
		saving.addChangeListener(e -> changed());
		specs.addChangeListener(e -> changed());
		adrenaline.addActionListener(e -> changed());
		boost.addActionListener(e -> changed());
		book.addActionListener(e -> changed());
		overrides.setOnChange(this::changed);
		raidChanged();
		showTab();
	}

	/** Connects the outline choices to the plugin's settings. {@code save} stores one setting by its key. */
	public void initOutlines(RbisConfig config, BiConsumer<String, Object> save, OutlinesPanel.Picker picker)
	{
		outlines.init(config, save, picker);
	}

	/** The outline settings were changed somewhere else. */
	public void refreshOutlines()
	{
		outlines.refresh();
		repaint(); // the spec weapon's tile has the outline's colour
	}

	/** Fills the panel in as it was left, and saves every later change. */
	public void initState(String saved, Consumer<String> save)
	{
		loading = true;
		Properties p = new Properties();
		try
		{
			p.load(new StringReader(saved));
			raid.setSelectedItem(RaidType.valueOf(p.getProperty("raid", "COX")));
			raidChanged();
			party.setValue(number(p, "party", 1));
			invocation.setValue(number(p, "invocation", 300));
			pathLevel.setValue(number(p, "path", 0));
			warden.setSelectedItem(P2Warden.valueOf(p.getProperty("warden", "ELIDINIS")));
			swaps.setSelectedIndex(number(p, "swaps", 3));
			extras.setValue(number(p, "extras", 3));
			saving.setValue(number(p, "saving", 3));
			specs.setValue(number(p, "specs", 2));
			adrenaline.setSelected(Boolean.parseBoolean(p.getProperty("adrenaline", "true")));
			boost.setSelectedItem(RaidRequest.Boost.valueOf(p.getProperty("boost", "AUTO")));
			book.setSelectedIndex(number(p, "book", 0));
			for (RaidType t : RaidType.values())
			{
				String s = p.getProperty("skip." + t, "");
				skipped.get(t).clear();
				if (!s.isEmpty())
				{
					skipped.get(t).addAll(Arrays.asList(s.split("\\|")));
				}
			}
			overrides.load(p.getProperty("overrides", ""));
		}
		catch (IOException | IllegalArgumentException e)
		{
			// a saved state from another version: whatever couldn't be read keeps its default
			status.setToolTipText("Some saved choices couldn't be restored");
		}
		loading = false;
		raidChanged();
		this.save = save;
	}

	private static int number(Properties p, String key, int fallback)
	{
		return Integer.parseInt(p.getProperty(key, String.valueOf(fallback)));
	}

	private void changed()
	{
		if (loading)
		{
			return;
		}
		clearAnswer();
		Properties p = new Properties();
		p.setProperty("raid", type().name());
		p.setProperty("party", party.getValue().toString());
		p.setProperty("invocation", invocation.getValue().toString());
		p.setProperty("path", pathLevel.getValue().toString());
		p.setProperty("warden", ((P2Warden) warden.getSelectedItem()).name());
		p.setProperty("swaps", String.valueOf(swaps.getSelectedIndex()));
		p.setProperty("extras", extras.getValue().toString());
		p.setProperty("saving", saving.getValue().toString());
		p.setProperty("specs", specs.getValue().toString());
		p.setProperty("adrenaline", String.valueOf(adrenaline.isSelected()));
		p.setProperty("boost", ((RaidRequest.Boost) boost.getSelectedItem()).name());
		p.setProperty("book", String.valueOf(book.getSelectedIndex()));
		skipped.forEach((t, s) -> p.setProperty("skip." + t, String.join("|", s)));
		p.setProperty("overrides", overrides.save());
		StringWriter w = new StringWriter();
		try
		{
			p.store(w, null);
		}
		catch (IOException e)
		{
			return;
		}
		save.accept(w.toString());
	}

	private RaidType type()
	{
		return (RaidType) raid.getSelectedItem();
	}

	/** Shows this raid's rooms, team limits and settings. */
	private void raidChanged()
	{
		RaidType t = type();
		boolean was = loading;
		loading = true;
		int size = Math.max(t.minParty, Math.min(t.maxParty, (int) party.getValue()));
		party.setModel(new SpinnerNumberModel(size, t.minParty, t.maxParty, 1));
		loading = was;
		toaRows.setVisible(t == RaidType.TOA);
		clearAnswer();
		changed();
	}

	/** Anything on show was for other settings: take it down, and ignore an answer still on its way. */
	private void clearAnswer()
	{
		if (pending != null)
		{
			pending = null;
			setBusy(false);
			setStatus("Settings changed.");
		}
		shown = null;
		shownRequest = null;
		open = null;
		int n = overrides.count();
		overrideSection.setNote(n == 0 ? "" : n + " fixed");
		summary.removeAll();
		bring.removeAll();
		bring.add(Ui.text("Press Find Raid Setup to see what to pack."), BorderLayout.NORTH);
		bringTab.setText("What to bring");
		refreshMonsters();
	}

	/** Told the plan on show and the fight that's open (either can be null) whenever they change. */
	public void setOnShow(BiConsumer<RaidPlan, RaidPlan.Kill> onShow)
	{
		this.onShow = onShow;
	}

	private void refreshMonsters()
	{
		RaidType t = type();
		monsters.show(raids.rooms(t, (int) party.getValue(), (P2Warden) warden.getSelectedItem()), skipped.get(t), t.orderNote, shown, open, "Working it out...");
		onShow.accept(shown, MonsterList.fight(shown, open));
		revalidate();
		repaint();
	}

	private void showTab()
	{
		monsters.setVisible(monstersTab.isSelected());
		bring.setVisible(bringTab.isSelected());
		revalidate();
		repaint();
	}

	private void tick(String room, boolean on)
	{
		if (on)
		{
			skipped.get(type()).remove(room);
		}
		else
		{
			skipped.get(type()).add(room);
		}
		changed();
	}

	/** Opens a monster's setup (or closes it when it was open), working out the raid first if that's still to do. */
	private void pick(String key)
	{
		open = key.equals(open) ? null : key;
		refreshMonsters();
		if (open != null && shown == null && pending == null)
		{
			run(false);
		}
	}

	private void run(boolean readGear)
	{
		RaidRequest q = new RaidRequest();
		q.raid = type();
		q.party = (int) party.getValue();
		q.invocation = (int) invocation.getValue();
		q.pathLevel = (int) pathLevel.getValue();
		q.warden = (P2Warden) warden.getSelectedItem();
		q.skippedRooms.addAll(skipped.get(q.raid));
		q.boost = (RaidRequest.Boost) boost.getSelectedItem();
		int s = swaps.getSelectedIndex();
		q.options.maxSwitch = s == swaps.getItemCount() - 1 ? RaidPlanner.Options.FULL : s + 1;
		q.options.maxExtras = (int) extras.getValue();
		q.options.minSaving = (int) saving.getValue();
		q.options.maxSpecs = (int) specs.getValue();
		q.options.adrenaline = adrenaline.isSelected();
		q.options.book = book.getSelectedIndex() == 0 ? null : Spell.Book.valueOf(((String) book.getSelectedItem()).toUpperCase());
		overrides.apply(q.options);
		q.readGear = readGear;
		if (raids.rooms(q.raid, q.party, q.warden).stream().allMatch(r -> q.skippedRooms.contains(r.heading)))
		{
			setStatus("Tick at least one room.");
			return;
		}
		pending = q;
		setBusy(true);
		setStatus(readGear ? "Reading your gear..." : "Working it out...");
		onRun.accept(q);
	}

	private void setBusy(boolean busy)
	{
		find.setEnabled(!busy);
		read.setEnabled(!busy);
	}

	/** The line under the buttons; it takes no room when there's nothing to say. */
	public void setStatus(String text)
	{
		status.setVisible(!text.isEmpty());
		status.setText("<html><div style='width:150px'>" + Ui.escape(text) + "</div></html>");
	}

	public void setOwned(List<Gear> owned)
	{
		overrides.setOwned(owned);
	}

	/** Ends a run that has no result to show. */
	public void failed(RaidRequest q, String why)
	{
		if (q != pending)
		{
			return;
		}
		pending = null;
		open = null;
		setBusy(false);
		setStatus(why);
		refreshMonsters();
	}

	/** Shows a finished run: the plan, or with {@code now} the carried gear compared to it. */
	public void show(RaidRequest q, RaidPlan plan, RaidPlan now, List<Gear> carried, Gear darts, String assumes, String note)
	{
		if (q != pending)
		{
			return;
		}
		pending = null;
		setBusy(false);
		setStatus(note);
		shownRequest = q;
		shown = now != null ? now : plan;
		summary.removeAll();
		bring.removeAll();
		summary.add(now != null ? view.carriedSummary(q, now, plan) : view.summary(q, plan), BorderLayout.NORTH);
		bring.add(now != null ? view.missing(q, now, plan, carried, darts, assumes) : view.bring(q, plan, assumes, onShowInBank),
			BorderLayout.NORTH);
		bringTab.setText(now != null ? "Missing" : "What to bring");
		refreshMonsters();
	}
}
