package com.examtracker.datasource.adapter;

import com.examtracker.datasource.SourceData.Settings;
import org.jsoup.nodes.Element;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.*;
import java.util.regex.Pattern;

import static com.examtracker.common.directory.Names.clean;

/** Reads only the JSON-LD supplied in the document. References are local lookups, never URLs to fetch. */
enum GoetheDates implements ScheduleAdapter {
    GOETHE_DATES;

    private static final JsonMapper JSON = JsonMapper.builder()
            .enable(DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY, DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .build();
    private static final Pattern CERTIFICATE = Pattern.compile("(?i)^Goethe-Zertifikat\\s+([ABC][12])\\b.*");
    private static final Set<String> ADULT = Set.of("erwachsene", "adults", "adult", "adultes", "adultos", "成人", "一般", "성인", "大人");
    private static final Set<String> YOUTH = Set.of("jugendliche", "youth", "young people", "teens", "teenagers",
            "adolescents", "jeunes", "jóvenes", "青少年", "청소년");
    private static final Set<String> FULL = Set.of("gesamtprüfung", "full exam", "full examination", "complete exam",
            "complete examination", "examen complet", "examen completo", "examen global", "全科目", "全モジュール", "전체 시험", "総合試験");

    @Override
    public boolean supports(Settings s, String brand, String type) {
        var page = GoetheExamPage.from(s.requestUrl());
        return page != null && "Goethe".equals(brand) && "Goethe-Zertifikat".equals(type)
                && GoetheExamPage.settings(page.url(), page.country()).equals(s);
    }

    @Override
    public JsonNode extract(Element doc, Settings settings) {
        var page = GoetheExamPage.from(settings.requestUrl());
        require(page != null);
        var graph = new Graph(page);
        for (var script : doc.select("script[type=application/ld+json]")) {
            var root = JSON.readTree(script.data());
            for (var block : elements(root)) {
                String context = block.path("@context").asString("");
                if (!Set.of("https://schema.org", "https://schema.org/", "http://schema.org", "http://schema.org/").contains(context))
                    continue;
                if (block.has("@graph")) {
                    require(block.path("@graph").isArray());
                    for (var node : block.path("@graph")) graph.add(node);
                } else graph.add(block);
            }
        }
        return graph.schedule();
    }

    private static Iterable<JsonNode> elements(JsonNode node) {
        return node.isArray() ? node : List.of(node);
    }

    private static void require(boolean ok) {
        if (!ok) throw new IllegalArgumentException();
    }

    private static String text(JsonNode value) {
        require(value.isString());
        String result = clean(value.asString(""));
        require(result != null);
        return result;
    }

    private static String id(JsonNode node) {
        return text(node.isString() ? node : node.path("@id"));
    }

    private static String audience(JsonNode event) {
        return text(event.at("/audience/audienceType")).toLowerCase(Locale.ROOT);
    }

    private static LocalDate day(JsonNode value) {
        String date = text(value);
        // Keep the calendar day at the exam location, even for offsets that cross midnight UTC.
        var result = date.contains("T") ? OffsetDateTime.parse(date).toLocalDate() : LocalDate.parse(date);
        require(result.getYear() >= 1000 && result.getYear() < 9999);
        return result;
    }

    private record Venue(String city, String center) {}
    private record Session(Venue venue, LocalDate start) {}

    private static final class Graph {
        private final GoetheExamPage page;
        private final Map<String, JsonNode> events = new HashMap<>();
        private final Map<String, JsonNode> places = new HashMap<>();
        private final Map<String, String> centers = new HashMap<>();
        private final List<JsonNode> lists = new ArrayList<>();
        private final Set<String> listIds = new HashSet<>();
        private final Set<String> linked = new HashSet<>();
        private final Set<Session> seen = new HashSet<>();

        Graph(GoetheExamPage page) { this.page = page; }

        private String reference(JsonNode node) {
            String ref = id(node);
            if (ref.startsWith("#")) ref = page.url() + ref;
            else if (ref.startsWith("/ins/")) ref = "https://www.goethe.de" + ref;
            return ref.replace("/m/", "/");
        }

        private boolean onPage(String ref) {
            return ref.startsWith(page.url().replace("/m/", "/") + "#");
        }

        void add(JsonNode node) {
            switch (node.path("@type").asString("")) {
                case "Place" -> require(places.putIfAbsent(reference(node),node) == null);
                case "EducationalOrganization" -> {
                    if (!node.has("location")) return;
                    String location = reference(node.path("location"));
                    String name = text(node.path("name"));
                    String previous = centers.putIfAbsent(location, name);
                    require(previous == null || previous.equals(name));
                }
                case "EducationEvent" -> {
                    String ref = reference(node);
                    require(onPage(ref) && events.putIfAbsent(ref,node) == null);
                }
                case "ItemList" -> {
                    if (node.has("@id")) {
                        String ref = reference(node);
                        if (!onPage(ref)) return;
                        require(listIds.add(ref));
                    }
                    lists.add(node);
                }
            }
        }

        JsonNode schedule() {
            if (lists.isEmpty()) throw new MissingSchedule();
            var rows = new ArrayList<Map<String,String>>();
            int total = 0;
            for (var list : lists) {
                var items = list.path("itemListElement");
                var count = list.path("numberOfItems");
                require(items.isArray() && count.isIntegralNumber() && count.asString().equals(Integer.toString(items.size())));
                total += items.size();
                require(total <= 2000);
                for (var item : items) {
                    var event = resolve(item);
                    String group = audience(event);
                    if (YOUTH.contains(group)) continue;
                    require(ADULT.contains(group));
                    rows.add(row(event));
                }
            }
            // An orphan event could signal an incomplete list. Do not publish partial inventories.
            require(events.values().stream().allMatch(e -> YOUTH.contains(audience(e))));
            if (rows.isEmpty()) throw new MissingSchedule();
            return JSON.valueToTree(Map.of("items",rows, "count",rows.size()));
        }

        private JsonNode resolve(JsonNode item) {
            // A schema.org list can embed an event directly or wrap a reference in ListItem.
            var target = "ListItem".equals(item.path("@type").asString("")) ? item.path("item") : item;
            boolean typed = "EducationEvent".equals(target.path("@type").asString(""));
            if (typed && !target.has("@id")) return target;
            String ref = reference(target);
            require(onPage(ref) && linked.add(ref));
            var event = events.remove(ref);
            if (event == null) {
                require(typed);
                return target;
            }
            // Do not silently merge two definitions of the same event.
            require(target.isString() || target.size() == (typed ? 2 : 1));
            return event;
        }

        private Map<String,String> row(JsonNode event) {
            var level = event.path("educationalLevel");
            String code = text(level.isObject() ? level.path("termCode") : level).toUpperCase(Locale.ROOT);
            require(page.level().equals(code));
            var name = CERTIFICATE.matcher(event.path("name").asString(""));
            String about = event.at("/about/@id").asString("");
            String expected = "#credential-goethe-zertifikat-" + code.toLowerCase(Locale.ROOT);
            if (event.has("about")) {
                String base = "https://www.goethe.de/ins/" + page.country().toLowerCase(Locale.ROOT) + "/";
                require(about.equals(expected) || about.startsWith(base) && about.endsWith(expected));
            }
            if (event.has("name")) require(name.matches() && code.equalsIgnoreCase(name.group(1)));
            else require(!about.isEmpty());
            require("https://schema.org/EventScheduled".equals(text(event.path("eventStatus"))));
            boolean full = false;
            for (var offer : elements(event.path("offers"))) {
                if ("Offer".equals(offer.path("@type").asString(""))
                        && FULL.contains(offer.path("name").asString("").strip().toLowerCase(Locale.ROOT))) full = true;
            }
            require(full);
            Venue venue = venue(event.path("location"));
            var start = day(event.path("startDate"));
            var end = event.has("endDate") ? day(event.path("endDate")) : start;
            require(!end.isBefore(start) && seen.add(new Session(venue,start)));
            return Map.of("country",page.country(), "city",venue.city(), "center",venue.center(),
                    "name","Goethe-Zertifikat", "level",code, "date",start.toString(), "end",end.toString());
        }

        private Venue venue(JsonNode location) {
            var ref = location.has("@id") || location.isString() ? reference(location) : null;
            if (location.has("address")) require(!places.containsKey(ref) || location.equals(places.get(ref)));
            var place = location.has("address") ? location : places.get(ref);
            require(place != null && "Place".equals(place.path("@type").asString("")));
            var address = place.path("address");
            String center = centers.get(ref);
            if (center == null) center = text(place.path("name"));
            if (address.has("addressCountry")) {
                var country = address.path("addressCountry");
                require(page.country().equalsIgnoreCase(text(country.isObject() ? country.path("name") : country)));
                String city = text(address.path("addressLocality"));
                require(!center.equalsIgnoreCase(city));
                return new Venue(city,center);
            }
            // Some national pages omit the address. Trust the URL country and keep the named place as the city.
            String city = text(place.path("name"));
            require(!center.equalsIgnoreCase(city));
            return new Venue(city,center);
        }
    }
}
