package com.examtracker.datasource.adapter;

import com.examtracker.datasource.SourceData.Settings;
import org.jsoup.nodes.Element;
import tools.jackson.databind.JsonNode;

public interface ScheduleAdapter {
    final class MissingSchedule extends IllegalArgumentException {}

    boolean supports(Settings settings, String brand, String type);
    JsonNode extract(Element doc, Settings settings);

    static ScheduleAdapter named(String name) {
        if (GoetheDates.GOETHE_DATES.name().equals(name)) return GoetheDates.GOETHE_DATES;
        if (BerlinB1Adapter.GOETHE_DE_BERLIN_B1.name().equals(name)) return BerlinB1Adapter.GOETHE_DE_BERLIN_B1;
        return SingaporeAdapter.valueOf(name);
    }
}
