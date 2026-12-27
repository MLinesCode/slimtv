package io.github.mlinescode.slimtv;

import android.animation.ObjectAnimator;
import android.view.View;

/**
 * Desplazamiento que sigue al foco. El de Android salta de golpe cuando las pulsaciones llegan a
 * menos de 250 ms (flecha sostenida); este cambia de destino en pleno movimiento y nunca salta.
 */
final class Glide {
    private static final long MS = 220;

    private final View view;
    private final String property;
    private final int margin;
    private ObjectAnimator anim;
    private int target;

    Glide(View view, boolean vertical, int margin) {
        this.view = view;
        this.property = vertical ? "scrollY" : "scrollX";
        this.margin = margin;
    }

    /** Desplaza lo justo para que [start, end] se vea completo, con aire a los lados. */
    void reveal(int start, int end, int viewport, int content) {
        int t = destination();
        if (end + margin > t + viewport) t = end + margin - viewport;
        if (start - margin < t) t = start - margin;
        to(Math.max(0, Math.min(t, content - viewport)));
    }

    void to(int t) {
        if (t == destination()) return;
        stop();
        target = t;
        anim = ObjectAnimator.ofInt(view, property, t).setDuration(MS);
        anim.setInterpolator(Util.DECELERATE);
        anim.start();
    }

    /** Se detiene donde está. */
    void stop() {
        if (anim != null) anim.cancel();
        anim = null;
    }

    private int destination() {
        if (anim != null && anim.isRunning()) return target;
        return property.equals("scrollY") ? view.getScrollY() : view.getScrollX();
    }
}
