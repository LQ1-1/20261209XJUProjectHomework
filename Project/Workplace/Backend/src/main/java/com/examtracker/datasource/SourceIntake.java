package com.examtracker.datasource;

import com.examtracker.admin.AdminMapper;
import com.examtracker.datasource.adapter.GoetheExamPage;
import com.examtracker.security.AdminPrincipal;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.net.URI;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

import static com.examtracker.datasource.SourceData.*;

@RestController
@RequestMapping("/api/v1/admin/sources/links")
@RequiredArgsConstructor
class SourceIntake {
    private final SourceMapper db;
    private final SourceService plans;
    private final AdminMapper audit;
    private static final Pattern REGION = Pattern.compile("^/ins/([a-z]{2})(?:/|$)", Pattern.CASE_INSENSITIVE);

    record Link(@NotBlank @Size(max=1024) String url) {}
    record Receipt(long sourceId, boolean duplicate) {}
    record Item(long sourceId, String url, String name, Long planId, String state, Instant updatedAt) {}

    @GetMapping
    List<Item> list() { return db.links(); }

    // Re-submitting a waiting link can now match a new template. Never replace an existing plan.
    @PostMapping
    @Transactional
    public Receipt submit(@Valid @RequestBody Link link, @AuthenticationPrincipal AdminPrincipal actor) {
        String url = normalize(link.url().strip());
        db.ensureCitation(url);
        long id = db.citationId(url);
        boolean duplicate = db.known(id);
        if (!duplicate) {
            db.submit(id, actor.id());
            audit.log(actor.id(), "SOURCE_SUBMIT", id);
        }
        if (!db.hasPlan(id)) createMatchedDraft(url, actor.id());
        return new Receipt(id, duplicate);
    }

    private void createMatchedDraft(String url, long actor) {
        var region = REGION.matcher(URI.create(url).getPath());
        if (!region.find()) return;
        var pairs = db.candidates(region.group(1).toUpperCase(Locale.ROOT));
        if (pairs.size() != 1) return;
        var pair = pairs.getFirst();
        var available = plans.available(pair.countryId(), pair.typeId());
        var matches = available.stream().filter(t -> url.equals(t.defaults().requestUrl())).toList();
        var page = GoetheExamPage.from(url);
        if (matches.isEmpty() && page != null) {
            matches = available.stream().filter(t -> t.id().equals(GoetheExamPage.templateId(page.country()))).toList();
        }
        if (matches.size() != 1) return;
        var template = matches.getFirst();
        var scope = db.byPair(pair.countryId(), pair.typeId());
        if (scope == null) {
            // A new disabled scope would hide existing manually published dates via public_citation.
            if (db.hasPublicDates(pair.countryId(), pair.typeId())) return;
            scope = plans.saveScope(new ScopeInput(pair.countryId(), pair.typeId(), null, false, null), actor);
        }
        String name = "Goethe-Institut · " + pair.country() + (page == null ? "" : " · " + page.level());
        var draft = new Draft(name, null, template.id(), template.version(), null);
        plans.create(new Create(scope.id(), url, draft), actor);
    }

    static String normalize(String input) {
        SourceTemplates.checkUrl(input);
        var uri = URI.create(input);
        String host = uri.getHost().toLowerCase(Locale.ROOT);
        if ((!host.equals("www.goethe.de") && !host.equals("goethe.de")) || uri.getPort() != -1)
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_CONTENT);
        String path = uri.normalize().getRawPath();
        String url = "https://www.goethe.de" + path + (uri.getRawQuery() == null ? "" : "?" + uri.getRawQuery());
        if (url.length() > 1024) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        var region = REGION.matcher(URI.create(url).getPath());
        if (region.find() && region.group(1).equalsIgnoreCase("cn"))
            throw new ResponseStatusException(HttpStatus.CONFLICT);
        return url;
    }
}
