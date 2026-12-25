package io.github.aaaasssddf.nightcord.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@ActiveProfiles("test")
@AutoConfigureMockMvc
@Transactional
class CommentImportTest {
    private static final String PATH = "/api/admin/imports/comments";
    private static final String BATCH = """
            {"siteKey":"old","comments":[
              {"externalId":"child","articleId":"page","nickname":"Bob","content":"Reply","parentExternalId":"top"},
              {"externalId":"top","articleId":"page","nickname":"Alice","content":"Old comment",
               "createdAt":"2020-06-01T00:00:00Z","status":"APPROVED"}
            ]}
            """;

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper json;

    private ResultActions send(String body) throws Exception {
        return mvc.perform(post(PATH).contentType("application/json").content(body));
    }

    private JsonNode read(ResultActions request) throws Exception {
        return json.readTree(request.andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray());
    }

    @Test
    void onlyAdministratorsMayImport() throws Exception {
        send(BATCH).andExpect(status().isUnauthorized());
        mvc.perform(post(PATH).with(user("guest")).contentType("application/json").content(BATCH))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void previewsWithoutCreatingAnythingThenImportsChildFirstAndSkipsReplay() throws Exception {
        send(BATCH.replace("\"siteKey\"", "\"dryRun\":true,\"siteKey\""))
                .andExpect(status().isOk()).andExpect(jsonPath("$.wouldImport").value(2))
                .andExpect(jsonPath("$.imported").value(0)).andExpect(jsonPath("$.ids").isEmpty());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM sites WHERE site_key = 'old'", Integer.class)).isZero();
        JsonNode result = read(send(BATCH).andExpect(jsonPath("$.imported").value(2)));
        String top = result.at("/ids/top").asText();
        String child = result.at("/ids/child").asText();
        assertThat(jdbc.queryForObject("SELECT parent_id FROM comments WHERE id = ?", String.class, child)).isEqualTo(top);
        assertThat(jdbc.queryForObject("SELECT upload_token_hash FROM comments WHERE id = ?", String.class, child)).isNull();
        assertThat(jdbc.queryForObject("SELECT created_at FROM comments WHERE id = ?", Long.class, top))
                .isEqualTo(Instant.parse("2020-06-01T00:00:00Z").toEpochMilli());
        mvc.perform(get("/api/v2/comments?site_name=old&page_key=page"))
                .andExpect(jsonPath("$.count").value(1)).andExpect(jsonPath("$.comments[0].id").isNumber());
        mvc.perform(patch("/api/admin/comments/{id}/approve", child)).andExpect(status().isOk());
        send(BATCH).andExpect(jsonPath("$.ids.child").value(child))
                .andExpect(jsonPath("$.imported").value(0)).andExpect(jsonPath("$.skipped").value(2));
        mvc.perform(get("/api/v2/comments?site_name=old&page_key=page")).andExpect(jsonPath("$.count").value(2));
        send(BATCH.replace("Old comment", "changed")).andExpect(status().isConflict());
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void resolvesPreviousBatchOnlyUnderIdenticalSiteSourceAndArticle() throws Exception {
        String top = read(send(BATCH)).at("/ids/top").asText();
        String reply = """
                {"siteKey":"old","source":"nightcord","comments":[
                  {"externalId":"next","articleId":"page","parentId":"child","rootId":"top",
                   "nickname":"C","content":"Nested reply","status":"APPROVED"}]}
                """;
        String id = read(send(reply)).at("/ids/next").asText();
        assertThat(jdbc.queryForObject("SELECT root_id FROM comments WHERE id = ?", String.class, id)).isEqualTo(top);
        mvc.perform(get("/api/v2/comments?site_name=old&page_key=page")).andExpect(jsonPath("$.count").value(1));
        send(reply.replace("nightcord", "other")).andExpect(status().isBadRequest());
        send(reply.replace("old", "another")).andExpect(status().isBadRequest());
        send(reply.replace("next", "bad").replace("page", "other")).andExpect(status().isBadRequest());
        send(reply.replace("next", "bad").replace("top", "other")).andExpect(status().isBadRequest());
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void mapsArtalkWalineAndTwikooFieldsWithoutPublishingHiddenData() throws Exception {
        var result = read(send("""
                {"siteKey":"legacy","format":"artalk","comments":[
                  {"id":"2","rid":1,"page_key":"x","nick":"Joe","content":"Later","is_pending":"true"},
                  {"id":1,"rid":"0","page_key":"x","nick":"Ann","content":"Hi","is_pending":"false",
                   "created_at":"2020-06-01 08:00:00 +0800"}
                ]}
                """));
        assertThat(jdbc.queryForObject("SELECT created_at FROM comments WHERE id = ?", Long.class,
                result.at("/ids/1").asText())).isEqualTo(Instant.parse("2020-06-01T00:00:00Z").toEpochMilli());
        send("""
                {"siteKey":"legacy","format":"waline","comments":[
                  {"objectId":"1","url":"x","nick":"Helper","comment":"<b>Plain</b>","status":"approved",
                   "children":[{"objectId":"2","pid":"1","rid":"1","nick":"N","comment":"hidden","status":"waiting"}]}
                ]}
                """).andExpect(status().isOk()).andExpect(jsonPath("$.imported").value(2));
        send("""
                {"siteKey":"legacy","format":"twikoo","comments":[
                  {"_id":{"$oid":"1"},"url":"x","nick":"Alice","comment":"<p>AAA</p>","isSpam":false},
                  {"_id":"2","pid":"1","rid":"1","url":"x","nick":"Bob","comment":"bad","isSpam":true}
                ]}
                """).andExpect(status().isOk()).andExpect(jsonPath("$.imported").value(2));
        mvc.perform(get("/api/v2/comments?site_name=legacy&page_key=x"))
                .andExpect(jsonPath("$.count").value(3)).andExpect(jsonPath("$.roots_count").value(3));
        mvc.perform(get("/api/admin/comments?siteKey=legacy&status=SPAM")).andExpect(jsonPath("$[0].content").value("bad"));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM comments WHERE content = 'Plain'", Integer.class)).isOne();
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void rejectsInvalidGraphsFieldsAndOversizedInput() throws Exception {
        send(BATCH.replace("\"top\",\"articleId\"", "\"top\",\"parentId\":\"child\",\"articleId\""))
                .andExpect(status().isBadRequest());
        send(BATCH.replace("child", "top")).andExpect(status().isBadRequest());
        send(BATCH.replace("APPROVED", "bogus")).andExpect(status().isBadRequest());
        send(BATCH.replace("\"siteKey\"", "\"dryRun\":\"false\",\"siteKey\"")).andExpect(status().isBadRequest());
        send(BATCH.replace("Old comment", "a".repeat(10001))).andExpect(status().isBadRequest());
        send(BATCH.replace("Old comment", "a".repeat(4 * 1024 * 1024))).andExpect(status().isPayloadTooLarge());
        send(BATCH + BATCH).andExpect(status().isBadRequest());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM sites WHERE site_key = 'old'", Integer.class)).isZero();
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void previewsFiveHundredUnorderedRepliesAndRejectsTheNextOne() throws Exception {
        var request = json.createObjectNode().put("siteKey", "deep").put("dryRun", true);
        var rows = request.putArray("comments");
        for (int n = 500; n > 0; n--) {
            rows.addObject().put("id", n).put("parentId", n - 1).put("articleId", "post")
                    .put("nickname", "Guest").put("content", "Hello");
        }
        send(request.toString()).andExpect(status().isOk()).andExpect(jsonPath("$.wouldImport").value(500));
        rows.addObject().put("id", 501).put("articleId", "post").put("nickname", "N").put("content", "Hi");
        send(request.toString()).andExpect(status().isBadRequest());
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void databaseFailureRollsBackBothCommentsAndAllNewMappings() throws Exception {
        jdbc.execute("""
                CREATE TEMP TRIGGER fail_import BEFORE INSERT ON comment_imports
                WHEN NEW.external_id = 'child' BEGIN SELECT RAISE(ABORT, 'test-only failure'); END
                """);
        try {
            var failed = send(BATCH).andExpect(jsonPath("$.message").exists()).andReturn().getResponse();
            assertThat(failed.getStatus()).isIn(409, 500);
            assertThat(failed.getContentAsString()).doesNotContain("test-only failure");
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM sites WHERE site_key = 'old'", Integer.class)).isZero();
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM comment_imports WHERE external_id = 'top'", Integer.class)).isZero();
        } finally {
            jdbc.execute("DROP TRIGGER temp.fail_import");
        }
    }
}
