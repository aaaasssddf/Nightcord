package io.github.aaaasssddf.nightcord.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@ActiveProfiles("test")
@AutoConfigureMockMvc
@Transactional
class FrontendApiTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;

    private ResultActions send(String path, String body) throws Exception {
        return mvc.perform(post(path).contentType("application/json").content(body));
    }

    private JsonNode read(ResultActions response) throws Exception {
        return json.readTree(response.andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray());
    }

    private String approveNext() throws Exception {
        String id = read(mvc.perform(get("/api/admin/comments?limit=1"))).get(0).get("id").asText();
        mvc.perform(patch("/api/admin/comments/{id}/approve", id)).andExpect(status().isOk());
        return id;
    }

    private long artalk(String text, long parent) throws Exception {
        return read(send("/api/v2/comments", """
                {"page_key":"post","site_name":"Twilight","name":"A","email":"a@example.org","content":"%s","rid":%d}
                """.formatted(text, parent)).andExpect(jsonPath("$.is_pending").value(true))
                .andExpect(content().string(not(containsString("a@example.org"))))).get("id").longValue();
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void sharesOneModeratedThreadAcrossClients() throws Exception {
        long number = artalk("first", 0);
        assertThat(number).isPositive();
        mvc.perform(get("/api/v2/comments/{id}", number)).andExpect(status().isNotFound());
        mvc.perform(get("/api/comment?path=post")).andExpect(jsonPath("$.data.count").value(0));
        String root = approveNext();
        String reply = read(send("/api/comment", """
                {"url":"post","nick":"B","comment":"second","pid":"%s","rid":"%s"}
                """.formatted(root, root)).andExpect(jsonPath("$.data.status").value("waiting")))
                .at("/data/objectId").asText();
        assertThat(approveNext()).isEqualTo(reply);

        send("/api/twikoo", """
                {"event":"COMMENT_SUBMIT","url":"post","nick":"C","comment":"<p>third</p>","pid":"%s","rid":"%s"}
                """.formatted(reply, root)).andExpect(jsonPath("$.id").exists());
        approveNext();
        JsonNode list = read(mvc.perform(get("/api/v2/comments?page_key=post&limit=1"))
                .andExpect(jsonPath("$.count").value(3)).andExpect(jsonPath("$.roots_count").value(1))
                .andExpect(jsonPath("$.comments[2].content").value("third"))
                .andExpect(content().string(not(containsString("a@example.org")))));
        assertThat(list.at("/comments/1/rid").longValue()).isEqualTo(number);
        assertThat(list.at("/comments/2/rid")).isEqualTo(list.at("/comments/1/id"));
        mvc.perform(get("/api/v2/comments/{id}", list.at("/comments/2/id").asLong()))
                .andExpect(jsonPath("$.reply_comment.content").value("second"));
        mvc.perform(get("/api/comment?path=post"))
                .andExpect(jsonPath("$.data.data[0].children[1].reply_user.nick").value("B"));
        send("/api/twikoo", """
                {"event":"COMMENT_GET","url":"post"}
                """).andExpect(jsonPath("$.data[0].replies[1].ruser").value("B"));
        mvc.perform(get("/api/sites/Twilight/pages/post/comments")).andExpect(jsonPath("$.length()").value(3));
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void paginatesByRootOrIndividualComment() throws Exception {
        long root = artalk("old", 0);
        approveNext();
        artalk("child", root);
        approveNext();
        artalk("new", 0);
        approveNext();
        mvc.perform(get("/api/v2/comments?page_key=post&offset=1&limit=1"))
                .andExpect(jsonPath("$.comments.length()").value(2))
                .andExpect(jsonPath("$.comments[0].content").value("old"));
        mvc.perform(get("/api/v2/comments?page_key=post&flat_mode=true&limit=1&offset=1"))
                .andExpect(jsonPath("$.comments.length()").value(1))
                .andExpect(jsonPath("$.comments[0].content").value("child"));
        mvc.perform(get("/api/comment?path=post&pageSize=1&sortBy=insertedAt_asc"))
                .andExpect(jsonPath("$.data.totalPages").value(2))
                .andExpect(jsonPath("$.data.data[0].children.length()").value(1));
        send("/api/twikoo", """
                {"event":"COMMENT_GET","url":"post","limit":1}
                """).andExpect(jsonPath("$.more").value(true)).andExpect(jsonPath("$.data[0].comment").value("new"));
        mvc.perform(get("/api/comment?type=count&url=empty,post,post"))
                .andExpect(content().json("{\"data\":[0,3,3]}"));
        mvc.perform(get("/api/v2/stats/page_comment?page_keys=post,empty"))
                .andExpect(jsonPath("$.data.post").value(3)).andExpect(jsonPath("$.data.empty").value(0));
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void rejectsForeignParentsAndHidesOtherSites() throws Exception {
        long number = artalk("root", 0);
        String root = approveNext();
        mvc.perform(get("/waline/Other/api/comment?path=post")).andExpect(jsonPath("$.data.count").value(0));
        send("/api/v2/comments", """
                {"page_key":"other","name":"A","content":"no","rid":%d}
                """.formatted(number)).andExpect(status().isBadRequest());
        send("/api/twikoo/Other", """
                {"event":"COMMENT_SUBMIT","url":"post","nick":"B","comment":"no","pid":"%s"}
                """.formatted(root)).andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        send("/api/comment", """
                {"url":"post","nick":"C","comment":"no","pid":"%s","rid":"wrong"}
                """.formatted(root)).andExpect(status().isBadRequest()).andExpect(jsonPath("$.errno").value(400));
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void namedSiteCanPostAndCountWithoutAffectingDefaultSite() throws Exception {
        send("/waline/Other/api/comment", """
                {"url":"post","nick":"Guest","comment":"named"}
                """).andExpect(status().isOk()).andExpect(jsonPath("$.errno").value(0));
        approveNext();
        send("/api/twikoo/Other", """
                {"event":"GET_COMMENTS_COUNT","urls":["post"]}
                """).andExpect(jsonPath("$.data[0].count").value(1));
        mvc.perform(get("/api/v2/comments?page_key=post&site_name=Other"))
                .andExpect(jsonPath("$.comments[0].content").value("named"));
        mvc.perform(get("/api/comment?path=post")).andExpect(jsonPath("$.data.count").value(0));
    }

    @Test
    void validatesFieldsAndPaginationInAllProtocols() throws Exception {
        send("/api/v2/comments", """
                {"page_key":"post","name":"A","email":"not-an-email","content":"hi"}
                """).andExpect(status().isBadRequest());
        send("/api/comment", """
                {"url":"post","nick":"B","comment":" "}
                """).andExpect(status().isBadRequest()).andExpect(jsonPath("$.errmsg").exists());
        send("/api/twikoo", """
                {"event":"COMMENT_SUBMIT","nick":"C","comment":"<script>bad()</script>","url":"post"}
                """).andExpect(jsonPath("$.id").doesNotExist()).andExpect(jsonPath("$.message").exists());
        mvc.perform(get("/api/v2/comments?page_key=post&limit=101")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/comment?path=post&page=0")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/admin/comments")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v2/users")).andExpect(status().isUnauthorized());
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void keepsRawHtmlAndPrivateFieldsOutOfHtmlViews() throws Exception {
        send("/api/sites/Twilight/pages/post/comments", """
                {"nickname":"Alice","email":"private@example.org","website":"javascript:bad()","content":"<b>text</b>"}
                """).andExpect(status().isCreated());
        approveNext();
        mvc.perform(get("/api/comment?path=post")).andExpect(jsonPath("$.data.data[0].comment").value("&lt;b&gt;text&lt;/b&gt;"))
                .andExpect(jsonPath("$.data.data[0].link").value(""))
                .andExpect(content().string(not(containsString("private@example.org"))));
        send("/api/twikoo", """
                {"event":"COMMENT_GET","url":"post"}
                """).andExpect(jsonPath("$.data[0].comment").value("&lt;b&gt;text&lt;/b&gt;"))
                .andExpect(content().string(not(containsString("private@example.org"))));
    }

    @Test
    void restrictsCorsToConfiguredOriginsAndPublicRoutes() throws Exception {
        mvc.perform(options("/api/v2/comments").header("Origin", "https://blog.example")
                        .header("Access-Control-Request-Method", "POST")
                        .header("Access-Control-Request-Headers", "content-type,x-artalk-guest"))
                .andExpect(status().isOk()).andExpect(header().string("Access-Control-Allow-Origin", "https://blog.example"));
        mvc.perform(options("/api/admin/comments").header("Origin", "https://blog.example")
                        .header("Access-Control-Request-Method", "GET")).andExpect(status().isForbidden());
        mvc.perform(get("/api/comment?path=post").header("Origin", "https://other.example"))
                .andExpect(status().isForbidden());
    }
}
