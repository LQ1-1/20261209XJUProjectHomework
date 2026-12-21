package com.examtracker;

import com.examtracker.security.AdminPrincipal;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@EnabledIfEnvironmentVariable(named = "EXAMTRACKER_TEST_DB", matches = "true")
@Transactional
class AssociationTest extends SessionFixture {
    @Test
    void writesRequireAdminAndUniqueActiveLink(@Autowired WebApplicationContext context) throws Exception {
        var mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        var user = user(new AdminPrincipal(accounts.superAdmin()));
        var url = "/api/v1/admin/geography/centers/" + center + "/exam-associations";
        var body = """
                {"typeId":%d,"sourceUrl":"https://example.org","verifiedAt":"2025-01-01T00:00:00Z","enabled":true}
                """.formatted(type);
        mvc.perform(post(url).with(csrf()).contentType("application/json").content(body)).andExpect(status().is4xxClientError());
        mvc.perform(post(url).with(user).with(csrf()).contentType("application/json").content(body))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.version").value(0));
        var id = db.queryForObject("SELECT id FROM center_exam_association WHERE center_id=?", Long.class, center);
        var disabled = body.replace("true", "false,\"version\":0");
        mvc.perform(put(url + "/" + id).with(user).with(csrf()).contentType("application/json").content(disabled))
                .andExpect(status().isOk()).andExpect(jsonPath("$.version").value(1));
        mvc.perform(get(url).with(user)).andExpect(jsonPath("$[0].enabled").value(false));
        mvc.perform(post(url).with(user).with(csrf()).contentType("application/json").content(body))
                .andExpect(status().isCreated());
        mvc.perform(post(url).with(user).with(csrf()).contentType("application/json").content(body))
                .andExpect(status().isConflict());
        mvc.perform(put(url + "/" + id).with(user).with(csrf()).contentType("application/json").content(disabled))
                .andExpect(status().isConflict());
    }
}
