package com.examtracker;

import com.examtracker.admin.AdminMapper;
import com.examtracker.exam.catalog.CatalogService;
import com.examtracker.exam.catalog.CatalogService.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.mock.web.MockHttpSession;
import java.util.Set;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@EnabledIfEnvironmentVariable(named = "EXAMTRACKER_TEST_DB", matches = "true")
@Transactional
class CatalogTest {
    @Autowired CatalogService catalog;
    @Autowired AdminMapper admins;
    @Autowired WebApplicationContext context;

    @Test
    void validatesTypesWithAndWithoutLevels() {
        var data = catalog.list(true);
        assertThat(data.brands()).extracting(Label::name)
                .containsExactlyInAnyOrder("Goethe", "IELTS", "TOEFL", "telc", "TOPIK", "TestDaF");
        assertThat(data.languages()).extracting(Language::code).contains("de", "en", "ko");
        var goethe = data.types().stream().filter(t -> t.name().equals("Goethe-Zertifikat")).findFirst().orElseThrow();
        var ielts = data.types().stream().filter(t -> t.name().equals("IELTS Academic")).findFirst().orElseThrow();
        assertThat(goethe.levelIds()).hasSize(6);
        assertThat(ielts.levelIds()).isEmpty();
        catalog.validateSelection(ielts.id(), null);
        catalog.validateSelection(goethe.id(), goethe.levelIds().getFirst());
        assertThatThrownBy(() -> catalog.validateSelection(ielts.id(), goethe.levelIds().getFirst()))
                .isInstanceOf(ResponseStatusException.class);
    }

    @Test
    void levelIsSharedAndDisablingLastLevelDoesNotCreateUngradedType() {
        long actor = admins.superAdmin().getId();
        var seed = catalog.list(true);
        var level = seed.levels().getFirst();
        var type = catalog.saveType(null, new TypeInput(seed.brands().getFirst().id(),
                seed.languages().getFirst().id(), "Isolated test", Set.of(level.id()), true, null), actor);
        assertThat(type.levelIds()).containsExactly(level.id());
        catalog.saveLevel(level.id(), new LabelInput(level.name(), false, level.version()), actor);
        assertThat(catalog.list(true).types()).extracting(Type::id).doesNotContain(type.id());
        assertThat(catalog.list(false).types()).extracting(Type::id).contains(type.id());
    }

    @Test
    void authenticatedWritesValidateVersionAndProtectDisabledBrands() throws Exception {
        var mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        var session = (MockHttpSession) mvc.perform(post("/api/v1/auth/login").with(csrf())
                        .param("username", admins.superAdmin().getUsername())
                        .param("password", System.getenv("SUPER_ADMIN_PASSWORD")))
                .andExpect(status().isNoContent()).andReturn().getRequest().getSession(false);
        var brand = catalog.list(true).brands().stream().filter(b -> b.name().equals("IELTS")).findFirst().orElseThrow();
        var path = "/api/v1/admin/catalog/brands/" + brand.id();
        String disable = """
                {"name":"IELTS","enabled":false,"version":%d}
                """.formatted(brand.version());
        mvc.perform(put(path).with(csrf()).session(session).contentType("application/json").content(disable))
                .andExpect(status().isOk()).andExpect(jsonPath("$.enabled").value(false));
        mvc.perform(get("/api/v1/public/catalog")).andExpect(status().isOk())
                .andExpect(jsonPath("$.types.length()").value(1))
                .andExpect(jsonPath("$.types[0].name").value("Goethe-Zertifikat"));
        mvc.perform(put(path).with(csrf()).session(session).contentType("application/json").content(disable))
                .andExpect(status().isConflict());
    }
}
