package com.examtracker.datasource.adapter;

import com.examtracker.datasource.SourceData.Format;
import com.examtracker.datasource.SourceData.Settings;
import com.examtracker.datasource.SourceData.Template;

import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/** A level-specific Goethe page. A matching URL alone is never evidence of an exam. */
public record GoetheExamPage(String url, String country, String level) {
    private static final Pattern PAGE = Pattern.compile(
            "https://www[.]goethe[.]de/ins/([a-z]{2})/[a-z]{2}(?:/[a-z0-9_-]+){0,8}/prf/(?:ort/[a-z0-9_-]+/)?gz(sd[12]|[abc][12])[.](?:cfm|html)");
    private static final Map<String,String> RULES = Map.of("adapter","GOETHE_DATES",
            "rows","items","total","count","country","country","examName","name","level","level",
            "city","city","center","center","date","date","dateEnd","end");

    public static GoetheExamPage from(String url) {
        if (url == null || url.length() > 1024) return null;
        var match = PAGE.matcher(url);
        if (!match.matches() || "cn".equals(match.group(1))) return null;
        String level = match.group(2).replace("sd", "a").toUpperCase(Locale.ROOT);
        return new GoetheExamPage(url, match.group(1).toUpperCase(Locale.ROOT), level);
    }

    public static String templateId(String country) {
        return "goethe.zertifikat." + country.toLowerCase(Locale.ROOT);
    }

    // Only the citation supplies the URL. An unbound template cannot be used for a request.
    public static Template template(String country) {
        return new Template(templateId(country), 1, Set.of(country), Set.of("Goethe-Zertifikat"),
                settings("", country));
    }

    public static Settings settings(String url, String country) {
        return new Settings(url, country, Format.ADAPTER, RULES, "uuuu-MM-dd", null);
    }
}
