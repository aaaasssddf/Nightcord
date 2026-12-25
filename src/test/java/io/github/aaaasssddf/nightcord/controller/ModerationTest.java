package io.github.aaaasssddf.nightcord.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.aaaasssddf.nightcord.repository.CommentRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashMap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@ActiveProfiles("test")
@AutoConfigureMockMvc
@Transactional
class ModerationTest {
    private static final String ADMIN = "/api/admin/comments";
    private static final String COMMENTS = "/api/sites/Twilight/pages/post/comments";
    private static final String ARTALK = "/api/v2/comments?page_key=post";

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired CommentRepository comments;
    @Autowired JdbcTemplate jdbc;

    private JsonNode read(ResultActions actions) throws Exception {
        return json.readTree(actions.andReturn().getResponse().getContentAsByteArray());
    }

    private ResultActions submit(String text, String parent) throws Exception {
        var body = new HashMap<String, String>();
        body.put("nickname", "guest");
        body.put("content", text);
        body.put("parentId", parent);
        return mvc.perform(post(COMMENTS).contentType("application/json").content(json.writeValueAsBytes(body)));
    }

    private String create(String text, String parent) throws Exception {
        return read(submit(text, parent).andExpect(status().isCreated())).get("id").asText();
    }

    private ResultActions action(String id, String operation) throws Exception {
        return mvc.perform(patch(ADMIN + "/{id}/{operation}", id, operation));
    }

    private String publish(String text, String parent) throws Exception {
        String id = create(text, parent);
        action(id, "approve").andExpect(status().isOk());
        return id;
    }

    @Test
    void managementRoutesRequireAuthentication() throws Exception {
        String id = create("private", null);
        mvc.perform(get(ADMIN + "?status=ALL")).andExpect(status().isUnauthorized());
        for (String operation : new String[]{"approve", "reject", "spam", "pin", "unpin", "restore"}) {
            action(id, operation).andExpect(status().isUnauthorized());
        }
        mvc.perform(delete(ADMIN + "/{id}", id)).andExpect(status().isUnauthorized());
    }

    @Test
    @WithMockUser
    void ordinaryAccountCannotReadOrModerate() throws Exception {
        mvc.perform(get(ADMIN)).andExpect(status().isForbidden());
        action("example", "approve").andExpect(status().isForbidden());
        mvc.perform(delete(ADMIN + "/example")).andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void filtersModerationQueueAndDistinguishesSpamFromRejection() throws Exception {
        String id = create("first", null);
        String other = create("second", null);
        action(id, "reject").andExpect(jsonPath("$.status").value("REJECTED"));
        mvc.perform(get(ADMIN)).andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(other)).andExpect(jsonPath("$[0].uploadToken").doesNotExist());
        action(other, "spam").andExpect(jsonPath("$.status").value("SPAM"));
        mvc.perform(get(ADMIN + "?status=rejected&siteKey=Twilight&articleId=post"))
                .andExpect(jsonPath("$[0].siteKey").value("Twilight"))
                .andExpect(jsonPath("$[0].articleId").value("post"))
                .andExpect(jsonPath("$[0].id").value(id));
        mvc.perform(get(ADMIN + "?status=SPAM&articleId=other")).andExpect(jsonPath("$").isEmpty());
        mvc.perform(get(ADMIN + "?status=ALL&siteKey=other")).andExpect(jsonPath("$").isEmpty());
        mvc.perform(get(ADMIN + "?status=ALL&page=2&limit=1")).andExpect(jsonPath("$.length()").value(1));
        mvc.perform(get(ADMIN + "?status=invalid")).andExpect(status().isBadRequest());
        mvc.perform(get(ADMIN + "?page=0")).andExpect(status().isBadRequest());
        action(id, "restore").andExpect(jsonPath("$.status").value("PENDING"));
        action(other, "restore").andExpect(jsonPath("$.status").value("PENDING"));
        mvc.perform(get(COMMENTS)).andExpect(jsonPath("$").isEmpty());
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void staleApprovalCannotSkipReviewOfChanges() throws Exception {
        String id = create("review", null);
        action(id, "spam").andExpect(jsonPath("$.version").value(1));
        action(id, "restore").andExpect(jsonPath("$.version").value(2));
        mvc.perform(patch(ADMIN + "/{id}/approve?expectedVersion=0", id)).andExpect(status().isBadRequest());
        mvc.perform(get(COMMENTS)).andExpect(jsonPath("$").isEmpty());
        mvc.perform(patch(ADMIN + "/{id}/approve?expectedVersion=2", id))
                .andExpect(jsonPath("$.status").value("APPROVED")).andExpect(jsonPath("$.version").value(3));
        action(id, "approve").andExpect(jsonPath("$.version").value(3));
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void hidesOnlyAffectedBranchAndDoesNotResurrectDeletedDescendants() throws Exception {
        String root = publish("root", null);
        String child = publish("child", root);
        String nested = publish("nested", child);
        String deleted = publish("discard", nested);
        String sibling = publish("sibling", root);
        long number = comments.findView(nested).publicId();
        assertThat(comments.lineage(nested).depth()).isEqualTo(3);
        mvc.perform(delete(ADMIN + "/{id}", deleted)).andExpect(jsonPath("$.status").value("DELETED"));
        action(child, "spam").andExpect(status().isOk());
        assertThat(comments.isVisible(sibling)).isTrue();
        assertThat(comments.isVisible(nested)).isFalse();
        mvc.perform(get(COMMENTS)).andExpect(jsonPath("$.length()").value(2));
        mvc.perform(get(ARTALK)).andExpect(jsonPath("$.count").value(2))
                .andExpect(jsonPath("$.comments.length()").value(2));
        mvc.perform(get(ARTALK + "&flat_mode=true")).andExpect(jsonPath("$.comments.length()").value(2));
        mvc.perform(get("/api/v2/comments/{number}", number)).andExpect(status().isNotFound());
        mvc.perform(get("/api/comment?type=count&url=post")).andExpect(jsonPath("$.data[0]").value(2));
        submit("blocked", nested).andExpect(status().isBadRequest());
        action(child, "approve").andExpect(status().isOk());
        mvc.perform(get("/api/v2/comments/{number}", number)).andExpect(status().isOk());
        mvc.perform(delete(ADMIN + "/{id}", root)).andExpect(status().isOk());
        mvc.perform(get(ARTALK)).andExpect(jsonPath("$.count").value(0));
        action(root, "approve").andExpect(status().isBadRequest());
        action(root, "restore").andExpect(jsonPath("$.status").value("PENDING"));
        mvc.perform(get(COMMENTS)).andExpect(jsonPath("$").isEmpty());
        action(root, "approve").andExpect(status().isOk());
        mvc.perform(get(COMMENTS)).andExpect(jsonPath("$.length()").value(4));
        assertThat(comments.isVisible(deleted)).isFalse();
        assertThat(comments.isVisible(nested)).isTrue();
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void pinsOnlyApprovedRootsBeforeApplyingPageBoundaries() throws Exception {
        String first = publish("first", null);
        String second = publish("second", null);
        String child = publish("child", first);
        action(child, "pin").andExpect(status().isBadRequest());
        action(create("pending", null), "pin").andExpect(status().isBadRequest());
        action(first, "pin").andExpect(jsonPath("$.pinned").value(true));
        mvc.perform(get(ARTALK + "&limit=1")).andExpect(jsonPath("$.comments[0].content").value("first"))
                .andExpect(jsonPath("$.comments[0].is_pinned").value(true));
        mvc.perform(get(ARTALK + "&limit=1&offset=1")).andExpect(jsonPath("$.comments[0].content").value("second"));
        action(first, "unpin").andExpect(jsonPath("$.pinned").value(false));
        action(second, "pin").andExpect(status().isOk());
        mvc.perform(get(COMMENTS)).andExpect(jsonPath("$[0].id").value(second));
        mvc.perform(get("/api/comment?path=post&pageSize=1&sortBy=insertedAt_asc"))
                .andExpect(jsonPath("$.data.data[0].sticky").value(true))
                .andExpect(jsonPath("$.data.data[0].objectId").value(second));
        action(second, "reject").andExpect(jsonPath("$.pinned").value(false));
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void cursorKeepsTiedTimesTogetherAndShowsPinnedRootsOnlyOnce() throws Exception {
        String pinned = publish("top", null);
        action(pinned, "pin").andExpect(status().isOk());
        publish("a", null);
        publish("b", null);
        String last = publish("old", null);
        jdbc.update("UPDATE comments SET created_at = CASE WHEN id = ? THEN 1 ELSE 2 END", last);
        mvc.perform(post("/api/twikoo").contentType("application/json").content("""
                {"event":"COMMENT_GET","url":"post","limit":1}
                """)).andExpect(jsonPath("$.data[0].top").value(true))
                .andExpect(jsonPath("$.data.length()").value(3)).andExpect(jsonPath("$.more").value(true));
        mvc.perform(post("/api/twikoo").contentType("application/json").content("""
                {"event":"COMMENT_GET","url":"post","limit":1,"before":2}
                """)).andExpect(jsonPath("$.data.length()").value(1)).andExpect(jsonPath("$.more").value(false))
                .andExpect(jsonPath("$.data[0].id").value(last));
    }
}
