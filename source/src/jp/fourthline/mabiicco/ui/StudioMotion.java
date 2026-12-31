package jp.fourthline.mabiicco.ui;

import java.awt.Color;
import java.util.HashMap;
import java.util.WeakHashMap;
import java.util.function.LongSupplier;
import javax.swing.JComponent;
import javax.swing.Timer;
import jp.fourthline.mabiicco.MabiIccoProperties;

/** Paint-only transitions on the EDT. Never delay dispatch, layout, MIDI or input. */
final class StudioMotion {
    private StudioMotion() {}
    // An offscreen renderer can supply frame timestamps without sleeping on the EDT.
    static LongSupplier clock = System::nanoTime;
    static boolean preview;
    private static final WeakHashMap<JComponent, Boolean> pending = new WeakHashMap<>();
    private static final Timer pulse = new Timer(16, event -> {
        for (JComponent c : pending.keySet()) if (c.isShowing()) c.repaint();
        pending.clear();
    });
    static { pulse.setRepeats(false); pulse.setCoalesce(true); }

    static boolean reduced() {
        return MabiIccoProperties.getInstance().reduceMotion.get();
    }

    // Exact solution of a critically damped spring. Retarget from the current position
    // and velocity so rapid direction changes never restart an ease-in at rest.
    private static final class Spring {
        float position, goal;
        double speed, omega;
        long last, finish;
        Spring(float first) { snap(first); }
        void snap(float target) {
            position = goal = target;
            finish = 0;
            speed = 0;
        }
        void advance(long now) {
            if (finish == 0) return;
            if (now >= finish) { snap(goal); return; }
            double dt = Math.max(0L, now - last) / 1e9;
            double delta = position - goal, b = speed + omega * delta;
            double decay = Math.exp(-omega * dt);
            position = (float)(goal + (delta + b * dt) * decay);
            speed = (speed - omega * b * dt) * decay;
            last = now;
        }
    }

    @SuppressWarnings("unchecked")
    static float value(JComponent owner, String key, float target, int durationMs) {
        var states = (HashMap<String,Spring>)owner.getClientProperty(StudioMotion.class);
        if (states == null) {
            states = new HashMap<>();
            owner.putClientProperty(StudioMotion.class, states);
        }
        Spring t = states.get(key);
        if (t == null) {
            states.put(key, new Spring(target));
            return target;
        }
        if (durationMs <= 0 || (!preview && !owner.isShowing()) || reduced()) {
            t.snap(target);
            return target;
        }
        long now = clock.getAsLong();
        t.advance(now);
        if (t.goal != target) {
            t.goal = target;
            t.last = now;
            t.finish = now + durationMs * 1_000_000L;
            t.omega = 8600d / durationMs;
        }
        float answer = t.position;
        if (t.finish != 0 && !preview) {
            pending.put(owner, Boolean.TRUE);
            if (!pulse.isRunning()) pulse.start();
        }
        return answer;
    }

    static Color mix(Color a, Color b, float t) {
        if (a == null || t >= 1f) return b;
        if (b == null || t <= 0f) return a;
        float r = 1f-t;
        return new Color(Math.round(a.getRed()*r + b.getRed()*t), Math.round(a.getGreen()*r + b.getGreen()*t),
                         Math.round(a.getBlue()*r + b.getBlue()*t), Math.round(a.getAlpha()*r + b.getAlpha()*t));
    }
}
