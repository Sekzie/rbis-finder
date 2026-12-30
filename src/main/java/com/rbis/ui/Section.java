package com.rbis.ui;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import javax.swing.BorderFactory;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.JToggleButton;

/** A section with a header button that opens and closes it, in the same look as BIS Finder's. */
class Section extends JPanel
{
	private static final Color OPEN = new Color(38, 115, 52);

	private final Header header = new Header();
	private final JComponent content;
	private final String title;
	private String note = "";

	Section(String title, JComponent content, boolean open)
	{
		this.title = title;
		this.content = content;
		setLayout(new BorderLayout(0, 4));
		setBorder(BorderFactory.createEmptyBorder(0, 0, 4, 0));
		header.setFont(Ui.small());
		header.setSelected(open);
		header.addActionListener(e -> refresh());
		content.setBorder(BorderFactory.createEmptyBorder(0, 2, 2, 2));
		add(header, BorderLayout.NORTH);
		add(content, BorderLayout.CENTER);
		refresh();
	}

	/** Short summary shown after the title. */
	void setNote(String note)
	{
		this.note = note;
		refresh();
	}

	private void refresh()
	{
		header.setText(title + (note.isEmpty() ? "" : ": " + note) + "  " + (header.isSelected() ? "▾" : "▸"));
		content.setVisible(header.isSelected());
		revalidate();
		repaint();
	}

	/** RuneLite's look ignores background colours on toggle buttons, so an open section's bar is painted here. */
	private static final class Header extends JToggleButton
	{
		@Override
		protected void paintComponent(Graphics g)
		{
			if (!isSelected())
			{
				super.paintComponent(g);
				return;
			}
			Graphics2D g2 = (Graphics2D) g.create();
			g2.setColor(getModel().isRollover() ? OPEN.brighter() : OPEN);
			g2.fillRect(0, 0, getWidth(), getHeight());
			g2.setFont(getFont());
			g2.setColor(Color.WHITE);
			FontMetrics fm = g2.getFontMetrics();
			g2.drawString(getText(), Math.max(2, (getWidth() - fm.stringWidth(getText())) / 2),
				(getHeight() - fm.getHeight()) / 2 + fm.getAscent());
			g2.dispose();
		}
	}
}
