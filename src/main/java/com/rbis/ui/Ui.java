package com.rbis.ui;

import com.bisfinder.calc.Optimizer.Group;
import com.rbis.calc.RaidPart;
import com.rbis.calc.RaidRoom;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Font;
import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import net.runelite.client.ui.FontManager;

/** Small helpers shared by the RBIS panels. */
final class Ui
{
	/** Swing's HTML counts a "px" as about 1.3 screen pixels: this wraps text at the side panel's width. */
	private static final int WRAP = 150;

	static final Color WARN = new Color(0xe8, 0xb0, 0x4a);

	private Ui()
	{
	}

	/** The colour of a combat style. */
	static Color color(Group g)
	{
		return g == Group.MELEE ? new Color(0xe0, 0x6c, 0x5b) : g == Group.RANGED ? new Color(0x7f, 0xc2, 0x6b) : new Color(0x6f, 0xa8, 0xe8);
	}

	/** " x3" when there are several of a monster, else nothing. */
	static String count(RaidRoom room, RaidPart part)
	{
		return part.several() && !part.downs && !room.timeShared ? " x" + (int) part.count : "";
	}

	static Font small()
	{
		return FontManager.getRunescapeSmallFont();
	}

	static String escape(String s)
	{
		return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
	}

	/** Text (may contain simple HTML) that wraps within the panel. */
	static JLabel text(String html)
	{
		return text(html, WRAP);
	}

	static JLabel text(String html, int width)
	{
		JLabel l = new JLabel("<html><div style='width:" + width + "px'>" + html + "</div></html>");
		l.setFont(small());
		return l;
	}

	/** A label on the left and a control filling the rest. */
	static JPanel row(String label, JComponent control, String tooltip)
	{
		JPanel row = new JPanel(new BorderLayout(6, 0));
		JLabel l = new JLabel(label);
		l.setFont(small());
		l.setToolTipText(tooltip);
		control.setFont(small());
		control.setToolTipText(tooltip);
		row.add(l, BorderLayout.WEST);
		row.add(control, BorderLayout.CENTER);
		row.setBorder(BorderFactory.createEmptyBorder(1, 0, 1, 0));
		return row;
	}

	static JPanel column()
	{
		JPanel p = new JPanel();
		p.setLayout(new BoxLayout(p, BoxLayout.Y_AXIS));
		return p;
	}

	/** Adds a row that stretches across but stays at its natural height. */
	static void add(JPanel column, JComponent c)
	{
		c.setAlignmentX(Component.LEFT_ALIGNMENT);
		c.setMaximumSize(new Dimension(Integer.MAX_VALUE, c.getPreferredSize().height));
		column.add(c);
	}

	/** Minutes and seconds, "4:07". */
	static String time(double seconds)
	{
		long s = Math.round(seconds);
		return s / 60 + ":" + String.format("%02d", s % 60);
	}
}
