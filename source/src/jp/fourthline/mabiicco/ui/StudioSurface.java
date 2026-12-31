package jp.fourthline.mabiicco.ui;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.util.LinkedHashMap;
import java.util.Map;

/** The piano roll draws its cached note bodies independently of editor controls. */
final class StudioSurface {
    private StudioSurface() {}

    /** Cache the note body only. Timing, selection, velocity and playback always draw live.
     * At most 64 tiles of up to 192x24 px, independent of score length (<=1.13 MiB). */
    static final class Notes {
        private record Tile(int ink,int edge,int w,int h,int arc) {}
        private final Map<Tile,BufferedImage> tiles = new LinkedHashMap<>(64,.75f,true) {
            @Override protected boolean removeEldestEntry(Map.Entry<Tile,BufferedImage> eldest) { return size() > 64; }
        };
        void draw(Graphics2D g,int x,int y,int w,int h,int arc,Color ink,boolean active,boolean nativePixels) {
            draw(g,x,y,w,h,arc,ink,null,nativePixels);
        }
        private static void body(Graphics2D g,int x,int y,int w,int h,int arc,Color ink,Color edge) {
            g.setColor(ink);
            if (arc == 0) g.fillRect(x,y,w,h);
            else g.fillRoundRect(x,y,w,h,arc,arc);
            if (edge == null) return;
            g.setColor(edge);
            if (w<3) {
                g.fillRect(x,y,w,1);g.fillRect(x,y+h-1,w,1);
            } else if (arc == 0) {
                g.drawRect(x,y,w-1,h-1);
            } else {
                g.drawRoundRect(x,y,w-1,h-1,arc,arc);
            }
        }
        void draw(Graphics2D g,int x,int y,int w,int h,int arc,Color ink,Color edge,boolean nativePixels) {
            if (!nativePixels || w < 8 || h < 6 || arc == 0 || w > 192 || h > 24) {
                body(g,x,y,w,h,arc,ink,edge);
                return;
            }
            var key = new Tile(ink.getRGB(), edge == null ? 0 : edge.getRGB(), w, h, arc);
            BufferedImage tile = tiles.get(key);
            if (tile == null) {
                tile = new BufferedImage(w,h, BufferedImage.TYPE_INT_ARGB_PRE);
                Graphics2D copy = tile.createGraphics();
                try {
                    copy.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                    body(copy,0,0,w,h,arc,ink,edge);
                } finally { copy.dispose(); }
                tiles.put(key, tile);
            }
            g.drawImage(tile,x,y,null);
        }
    }
}
