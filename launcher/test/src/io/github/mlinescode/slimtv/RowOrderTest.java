package io.github.mlinescode.slimtv;

import static io.github.mlinescode.slimtv.Tests.eq;
import static io.github.mlinescode.slimtv.Tests.test;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

final class RowOrderTest {
    private static final Map<String, String> APPS = new HashMap<>();
    static { for (String s : new String[]{"youtube", "Netflix", "max", "Spotify", "VLC"}) APPS.put(s.toLowerCase(), s); }
    private static final List<String> NONE = Collections.emptyList();

    static void run() {
        test("sin historial: favoritas y luego alfabético sin distinguir mayúsculas", () ->
                eq(Arrays.asList("vlc", "max", "netflix", "spotify", "youtube"),
                        RowOrder.of(APPS, NONE, Set.of(), Map.of(), List.of("vlc", "no.instalada"), 9)));
        test("lo más reciente va antes que las favoritas", () ->
                eq(Arrays.asList("youtube", "max", "vlc", "netflix", "spotify"),
                        RowOrder.of(APPS, NONE, Set.of(), Map.of("max", 10L, "youtube", 20L), List.of("vlc"), 9)));
        test("las fijadas van primero y en su orden", () ->
                eq(Arrays.asList("vlc", "netflix", "max", "spotify", "youtube"),
                        RowOrder.of(APPS, List.of("vlc", "no.instalada", "netflix"), Set.of(), Map.of("max", 10L), NONE, 9)));
        test("quita las excluidas y respeta el máximo", () -> {
            eq(Arrays.asList("netflix", "spotify"), RowOrder.of(APPS, NONE, Set.of("max"), Map.of(), NONE, 2));
            eq(NONE, RowOrder.of(new HashMap<>(), NONE, Set.of("max"), Map.of(), NONE, 5));
        });
    }
}
