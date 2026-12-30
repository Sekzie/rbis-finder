package com.rbis.ui;

import com.rbis.calc.RaidPart;
import com.rbis.calc.RaidPlan;
import com.rbis.calc.RaidRoom;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Rectangle;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.List;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.stream.Collectors;
import javax.swing.BorderFactory;
import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import net.runelite.client.ui.ColorScheme;

/**
 * Every monster of the raid in the order you meet them. A room's tick decides whether it counts; clicking a monster opens
 * its setup below all of its room's monsters, so their names stay where they are while you go through them.
 */
class MonsterList extends JPanel
{
	private final BiConsumer<String, Boolean> onTick;
	private final Consumer<String> onPick;
	/** Draws the setup for a fight. */
	private final Function<RaidPlan.Kill, JComponent> setup;

	/** The room last scrolled to. Within it nothing scrolls, so the names don't move away from the mouse. */
	private String scrolledTo;

	MonsterList(BiConsumer<String, Boolean> onTick, Consumer<String> onPick, Function<RaidPlan.Kill, JComponent> setup)
	{
		this.onTick = onTick;
		this.onPick = onPick;
		this.setup = setup;
		setLayout(new javax.swing.BoxLayout(this, javax.swing.BoxLayout.Y_AXIS));
	}

	static String key(RaidRoom room, RaidPart part)
	{
		return room.name + "/" + part.name;
	}

	/**
	 * Redraws the list.
	 *
	 * @param plan the times and setups to show, or null before anything is worked out
	 * @param open the monster (see {@link #key}) or room name that is open, or null
	 * @param wait what to say below the open monster while there is no plan yet
	 */
	void show(List<RaidRoom> rooms, Set<String> skipped, String orderNote, RaidPlan plan, String open, String wait)
	{
		removeAll();
		Ui.add(this, Ui.text("Click a monster for its setup, or a room to outline all its gear. Untick a room to leave it out."
			+ (orderNote.isEmpty() ? "" : " " + Ui.escape(orderNote))));
		JComponent opened = null;
		String openRoom = null;
		for (int from = 0, to; from < rooms.size(); from = to)
		{
			// what can't be done apart (Akkha and his shadows, a path and its boss) shares a heading and a tick
			String heading = rooms.get(from).heading;
			to = from + 1;
			while (to < rooms.size() && rooms.get(to).heading.equals(heading))
			{
				to++;
			}
			List<RaidRoom> here = rooms.subList(from, to);
			boolean on = !skipped.contains(heading);
			boolean single = here.size() == 1 && here.get(0).parts.size() == 1;
			JComponent below = null;
			double sum = 0;
			for (RaidRoom room : here)
			{
				for (RaidPart part : room.parts)
				{
					RaidPlan.Kill k = plan == null ? null : plan.kill(room.name, part.name);
					sum += k == null ? 0 : k.seconds;
				}
			}
			JPanel head = new JPanel(new BorderLayout(4, 0));
			JCheckBox tick = new JCheckBox();
			tick.setSelected(on);
			tick.setToolTipText("Count this room");
			tick.addActionListener(e -> onTick.accept(heading, tick.isSelected()));
			head.add(tick, BorderLayout.WEST);
			head.setBorder(BorderFactory.createEmptyBorder(3, 0, 0, 0));
			if (!single)
			{
				boolean isOpen = on && heading.equals(open);
				JPanel title = line((isOpen ? "▾ " : "▸ ") + heading, sum > 0 ? Ui.time(sum) : "",
					on ? ColorScheme.BRAND_ORANGE : ColorScheme.MEDIUM_GRAY_COLOR,
					note(here.stream().map(r -> r.note).collect(Collectors.joining(" "))));
				if (on)
				{
					clickable(title, heading);
				}
				head.add(title, BorderLayout.CENTER);
				Ui.add(this, head);
				if (isOpen)
				{
					below = Ui.text(plan == null ? Ui.escape(wait) : switchKey(plan, first(plan, heading)));
					below.setBorder(BorderFactory.createEmptyBorder(2, 4, 4, 0));
				}
			}
			for (RaidRoom room : here)
			{
				for (RaidPart part : room.parts)
				{
					String key = key(room, part);
					RaidPlan.Kill k = plan == null ? null : plan.kill(room.name, part.name);
					boolean isOpen = on && key.equals(open);
					JPanel row = row(room, part, k, on, plan != null, isOpen);
					if (on)
					{
						clickable(row, key);
					}
					if (single)
					{
						head.add(row, BorderLayout.CENTER);
						Ui.add(this, head);
					}
					else
					{
						row.setBorder(BorderFactory.createEmptyBorder(1, 22, 1, 0));
						Ui.add(this, row);
					}
					if (isOpen)
					{
						below = k != null ? setup.apply(k)
							: Ui.text(plan == null ? Ui.escape(wait) : "Nothing here can hurt it.");
						below.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(0, 2, 0, 0, ColorScheme.BRAND_ORANGE),
							BorderFactory.createEmptyBorder(4, 3, 6, 0)));
					}
				}
			}
			if (below != null)
			{
				Ui.add(this, below);
				opened = below;
				openRoom = heading;
			}
		}
		revalidate();
		repaint();
		boolean moved = openRoom != null && !openRoom.equals(scrolledTo);
		// while it's still being worked out there is little to see yet: scroll again once the setup is there
		scrolledTo = plan == null ? null : openRoom;
		if (moved)
		{
			JComponent c = opened;
			SwingUtilities.invokeLater(() -> c.scrollRectToVisible(new Rectangle(0, -20, c.getWidth(), c.getHeight() + 20)));
		}
	}

	/** The first fight of a room, or null when nothing in it can be hurt. */
	private static RaidPlan.Kill first(RaidPlan plan, String heading)
	{
		return plan.kills.stream().filter(k -> k.fight.room.heading.equals(heading)).findFirst().orElse(null);
	}

	/** The fight an open entry stands for: the monster itself, or any fight of an open room (they share their switches). */
	static RaidPlan.Kill fight(RaidPlan plan, String open)
	{
		return plan == null || open == null ? null : plan.kills.stream()
			.filter(k -> key(k.fight.room, k.fight.part).equals(open)).findFirst().orElseGet(() -> first(plan, open));
	}

	/** What the outlines in the inventory mean for a room. */
	private static String switchKey(RaidPlan plan, RaidPlan.Kill k)
	{
		if (k == null)
		{
			return "Nothing here can hurt it.";
		}
		String spec = plan.specWeapons(k).isEmpty() ? "" : " <font color='#ffffff'>White: use its special attack.</font>";
		if (plan.switches(k).values().stream().distinct().count() == 1)
		{
			return "Outlined on your items: everything to wear here. One style does the whole room." + spec;
		}
		return "Outlined on your items: <font color='#ff4040'>melee</font>, <font color='#00ff00'>ranged</font>, "
			+ "<font color='#6080ff'>magic</font>. Two colours: worn for both. No outline: stays on." + spec;
	}

	private static String note(String text)
	{
		return "<html><div style='width:220px'>" + Ui.escape(text) + "</div></html>";
	}

	/** One monster: arrow, name (in its style's colour once known), how many, and the time. */
	private static JPanel row(RaidRoom room, RaidPart part, RaidPlan.Kill k, boolean on, boolean planned, boolean open)
	{
		String many = Ui.count(room, part);
		String time = k != null ? Ui.time(k.seconds) : on && planned ? "can't hurt" : "";
		Color c = !on ? ColorScheme.MEDIUM_GRAY_COLOR : k != null ? Ui.color(k.group) : planned ? Ui.WARN : ColorScheme.LIGHT_GRAY_COLOR;
		return line((open ? "▾ " : "▸ ") + part.name + many, time, c, note(room.note));
	}

	private static JPanel line(String left, String right, Color c, String tooltip)
	{
		JPanel row = new JPanel(new BorderLayout(4, 0));
		JLabel a = new JLabel(left);
		a.setFont(Ui.small());
		a.setForeground(c);
		a.setToolTipText(tooltip);
		JLabel b = new JLabel(right);
		b.setFont(Ui.small());
		b.setForeground(Color.WHITE);
		row.add(a, BorderLayout.CENTER);
		row.add(b, BorderLayout.EAST);
		return row;
	}

	private void clickable(JPanel row, String key)
	{
		Color normal = row.getBackground();
		MouseAdapter mouse = new MouseAdapter()
		{
			@Override
			public void mousePressed(MouseEvent e)
			{
				onPick.accept(key);
			}

			@Override
			public void mouseEntered(MouseEvent e)
			{
				row.setBackground(ColorScheme.DARK_GRAY_HOVER_COLOR);
			}

			@Override
			public void mouseExited(MouseEvent e)
			{
				row.setBackground(normal);
			}
		};
		row.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
		row.addMouseListener(mouse);
		// a label with a tooltip takes the mouse for itself, so it has to listen too
		for (java.awt.Component c : row.getComponents())
		{
			c.addMouseListener(mouse);
		}
	}
}
