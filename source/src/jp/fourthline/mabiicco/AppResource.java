/*
 * Copyright (C) 2014-2024 たんらる
 */

package jp.fourthline.mabiicco;

import java.awt.Font;
import java.io.IOException;
import java.net.URL;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.ResourceBundle;
import java.util.jar.Manifest;

import javax.swing.ImageIcon;

import jp.fourthline.mmlTools.core.ResourceLoader;
import jp.fourthline.mabiicco.tie.EyeotccoBrand;

public final class AppResource {
	private final static String APP_TITLE = EyeotccoBrand.TITLE + " | " + EyeotccoBrand.VERSION;
	private final static String RESOURCE_NAME = "appResource";
	private static ArrayList<Manifest> mf;
	private final static ResourceBundle bundle = ResourceBundle.getBundle(RESOURCE_NAME, new ResourceLoader());

	public static final Font MONO_FONT = new Font(Font.MONOSPACED, Font.PLAIN, 12);

	private AppResource() {}

	public static ResourceBundle getResourceBundle() {
		return bundle;
	}

	public static String getVersionText() {
		return EyeotccoBrand.VERSION;
	}

	public static String getAppTitle() {
		return APP_TITLE;
	}

	public static String getRuntimeVersion() {
		return System.getProperties().get("java.runtime.version").toString();
	}

	public static synchronized String getManifestValue(String key) {
		if (mf == null) {
			try {
				ClassLoader cl = Thread.currentThread().getContextClassLoader();
				Enumeration<URL> urls = cl.getResources("META-INF/MANIFEST.MF");
				mf = new ArrayList<>();
				while (urls.hasMoreElements()) {
					URL url = urls.nextElement();
					mf.add( new Manifest(url.openStream()) );
				}
			} catch (IOException e) {
				e.printStackTrace();
				return "";
			}
		}

		for (Manifest t : mf) {
			String obj = t.getMainAttributes().getValue(key);
			if (obj != null) {
				return obj;
			}
		}

		return "";
	}

	public static String appText(String key) {
		String value = appText(key, true);
		// Keep the MMI format attribution while branding application-facing labels.
		return switch (key) {
		case "start.title" -> EyeotccoBrand.TITLE;
		case "menu.about", "message.modifiedClose", "message.clear_dls" -> value.replace("MabiIcco", "Eyeotcco");
		default -> value;
		};
	}

	private static String appText(String key, boolean v) {
		try {
			StringBuilder sb = new StringBuilder(bundle.getString(key));

			while (v) {
				int start = sb.indexOf("%%");
				int end = sb.indexOf("%%", start + 1);
				if ((start >= 0) && (start + 2 < end)) {
					String str = appText(sb.substring(start+2, end), false);
					sb.replace(start, end+2, str);
				} else {
					v = false;
				}
			}
			return sb.toString();
		} catch (java.util.MissingResourceException e) {
			return key;
		}
	}

	private static final HashMap<String, ImageIcon> iconMap = new HashMap<>();
	public static ImageIcon getImageIcon(String path) {
		ImageIcon icon = iconMap.get(path);
		if (icon == null) {
			URL url = AppResource.class.getResource(path);
			if (url == null) {
				System.err.println("not found icon: " + path + " > " + url);
			} else {
				icon = new ImageIcon(url) {
					private static final long serialVersionUID = 1L;
					private java.awt.image.BufferedImage gray;
					@Override public void paintIcon(java.awt.Component c, java.awt.Graphics g, int x, int y) {
						if (!jp.fourthline.mabiicco.ui.color.ColorSet.isGray() || getIconWidth() > 96) {
							super.paintIcon(c, g, x, y);
							return;
						}
						if (gray == null) {
							gray = new java.awt.image.BufferedImage(getIconWidth(), getIconHeight(),
									java.awt.image.BufferedImage.TYPE_INT_ARGB);
							var pen = gray.createGraphics();
							try { super.paintIcon(c, pen, 0, 0); } finally { pen.dispose(); }
							jp.fourthline.mabiicco.ui.color.ColorSet.muteImage(gray);
						}
						g.drawImage(gray, x, y, c);
					}
				};
				iconMap.put(path, icon);
			}
		}

		return icon;
	}

	public static String getErrFile() {
		return ResourceLoader.getAppPath("err.txt");
	}

	public static void main(String[] args) {
		System.getProperties().forEach((s1, s2) -> System.out.println(s1+": "+s2));
	}
}
