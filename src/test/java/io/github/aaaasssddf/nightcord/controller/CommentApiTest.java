package io.github.aaaasssddf.nightcord.controller;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@ActiveProfiles("test")
@AutoConfigureMockMvc
@Transactional
class CommentApiTest {
    @Autowired
    MockMvc mvc;

    @Test
    void publishesPendingCommentAndListsItAfterApproval() throws Exception {
        String body = """
                {
                  "nickname": "Alice",
                  "email": "alice@example.com",
                  "content": "First comment"
                }
                """;

        mvc.perform(get("/api/sites/blog/pages/article-api/comments"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isEmpty());

        String response = mvc.perform(post("/api/sites/blog/pages/article-api/comments")
                        .contentType("application/json")
                        .content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andReturn()
                .getResponse()
                .getContentAsString();

        String id = response.replaceAll(".*\\\"id\\\":\\\"([^\\\"]+)\\\".*", "$1");

        mvc.perform(get("/api/sites/blog/pages/article-api/comments"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isEmpty());

        mvc.perform(patch("/api/admin/comments/{id}/approve", id)
                        .with(httpBasic("test-admin", "test-only-not-for-deployment")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("APPROVED"));

        mvc.perform(get("/api/sites/blog/pages/article-api/comments"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].nickname").value("Alice"))
                .andExpect(jsonPath("$[0].content").value("First comment"));
    }
}
