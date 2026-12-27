package com.examtracker.datasource;

import java.net.URI;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static com.examtracker.datasource.SourceData.*;

// Only the value of the final, explicitly approved numeric query parameter may change.
public record PagePolicy(String parameter, int maximum) {
    // The same byte budget covers an individual response and the whole set of pages.
    public static final int MAX_BYTES = 2 * 1024 * 1024;
    private static final Set<String> KEYS = Set.of("pageParam","maxPages","pageNumber","pageCount");

    public static PagePolicy from(Settings settings) {
        Map<String,String> rules = settings.rules();
        if (KEYS.stream().noneMatch(rules::containsKey)) return new PagePolicy("",1);
        var key = rules.get("pageParam");
        if (!rules.keySet().containsAll(KEYS) || !key.matches("[A-Za-z][A-Za-z0-9_-]{0,39}")
                || !rules.get("maxPages").matches("[2-9]|10")) throw new IllegalArgumentException();
        var url = settings.requestUrl();
        var query = URI.create(url).getRawQuery();
        if (query == null || query.contains(";") || url.length() >= 1024) throw new IllegalArgumentException();
        var parts = query.split("&",-1);
        if (!parts[parts.length-1].equals(key+"=1")) throw new IllegalArgumentException();
        for (int i=0; i<parts.length-1; i++) {
            var name = parts[i].split("=",2)[0];
            if (!name.matches("[A-Za-z0-9_.-]+") || name.equalsIgnoreCase(key)) throw new IllegalArgumentException();
        }
        return new PagePolicy(key, Integer.parseInt(rules.get("maxPages")));
    }

    public boolean enabled() { return maximum > 1; }

    public String url(String first, int number) {
        if (number < 1 || number > maximum) throw new IllegalArgumentException();
        return number == 1 ? first : first.substring(0,first.length()-1) + number;
    }

    // Keep legacy single-page target hashes unchanged.
    List<?> target(long scope, Settings s) {
        return enabled() ? List.of(scope,s.requestUrl(),s.countryFilter(),parameter,maximum)
                : List.of(scope,s.requestUrl(),s.countryFilter());
    }
}
