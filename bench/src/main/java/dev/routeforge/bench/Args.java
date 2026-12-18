package dev.routeforge.bench;

import java.util.HashMap;
import java.util.Map;

final class Args {
    private final Map<String, String> m = new HashMap<>();

    Args(String[] args) {
        for (int i = 0; i + 1 < args.length; i += 2) m.put(args[i].replaceFirst("^--", ""), args[i + 1]);
    }

    int i(String k, int def) { return m.containsKey(k) ? Integer.parseInt(m.get(k)) : def; }
    long l(String k, long def) { return m.containsKey(k) ? Long.parseLong(m.get(k)) : def; }
    double d(String k, double def) { return m.containsKey(k) ? Double.parseDouble(m.get(k)) : def; }
    String s(String k, String def) { return m.getOrDefault(k, def); }
}
