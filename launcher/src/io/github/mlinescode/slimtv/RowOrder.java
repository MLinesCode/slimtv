package io.github.mlinescode.slimtv;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Qué apps van en la barra del inicio y en qué orden. Sin vistas, para poder probarlo en la PC. */
final class RowOrder {
    private RowOrder() { }

    /**
     * Fijadas (en su orden) → uso más reciente → favoritas de config.xml → alfabético; sin las excluidas.
     * @param labels paquete → nombre visible de cada app instalada
     */
    static List<String> of(Map<String, String> labels, List<String> pinned, Set<String> excluded,
                           Map<String, Long> lastUse, List<String> favorites, int max) {
        List<String> out = new ArrayList<>(labels.keySet());
        out.removeAll(excluded);
        out.sort((x, y) -> {
            int c = byPosition(pinned, x, y);
            if (c == 0) c = Long.compare(lastUse.getOrDefault(y, 0L), lastUse.getOrDefault(x, 0L));
            if (c == 0) c = byPosition(favorites, x, y);
            return c != 0 ? c : labels.get(x).compareToIgnoreCase(labels.get(y));
        });
        return new ArrayList<>(out.subList(0, Math.min(max, out.size())));
    }

    /** Los que están en la lista van primero y en ese orden. */
    private static int byPosition(List<String> list, String x, String y) {
        int px = list.indexOf(x), py = list.indexOf(y);
        if (px == py) return 0;
        return px < 0 ? 1 : py < 0 ? -1 : Integer.compare(px, py);
    }
}
