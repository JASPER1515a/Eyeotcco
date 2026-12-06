package jp.fourthline.mabiicco.ui;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Insets;
import java.awt.Toolkit;
import java.awt.event.ContainerAdapter;
import java.awt.event.ContainerEvent;
import java.util.function.Supplier;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.event.MenuEvent;
import javax.swing.event.MenuListener;
import javax.swing.plaf.UIResource;

import jp.fourthline.mabiicco.tie.EyeotccoIcon;

/** A user preference for the menu headings and the main toolbar, in Swing logical pixels. */
public enum TopUiScale implements SettingButtonGroupItem {
	P75(75), P100(100), P125(125), P150(150);

	private final int percent;
	TopUiScale(int percent) { this.percent = percent; }

	@Override public String getButtonName() { return percent + "%"; }
	int px(int value) { return Math.round(value * percent / 100f); }

	private Dimension size(Dimension d) { return new Dimension(px(d.width), px(d.height)); }
	private Insets insets(Insets i) { return new Insets(px(i.top), px(i.left), px(i.bottom), px(i.right)); }

	/** Keep original explicit sizes. Computed Swing sizes remain computed as labels and themes change. */
	private record Base(Font font, Dimension preferred, Dimension minimum, Insets margin, Insets padding) {
		Base(JComponent c) {
			this(c.getFont(), c.isPreferredSizeSet() ? c.getPreferredSize() : null,
					c.isMinimumSizeSet() ? c.getMinimumSize() : null,
					c instanceof AbstractButton b && !(b.getMargin() instanceof UIResource) ? b.getMargin() : null,
					c.getBorder() instanceof EmptyBorder b && !(b instanceof UIResource) ? b.getBorderInsets() : null);
		}
	}

	static void watchMenus(JMenuBar menus, Supplier<TopUiScale> preference) {
		// The mobile tools menu is installed after the main window opens.
		for (int i = 0; i < menus.getMenuCount(); i++) if (menus.getMenu(i) != null) watchPopup(menus.getMenu(i), preference);
		menus.addContainerListener(new ContainerAdapter() {
			@Override public void componentAdded(ContainerEvent e) {
				if (e.getChild() instanceof JMenu menu) {
					preference.get().style(menu);
					watchPopup(menu, preference);
				}
			}
		});
	}

	private static void watchPopup(JMenu menu, Supplier<TopUiScale> preference) {
		if (menu.getClientProperty(TopUiScale.class) != null) return;
		menu.putClientProperty(TopUiScale.class, Boolean.TRUE);
		menu.addMenuListener(new MenuListener() {
			@Override public void menuSelected(MenuEvent e) { preference.get().stylePopup(menu, preference); }
			@Override public void menuCanceled(MenuEvent e) {}
			@Override public void menuDeselected(MenuEvent e) {}
		});
		menu.getPopupMenu().addContainerListener(new ContainerAdapter() {
			@Override public void componentAdded(ContainerEvent e) {
				if (menu.isSelected() && e.getChild() instanceof JMenuItem) preference.get().stylePopup(menu, preference);
			}
		});
	}

	private void stylePopup(JMenu menu, Supplier<TopUiScale> preference) {
		var popup = menu.getPopupMenu();
		var gc = menu.getGraphicsConfiguration();
		int maxHeight = Integer.MAX_VALUE;
		// FlatLaf scrolls oversized popups. Other themes may place the last entries off-screen.
		if (gc != null && !(UIManager.getLookAndFeel() instanceof com.formdev.flatlaf.FlatLaf)) {
			Insets screen = Toolkit.getDefaultToolkit().getScreenInsets(gc);
			maxHeight = gc.getBounds().height - screen.top - screen.bottom;
		}
		for (int p = percent; ; p -= 25) {
			for (Component c : menu.getMenuComponents()) if (c instanceof JMenuItem item) {
				setFontSize(item, base(item), p);
				if (item instanceof JMenu sub) watchPopup(sub, preference);
			}
			popup.invalidate();
			if (p <= 100 || popup.getPreferredSize().height <= maxHeight) return;
		}
	}

	void apply(JMenuBar menus, JComponent toolbar) {
		for (int i = 0; i < menus.getMenuCount(); i++) if (menus.getMenu(i) != null) style(menus.getMenu(i));
		style(toolbar);
		menus.revalidate();
		toolbar.revalidate();
		menus.repaint();
		toolbar.repaint();
	}

	private static Base base(JComponent c) {
		Base base = (Base)c.getClientProperty(Base.class);
		if (base == null) {
			base = new Base(c);
			c.putClientProperty(Base.class, base);
		}
		return base;
	}

	private static void setFontSize(JComponent c, Base base, int percent) {
			Font font = base.font;
			if (font instanceof UIResource) {
				String id = c.getUIClassID();
				Font current = UIManager.getFont(id.substring(0, id.length()-2) + ".font");
				if (current != null) font = current;
			}
			if (font != null) c.setFont(percent == 100 ? font : font.deriveFont(font.getSize2D() * percent / 100f));
	}

	private void style(JComponent c) {
		Base base = base(c);
		if (c instanceof AbstractButton || c instanceof JLabel || c instanceof JComboBox || c instanceof JTextField)
			setFontSize(c, base, percent);
		if (base.preferred != null) c.setPreferredSize(size(base.preferred));
		if (base.minimum != null) c.setMinimumSize(size(base.minimum));
		if (base.padding != null) c.setBorder(new EmptyBorder(insets(base.padding)));
		if (c instanceof AbstractButton b) {
			if (base.margin != null) b.setMargin(insets(base.margin));
			if (b.getIcon() instanceof EyeotccoIcon icon) b.setIcon(icon.atSize(px(18)));
		}
		if (c instanceof LevelMonitor meter) meter.setDisplayScale(percent / 100.0);
		if (c instanceof JPanel || c instanceof JToolBar) {
			if (c.getLayout() instanceof FlowLayout flow) {
				flow.setHgap(px(9));
				flow.setVgap(px(3));
			}
			if ("eyeotcco.tools".equals(c.getName())) ((BorderLayout)c.getLayout()).setVgap(px(3));
			for (Component child : c.getComponents()) if (child instanceof JComponent jc) style(jc);
		}
	}
}
