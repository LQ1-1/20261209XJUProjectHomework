package com.examtracker;

import com.examtracker.admin.AdminMapper;
import com.examtracker.admin.AdminService;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.UUID;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.server.ResponseStatusException;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@EnabledIfEnvironmentVariable(named = "EXAMTRACKER_TEST_DB", matches = "true")
@Transactional
class AdminAccessTest {
    @Autowired AdminMapper mapper;
    @Autowired AdminService accounts;
    @Autowired WebApplicationContext context;
    MockMvc mvc;

    @BeforeEach
    void prepare() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    private MockHttpSession login(String username, String password) throws Exception {
        return (MockHttpSession) mvc.perform(post("/api/v1/auth/login").with(csrf())
                        .param("username", username).param("password", password))
                .andExpect(status().isNoContent()).andReturn().getRequest().getSession(false);
    }

    @Test
    void servletErrorDispatchPreservesValidationStatus() throws Exception {
        // MockMvc does not run the container's second dispatch to /error.
        var base = "http://127.0.0.1:" + context.getEnvironment().getRequiredProperty("local.server.port");
        try (var client = HttpClient.newHttpClient()) {
            var request = HttpRequest.newBuilder(URI.create(base + "/api/v1/public/exams?page=0")).build();
            assertThat(client.send(request, HttpResponse.BodyHandlers.discarding()).statusCode()).isEqualTo(400);
        }
        mvc.perform(get("/error")).andExpect(status().isUnauthorized());
    }

    @Test
    void goetheLinksAndCatalog() throws Exception {
        var session = login(mapper.superAdmin().getUsername(), System.getenv("SUPER_ADMIN_PASSWORD"));
        String links = "/api/v1/admin/sources/links";
        mvc.perform(get("/api/v1/admin/catalog/supported").session(session))
                .andExpect(status().isOk()).andExpect(jsonPath("$.types.length()").value(1))
                .andExpect(jsonPath("$.types[0].name").value("Goethe-Zertifikat"));
        mvc.perform(post(links).session(session).with(csrf()).contentType("application/json")
                .content("{\"url\":\"https://www.goethe.de/ins/sg/en/kur/prf/anm.html\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.duplicate").value(false));
        mvc.perform(get(links).session(session)).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].state").value("DRAFT")).andExpect(jsonPath("$[0].planId").isNumber());
    }

    @Test
    void authenticationAndCsrfRequired() throws Exception {
        mvc.perform(get("/api/v1/auth/csrf")).andExpect(status().isOk()).andExpect(jsonPath("$.token").isNotEmpty());
        mvc.perform(post("/api/v1/auth/login")).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/admin/accounts")).andExpect(status().isUnauthorized());
    }

    @Test
    void bootstrapDoesNotReplaceCredentialsOrExposeHash() throws Exception {
        var owner = mapper.superAdmin();
        accounts.bootstrap("other", UUID.randomUUID().toString());
        assertThat(mapper.superAdmin().getPasswordHash()).isEqualTo(owner.getPasswordHash());
        var session = login(owner.getUsername(), System.getenv("SUPER_ADMIN_PASSWORD"));
        mvc.perform(get("/api/v1/admin/accounts").session(session))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].passwordHash").doesNotExist());
        assertThatThrownBy(() -> accounts.setEnabled(owner.getId(), owner.getId(), owner.getVersion(), false))
                .isInstanceOf(ResponseStatusException.class);
    }

    @Test
    void staleAdminChangesAndIncompleteRequestsCannotDisableAnAccount() throws Exception {
        var owner = mapper.superAdmin();
        var admin = accounts.create(owner.getId(), "versiontest", UUID.randomUUID().toString());
        var session = login(owner.getUsername(), System.getenv("SUPER_ADMIN_PASSWORD"));
        String url = "/api/v1/admin/accounts/" + admin.id();
        mvc.perform(patch(url).session(session).with(csrf()).contentType("application/json")
                        .content("{}")).andExpect(status().isBadRequest());
        accounts.reset(owner.getId(), admin.id(), admin.version(), UUID.randomUUID().toString());
        mvc.perform(patch(url).session(session).with(csrf()).contentType("application/json")
                        .content("{\"version\":0,\"enabled\":false}")).andExpect(status().isConflict());
        assertThat(mapper.selectById(admin.id()).isEnabled()).isTrue();
    }

    @Test
    void ordinaryAdminCannotManageAccountsAndDisableRevokesSession() throws Exception {
        var owner = mapper.superAdmin().getId();
        String temporary = UUID.randomUUID().toString();
        var admin = accounts.create(owner, "tester", temporary);
        var session = login(admin.username(), temporary);
        mvc.perform(get("/api/v1/auth/me").session(session)).andExpect(jsonPath("$.mustChangePassword").value(true));
        var replacement = UUID.randomUUID().toString();
        accounts.change(admin.id(), admin.version(), temporary, replacement);
        mvc.perform(get("/api/v1/auth/me").session(session)).andExpect(status().isUnauthorized());
        session = login(admin.username(), replacement);
        mvc.perform(get("/api/v1/admin/accounts").session(session)).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/admin/dashboard").session(session)).andExpect(status().isOk());
        mvc.perform(get("/api/v1/admin/logs").session(session)).andExpect(status().isOk());
        mvc.perform(get("/api/v1/admin/settings/retention").session(session)).andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/admin/settings/retention/cleanup").with(csrf()).session(session))
                .andExpect(status().isForbidden());
        accounts.setEnabled(owner, admin.id(), admin.version() + 1, false);
        mvc.perform(get("/api/v1/auth/me").session(session)).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/auth/login").with(csrf()).param("username", admin.username())
                .param("password", replacement)).andExpect(status().isUnauthorized());
    }

    @Test
    void authenticationEventsDoNotExposeSubmittedValuesAndSettingsAreVersioned() throws Exception {
        var owner = mapper.superAdmin();
        var url = "/api/v1/admin/settings/retention";
        String marker = UUID.randomUUID().toString();
        var failedSession = new MockHttpSession(context.getServletContext(),UUID.randomUUID().toString());
        mvc.perform(get("/api/v1/admin/dashboard")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/auth/login").session(failedSession).with(csrf()).param("username",marker)
                .param("password",marker)).andExpect(status().isUnauthorized());
        var session = login(owner.getUsername(),System.getenv("SUPER_ADMIN_PASSWORD"));
        var failed = mvc.perform(get("/api/v1/admin/logs").session(session)
                .param("category","LOGIN").param("status","FAILED"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].action").value("LOGIN"))
                .andReturn().getResponse().getContentAsString();
        assertThat(failed).doesNotContain(marker,failedSession.getId());
        mvc.perform(get("/api/v1/admin/logs").session(session).param("size","0")).andExpect(status().isBadRequest());
        var policy = mvc.perform(get(url).session(session)).andExpect(status().isOk())
                .andExpect(jsonPath("$.manualIntervalDays").value(30)).andReturn().getResponse().getContentAsString();
        mvc.perform(put(url).session(session).contentType("application/json").content(policy))
                .andExpect(status().isForbidden());
        mvc.perform(put(url).session(session).with(csrf()).contentType("application/json")
                .content(policy.replace("Asia/Shanghai","invalid")))
                .andExpect(status().isBadRequest());
        mvc.perform(put(url).session(session).with(csrf()).contentType("application/json")
                .content(policy.replace("Asia/Shanghai","Europe/Berlin")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.scheduleZone").value("Europe/Berlin"));
        mvc.perform(put(url).session(session).with(csrf()).contentType("application/json").content(policy))
                .andExpect(status().isConflict());
        mvc.perform(post("/api/v1/auth/logout").session(session).with(csrf())).andExpect(status().isNoContent());
        var next = login(owner.getUsername(),System.getenv("SUPER_ADMIN_PASSWORD"));
        mvc.perform(get("/api/v1/admin/logs").session(next).param("category","LOGIN")
                .param("actorId",owner.getId().toString()).param("action","LOGOUT"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].status").value("SUCCESS"));
    }
}
