package com.examtracker.datasource.adapter;

import com.examtracker.datasource.SourceData.Settings;
import org.jsoup.nodes.Element;
import tools.jackson.databind.JsonNode;

public interface ScheduleAdapter {
    boolean supports(Settings settings, String brand, String type);
    JsonNode extract(Element doc);

    static ScheduleAdapter named(String name) {
        if (BerlinB1Adapter.GOETHE_DE_BERLIN_B1.name().equals(name)) return BerlinB1Adapter.GOETHE_DE_BERLIN_B1;
        return SingaporeAdapter.valueOf(name);
    }
}
