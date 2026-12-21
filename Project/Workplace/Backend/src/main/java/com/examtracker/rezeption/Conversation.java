package com.examtracker.rezeption;

import com.examtracker.common.SupportedScope;
import com.examtracker.exam.catalog.CatalogService;
import com.examtracker.exam.session.PublicSchedule;
import com.examtracker.geography.GeographyService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.*;
import java.util.*;
import static com.examtracker.rezeption.Conditions.*;
import static com.examtracker.rezeption.IntentModel.*;

@Service
@RequiredArgsConstructor
class Conversation {
    private final CatalogService catalog;
    private final GeographyService geography;
    private final SupportedScope scope;
    private final PublicSchedule schedule;
    private final Clock clock;

    record Center(long centerId, String name, long cityId, String cityName, long countryId, String countryName,
                  String officialUrl, String sessionAvailability, PublicSchedule.Evidence evidence) {}

    @Transactional(readOnly = true, timeout = 2)
    public Map<String,Object> answer(Intent i, String message, String uiLocale, ZoneId zone, Context context) {
        boolean zh = (i.language().isBlank() ? uiLocale : i.language()).equals("zh-CN");
        if (i.action() == Action.RESET) {
            var reset = new LinkedHashMap<String,Object>();
            reset.put("kind","RESET");
            reset.put("message",zh ? "查询条件已清除。" : "Search cleared.");
            reset.put("context",null);
            return reset;
        }
        var c = new Conditions(catalog.active(),geography.publicFilters(),zh ? Locale.CHINESE : Locale.ENGLISH,context);
        if (i.action() == Action.OUT_OF_SCOPE)
            return reply("OUT_OF_SCOPE",zh ? "此信息不在收录范围内，报名资格和考位请以官方报名渠道为准。"
                    : "This information is outside our coverage. Check the official registration site for eligibility and seats.",c,c.pending);
        c.merge(i,message,LocalDate.now(clock.withZone(zone)));
        if (c.type == null) {
            var options = c.types().stream().map(t -> new Option(t.id(),t.name())).toList();
            if (c.brand == null) return ask(c,Field.EXAM,zh ? "你想查哪项考试？" : "Which exam?",options);
            return ask(c,Field.TYPE,zh ? "请选择具体考试类别。" : "Which exam category?",options);
        }
        if (!c.type.levelIds().isEmpty() && c.level == null)
            return ask(c,Field.LEVEL,zh ? "请选择考试等级。" : "Which level?",
                    c.levels().stream().map(l -> new Option(l.id(),l.name())).toList());
        if (c.missingPlace != null || c.country == null)
            return ask(c,c.missingPlace == null ? Field.PLACE : c.missingPlace,
                    c.places.isEmpty() ? (zh ? "请提供国家或城市，或尝试其他拼写。" : "Which country or city? Try another spelling.")
                            : (zh ? "请选择具体地点。" : "Which location?"),c.places);
        if (!scope.includes(c.country.id(), c.type.id())) throw new IllegalArgumentException();
        if (c.unresolved != null)
            return ask(c,Field.DATE,zh ? "你指的是考试日期还是报名开始日期？" : "Exam dates or registration opening dates?",
                    List.of(new Option(1,zh ? "考试日期" : "Exam dates"),new Option(2,zh ? "报名开始日期" : "Registration opening dates")));
        var q = c.query();
        if (c.goal == Action.EXAMS) {
            var result = schedule.exams(q);
            if (result.total() > 0) {
                var out = reply("EXAMS",c.registrationDates == null ? (zh ? "符合条件的场次如下。" : "Matching exam sessions.")
                        : (zh ? "以下为已记录的报名开始时间，能否报名请以官方渠道为准。"
                        : "These are recorded opening dates. Check registration availability with the provider."),c,null);
                out.put("items",result.items());
                out.put("total",result.total());
                out.put("page",result.page());
                out.put("size",result.size());
                return out;
            }
        }
        var cities = new HashMap<Long,String>();
        c.geo.cities().forEach(city -> cities.put(city.id(), city.names().display(c.locale)));
        var sites = schedule.centers(q).stream().map(s -> new Center(s.centerId(),s.name(),s.cityId(),
                cities.get(s.cityId()),c.country.id(),c.country.names().display(c.locale),s.officialUrl(),
                s.sessionAvailability(),s.evidence())).toList();
        if (!sites.isEmpty()) {
            var out = reply("CENTERS",c.goal == Action.EXAMS
                    ? (zh ? "没有匹配场次，以下考点有可核验依据。" : "No matching sessions. These centres have supporting evidence.")
                    : (zh ? "已确认以下考点。" : "Verified exam centres."),c,null);
            out.put("items",sites);
            return out;
        }
        var out = reply("EMPTY",zh ? "暂无匹配场次，也未查到可确认的考点。" : "No matching sessions or confirmed centres.",c,null);
        if (c.examDates != null || c.registrationDates != null)
            out.put("suggestion",zh ? "移除日期限制" : "Remove date filters");
        else if (c.city != null) out.put("suggestion",c.country.names().display(c.locale));
        return out;
    }

    private Map<String,Object> ask(Conditions c, Field field, String message, List<Option> options) {
        var result = reply("CLARIFY",message,c,field);
        result.put("field",field);
        result.put("options",options);
        return result;
    }

    private Map<String,Object> reply(String kind, String message, Conditions c, Field pending) {
        var result = new LinkedHashMap<String,Object>();
        result.put("kind",kind);
        result.put("message",message);
        result.put("context",new Context(c.query(),c.goal,pending,c.unresolved,c.missingPlace));
        if (pending == null && !kind.equals("OUT_OF_SCOPE")) result.put("query",c.query());
        return result;
    }
}
