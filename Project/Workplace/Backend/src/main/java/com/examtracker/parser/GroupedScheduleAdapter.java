package com.examtracker.parser;

import com.examtracker.datasource.SourceData.Settings;

import java.util.ArrayList;
import java.util.List;

// Each date belongs to exactly one group. Labels are never carried over to adjacent groups.
final class GroupedScheduleAdapter {
    private GroupedScheduleAdapter() {}

    static List<SourceDocument> rows(SourceDocument root, Settings settings) {
        var rules = settings.rules();
        var groups = root.rows(rules.get("groups"));
        if (groups.size() > 2000) throw new IllegalArgumentException();
        var result = new ArrayList<SourceDocument>();
        for (var group : groups) {
            var rows = group.rows(rules.get("rows"));
            if (rows.isEmpty() || rows.size() + result.size() > 2000) throw new IllegalArgumentException();
            for (var row : rows) {
                if (row instanceof SourceDocument.Html html && group instanceof SourceDocument.Html parent
                        && (html.element() == parent.element()
                        || html.element().parent().closest(rules.get("groups")) != parent.element()))
                    throw new IllegalArgumentException();
                result.add(new GroupRow(group,row));
            }
        }
        return result;
    }

    // Unprefixed fields stay on the date row.
    private record GroupRow(SourceDocument parent, SourceDocument row) implements SourceDocument {
        @Override public String value(String path) {
            if (path != null && path.startsWith("group:")) return parent.value(path.substring(6));
            return row.value(path);
        }
        @Override public boolean marker(String path) {
            return path != null && path.startsWith("group:") ? parent.marker(path.substring(6)) : row.marker(path);
        }
        @Override public List<? extends SourceDocument> rows(String path) { return row.rows(path); }
        @Override public boolean blocked() { return row.blocked(); }
    }
}
