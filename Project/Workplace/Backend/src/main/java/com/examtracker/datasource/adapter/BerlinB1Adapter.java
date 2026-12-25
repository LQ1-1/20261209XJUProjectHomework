package com.examtracker.datasource.adapter;

import com.examtracker.datasource.SourceData.Format;
import com.examtracker.datasource.SourceData.Settings;
import org.jsoup.nodes.Element;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.LocalDate;
import java.util.*;

enum BerlinB1Adapter implements ScheduleAdapter {
    GOETHE_DE_BERLIN_B1;

    private static final String BASE = "https://www.goethe.de/ins/de/de/";
    private static final String PAGE = BASE + "prf/ort/ber/gzb1.cfm";
    private static final String PLACE = BASE + "ort/ber.html#place";
    private static final String CENTER = "Goethe-Institut Berlin";
    private static final String LIST = PAGE + "#exam-dates-erwachsene";
    private static final JsonMapper JSON = JsonMapper.builder()
            .enable(DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY, DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .build();

    @Override
    public boolean supports(Settings s, String brand, String type) {
        return "Goethe".equals(brand) && "Goethe-Zertifikat".equals(type)
                && s.format() == Format.ADAPTER && "DE".equals(s.countryFilter())
                && PAGE.equals(s.requestUrl()) && "uuuu-MM-dd".equals(s.datePattern());
    }

    @Override
    public JsonNode extract(Element doc, Settings settings) {
        JsonNode graph = null;
        for (var script : doc.select("script[type=application/ld+json]")) {
            var root = JSON.readTree(script.data());
            if (!root.has("@graph")) continue;
            require(graph == null && "https://schema.org".equals(root.path("@context").asString("")));
            graph = root.path("@graph");
        }
        require(graph != null && graph.isArray());
        var events = new HashMap<String, JsonNode>();
        JsonNode list = null;
        boolean placeFound = false, centerFound = false;
        for (var node : graph) {
            String id = node.path("@id").asString("");
            switch (node.path("@type").asString("")) {
                case "ItemList" -> {
                    if (!LIST.equals(id)) continue;
                    require(list == null);
                    list = node;
                }
                case "Place" -> {
                    if (!PLACE.equals(id)) continue;
                    require(!placeFound && "DE".equals(node.at("/address/addressCountry").asString(""))
                            && "Berlin".equals(node.at("/address/addressLocality").asString("")));
                    placeFound = true;
                }
                case "EducationalOrganization" -> {
                    if (!(BASE + "ort/ber.html#organization").equals(id)) continue;
                    require(!centerFound && CENTER.equals(node.path("name").asString(""))
                            && PLACE.equals(node.at("/location/@id").asString("")));
                    centerFound = true;
                }
                case "EducationEvent" -> require(id.startsWith(PAGE + "#") && events.put(id, node) == null);
            }
        }
        require(placeFound && centerFound && list != null);
        var items = list.path("itemListElement");
        var count = list.path("numberOfItems");
        require(items.isArray() && !items.isEmpty() && items.size() <= 2000
                && count.isIntegralNumber() && Integer.toString(items.size()).equals(count.asString()));
        var rows = new ArrayList<Map<String, String>>();
        var dates = new HashSet<LocalDate>();
        for (var item : items) {
            var event = events.remove(item.at("/item/@id").asString(""));
            require(event != null && "ListItem".equals(item.path("@type").asString(""))
                    && "Erwachsene".equals(event.at("/audience/audienceType").asString(""))
                    && "B1".equals(event.path("educationalLevel").asString(""))
                    && (BASE + "kur.html#credential-goethe-zertifikat-b1").equals(event.at("/about/@id").asString(""))
                    && PLACE.equals(event.at("/location/@id").asString(""))
                    && "https://schema.org/EventScheduled".equals(event.path("eventStatus").asString("")));
            // Only a full-exam offer qualifies. Offer dates and module prices are not exam dates.
            var offers = event.path("offers");
            require(offers.isArray() && offers.valueStream().anyMatch(offer ->
                    "Offer".equals(offer.path("@type").asString(""))
                            && "Gesamtprüfung".equals(offer.path("name").asString(""))));
            String date = event.path("startDate").asString("");
            require(date.matches("[1-9][0-9]{3}-[0-9]{2}-[0-9]{2}") && date.equals(event.path("endDate").asString(""))
                    && dates.add(LocalDate.parse(date)));
            rows.add(Map.of("country","DE", "city","Berlin", "center",CENTER,
                    "name","Goethe-Zertifikat", "level","B1", "date",date));
        }
        // Never silently accept a partial adult list or import a youth event.
        require(events.values().stream().allMatch(e -> "Jugendliche".equals(e.at("/audience/audienceType").asString(""))));
        return JSON.valueToTree(Map.of("items", rows, "count", rows.size()));
    }

    private static void require(boolean valid) {
        if (!valid) throw new IllegalArgumentException();
    }
}
