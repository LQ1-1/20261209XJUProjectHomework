package com.examtracker.datasource.adapter;

import com.examtracker.datasource.SourceData.*;
import org.jsoup.nodes.Element;
import org.jsoup.nodes.TextNode;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.*;
import java.util.regex.Pattern;

// Named, local-only adapters. A recognised template is neither a grant nor an online test.
public enum SingaporeAdapter implements ScheduleAdapter {
    GOETHE_SG("Goethe","https://www.goethe.de/ins/sg/en/kur/prf/anm.html","dd.MM.uuuu"),
    IELTS_IDP_SG("IELTS","https://ielts.idp.com/singapore/test-dates/singapore","uuuu-MM-dd");

    private final String brand;
    private final String url;
    private final String dateFormat;
    private static final JsonMapper JSON = JsonMapper.builder().build();

    SingaporeAdapter(String brand, String url, String dateFormat) {
        this.brand = brand;
        this.url = url;
        this.dateFormat = dateFormat;
    }

    public boolean supports(Settings s, String actualBrand, String type) {
        return brand.equals(actualBrand) && s.format() == Format.ADAPTER && "SG".equals(s.countryFilter())
                && url.equals(s.requestUrl()) && dateFormat.equals(s.datePattern())
                && (this == GOETHE_SG ? type.equals("Goethe-Zertifikat")
                : Set.of("IELTS Academic","IELTS General Training").contains(type));
    }

    public JsonNode extract(Element doc, Settings settings) {
        var rows = this == GOETHE_SG ? goethe(doc) : ielts(doc);
        if (rows.isEmpty()) throw new IllegalArgumentException();
        return JSON.valueToTree(Map.of("items", rows, "count", rows.size()));
    }

    private static String clean(String s) {
        return s.replace('\u00a0',' ').replaceAll("\\s+"," ").strip();
    }

    private static Map<String,String> row(String exam, String date) {
        var row = new HashMap<String,String>();
        row.put("country","SG");
        row.put("city","Singapore");
        row.put("name",exam);
        row.put("date",date);
        return row;
    }

    private static final Pattern LEVEL = Pattern.compile("Goethe-Zertifikat ([ABC][12])");
    private static final Pattern EXAM_DATE = Pattern.compile("[0-9]{2}\\.[0-9]{2}\\.[0-9]{4}");

    private static List<Map<String,String>> goethe(Element doc) {
        var textContent = clean(doc.text());
        if (!textContent.contains("All exams take place at Goethe-Institut Singapore"))
            throw new IllegalArgumentException();
        var result = new ArrayList<Map<String,String>>();
        var found = new HashSet<String>();
        for (var heading : doc.select("h3")) {
            String title = clean(heading.text());
            if (!title.startsWith("Goethe-Zertifikat")) continue;
            var match = LEVEL.matcher(title);
            if (!match.matches()) {
                if (!title.equals("Goethe-Zertifikat C2: Großes Deutsches Sprachdiplom"))
                    throw new IllegalArgumentException();
            }
            String level = match.matches() ? match.group(1) : "C2";
            if (!found.add(level)) throw new IllegalArgumentException();
            var section = heading.closest("li");
            if (section == null) throw new IllegalArgumentException();
            // Stop at the next heading, including youth variants sharing the same list item.
            var body = new StringBuilder();
            boolean inside = false;
            for (var node : section.nodeStream().toList()) {
                if (node == heading) { inside = true; continue; }
                if (!inside) continue;
                if (node instanceof Element e && e.tagName().equals("h3")) break;
                if (node instanceof TextNode text) body.append(text.text()).append(' ');
            }
            String block = clean(body.toString());
            int price = block.indexOf("Price");
            if (price < 0) throw new IllegalArgumentException();
            block = block.substring(0,price).strip();
            if (block.endsWith("Dates on request") || block.endsWith("Dates on request exams-singapore@goethe.de"))
                continue;
            String marker = "Dates (Register by)";
            int start = block.indexOf(marker);
            if (start < 0) throw new IllegalArgumentException();
            String dates = block.substring(start + marker.length()).strip();
            if (dates.equals("New dates coming soon")) continue;
            // Only discard the known deadline and waiting-list notations. Reject unfamiliar annotations.
            String listed = clean(dates.replaceAll("\\(\\s*" + EXAM_DATE.pattern() + "\\s*\\)"," ")
                    .replaceAll("\\(\\s*WAITING LIST\\s*\\)"," "));
            for (String date : listed.split(" ")) {
                if (!EXAM_DATE.matcher(date).matches()) throw new IllegalArgumentException();
                var item = row("Goethe-Zertifikat",date);
                item.put("level",level);
                item.put("center","Goethe-Institut Singapore");
                if (textContent.contains("Please register online.")) {
                    item.put("slot","online");
                    item.put("label","Registration");
                    item.put("method","ONLINE");
                    var links = section.select("a[href]").stream().filter(a -> a.text().equals("Registration")).toList();
                    if (links.size() == 1 && section.select("h3").size() == 1) {
                        var link = links.getFirst().attr("href");
                        if (link.startsWith("/") || link.startsWith("https://")) item.put("address",link);
                    }
                }
                result.add(item);
            }
        }
        if (found.size() != 6) throw new IllegalArgumentException();
        return result;
    }

    private static final Pattern TOTAL = Pattern.compile("Showing ([0-9]{1,4}) test sessions in Singapore");
    private static final Pattern DATE = Pattern.compile("[0-9]{4}-[0-9]{2}-[0-9]{2}");
    private static final String VENUE = "IELTS on Computer - IDP Education - One Raffles Place";

    private static List<Map<String,String>> ielts(Element doc) {
        // A short day/month label, a booking widget or a partial first page cannot establish a schedule.
        var total = TOTAL.matcher(clean(doc.text()));
        if (!total.find()) throw new IllegalArgumentException();
        int expected = Integer.parseInt(total.group(1));
        var times = doc.select("time[datetime]");
        if (expected == 0 || expected > 2000 || times.size() != expected || total.find())
            throw new IllegalArgumentException();
        var result = new ArrayList<Map<String,String>>();
        for (var time : times) {
            String date = time.attr("datetime");
            if (!DATE.matcher(date).matches()) throw new IllegalArgumentException();
            Element card = time.parent();
            while (card != null && !card.text().contains("Select and continue")) card = card.parent();
            if (card == null || card.select("time[datetime]").size() != 1) throw new IllegalArgumentException();
            String text = clean(card.text());
            if (text.contains("UKVI") || text.contains("Life Skills")) continue;
            boolean academic = text.contains("IELTS Academic");
            boolean general = text.contains("IELTS General Training");
            if (academic == general || !text.contains(VENUE)) throw new IllegalArgumentException();
            var item = row(academic ? "IELTS Academic" : "IELTS General Training",date);
            item.put("center",VENUE);
            result.add(item);
        }
        return result;
    }
}
